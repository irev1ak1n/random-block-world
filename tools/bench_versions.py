"""Usage: python tools/bench_versions.py [--reps N] [version ...]

Times fresh chunk generation against vanilla using only console commands, so one script covers every
version. Run it on an otherwise idle machine. Defaults to one version per release jar.
"""
import argparse
import json
import re
import shutil
import statistics
import time

from integration import tested_jar
from mcserver import ROOT, VERSIONS, Server

VARIANTS = {"vanilla": None, "disabled": {"enabled": False}, "per_block": {"mode": "per_block"}}
# far from spawn, so every chunk is generated during the measurement
WARMUP = (200, 200, 215, 215)
MEASURED = (400, 400, 423, 423)


def representatives():
    manifest = json.loads((ROOT / "dist" / "manifest.json").read_text())
    return [versions[-1] for versions in manifest.values()]


def measure(version, variant):
    settings = VARIANTS[variant]
    server = Server(f"bench-{version}-{variant}", version, port=25800 + list(VERSIONS).index(version),
                    mod=settings is not None, memory="3G",
                    properties={"view-distance": "4", "sync-chunk-writes": "false"})
    server.setup(config=None if settings is None else json.dumps({"schemaVersion": 1, **settings}))
    server.start()
    try:
        server.forceload(*WARMUP)
        started = time.perf_counter()
        server.forceload(*MEASURED, timeout=1800)
        data = {"seconds": round(time.perf_counter() - started, 2)}
        if settings is not None:
            stats = server.text("randomblocks stats")
            data["failed"] = int(re.search(r"failed: (\d+)", stats)[1])
            data["msPerChunk"] = float(re.search(r"average time per chunk: ([\d.]+)", stats)[1])
    finally:
        server.stop(timeout=900)
        shutil.rmtree(server.dir / "world", ignore_errors=True)
    return data


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("versions", nargs="*")
    parser.add_argument("--reps", type=int, default=3)
    args = parser.parse_args()
    out = ROOT / "test-results" / "bench-versions.json"
    report = json.loads(out.read_text()) if out.exists() else {}
    side = MEASURED[2] - MEASURED[0] + 1
    for version in args.versions or representatives():
        jar = tested_jar(version)
        entry = report.get(version, {})
        if entry.get("sha256") != jar["sha256"]:
            entry = {**jar, "chunks": side * side, "runs": []}
        report[version] = entry
        for rep in range(args.reps):
            for variant in VARIANTS:
                if any(r["variant"] == variant and r["rep"] == rep for r in entry["runs"]):
                    continue
                entry["runs"].append({"variant": variant, "rep": rep, **measure(version, variant)})
                out.write_text(json.dumps(report, indent=1))
        median = {v: statistics.median(r["seconds"] for r in entry["runs"] if r["variant"] == v)
                  for v in VARIANTS}
        change = {v: f"{median[v] / median['vanilla'] - 1:+.1%}" for v in VARIANTS if v != "vanilla"}
        print(f"{version}: median seconds {median}  against vanilla {change}", flush=True)


if __name__ == "__main__":
    main()
