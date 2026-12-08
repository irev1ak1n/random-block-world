"""Compare chunk generation with and without the mod on real servers.

    python tools/benchmark.py --label baseline --chunks 100 1000 --reps 3
    python tools/benchmark.py --label baseline --chunks 10000 --reps 1
    python tools/benchmark.py --label concurrency --chunks 1000 --in-flight 1 16 256

Each measurement uses a fresh server process and world with the same seed, after
the same warm-up. Variants are interleaved so slow drift affects them equally.
Needs bench/build/libs/rbw-bench-1.0.0.jar (built by `gradlew build`).
"""
import argparse
import json
import platform
import re
import shutil
import time

from mcserver import ROOT, Server

VERSION = "1.21.11"
BENCH_JAR = ROOT / "bench" / "build" / "libs" / "rbw-bench-1.0.0.jar"
RESULTS = ROOT / "test-results"

VARIANTS = {
    "vanilla": None,  # Fabric + Fabric API + the benchmark driver only
    "disabled": {"enabled": False},  # mod installed but off: cost of the pipeline change alone
    "per_block": {"mode": "per_block"},
    "block_type": {"mode": "block_type"},
    "per_chunk": {"mode": "per_chunk"},
}


def run_bench(server, count, in_flight, origin):
    result = server.dir / "bench-result.json"
    if result.exists():
        result.unlink()
    server.send(f"rbwbench {count} {in_flight} {origin}")
    server.wait_for(r"BENCH (DONE|FAILED)", timeout=3600)
    return json.loads(result.read_text())


def mod_stats(server):
    text = server.text("randomblocks stats")
    chunks = int(re.search(r"chunks randomized: (\d+)", text)[1])
    failed = int(re.search(r"failed: (\d+)", text)[1])
    examined = int(re.search(r"blocks examined: (\d+)", text)[1])
    average = float(re.search(r"average time per chunk: ([\d.]+)", text)[1])
    return chunks, failed, examined, average


def measure(variant, count, in_flight, warmup, jvm_args=()):
    settings = VARIANTS[variant]
    server = Server(f"bench-{variant}", VERSION, mod=settings is not None, extra_mods=[BENCH_JAR],
                    memory="4G", jvm_args=jvm_args, properties={"view-distance": "4", "sync-chunk-writes": "false"})
    server.setup(config=None if settings is None else json.dumps({"schemaVersion": 1, **settings}))
    server.start()
    try:
        run_bench(server, warmup, 64, -400)
        before = mod_stats(server) if settings is not None else None
        data = run_bench(server, count, in_flight, 400)
        if settings is not None:
            chunks, failed, examined, average = mod_stats(server)
            processed = chunks - before[0]
            millis = average * chunks - before[3] * before[0]
            blocks = examined - before[2]
            data["randomizer"] = {
                "chunks": processed, "failed": failed,
                "msPerChunk": round(millis / processed, 3) if processed else 0,
                "millionBlocksPerSecondPerThread": round(blocks / millis / 1000, 2) if millis else 0,
            }
        server.command("save-all flush", timeout=900)
    finally:
        server.stop(timeout=900)
    region = server.dir / "world" / "region"
    data["regionMiB"] = round(sum(f.stat().st_size for f in region.glob("*.mca")) / 1048576, 1)
    shutil.rmtree(server.dir / "world", ignore_errors=True)
    return data


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--label", required=True)
    parser.add_argument("--chunks", type=int, nargs="+", default=[100, 1000])
    parser.add_argument("--in-flight", type=int, nargs="+", default=[64])
    parser.add_argument("--reps", type=int, default=3)
    parser.add_argument("--warmup", type=int, default=400)
    parser.add_argument("--variants", nargs="+", default=list(VARIANTS), choices=list(VARIANTS))
    args = parser.parse_args()

    RESULTS.mkdir(exist_ok=True)
    path = RESULTS / f"bench-{args.label}.json"
    runs = json.loads(path.read_text())["runs"] if path.exists() else []
    environment = {"python": platform.python_version(), "os": platform.platform(),
                   "processor": platform.processor(), "minecraft": VERSION, "jvm": "-Xms4G -Xmx4G"}
    for count in args.chunks:
        for in_flight in args.in_flight:
            for rep in range(args.reps):
                for variant in args.variants:
                    started = time.time()
                    data = measure(variant, count, in_flight, args.warmup)
                    runs.append({"variant": variant, "rep": rep, **data})
                    path.write_text(json.dumps({"environment": environment, "runs": runs}, indent=1))
                    print(f"{variant:11} n={count:6} inFlight={in_flight:4} rep={rep}: "
                          f"{data['chunksPerSecond']:8.1f} chunks/s  median {data['latencyMs']['median']:8.1f} ms  "
                          f"p95 {data['latencyMs']['p95']:8.1f} ms  failed={data['failed']}  "
                          f"({time.time() - started:.0f}s)", flush=True)


if __name__ == "__main__":
    main()
