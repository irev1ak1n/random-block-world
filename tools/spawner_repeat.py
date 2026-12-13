"""Regenerates a small area many times and reports whether one protected block survives each time."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from anvil import read_world
from mcserver import Server, VERSIONS

OVERWORLD = "minecraft:overworld"


def run(version, name, mod, reverse, center, radius, seed):
    port = 25600 + list(VERSIONS).index(version)
    server = Server(f"repeat-{version}-{name}", version, port=port, mod=mod,
                    properties={"level-seed": str(seed)}).setup()
    server.start()
    cx, cz = center
    if reverse:
        for x in range(cx + radius, cx - radius - 1, -1):
            for z in range(cz + radius, cz - radius - 1, -1):
                server.command(f"execute in {OVERWORLD} run forceload add {x * 16} {z * 16}")
    server.forceload(cx - radius, cz - radius, cx + radius, cz + radius)
    server.command("save-all flush", timeout=900)
    server.stop()
    chunks = read_world(server.dir / "world", OVERWORLD)
    return chunks, server.log_text()


def main():
    version, x, y, z, seed, mode = sys.argv[1:7]
    x, y, z, seed = int(x), int(y), int(z), int(seed)
    count = int(sys.argv[7]) if len(sys.argv) > 7 else 4
    for i in range(count):
        for name, mod, reverse in (("vanilla", False, i % 2 == 1), ("modded", True, i % 2 == 1)):
            if mode == "modded" and not mod:
                continue
            chunks, log = run(version, f"{name}-{i}", mod, reverse, (x >> 4, z >> 4), 4, seed)
            chunk = chunks[(x >> 4, z >> 4)]
            air = sum(1 for _, b in chunk.blocks() if b.endswith("air"))
            print(f"{version} {name} run {i} reverse={reverse}: block={chunk.block(x, y, z)} air={air} "
                  f"conflicts={log.count('changed during randomization')}", flush=True)


main()
