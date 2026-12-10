"""Usage: python tools/smoke.py [version ...]

Loads the release jar on a real server and checks its metadata, its mixins and chunk generation.
"""
import json
import re
import sys
import traceback
import zipfile

from anvil import read_world
from integration import exceptions, tested_jar
from mcserver import ROOT, VERSIONS, Server, mod_jar

DIMENSIONS = ("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")


def jar_metadata(version):
    with zipfile.ZipFile(mod_jar(version)) as jar:
        mod = json.loads(jar.read("fabric.mod.json"))
        mixins = json.loads(jar.read("randomblockworld.mixins.json"))
    return mod, mixins


def smoke(version):
    mod, mixins = jar_metadata(version)
    server = Server(f"smoke-{version}", version, port=25700 + list(VERSIONS).index(version),
                    jvm_args=["-Dmixin.debug.verbose=true"]).setup()
    try:
        server.start()
        for dimension in DIMENSIONS:
            server.forceload(-1, -1, 1, 1, dimension=dimension)
        stats = server.text("randomblocks stats")
        valid = server.text("randomblocks validate")
        server.command("save-all flush", timeout=600)
    finally:
        server.stop()
    log = server.log_text()
    applied = set(re.findall(r"Mixing (\w+) from randomblockworld\.mixins\.json", log))
    marked = [sum(1 for c in read_world(server.dir / "world", d).values() if c.mark()) for d in DIMENSIONS]
    problems = exceptions(server)
    checks = {
        "metadata lists this version": version in mod["depends"]["minecraft"],
        "loader reports the mod": re.search(rf"- randomblockworld {re.escape(mod['version'])}\b", log) is not None,
        "every declared mixin was applied": applied == set(mixins["mixins"]),
        "no chunk failed": "failed: 0" in stats,
        "configuration validates": "No problems found" in valid,
        "chunks marked in all three dimensions": all(n >= 9 for n in marked),
        "no errors in the log": not problems,
    }
    ok = all(checks.values())
    result = {**tested_jar(version), "passed": ok, "checks": checks, "mixins": sorted(applied),
              "markedChunks": marked}
    print(f"{version}: {'OK' if ok else 'FAIL'}  {result['jar']}  mixins {len(applied)}/{len(mixins['mixins'])}  "
          f"marked {marked}", flush=True)
    if not ok:
        print([name for name, passed in checks.items() if not passed], stats, valid, *problems[:10],
              sep="\n", flush=True)
    return result


def main():
    out = ROOT / "test-results" / "smoke"
    out.mkdir(parents=True, exist_ok=True)
    passed = True
    for version in sys.argv[1:] or VERSIONS:
        try:
            result = smoke(version)
        except (Exception, SystemExit):
            print(f"{version}: FAIL\n{traceback.format_exc()[-4000:]}", flush=True)
            result = {"minecraft": version, "passed": False, "error": traceback.format_exc()[-2000:]}
        (out / f"{version}.json").write_text(json.dumps(result, indent=1))
        passed = passed and result["passed"]
    sys.exit(0 if passed else 1)


if __name__ == "__main__":
    main()
