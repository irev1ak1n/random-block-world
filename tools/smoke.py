"""Usage: python tools/smoke.py [version ...]  (start each server and generate a few chunks)"""
import sys
import traceback

from anvil import read_world
from integration import exceptions
from mcserver import VERSIONS, Server

DIMENSIONS = ("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")


def smoke(version):
    server = Server(f"smoke-{version}", version).setup()
    try:
        server.start()
        for dimension in DIMENSIONS:
            server.forceload(-1, -1, 1, 1, dimension=dimension)
        stats = server.text("randomblocks stats")
        valid = server.text("randomblocks validate")
        server.command("save-all flush", timeout=600)
    finally:
        server.stop()
    marked = [sum(1 for c in read_world(server.dir / "world", d).values() if c.mark()) for d in DIMENSIONS]
    problems = exceptions(server)
    ok = "failed: 0" in stats and "No problems found" in valid and all(n >= 9 for n in marked) and not problems
    print(f"{version}: {'OK' if ok else 'FAIL'}  marked chunks {marked}", flush=True)
    if not ok:
        print(stats, valid, *problems[:10], sep="\n", flush=True)
    return ok


def main():
    results = []
    for version in sys.argv[1:] or VERSIONS:
        try:
            results.append(smoke(version))
        except (Exception, SystemExit):
            print(f"{version}: FAIL\n{traceback.format_exc()[-4000:]}", flush=True)
            results.append(False)
    sys.exit(0 if all(results) else 1)


if __name__ == "__main__":
    main()
