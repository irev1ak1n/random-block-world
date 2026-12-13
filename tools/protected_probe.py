"""Looks for protected blocks that the mod loses, across seeds and load orders.

Usage: python tools/protected_probe.py <version> <seed>[,<seed>...] [radius]

For each seed it generates the same overworld area four ways (vanilla and modded, loaded forwards and
backwards), then compares spawners, vaults, portal frames and reinforced deepslate. A block that
vanilla loses between its own two orders is vanilla variation; one that only the modded worlds lose is
a mod defect.
"""
import json
import os
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from anvil import read_world  # noqa: E402
from mcserver import ROOT, VERSIONS, Server  # noqa: E402

OVERWORLD = "minecraft:overworld"
PROTECTED = {"minecraft:spawner", "minecraft:trial_spawner", "minecraft:vault", "minecraft:end_portal_frame",
             "minecraft:end_portal", "minecraft:end_gateway", "minecraft:nether_portal",
             "minecraft:reinforced_deepslate"}


def generate(version, name, seed, mod, reverse, radius):
    port = 25600 + list(VERSIONS).index(version)
    server = Server(f"probe-{version}-{name}", version, port=port, mod=mod,
                    properties={"level-seed": str(seed)}).setup()
    server.start()
    for rule in ("random_tick_speed 0", "randomTickSpeed 0", "spawn_mobs false", "doMobSpawning false",
                 "mob_griefing false", "mobGriefing false"):
        server.command(f"gamerule {rule}")
    if reverse:
        for x in range(radius, -radius - 1, -1):
            for z in range(radius, -radius - 1, -1):
                server.command(f"execute in {OVERWORLD} run forceload add {x * 16} {z * 16}")
        server.forceload(-radius, -radius, radius, radius)
    else:
        server.forceload(-radius, -radius, radius, radius)
    server.command("save-all flush", timeout=900)
    server.stop()
    return server


def scan(server, radius):
    chunks = {k: v for k, v in read_world(server.dir / "world", OVERWORLD).items()
              if -radius <= k[0] <= radius and -radius <= k[1] <= radius}
    found = {}
    pieces = []
    for chunk in chunks.values():
        for position, name in chunk.blocks():
            if name in PROTECTED:
                found[position] = name
        for entity in chunk.nbt.get("block_entities", []):
            if entity["id"] in ("minecraft:mob_spawner", "minecraft:trial_spawner"):
                found[(entity["x"], entity["y"], entity["z"])] = "entity:" + entity["id"]
        for structure, start in chunk.nbt.get("structures", {}).get("starts", {}).items():
            if start:
                for child in start.get("Children", []):
                    pieces.append((structure, child))
    return chunks, found, pieces


def describe(position, pieces):
    x, y, z = position
    near = []
    for structure, child in pieces:
        bb = child.get("BB")
        if bb and bb[0] - 1 <= x <= bb[3] + 1 and bb[1] - 1 <= y <= bb[4] + 1 and bb[2] - 1 <= z <= bb[5] + 1:
            extra = {k: v for k, v in child.items() if k not in ("BB", "O", "GD", "id", "Children") and not isinstance(v, (list, dict))}
            near.append((structure, child.get("id"), extra))
    return near


NEAR = 16


def near(position, others):
    x, y, z = position
    return any(abs(x - a) <= NEAR and abs(y - b) <= NEAR and abs(z - c) <= NEAR for a, b, c in others)


def near_piece(position, pieces):
    x, y, z = position
    for structure, child in pieces:
        bb = child.get("BB")
        if bb and bb[0] - NEAR <= x <= bb[3] + NEAR and bb[1] - NEAR <= y <= bb[4] + NEAR \
                and bb[2] - NEAR <= z <= bb[5] + NEAR:
            return True
    return False


def probe(version, seed, radius):
    worlds = {}
    for name, mod, reverse in (("vanilla", False, False), ("vanilla-rev", False, True),
                               ("modded", True, False), ("modded-rev", True, True)):
        server = generate(version, f"{name}-{seed}", seed, mod, reverse, radius)
        worlds[name] = scan(server, radius)
        worlds[name] += (server.log_text(),)
        print(f"  seed {seed} {name}: {len(worlds[name][1])} protected blocks", flush=True)
    base = worlds["vanilla"][1]
    other_vanilla = worlds["vanilla-rev"][1]
    # a block that vanilla itself drops or moves between two load orders says nothing about the mod
    steady = {p: n for p, n in base.items() if other_vanilla.get(p) == n}
    anywhere = {**other_vanilla, **base}
    report = {"seed": seed, "counts": {n: len(w[1]) for n, w in worlds.items()},
              "vanilla_variation": len(base) - len(steady) + len(set(other_vanilla) - set(base)),
              "unexplained_lost": [], "unexplained_extra": [], "explained_lost": 0, "extras": {}}
    for name in ("modded", "modded-rev"):
        chunks, found, pieces, log = worlds[name]
        for position, block in base.items():
            if found.get(position) != block:
                entry = {"in": name, "position": position, "vanilla": block,
                         "there": chunks[(position[0] >> 4, position[2] >> 4)].block(*position),
                         "vanilla_pieces": describe(position, worlds["vanilla"][2])}
                same = [p for p, b in found.items() if b == block]
                # mineshaft and dungeon spawners drift a few blocks with load order in vanilla too
                if position in steady and not near(position, same):
                    report["unexplained_lost"].append(entry)
                else:
                    report["explained_lost"] += 1
        # the pool may hand out reinforced deepslate, so other new blocks are the ones that matter
        extra = Counter(block for position, block in found.items() if anywhere.get(position) != block
                        and not (near(position, [p for p, b in anywhere.items() if b == block])
                                 or near_piece(position, worlds["vanilla"][2] + worlds["vanilla-rev"][2])))
        report["extras"][name] = dict(extra)
        report["unexplained_extra"] += [{"in": name, "block": b, "count": n} for b, n in extra.items()
                                        if b != "minecraft:reinforced_deepslate"]
        report.setdefault("conflict_lines", []).extend(
            line for line in log.splitlines() if "changed during randomization" in line)
    return report


def main():
    version = sys.argv[1]
    seeds = [int(s) for s in sys.argv[2].split(",")]
    radius = int(sys.argv[3]) if len(sys.argv) > 3 else 8
    out = ROOT / "test-results" / f"probe-{version}.json"
    reports = json.loads(out.read_text()) if out.exists() else []
    for seed in seeds:
        report = probe(version, seed, radius)
        reports.append(report)
        out.write_text(json.dumps(reports, indent=1, default=str))
        print(json.dumps(report["counts"]), f"{len(report['unexplained_lost'])} unexplained losses, "
              f"{report['explained_lost']} explained by vanilla variation, "
              f"{len(report['unexplained_extra'])} unexpected new kinds", flush=True)
        for entry in report["unexplained_lost"]:
            print("   ", json.dumps(entry, default=str)[:600], flush=True)


if __name__ == "__main__":
    os.environ.setdefault("ACCEPT_MINECRAFT_EULA", "true")
    main()
