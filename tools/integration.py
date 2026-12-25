"""Usage: python tools/integration.py <version> [scenario ...]"""
import hashlib
import json
import os
import re
import shutil
import sys
import time
import traceback
from collections import Counter
from pathlib import Path

from anvil import read_world
from botclient import UNSUPPORTED, Bot
from mcserver import ROOT, VERSIONS, Server, mod_jar

AIR = {"minecraft:air", "minecraft:cave_air", "minecraft:void_air"}
UNTOUCHED = AIR | {"minecraft:water", "minecraft:lava", "minecraft:bubble_column"}
ESSENTIAL = {"minecraft:bedrock", "minecraft:spawner", "minecraft:trial_spawner", "minecraft:vault",
             "minecraft:end_portal_frame", "minecraft:end_portal", "minecraft:end_gateway",
             "minecraft:nether_portal"}
OVERWORLD = "minecraft:overworld"
NETHER = "minecraft:the_nether"
END = "minecraft:the_end"
AREAS = {OVERWORLD: (-6, -6, 5, 5), NETHER: (-3, -3, 2, 2), END: (-3, -3, 2, 2)}


def config(**settings):
    return json.dumps({"schemaVersion": 1, **settings}, indent=2)


class Run:
    def __init__(self, version):
        self.version = version
        self.results = []
        self.scenario = ""
        self._worlds = {}
        self._servers = []

    def check(self, name, passed, detail=""):
        self.results.append({"scenario": self.scenario, "check": name, "passed": bool(passed), "detail": str(detail)})
        print(f"  [{'PASS' if passed else 'FAIL'}] {name}" + (f"  ({detail})" if detail else ""), flush=True)

    def skip(self, reason):
        self.results.append({"scenario": self.scenario, "check": "scenario", "skipped": True, "detail": reason})
        print(f"  [SKIP] {reason}", flush=True)

    def server(self, name, **options):
        # one port per version, so versions can be tested side by side
        options.setdefault("port", 25600 + list(VERSIONS).index(self.version))
        server = Server(f"it-{self.version}-{name}", self.version, **options)
        self._servers.append(server)
        return server

    def kill_servers(self):
        for server in self._servers:
            server.kill()


def quiet(server):
    # natural block changes would break exact world comparisons
    for rule in ("random_tick_speed 0", "randomTickSpeed 0", "spawn_mobs false", "doMobSpawning false",
                 "fire_spread_radius_around_player 0", "doFireTick false",
                 # sheep already in the world would still eat grass
                 "mob_griefing false", "mobGriefing false"):
        server.command(f"gamerule {rule}")


def load_areas(server, areas=AREAS):
    for dimension, box in areas.items():
        server.forceload(*box, dimension=dimension)


def unload_all(server):
    for dimension in (OVERWORLD, NETHER, END):
        server.command(f"execute in {dimension} run forceload remove all")


def full_chunks(server, dimension=OVERWORLD, box=None):
    chunks = read_world(server.dir / "world", dimension)
    if box:
        x1, z1, x2, z2 = box
        chunks = {k: v for k, v in chunks.items() if x1 <= k[0] <= x2 and z1 <= k[1] <= z2}
    return chunks


def two_solid_blocks(a, b):
    count = 0
    for key in a.keys() & b.keys():
        other = dict(b[key].blocks())
        count += sum(1 for position, name in a[key].blocks()
                     if name not in UNTOUCHED and other.get(position, "minecraft:air") not in UNTOUCHED | {name})
    return count


def differences(a, b):
    total = differing = 0
    examples = Counter()
    for key in a.keys() & b.keys():
        other = dict(b[key].blocks())
        for position, name in a[key].blocks():
            total += 1
            if other.get(position, "minecraft:air") != name:
                differing += 1
                examples[(name, other.get(position))] += 1
    return total, differing, examples.most_common(4)


FLUIDS = {"minecraft:water", "minecraft:lava"}


def changes(a, b):
    total = flowed = 0
    other_changes = Counter()
    for key in a.keys() & b.keys():
        after = dict(b[key].blocks())
        for position, name in a[key].blocks():
            total += 1
            now = after.get(position, "minecraft:air")
            if now == name:
                continue
            # water meeting blue ice sets into brittle ice, with or without the mod
            if name in AIR and now in FLUIDS | {"minecraft:brittle_ice"}:
                flowed += 1
            else:
                other_changes[(name, now)] += 1
    return total, flowed, other_changes


def reload_control(run):
    if "control" not in run._worlds:
        source, _ = reference_world(run, "vanilla", False)
        server = run.server("control", mod=False)
        server.setup()
        shutil.copytree(source.dir / "world", server.dir / "world")
        server.start()
        quiet(server)
        unload_all(server)
        load_areas(server)
        server.command("save-all flush", timeout=600)
        server.stop()
        control = {}
        for dimension, box in AREAS.items():
            control[dimension] = changes(full_chunks(source, dimension, box), full_chunks(server, dimension, box))[1:]
        run._worlds["control"] = control
    return run._worlds["control"]


def check_unchanged(run, label, before, server, dimension):
    total, flowed, other = changes(before, full_chunks(server, dimension, AREAS[dimension]))
    baseline, vanilla_other = reload_control(run)[dimension]
    unexplained = {change: n for change, n in other.items() if n > vanilla_other.get(change, 0) * 2}
    run.check(f"{dimension}: {label}", total and not unexplained and flowed <= baseline * 2 + 50,
              f"other changes {other.most_common(4)} (vanilla control: {vanilla_other.most_common(4)}); "
              f"{flowed} air blocks filled by fluid flow (vanilla control: {baseline}) of {total}")


# Minecraft's hardware report can fail to read Windows performance counters, with or without mods
HARDWARE_REPORT = ("oshi.", "registry Perflib", "com.sun.jna.platform.win32.Win32Exception")


# Log entries that come from Mojang's services or from the test killing a client, not from the mod
IGNORED_ENTRIES = ("[Yggdrasil Key Fetcher/", "[Minecraft Services Discovery/", "Failed to deliver packet")


def exceptions(server):
    pattern = re.compile(r"Exception|/ERROR\]|mismatch|could not randomize")
    found, ignored = [], False
    for line in server.lines:
        # stack traces follow their entry, so an ignored entry hides them too
        if re.match(r"\[\d\d:\d\d:\d\d", line):
            ignored = any(known in line for known in IGNORED_ENTRIES)
        # verbose mixin logging names methods after the exceptions they return
        if (not ignored and pattern.search(line) and ".mixins.json:" not in line
                and not any(known in line for known in HARDWARE_REPORT)):
            found.append(line)
    return found


def locate(server, dimension, structure):
    out = server.text(f"execute in {dimension} positioned 0 64 0 run locate structure {structure}", timeout=300)
    match = re.search(r"\[(-?\d+), [^,]+, (-?\d+)\]", out)
    if not match:
        raise RuntimeError(f"could not locate {structure}: {out}")
    return int(match.group(1)), int(match.group(2))


def reference_world(run, name, mod, settings=None, reverse=False):
    key = (name, mod)
    if key not in run._worlds:
        server = run.server(name, mod=mod).setup(config=settings)
        server.start()
        quiet(server)
        areas = AREAS
        if reverse:
            # a different load order exposes order dependence
            for dimension, (x1, z1, x2, z2) in reversed(list(areas.items())):
                for x in range(x2, x1 - 1, -1):
                    for z in range(z2, z1 - 1, -1):
                        server.command(f"execute in {dimension} run forceload add {x * 16} {z * 16}")
                server.forceload(x1, z1, x2, z2, dimension=dimension)
        else:
            load_areas(server)
        stats = server.text("randomblocks stats") if mod else ""
        server.command("save-all flush", timeout=600)
        server.stop()
        run._worlds[key] = (server, stats)
    return run._worlds[key]



def scenario_generation(run):
    modded, stats = reference_world(run, "modded", True)
    vanilla, _ = reference_world(run, "vanilla", False)
    vanilla2, _ = reference_world(run, "vanilla-reversed", False, reverse=True)
    match = re.search(r"chunks randomized: (\d+), skipped: \d+, failed: (\d+)", stats)
    run.check("chunks were randomized without failures", match and int(match[1]) > 0 and match[2] == "0", stats)
    run.check("no errors in the server log", not exceptions(modded), exceptions(modded)[:3])

    for dimension, box in AREAS.items():
        mod_chunks = full_chunks(modded, dimension, box)
        reference = full_chunks(vanilla, dimension, box)
        expected = (box[2] - box[0] + 1) * (box[3] - box[1] + 1)
        run.check(f"{dimension}: all requested chunks saved", len(mod_chunks) == expected,
                  f"{len(mod_chunks)}/{expected}")
        run.check(f"{dimension}: every full chunk carries the processing mark",
                  all(c.mark() for c in mod_chunks.values()))

        eligible = changed = 0
        fluid_total = fluid_moved = essential_total = essential_lost = foreign = 0
        appeared = set()
        for key, chunk in reference.items():
            other = dict(mod_chunks[key].blocks())
            for position, name in chunk.blocks():
                after = other.get(position, "minecraft:air")
                appeared.add(after)
                if name in UNTOUCHED:
                    fluid_total += 1
                    fluid_moved += after != name
                elif name in ESSENTIAL:
                    essential_total += 1
                    essential_lost += after != name
                else:
                    eligible += 1
                    changed += after != name
        foreign = [n for n in appeared if not n.startswith("minecraft:")]
        # trees and fungi move between vanilla runs, so measure against a second vanilla world
        repeat = full_chunks(vanilla2, dimension, box)
        vanilla_moved = 0
        for key, chunk in reference.items():
            again = dict(repeat[key].blocks())
            vanilla_moved += sum(1 for position, name in chunk.blocks()
                                 if name in UNTOUCHED and again.get(position, "minecraft:air") != name)
        run.check(f"{dimension}: air and fluids are left in place",
                  fluid_moved <= max(fluid_total * 0.002, vanilla_moved * 1.5),
                  f"{fluid_moved} of {fluid_total} differ; two vanilla worlds differ in {vanilla_moved}")
        run.check(f"{dimension}: essential blocks are identical to vanilla", essential_lost == 0,
                  f"{essential_total} checked, {essential_lost} lost")
        run.check(f"{dimension}: eligible terrain is randomized", eligible and changed / eligible > 0.9,
                  f"{changed}/{eligible} changed, {len(appeared)} block types present")
        run.check(f"{dimension}: only vanilla block ids are saved", not foreign, foreign[:5])
        placed = Counter()
        for key, chunk in mod_chunks.items():
            original = dict(reference[key].blocks())
            for position, name in chunk.blocks():
                if (name.endswith("_coral_block") and not name.startswith("minecraft:dead_")
                        or name in ("minecraft:ice", "minecraft:brittle_ice", "minecraft:chorus_flower")) and original.get(position) != name:
                    placed[name] += 1
        total_placed = sum(placed.values())
        # vanilla varies between runs, so a few positions may differ
        run.check(f"{dimension}: no live coral, chorus flower, meltable or brittle ice is placed", total_placed <= 20, placed.most_common(3))

        # vanilla trees differ between runs, so expect only what two vanilla runs share
        missing = []
        count = unstable = 0
        for key, chunk in reference.items():
            def entities(c):
                return {(e["x"], e["y"], e["z"], e["id"]) for e in c.nbt.get("block_entities", [])}
            # whether a tree gets a bee nest varies from run to run
            wanted = {e for e in entities(chunk) & entities(repeat[key]) if e[3] != "minecraft:beehive"}
            unstable += len(entities(chunk)) - len(wanted)
            count += len(wanted)
            found = entities(mod_chunks[key])
            missing += wanted - found
        run.check(f"{dimension}: vanilla block entities are preserved", not missing,
                  f"{count} checked, {unstable} skipped as varying in vanilla, missing {missing[:3]}")


def scenario_determinism(run):
    first, _ = reference_world(run, "modded", True)
    second, _ = reference_world(run, "modded-reversed", True, reverse=True)
    vanilla, _ = reference_world(run, "vanilla", False)
    vanilla2, _ = reference_world(run, "vanilla-reversed", False, reverse=True)
    for dimension, box in AREAS.items():
        total, differing, examples = differences(full_chunks(first, dimension, box),
                                                 full_chunks(second, dimension, box))
        _, baseline, _ = differences(full_chunks(vanilla, dimension, box), full_chunks(vanilla2, dimension, box))
        solid = two_solid_blocks(full_chunks(first, dimension, box), full_chunks(second, dimension, box))
        # Feature order moves whole trees and fungi, so open space may differ: two vanilla Nether runs
        # differed in 11k to 65k blocks. Two different solid blocks at one position would be our fault.
        run.check(f"{dimension}: same seed, other load order, same terrain",
                  total and solid <= total * 0.00001 and differing <= total * 0.05,
                  f"{differing}/{total} differ, {solid} between two solid blocks; "
                  f"vanilla alone differs in {baseline}; {examples}")
        # per_block depends only on position, so positions replaced in both runs must match
        a, b = full_chunks(first, dimension, box), full_chunks(second, dimension, box)
        compared = mismatched = 0
        natural = {k: dict(v.blocks()) for k, v in full_chunks(vanilla, dimension, box).items()}
        for key in a.keys() & b.keys():
            other = dict(b[key].blocks())
            for position, name in a[key].blocks():
                second_name = other.get(position, "minecraft:air")
                original = natural[key].get(position, "minecraft:air")
                if name in UNTOUCHED or second_name in UNTOUCHED or original in UNTOUCHED | ESSENTIAL:
                    continue
                if name == original or second_name == original:
                    continue
                compared += 1
                mismatched += name != second_name
        run.check(f"{dimension}: replaced positions are identical in both orders", compared and mismatched <= compared * 0.00001,
                  f"{mismatched} of {compared} differ")


def scenario_persistence(run):
    source, _ = reference_world(run, "modded", True)
    before = {d: full_chunks(source, d, box) for d, box in AREAS.items()}
    server = run.server("restart")
    server.setup()
    shutil.copytree(source.dir / "world", server.dir / "world")
    server.start()
    quiet(server)
    unload_all(server)
    load_areas(server)
    stats = server.text("randomblocks stats")
    inspected = server.text("randomblocks inspect 0 -64 0")
    server.command("save-all flush", timeout=600)
    server.stop()
    for dimension in AREAS:
        check_unchanged(run, "terrain unchanged after restart and reload", before[dimension], server, dimension)
    # Checked after the comparison, because running the commands lets lava spread further.
    server.start()
    names = sorted({n for chunks in before.values() for c in chunks.values() for _, n in c.blocks()})
    disabled = [n for n in names if "Unknown block type" in server.text(f"execute if block 0 0 0 {n}")]
    server.stop()
    run.check("only blocks enabled in this world are placed", not disabled, disabled[:5])
    run.check("inspect reports the saved processing mark", "chunk was randomized with rules" in inspected, inspected)
    run.check("no errors after restart", not exceptions(server), exceptions(server)[:3])
    # only unseen chunks at the area border may be processed now
    run.check("restart statistics", "failed: 0" in stats, stats)


def build_pattern(server, x, y, z):
    # built from blocks the mod would replace if it processed the chunk again
    server.command(f"fill {x} {y} {z} {x + 7} {y} {z + 7} minecraft:stone")
    server.command(f"fill {x} {y + 1} {z} {x + 7} {y + 1} {z} minecraft:oak_planks")
    server.command(f"setblock {x + 2} {y + 1} {z + 2} minecraft:dirt")
    server.command(f"setblock {x + 3} {y + 1} {z + 3} minecraft:chest")
    server.command(f"setblock {x + 4} {y + 1} {z + 4} minecraft:diamond_ore")
    return {(x + i, y, z + j): "minecraft:stone" for i in range(8) for j in range(8)} | {
        **{(x + i, y + 1, z): "minecraft:oak_planks" for i in range(8)},
        (x + 2, y + 1, z + 2): "minecraft:dirt",
        (x + 3, y + 1, z + 3): "minecraft:chest",
        (x + 4, y + 1, z + 4): "minecraft:diamond_ore",
    }


def wrong_blocks(server, expected):
    chunks = full_chunks(server)
    return [(p, name, chunks[(p[0] >> 4, p[2] >> 4)].block(*p)) for p, name in expected.items()
            if chunks[(p[0] >> 4, p[2] >> 4)].block(*p) != name]


def scenario_player_builds(run):
    server = run.server("builds").setup()
    server.start()
    quiet(server)
    server.forceload(-2, -2, 1, 1)
    expected = build_pattern(server, 2, 200, 2)
    below = build_pattern(server, -20, 20, -20)
    server.command("randomblocks mode block_type")
    server.command("randomblocks seed set changed")
    server.command("randomblocks reload")
    server.command("save-all flush", timeout=600)
    server.stop()
    run.check("builds are intact after save", not wrong_blocks(server, expected | below),
              wrong_blocks(server, expected | below)[:3])
    server.start()
    quiet(server)
    unload_all(server)
    server.forceload(-2, -2, 1, 1)
    server.forceload(20, 20, 23, 23)
    server.command("save-all flush", timeout=600)
    server.stop()
    run.check("builds are intact after restart with other rules", not wrong_blocks(server, expected | below),
              wrong_blocks(server, expected | below)[:3])
    chunks = full_chunks(server)
    old_marks = {chunks[(x, z)].mark() for x in range(-2, 2) for z in range(-2, 2)}
    new_marks = {chunks[(x, z)].mark() for x in range(20, 24) for z in range(20, 24)}
    run.check("new chunks use the new rules, old chunks keep their mark",
              len(old_marks) == 1 and len(new_marks) == 1 and old_marks != new_marks, f"{old_marks} {new_marks}")


def scenario_existing_world(run):
    source, _ = reference_world(run, "vanilla", False)
    box = AREAS[OVERWORLD]
    before = full_chunks(source, OVERWORLD, box)
    reload_control(run)
    server = run.server("existing")
    server.setup()
    shutil.copytree(source.dir / "world", server.dir / "world")
    server.start()
    quiet(server)
    unload_all(server)
    server.forceload(*box)
    server.forceload(40, 40, 43, 43)
    server.command("save-all flush", timeout=600)
    server.stop()
    check_unchanged(run, "chunks that existed before installation are not modified", before, server, OVERWORLD)
    run.check("existing chunks get no processing mark",
              not any(c.mark() for c in full_chunks(server, OVERWORLD, box).values()))
    fresh = full_chunks(server, OVERWORLD, (40, 40, 43, 43))
    run.check("terrain generated after installation is randomized",
              len(fresh) == 16 and all(c.mark() for c in fresh.values()))


def scenario_removal(run):
    source, _ = reference_world(run, "modded", True)
    before = {d: full_chunks(source, d, box) for d, box in AREAS.items()}
    server = run.server("removed", mod=False)
    server.setup()
    shutil.copytree(source.dir / "world", server.dir / "world")
    server.start()
    quiet(server)
    unload_all(server)
    load_areas(server)
    server.command("save-all flush", timeout=600)
    server.stop()
    for dimension, box in AREAS.items():
        check_unchanged(run, "vanilla server reads randomized terrain unchanged", before[dimension], server, dimension)
    run.check("no errors without the mod", not exceptions(server), exceptions(server)[:3])


def scenario_interrupted(run):
    # block_type mode makes double processing visible
    settings = config(mode="block_type")
    box = (-8, -8, 7, 7)
    clean = run.server("interrupt-reference").setup(config=settings)
    clean.start()
    quiet(clean)
    clean.forceload(*box)
    clean.command("save-all flush", timeout=600)
    clean.stop()

    for how in ("kill", "stop"):
        server = run.server(f"interrupt-{how}").setup(config=settings)
        server.start()
        quiet(server)
        server.send("forceload add -128 -128 127 127")
        if how == "kill":
            time.sleep(2)
            server.send("save-all")
            time.sleep(2)
            server.kill()
        else:
            time.sleep(2)
            server.stop()
        server.start()
        quiet(server)
        server.forceload(*box)
        stats = server.text("randomblocks stats")
        server.command("save-all flush", timeout=600)
        server.stop()
        chunks = full_chunks(server, OVERWORLD, box)
        reference = full_chunks(clean, OVERWORLD, box)
        run.check(f"{how} during generation: all chunks complete", len(chunks) == 256, len(chunks))
        # a hard kill changes vanilla terrain too, so compare per section and ignore air
        compared = mismatched = 0
        worst = 0.0
        for key in reference.keys() & chunks.keys():
            other = dict(chunks[key].blocks())
            sections = {}
            for position, name in reference[key].blocks():
                now = other.get(position, "minecraft:air")
                if name in UNTOUCHED or now in UNTOUCHED:
                    continue
                counts = sections.setdefault(position[1] >> 4, [0, 0])
                counts[0] += 1
                counts[1] += name != now
            for here, there in sections.values():
                compared += here
                mismatched += there
                if here >= 256:
                    worst = max(worst, there / here)
        run.check(f"{how} during generation: no section was processed twice or left unprocessed",
                  compared and mismatched <= compared * 0.005 and worst < 0.5,
                  f"{mismatched} of {compared} solid positions differ; worst section {worst:.2%}")
        run.check(f"{how} during generation: no failures", "failed: 0" in stats and not exceptions(server),
                  [stats, exceptions(server)[:3]])


def scenario_config_and_commands(run):
    server = run.server("commands").setup()
    server.start()
    path = server.dir / "config" / "randomblockworld.json"

    def expect(command, pattern, name=None):
        out = server.text(command)
        run.check(name or command, re.search(pattern, out), out[:200])

    expect("randomblocks help", r"randomblocks status")
    expect("randomblocks status", r"enabled \(configuration: file\)")
    expect("randomblocks mode weighted", r"Set mode to 'weighted'")
    expect("randomblocks status", r"overworld: mode=weighted")
    expect("randomblocks mode per_chunk minecraft:the_nether", r"for minecraft:the_nether")
    expect("randomblocks status", r"the_nether: mode=per_chunk", "dimension override applies")
    expect("randomblocks preset progression_safe", r"Set preset")
    expect("randomblocks seed set hello", r"Set seed to 'hello'")
    expect("randomblocks seed", r"configured seed: 'hello'")
    expect("randomblocks seed clear", r"Set seed to ''")
    expect("randomblocks disable minecraft:the_end", r"Set enabled to 'false'")
    expect("randomblocks status", r"the_end: not randomized", "dimension disable applies")
    expect("randomblocks disable", r"Set enabled")
    expect("randomblocks status", r"Random Block World: disabled")
    server.forceload(60, 60, 61, 61)
    expect("randomblocks inspect 960 -64 960", r"chunk was not randomized", "disabled: new chunk stays vanilla")
    expect("randomblocks enable", r"Set enabled")
    expect("randomblocks enable minecraft:the_end", r"Set enabled")
    expect("randomblocks mode nonsense", r"Unknown mode 'nonsense'")
    expect("randomblocks preset", r"preset=progression_safe")
    expect("randomblocks enable minecraft:nowhere", r"(?i)unknown dimension|incorrect|invalid")
    expect("randomblocks frobnicate", r"(?i)unknown|incorrect")
    expect("randomblocks inspect 100000 64 100000", r"not loaded")
    expect("randomblocks validate", r"No problems found")
    server.forceload(70, 70, 70, 70)
    expect("randomblocks inspect 1120 -64 1120", r"never replaced: protected by rule minecraft:bedrock",
           "inspect names the protection rule")
    server.command("randomblocks mode block_type")
    expect("randomblocks inspect 1120 -64 1120 minecraft:stone", r"deterministic replacement: minecraft:",
           "inspect predicts a replacement")
    expect("randomblocks inspect 1120 -64 1120 minecraft:nope", r"Unknown block")
    expect("randomblocks stats", r"chunks randomized: \d+")

    valid = path.read_text()
    broken = valid + ",,,"
    path.write_text(broken)
    expect("randomblocks reload", r"Reload rejected", "malformed reload is rejected")
    expect("randomblocks status", r"enabled \(configuration: file\)", "running configuration is unchanged")
    run.check("malformed file was not overwritten", path.read_text() == broken)
    expect("randomblocks mode weighted", r"Nothing changed", "commands refuse to edit a malformed file")
    expect("randomblocks validate", r"error:")
    server.stop()

    server.start()
    expect("randomblocks status", r"configuration: last-good", "restart with malformed file uses last-good")
    run.check("malformed file still untouched after restart", path.read_text() == broken)
    server.stop()

    (server.dir / "config" / "randomblockworld.last-good.json").unlink()
    server.start()
    expect("randomblocks status", r"disabled \(configuration: disabled\)", "no usable config disables randomization")
    path.write_text(config(blacklist=["minecraft:not_a_block"], protectedStructures=["mod:none"]))
    expect("randomblocks reload", r"Configuration reloaded")
    expect("randomblocks validate", r"unknown ids or tags.*minecraft:not_a_block", "unknown ids are reported")
    path.write_text(config(whitelist=["minecraft:not_a_block"]))
    expect("randomblocks reload", r"Configuration reloaded")
    expect("randomblocks status", r"no block is eligible", "empty pool is reported")
    server.forceload(80, 80, 80, 80)
    expect("randomblocks inspect 1280 -64 1280", r"chunk was not randomized", "empty pool leaves terrain vanilla")
    server.stop()


def equip_when_given(bot, item, wait=60):
    """The inventory update reaches the client a little after the give command, longer on a busy machine."""
    deadline = time.time() + wait
    while True:
        try:
            return bot.call("equip", item=item)
        except RuntimeError as error:
            if "no " + item not in str(error) or time.time() > deadline:
                raise
            time.sleep(2)


def scenario_client(run):
    server = run.server("client", properties={"view-distance": "6"}).setup()
    server.start()
    bots = []
    try:
        alice = Bot("Alice", server)
        bots.append(alice)
        time.sleep(6)
        state = alice.state()
        run.check("unmodded client joins and receives chunks", state["chunksReceived"] > 20 and not alice.kicked(),
                  f"{state['chunksReceived']} chunks")
        run.check("non-operator is not offered the command", "randomblocks" not in state["commands"])
        alice.call("chat", text="/randomblocks disable")
        time.sleep(1.5)
        run.check("non-operator cannot run the command",
                  "overworld: mode=" in server.text("randomblocks status"), alice.messages()[-2:])
        server.command("op Alice")
        time.sleep(1)
        run.check("operator is offered the command", "randomblocks" in alice.state()["commands"])

        # the bot cannot fly, and falling would kill it and empty its inventory
        server.forceload(0, 0, 0, 0)
        server.command("fill 4 199 4 12 199 12 minecraft:stone")
        server.command("tp Alice 8 200 8")
        server.command("gamemode survival Alice")
        server.command("give Alice minecraft:cobblestone 16")
        server.command("give Alice minecraft:diamond_pickaxe 1")
        equip_when_given(alice, "cobblestone")
        chunk_wait(alice, [[10, 199, 8]])
        alice.call("place", pos=[10, 199, 8])
        time.sleep(1)
        placed = server.text("execute if block 10 200 8 minecraft:cobblestone")
        run.check("client can place a block", "Test passed" in placed, placed)
        alice.call("equip", item="diamond_pickaxe")
        alice.call("dig", pos=[7, 199, 8])
        time.sleep(1)
        dug = server.text("execute if block 7 199 8 minecraft:air")
        run.check("client can break a block", "Test passed" in dug, dug)

        bob = Bot("Bob", server)
        bots.append(bob)
        time.sleep(3)
        server.command("tp Bob 8 201 9")
        time.sleep(3)
        run.check("block changes are synchronized to other players",
                  bob.block((10, 200, 8))["name"] == "cobblestone", bob.block((10, 200, 8)))

        positions = [[x, y, z] for x in (-20, 3, 25) for y in (-50, 0, 40) for z in (-18, 5, 21)]
        server.command("gamemode creative Bob")
        server.command("tp Bob 0 100 0")
        time.sleep(4)
        seen = bob.call("blocks", positions=positions)
        mismatches = [(p, name) for p, name in zip(positions, seen)
                      if "Test passed" not in server.text(
                          f"execute if block {p[0]} {p[1]} {p[2]} minecraft:{name}")]
        run.check("client terrain matches server terrain", not mismatches,
                  f"{len(positions)} positions, mismatches {mismatches[:3]}")

        server.command("gamemode creative Alice")
        server.command("gamemode creative Bob")
        for step in range(1, 11):
            server.command(f"tp Alice {step * 600} 150 0")
            server.command(f"execute in {NETHER} run tp Bob {-step * 300} 90 {step * 100}")
            if step == 4:
                server.command("randomblocks mode per_chunk")
                server.command("randomblocks reload")
            if step == 7:
                server.command("randomblocks mode per_block")
            time.sleep(1.2)
        server.command(f"execute in {END} run tp Alice 1500 100 1500")
        time.sleep(3)
        run.check("clients survive exploration and rapid teleports", not alice.kicked() and not bob.kicked()
                  and not alice.ended.is_set() and not bob.ended.is_set(), alice.kicked() + bob.kicked())

        carol = Bot("Carol", server)
        bots.append(carol)
        server.command("gamemode creative Carol")
        server.command("tp Carol -9000 150 -9000")
        time.sleep(0.3)
        carol.kill()
        server.command("tp Alice 12000 150 12000")
        time.sleep(0.5)
        alice.quit()
        time.sleep(3)
        stats = server.text("randomblocks stats")
        run.check("server keeps running after disconnects during generation",
                  "failed: 0" in stats, stats)
        run.check("no server errors during multiplayer session", not exceptions(server), exceptions(server)[:5])
        again = Bot("Alice", server)
        bots.append(again)
        # the player returns to far, ungenerated terrain, so chunks can take a while
        deadline = time.time() + 90
        while again.state()["chunksReceived"] <= 20 and time.time() < deadline:
            time.sleep(3)
        rejoined = again.state()
        run.check("a player who left can reconnect and receives chunks",
                  rejoined["chunksReceived"] > 20 and not again.kicked(), f"{rejoined['chunksReceived']} chunks")
        again.quit()
        bob.quit()
        server.command("save-all flush", timeout=900)
        server.stop()
        chunks = full_chunks(server)
        run.check("player-placed block persisted", chunks[(0, 0)].block(10, 200, 8) == "minecraft:cobblestone")
        run.check("player-broken block persisted", chunks[(0, 0)].block(7, 199, 8) == "minecraft:air")
        total = sum(len(read_world(server.dir / "world", d)) for d in (OVERWORLD, NETHER, END))
        run.check("all saved regions parse after multiplayer exploration", total > 0, f"{total} full chunks")
    finally:
        for bot in bots:
            bot.kill()
        server.stop()


def scenario_spawn_survival(run):
    for preset in ("balanced_chaos", "progression_safe"):
        for seed in ("8675309", "1", "-424242"):
            server = run.server(f"spawn-{preset}", properties={"level-seed": seed, "difficulty": "peaceful"})
            server.setup(config=config(preset=preset))
            server.start()
            bot = None
            try:
                bot = Bot("Sam", server)
                time.sleep(20)
                state = bot.state()
                run.check(f"{preset}, seed {seed}: player spawns and is unharmed after 20 s",
                          state["health"] >= 20 and not bot.ended.is_set() and state["position"][1] > -60,
                          f"health {state['health']} at {[round(v, 1) for v in state['position']]}")
                bot.quit()
            finally:
                if bot:
                    bot.kill()
                server.stop()


def structure_boxes(chunks, structure):
    boxes = []
    for chunk in chunks.values():
        for name, start in chunk.nbt.get("structures", {}).get("starts", {}).items():
            if start and name.startswith(structure):
                boxes += [tuple(child["BB"]) for child in start.get("Children", [])]
    return boxes


# vanilla picks wall variants at random, and the picks shift between runs
STRONGHOLD_BRICKS = {"minecraft:stone_bricks", "minecraft:mossy_stone_bricks",
                     "minecraft:cracked_stone_bricks", "minecraft:infested_stone_bricks"}
SPAWNERS = {"minecraft:spawner", "minecraft:trial_spawner"}
KEPT_BLOCKS = ESSENTIAL | {"minecraft:reinforced_deepslate"}
# (dimension, id to locate, id prefix in the saved chunks, must contain a protected block)
STRUCTURE_TARGETS = [
    (OVERWORLD, "minecraft:stronghold", "minecraft:stronghold", True),
    (NETHER, "minecraft:fortress", "minecraft:fortress", True),
    (NETHER, "minecraft:bastion_remnant", "minecraft:bastion_remnant", False),
    (OVERWORLD, "#minecraft:village", "minecraft:village", False),
    (OVERWORLD, "minecraft:ancient_city", "minecraft:ancient_city", False),
    (END, "minecraft:end_city", "minecraft:end_city", False),
]


def scenario_structures(run):
    vanilla = run.server("structures-vanilla", mod=False).setup()
    vanilla.start()
    quiet(vanilla)
    areas = {}
    for dimension, locate_id, prefix, _ in STRUCTURE_TARGETS:
        x, z = locate(vanilla, dimension, locate_id)
        areas[prefix] = (dimension, (x >> 4) - 6, (z >> 4) - 6, (x >> 4) + 6, (z >> 4) + 6)
        vanilla.forceload(*areas[prefix][1:], dimension=dimension)
    vanilla.command("save-all flush", timeout=900)
    vanilla.stop()
    modded = run.server("structures-modded").setup()
    modded.start()
    quiet(modded)
    for dimension, *box in areas.values():
        modded.forceload(*box, dimension=dimension)
    modded.command("save-all flush", timeout=900)
    modded.stop()

    needs_kept = {prefix: kept for _, _, prefix, kept in STRUCTURE_TARGETS}
    for structure, (dimension, *box) in areas.items():
        reference = full_chunks(vanilla, dimension, box)
        result = full_chunks(modded, dimension, box)
        boxes = structure_boxes(reference, structure)
        solid = changed = air_flips = positions = outside = outside_changed = 0
        kept = kept_lost = fluids = fluids_lost = 0
        lost_examples = Counter()
        for key, chunk in reference.items():
            other = dict(result[key].blocks())
            cx, cz = key[0] * 16, key[1] * 16
            local = [b for b in boxes if b[3] >= cx and b[0] <= cx + 15 and b[5] >= cz and b[2] <= cz + 15]
            for position, name in chunk.blocks():
                now = other.get(position, "minecraft:air")
                if name in KEPT_BLOCKS:
                    kept += 1
                    # vanilla moves or drops dungeon and mineshaft spawners between load orders, protected_blocks covers them
                    if name not in SPAWNERS:
                        kept_lost += now != name
                    if now != name and name not in SPAWNERS:
                        lost_examples[(name, now, position)] += 1
                elif name in FLUIDS:
                    fluids += 1
                    fluids_lost += now != name
                px, py, pz = position
                if any(b[0] <= px <= b[3] and b[1] <= py <= b[4] and b[2] <= pz <= b[5] for b in local):
                    positions += 1
                    air_flips += (name in AIR) != (now in AIR)
                    if name not in UNTOUCHED and name not in KEPT_BLOCKS:
                        solid += 1
                        changed += now != name and not {name, now} <= STRONGHOLD_BRICKS
                elif name not in UNTOUCHED and name not in KEPT_BLOCKS:
                    outside += 1
                    outside_changed += now != name
        run.check(f"{structure}: found in the world", len(boxes) > 5, len(boxes))
        run.check(f"{structure}: building materials are randomized", solid > 200 and changed > solid * 0.6,
                  f"{changed}/{solid}")
        run.check(f"{structure}: shape is unchanged", air_flips <= positions * 0.02, f"{air_flips}/{positions}")
        run.check(f"{structure}: portal frames, spawners and bedrock are unchanged",
                  kept_lost == 0 and (kept > 0 or not needs_kept[structure]), f"{kept_lost}/{kept} {lost_examples.most_common(3)}")
        run.check(f"{structure}: water and lava are unchanged", fluids_lost <= fluids * 0.02,
                  f"{fluids_lost}/{fluids}")
        run.check(f"{structure}: surrounding terrain is still randomized", outside_changed > outside * 0.8,
                  f"{outside_changed}/{outside}")


TOWERS = 10


def tower_tops(chunks):
    return sorted(position for chunk in chunks.values() for position, name in chunk.blocks()
                  if name == "minecraft:bedrock" and position[1] >= 70)


def tower_disk(vanilla_blocks, top):
    """Obsidian disk of one tower read from the vanilla world, as {(x, z)}."""
    x, h, z = top
    return {(x + dx, z + dz) for dx in range(-11, 12) for dz in range(-11, 12)
            if vanilla_blocks.get((x + dx, h - 3, z + dz)) == "minecraft:obsidian"}


def tower_report(vanilla_blocks, modded_blocks, tops):
    """Counts what happened to the towers of a modded world compared with vanilla."""
    report = Counter()
    for top in tops:
        x, h, z = top
        disk = tower_disk(vanilla_blocks, top)
        report["bedrock_lost"] += modded_blocks.get(top) != "minecraft:bedrock"
        for (px, pz) in disk:
            inner = all((px + dx, pz + dz) in disk for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            for y in range(0, h):
                now = modded_blocks.get((px, y, pz), "minecraft:air")
                if inner and y < h - 1:
                    report["core"] += 1
                    report["core_kept"] += now == "minecraft:obsidian"
                elif vanilla_blocks.get((px, y, pz)) == "minecraft:obsidian":
                    report["shell"] += 1
                    report["shell_changed"] += now != "minecraft:obsidian"
                    report["holes"] += now in AIR
        report["columns"] += 1
        report["columns_whole"] += all(modded_blocks.get((x, y, z)) == "minecraft:obsidian" for y in range(0, h - 1))
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                for dy in range(0, 4):
                    if vanilla_blocks.get((x + dx, h + dy, z + dz)) == "minecraft:iron_bars":
                        report["bars"] += 1
                        report["bars_lost"] += modded_blocks.get((x + dx, h + dy, z + dz)) != "minecraft:iron_bars"
    return report


def scenario_end_towers(run):
    box = (-4, -4, 3, 3)
    vanilla = run.server("towers-vanilla", mod=False).setup()
    vanilla.start()
    quiet(vanilla)
    vanilla.forceload(*box, dimension=END)
    vanilla.command("save-all flush", timeout=900)
    vanilla.stop()
    vanilla_chunks = full_chunks(vanilla, END, box)
    reference = {pos: name for chunk in vanilla_chunks.values() for pos, name in chunk.blocks()}
    tops = tower_tops(vanilla_chunks)
    run.check("vanilla End has ten towers", len(tops) == TOWERS, len(tops))

    def read(server):
        chunks = full_chunks(server, END, box)
        return tower_tops(chunks), {pos: name for chunk in chunks.values() for pos, name in chunk.blocks()}

    def judge(label, report, tops_after):
        run.check(f"{label}: tower tops keep their bedrock",
                  report["bedrock_lost"] == 0 and len(tops_after) == TOWERS,
                  f"{report['bedrock_lost']} lost, {len(tops_after)} left")
        run.check(f"{label}: obsidian core of every tower is intact",
                  report["core"] > 1000 and report["core_kept"] == report["core"],
                  f"{report['core_kept']}/{report['core']}")
        run.check(f"{label}: every tower is obsidian from base to top in its middle",
                  report["columns"] == TOWERS and report["columns_whole"] == TOWERS,
                  f"{report['columns_whole']}/{report['columns']}")
        run.check(f"{label}: cages keep their iron bars", report["bars"] > 0 and report["bars_lost"] == 0,
                  f"{report['bars_lost']}/{report['bars']}")

    modded = run.server("towers-modded").setup()
    modded.start()
    modded.forceload(*box, dimension=END)
    crystals = modded.text("execute in minecraft:the_end run execute if entity @e[type=minecraft:end_crystal]")
    found = re.search(r"count: (\d+)", crystals, re.I)
    run.check("every tower has its End crystal", found and int(found.group(1)) == TOWERS, crystals)
    modded.command("save-all flush", timeout=900)
    modded.stop()
    tops_after, blocks = read(modded)
    generated = tower_report(reference, blocks, tops)
    judge("generated", generated, tops_after)
    run.check("generated: tower outer shell is randomized", generated["shell"] > 500
              and generated["shell_changed"] > generated["shell"] * 0.8,
              f"{generated['shell_changed']}/{generated['shell']}")
    run.check("generated: tower shape matches vanilla", generated["holes"] == 0, generated["holes"])

    # The dragon breaks every block it is not immune to, so sweep it through each tower.
    modded.start()
    modded.forceload(*box, dimension=END)
    for rule in ("mobGriefing true", "mob_griefing true"):
        modded.command(f"gamerule {rule}")
    modded.command("execute in minecraft:the_end run summon minecraft:ender_dragon 0 120 0")
    alive = modded.text("execute in minecraft:the_end run execute if entity @e[type=minecraft:ender_dragon]")
    run.check("dragon is present for the fight", "Test passed" in alive, alive)
    for x, h, z in tops:
        for y in (h - 4, h - 14, h - 30):
            for _ in range(10):
                modded.command("execute in minecraft:the_end run tp @e[type=minecraft:ender_dragon] "
                               f"{x + 0.5} {max(y, 20)} {z + 0.5}")
                time.sleep(0.2)
    modded.command("kill @e[type=minecraft:ender_dragon]")
    modded.command("save-all flush", timeout=900)
    modded.stop()
    tops_after, blocks = read(modded)
    swept = tower_report(reference, blocks, tops)
    judge("after the dragon", swept, tops_after)
    run.check("dragon really broke part of the outer shell", swept["holes"] > 0, swept["holes"])


def scenario_end_portal_and_spawner(run):
    server = run.server("portal", properties={"difficulty": "normal"}).setup()
    server.start()
    bot = None
    try:
        x, z = locate(server, OVERWORLD, "minecraft:stronghold")
        cx, cz = x >> 4, z >> 4
        box = (cx - 8, cz - 8, cx + 8, cz + 8)
        server.forceload(*box)
        server.command("save-all flush", timeout=900)
        frames, spawners = [], []
        for chunk in full_chunks(server, OVERWORLD, box).values():
            for position, name in chunk.blocks():
                if name == "minecraft:end_portal_frame":
                    frames.append(position)
            spawners += [(e["x"], e["y"], e["z"]) for e in chunk.nbt.get("block_entities", [])
                         if e["id"] == "minecraft:mob_spawner"]
        run.check("stronghold has all twelve End portal frames", len(frames) == 12, len(frames))
        if len(frames) != 12:
            return
        mid = [sum(p[i] for p in frames) // 12 for i in range(3)]
        near = [s for s in spawners if sum(abs(s[i] - mid[i]) for i in range(3)) < 20]
        run.check("portal room silverfish spawner is present", near, near)

        bot = Bot("Eve", server)
        server.command("gamemode creative Eve")
        server.command(f"tp Eve {mid[0] + 0.5} {mid[1] + 4} {mid[2] + 0.5}")
        time.sleep(4)
        server.command("item replace entity Eve weapon.mainhand with minecraft:ender_eye 64")
        time.sleep(1)
        for frame in frames:
            if bot.block(frame)["properties"].get("eye") in (True, "true"):
                continue
            server.command(f"tp Eve {frame[0] + 0.5} {frame[1] + 1} {frame[2] + 0.5}")
            time.sleep(0.5)
            bot.call("activate", pos=list(frame))
            time.sleep(0.4)
        time.sleep(1)
        inside = f"execute if block {mid[0]} {frames[0][1]} {mid[2]} minecraft:end_portal"
        out = server.text(inside)
        run.check("placing eyes activates the End portal", "Test passed" in out, out)

        if near:
            server.command("kill @e[type=minecraft:silverfish]")
            sx, sy, sz = near[0]
            server.command("effect give Eve minecraft:resistance 120 4")
            server.command("gamemode survival Eve")
            server.command("effect give Eve minecraft:fire_resistance 120 0")
            server.command(f"fill {sx - 3} {sy} {sz - 3} {sx + 3} {sy + 3} {sz + 3} minecraft:air replace minecraft:lava")
            server.command(f"tp Eve {sx + 0.5} {sy + 2} {sz + 0.5}")
            spawned = False
            for _ in range(60):
                time.sleep(1)
                if "Test passed" in server.text("execute if entity @e[type=minecraft:silverfish]"):
                    spawned = True
                    break
            run.check("protected spawner still spawns mobs", spawned)

        server.command("kill @e[type=minecraft:silverfish]")
        server.command("gamemode creative Eve")
        server.command(f"tp Eve {mid[0] + 0.5} {frames[0][1] + 1} {mid[2] + 0.5}")
        arrived = False
        for _ in range(30):
            time.sleep(1)
            if "end" in bot.state()["dimension"]:
                arrived = True
                break
        run.check("walking into the portal reaches the End", arrived, bot.state()["dimension"])
        run.check("no errors during portal and spawner checks", not exceptions(server), exceptions(server)[:3])
    finally:
        if bot:
            bot.quit()
        server.stop()


def scenario_nether_travel(run):
    server = run.server("nether").setup()
    server.start()
    bot = None
    try:
        bot = Bot("Nina", server)
        server.command("gamemode creative Nina")
        server.command("tp Nina 0 200 0")
        time.sleep(4)
        server.command("fill -3 199 -3 6 199 6 minecraft:stone")
        server.command("fill 0 199 0 3 203 0 minecraft:obsidian")
        server.command("fill 1 200 0 2 202 0 minecraft:air")
        server.command("setblock 1 200 0 minecraft:fire")
        out = server.text("execute if block 1 201 0 minecraft:nether_portal")
        run.check("a lit obsidian frame becomes a portal", "Test passed" in out, out)
        server.command("tp Nina 1.5 200 0.5")
        arrived = False
        for _ in range(40):
            time.sleep(1)
            if "nether" in bot.state()["dimension"]:
                arrived = True
                break
        state = bot.state()
        run.check("the portal takes the player to the Nether", arrived, state["dimension"])
        if arrived:
            time.sleep(4)
            p = [int(v // 1) for v in bot.state()["position"]]
            found = server.text(f"execute in {NETHER} if blocks {p[0]} {p[1]} {p[2]} {p[0]} {p[1]} {p[2]} "
                                f"{p[0]} {p[1]} {p[2]} all")
            portal = server.text(f"execute in {NETHER} if block {p[0]} {p[1]} {p[2]} minecraft:nether_portal")
            run.check("an exit portal exists at the destination", "Test passed" in portal, f"{p} {portal} {found}")
            server.command("tp Nina ~6 ~ ~")
            time.sleep(11)
            server.command(f"execute in {NETHER} run tp Nina {p[0] + 0.5} {p[1]} {p[2] + 0.5}")
            back = False
            for _ in range(40):
                time.sleep(1)
                if "overworld" in bot.state()["dimension"]:
                    back = True
                    break
            run.check("the exit portal leads back to the Overworld", back, bot.state()["dimension"])
        run.check("no errors during Nether travel", not exceptions(server), exceptions(server)[:3])
    finally:
        if bot:
            bot.quit()
        server.stop()


MOON = "rbwtest:moon"


PACK_FORMATS = {"1.20": 15, "1.20.1": 15, "1.20.2": 18, "1.20.3": 26, "1.20.4": 26, "1.20.5": 41,
                "1.20.6": 41, "1.21": 48, "1.21.1": 48, "1.21.2": 57, "1.21.3": 57, "1.21.4": 61,
                "1.21.5": 71, "1.21.6": 80, "1.21.7": 81, "1.21.8": 81}


def add_custom_dimension(server):
    pack = server.dir / "world" / "datapacks" / "rbwtest"
    (pack / "data" / "rbwtest" / "dimension").mkdir(parents=True)
    if server.version in PACK_FORMATS:
        formats = {"pack_format": PACK_FORMATS[server.version]}
    else:
        formats = {"min_format": 88, "max_format": 1000}
    (pack / "pack.mcmeta").write_text(json.dumps({"pack": {"description": "test dimension", **formats}}))
    (pack / "data" / "rbwtest" / "dimension" / "moon.json").write_text(json.dumps({
        "type": "minecraft:overworld",
        "generator": {"type": "minecraft:noise", "settings": "minecraft:overworld",
                      "biome_source": {"type": "minecraft:fixed", "biome": "minecraft:plains"}}}))


def replaced_fraction(reference, result, only=None):
    compared = changed = 0
    now_counts = Counter()
    for key, chunk in reference.items():
        other = dict(result[key].blocks())
        for position, name in chunk.blocks():
            if name in UNTOUCHED or name in ESSENTIAL or (only and not only(name)):
                continue
            now = other.get(position, "minecraft:air")
            if now in UNTOUCHED:
                continue
            compared += 1
            changed += now != name
            now_counts[now] += 1
    return compared, changed, now_counts


def scenario_settings(run):
    vanilla, _ = reference_world(run, "vanilla", False)
    box = AREAS[OVERWORLD]

    def generate(name, settings, dimensions=(OVERWORLD,), custom=False):
        server = run.server(name).setup(config=settings)
        if custom:
            add_custom_dimension(server)
        server.start()
        quiet(server)
        for dimension in dimensions:
            area = (0, 0, 3, 3) if dimension == MOON else AREAS[dimension]
            server.forceload(*area, dimension=dimension)
        status = server.text("randomblocks status")
        server.command("reload")
        after_reload = server.text("randomblocks status")
        server.command("save-all flush", timeout=600)
        server.stop()
        return server, status, after_reload

    safe, _, _ = generate("preset-safe", config(preset="progression_safe", mode="block_type"))
    protected = lambda name: name.endswith("_log") or name.endswith("coal_ore") or name.endswith("iron_ore")         or name.endswith("diamond_ore") or name in ("minecraft:obsidian", "minecraft:gravel")
    reference = full_chunks(vanilla, OVERWORLD, box)
    result = full_chunks(safe, OVERWORLD, box)
    # More may be placed as replacements, so only losses matter. Even vanilla moves trees between
    # runs, so logs are counted while ores and gravel are compared position by position.
    total, survived = Counter(), Counter()
    for key, chunk in reference.items():
        now = dict(result[key].blocks())
        for position, name in chunk.blocks():
            if protected(name):
                total[name] += 1
                survived[name] += now.get(position) == name
    amounts = Counter(n for c in result.values() for _, n in c.blocks() if protected(n))
    kept = {n.removeprefix("minecraft:"): round((amounts[n] if n.endswith("_log") else survived[n]) / count, 3)
            for n, count in sorted(total.items()) if count >= 500}
    run.check("progression_safe keeps logs, early ores, obsidian and gravel (tag rules work in game)",
              len(kept) >= 4 and min(kept.values()) > 0.8, f"share of vanilla kept: {kept}")

    weighted, _, after_reload = generate("weighted", config(
        mode="weighted", whitelist=["gold_block", "diamond_block", "emerald_block"],
        weights={"gold_block": 70, "diamond_block": 20, "emerald_block": 10}))
    compared, _, counts = replaced_fraction(reference, full_chunks(weighted, OVERWORLD, box),
                                            lambda name: name in ("minecraft:stone", "minecraft:deepslate"))
    total = sum(counts[f"minecraft:{n}_block"] for n in ("gold", "diamond", "emerald"))
    shares = [counts[f"minecraft:{n}_block"] / max(1, total) for n in ("gold", "diamond", "emerald")]
    run.check("weighted terrain follows the configured proportions",
              total > compared * 0.99 and all(abs(a - b) < 0.005 for a, b in zip(shares, (0.7, 0.2, 0.1))),
              f"{[round(s, 4) for s in shares]} over {total} blocks")
    run.check("data pack reload keeps the rules working", "overworld: mode=weighted" in after_reload, after_reload)

    partial, _, _ = generate("intensity", config(intensity=25, mode="weighted", whitelist=["gold_block"]))
    compared, changed, _ = replaced_fraction(reference, full_chunks(partial, OVERWORLD, box),
                                             lambda name: name in ("minecraft:stone", "minecraft:deepslate"))
    run.check("intensity 25 replaces about a quarter", compared and abs(changed / compared - 0.25) < 0.01,
              f"{changed / max(1, compared):.4f} of {compared}")

    mixed = config(mode="weighted", whitelist=["gold_block"], customDimensions=False, dimensions={
        NETHER: {"whitelist": ["diamond_block"]}, END: {"enabled": False}, MOON: {"whitelist": ["emerald_block"]}})
    server, status, _ = generate("dimensions", mixed, dimensions=(OVERWORLD, NETHER, END, MOON), custom=True)
    for dimension, expected in ((OVERWORLD, "gold_block"), (NETHER, "diamond_block"), (MOON, "emerald_block")):
        area = (0, 0, 3, 3) if dimension == MOON else AREAS[dimension]
        counts = Counter(n for c in full_chunks(server, dimension, area).values() for _, n in c.blocks())
        others = [f"minecraft:{b}" for b in ("gold_block", "diamond_block", "emerald_block") if b != expected]
        run.check(f"{dimension} uses its own settings",
                  counts[f"minecraft:{expected}"] > 1000 and all(counts[o] < 100 for o in others),
                  {k: counts[f"minecraft:{k}"] for k in ("gold_block", "diamond_block", "emerald_block")})
    run.check("disabled dimension is left vanilla",
              not any(c.mark() for c in full_chunks(server, END, AREAS[END]).values()), status)

    unlisted, status, _ = generate("custom-off", config(), dimensions=(MOON,), custom=True)
    run.check("unlisted custom dimension is not randomized by default",
              f"{MOON}: not randomized" in status
              and not any(c.mark() for c in full_chunks(unlisted, MOON, (0, 0, 3, 3)).values()), status)
    run.check("no errors during settings checks", not exceptions(server) and not exceptions(unlisted),
              (exceptions(server) + exceptions(unlisted))[:3])


def scenario_protected_blocks(run):
    """Vanilla drops or moves a few spawners between load orders, so only losses it does not explain count."""
    from protected_probe import probe
    for seed in (8675309, 424242):
        report = probe(run.version, seed, 8)
        # a world with no spawners at all would make the comparison empty
        run.check(f"seed {seed}: vanilla generates protected blocks", report["counts"]["vanilla"] >= 5,
                  report["counts"])
        run.check(f"seed {seed}: no protected block is lost beyond vanilla's own variation",
                  not report["unexplained_lost"], report["unexplained_lost"][:3])
        run.check(f"seed {seed}: no spawner, vault or portal block is added",
                  not report["unexplained_extra"], report["unexplained_extra"][:3])
        run.check(f"seed {seed}: no write conflicts while randomizing", not report["conflict_lines"],
                  report["conflict_lines"][:3])
        print(f"  seed {seed}: vanilla varies by {report['vanilla_variation']} blocks between orders, "
              f"{report['explained_lost']} modded losses match that", flush=True)


CONTAINER_SUFFIXES = ("chest", "barrel", "furnace", "smoker", "hopper", "dispenser", "dropper", "brewing_stand",
                      "shulker_box", "chiseled_bookshelf", "decorated_pot", "crafter", "jukebox")
ENTITY_BACKED = {"minecraft:ender_chest"}


def is_container(name):
    return name.endswith(CONTAINER_SUFFIXES)


def container_entities(chunks):
    """{(x, y, z): block entity} for every block entity saved in the chunks."""
    found = {}
    for chunk in chunks.values():
        for entity in chunk.nbt.get("block_entities", []):
            found[(entity["x"], entity["y"], entity["z"])] = entity
    return found


def has_contents(entity):
    return bool(entity.get("Items") or entity.get("items") or entity.get("LootTable") or entity.get("loot_table"))


_WORLD_CACHE = {}


class SlimChunk:
    """Keeps only the container blocks and block entities, so whole worlds fit in memory."""

    def __init__(self, chunk):
        self._blocks = [(p, n) for p, n in chunk.blocks() if is_container(n)]
        self.nbt = {"block_entities": chunk.nbt.get("block_entities", [])}

    def blocks(self):
        return iter(self._blocks)


def cached_chunks(server, dimension, box):
    """Reading a world decodes every chunk, so each world and dimension is read once."""
    key = (server.name if hasattr(server, "name") else str(server.dir), dimension)
    if key not in _WORLD_CACHE:
        slim = {}
        for chunk_key, chunk in full_chunks(server, dimension).items():
            slim[chunk_key] = SlimChunk(chunk)
        _WORLD_CACHE[key] = slim
    x1, z1, x2, z2 = box
    return {k: v for k, v in _WORLD_CACHE[key].items() if x1 <= k[0] <= x2 and z1 <= k[1] <= z2}


def region_bytes(server, dimension):
    namespace, path = dimension.split(":")
    folder = server.dir / "world" / "dimensions" / namespace / path / "region"
    if not folder.exists():
        folder = server.dir / "world" / ("region" if dimension == OVERWORLD else
                                         "DIM-1/region" if dimension == NETHER else "DIM1/region")
    return sum(f.stat().st_size for f in folder.glob("*.mca"))


def compare_containers(run, label, reference, result, cap):
    """Natural containers must survive untouched, generated ones must be empty and have a block entity."""
    natural = natural_lost = natural_changed = loot = 0
    random_count = random_broken = orphans = 0
    worst_chunk = Counter()
    examples = []
    ref_entities = container_entities(reference)
    new_entities = container_entities(result)
    for key, chunk in reference.items():
        if key not in result:
            continue
        before = dict(chunk.blocks())
        after = dict(result[key].blocks())
        for position, name in after.items():
            if not is_container(name):
                continue
            entity = new_entities.get(position)
            if entity is None and name not in ENTITY_BACKED:
                orphans += 1
            if is_container(before.get(position, "")):
                continue
            random_count += 1
            worst_chunk[key] += 1
            if entity is not None and has_contents(entity):
                random_broken += 1
                examples.append((position, name, sorted(entity)))
        for position, name in chunk.blocks():
            if not is_container(name):
                continue
            natural += 1
            entity = ref_entities.get(position)
            if entity is not None and has_contents(entity):
                loot += 1
            now = after.get(position)
            if now != name:
                natural_lost += 1
                examples.append(("lost", position, name, now))
            elif entity is not None and new_entities.get(position) != entity:
                natural_changed += 1
                examples.append(("changed", position, name))
    biggest = max(worst_chunk.values(), default=0)
    run.check(f"{label}: natural containers keep their block and block entity",
              natural_lost == 0 and natural_changed == 0, f"{natural} natural, {loot} with loot, "
              f"{natural_lost} lost, {natural_changed} changed {examples[:3]}")
    run.check(f"{label}: generated containers are empty", random_broken == 0,
              f"{random_count} generated, {random_broken} with items or loot {examples[:3]}")
    run.check(f"{label}: every container block has its block entity", orphans == 0, orphans)
    run.check(f"{label}: generated containers stay within the per-chunk cap", biggest <= cap,
              f"most in one chunk {biggest}, cap {cap}")
    return {"natural": natural, "natural_with_loot": loot, "generated": random_count,
            "most_in_one_chunk": biggest}


def scenario_containers(run):
    _WORLD_CACHE.clear()
    """Chests and other containers: natural ones stay as generated, random ones are empty and cheap."""
    summary = {}
    # structure areas on the default seed hold villages, strongholds, bastions and End cities
    vanilla = run.server("containers-vanilla", mod=False, memory="3G").setup()
    vanilla.start()
    quiet(vanilla)
    areas = {}
    for dimension, locate_id, prefix, _ in STRUCTURE_TARGETS:
        x, z = locate(vanilla, dimension, locate_id)
        areas[prefix] = (dimension, (x >> 4) - 6, (z >> 4) - 6, (x >> 4) + 6, (z >> 4) + 6)
        vanilla.forceload(*areas[prefix][1:], dimension=dimension)
        unload_all(vanilla)
    vanilla.forceload(-8, -8, 8, 8)
    vanilla.command("save-all flush", timeout=900)
    vanilla.stop()
    runs = {}
    for name, settings in (("modded", None), ("nocontainers", config(pool={"containers": False}))):
        server = run.server(f"containers-{name}", memory="3G").setup(config=settings)
        server.start()
        quiet(server)
        for dimension, *box in areas.values():
            server.forceload(*box, dimension=dimension)
            unload_all(server)
        server.forceload(-8, -8, 8, 8)
        stats = server.text("randomblocks stats")
        server.command("save-all flush", timeout=900)
        server.stop()
        runs[name] = (server, stats)
    cap = 4096 // 64
    for structure, (dimension, *box) in list(areas.items()) + [("overworld spawn", (OVERWORLD, -8, -8, 8, 8))]:
        reference = cached_chunks(vanilla, dimension, box)
        result = cached_chunks(runs["modded"][0], dimension, box)
        summary[structure] = compare_containers(run, structure, reference, result, cap)
    natural_total = sum(v["natural_with_loot"] for v in summary.values())
    run.check("natural loot containers were found to compare", natural_total >= 20, natural_total)
    run.check("random containers do appear in the default pool",
              sum(v["generated"] for v in summary.values()) > 0, summary)

    def average(stats):
        match = re.search(r"average time per chunk: ([\d.]+)", stats)
        return float(match[1]) if match else 0.0

    size = {name: sum(region_bytes(s, d) for d in (OVERWORLD, NETHER, END)) for name, (s, _) in runs.items()}
    size["vanilla"] = sum(region_bytes(vanilla, d) for d in (OVERWORLD, NETHER, END))
    cost = {name: average(stats) for name, (_, stats) in runs.items()}
    summary["region_bytes"] = size
    summary["ms_per_chunk"] = cost
    run.check("containers add little to the world size", size["modded"] <= size["nocontainers"] * 1.15,
              size)
    run.check("containers add little to the randomizer time per chunk",
              cost["modded"] <= cost["nocontainers"] * 1.5 + 2, cost)
    out = ROOT / "test-results" / f"containers-{run.version}.json"
    out.write_text(json.dumps(summary, indent=1))
    print("  " + json.dumps(summary), flush=True)

    # a second pass over more seeds, overworld only
    for seed in (424242, 1337):
        pair = {}
        for name, mod in (("vanilla", False), ("modded", True)):
            server = run.server(f"containers-{name}-{seed}", mod=mod, properties={"level-seed": str(seed)},
                                memory="3G").setup()
            server.start()
            quiet(server)
            server.forceload(-8, -8, 8, 8)
            server.forceload(-3, -3, 2, 2, dimension=NETHER)
            server.command("save-all flush", timeout=900)
            server.stop()
            pair[name] = server
        for dimension, box in ((OVERWORLD, (-8, -8, 8, 8)), (NETHER, (-3, -3, 2, 2))):
            compare_containers(run, f"seed {seed} {dimension.split(':')[1]}",
                               cached_chunks(pair["vanilla"], dimension, box),
                               cached_chunks(pair["modded"], dimension, box), cap)


def grid(x, z, spread=24):
    return [[x + dx, y, z + dz] for dx in range(-spread, spread + 1, 12) for dz in range(-spread, spread + 1, 12)
            for y in (-40, 0, 30, 70, 100)]


def server_disagrees(server, dimension, positions, names, every=3):
    wrong = []
    for p, name in list(zip(positions, names))[::every]:
        out = server.text(f"execute in {dimension} if block {p[0]} {p[1]} {p[2]} minecraft:{name}")
        if "Test passed" not in out:
            wrong.append((p, name))
    return wrong


def differing(views):
    base = next(iter(views.values()))
    return {name: sum(a != b for a, b in zip(base, view)) for name, view in views.items()}


def join(server, name, tries=6):
    for attempt in range(tries):
        try:
            return Bot(name, server, timeout=30)
        except RuntimeError:
            time.sleep(5)
    raise RuntimeError(f"{name} could not join")


def tick_time(server):
    match = re.search(r"Average time per tick: ([\d.]+)", server.text("tick query"))
    if match:
        return float(match[1])
    # no tick command before 1.20.3; a command waits for the main thread, so its delay shows stalls
    started = time.time()
    server.text("list")
    return (time.time() - started) * 1000


def explore(server, bots, steps, delay, base=20000):
    """Bots share targets so chunks are requested by two players at the same moment."""
    samples = []
    for step in range(steps):
        x, z = base + step * 330, base // 2 + step * 170
        server.command(f"tp {bots[0].name} {x} 200 {z}")
        server.command(f"tp {bots[1].name} {x + 8} 200 {z + 8}")
        if len(bots) > 2:
            server.command(f"execute in {NETHER} run tp {bots[2].name} {step * 90} 100 {-step * 60}")
        time.sleep(delay)
        samples.append(tick_time(server))
    return [t for t in samples if t is not None]


def load_test(run, mod, settings=None, label=None):
    server = run.server(f"multiplayer-load-{label or ('modded' if mod else 'vanilla')}", mod=mod, memory="3G",
                        properties={"view-distance": "10", "simulation-distance": "6"}).setup(config=settings)
    server.start()
    bots = []
    try:
        for name in ("Dora", "Eli", "Finn"):
            bots.append(join(server, name))
            server.command(f"op {name}")
            server.command(f"gamemode creative {name}")
        time.sleep(3)
        before = sum(b.state()["chunksReceived"] for b in bots)
        started = time.time()
        samples = explore(server, bots, 24, 2.5, base=40000)
        seconds = time.time() - started
        after = sum(b.state()["chunksReceived"] for b in bots)
        alive = not any(b.ended.is_set() or b.kicked() for b in bots)
        lagging = sum("Can't keep up" in line for line in server.lines)
        report = {"chunks_per_second": round((after - before) / seconds, 1),
                  "mspt_average": round(sum(samples) / max(1, len(samples)), 1),
                  "mspt_worst": round(max(samples, default=0), 1), "lag_warnings": lagging, "alive": alive,
                  "errors": len(exceptions(server))}
        if mod:
            report["stats"] = server.text("randomblocks stats")
        return report
    finally:
        for bot in bots:
            bot.kill()
        # the world is thrown away, and saving it can take very long after heavy generation
        server.kill()


def scenario_load_compare(run):
    """Chunk delivery to three players while they generate new terrain, with and without parts of the mod."""
    variants = [("vanilla", False, None), ("modded", True, None),
                ("nocontainers", True, config(pool={"containers": False}))]
    result = {}
    for label, mod, settings in variants:
        result[label] = load_test(run, mod, settings, label)
        print("  " + label + " " + json.dumps(result[label]), flush=True)
    out = ROOT / "test-results" / f"load-compare-{run.version}.json"
    out.write_text(json.dumps(result, indent=1))


def seen(bot, positions, wait=90):
    """What a client sees; a slow machine gets time to deliver every chunk."""
    deadline = time.time() + wait
    while True:
        time.sleep(4)
        view = bot.call("blocks", positions=positions)
        if None not in view or time.time() > deadline:
            return view


chunk_wait = seen


def scenario_multiplayer(run):
    """Three clients on one dedicated server: same world for everyone, nothing lost, no crashes."""
    vanilla = run.server("multiplayer-vanilla", mod=False, memory="3G").setup()
    vanilla.start()
    quiet(vanilla)
    areas = {}
    for dimension, locate_id, prefix, _ in STRUCTURE_TARGETS:
        x, z = locate(vanilla, dimension, locate_id)
        areas[prefix] = (dimension, (x >> 4) - 6, (z >> 4) - 6, (x >> 4) + 6, (z >> 4) + 6)
        vanilla.forceload(*areas[prefix][1:], dimension=dimension)
        unload_all(vanilla)
    vanilla.command("save-all flush", timeout=900)
    vanilla.stop()

    server = run.server("multiplayer-modded", memory="3G",
                        properties={"view-distance": "8", "simulation-distance": "6"}).setup()
    server.start()
    quiet(server)
    bots = {}

    def connect(name):
        bots[name] = join(server, name)
        server.command(f"op {name}")
        server.command(f"gamemode creative {name}")
        return bots[name]

    try:
        for name in ("Alice", "Bob", "Carol"):
            connect(name)
        time.sleep(3)

        # 1. everyone sees the same terrain, also a player who arrives after the chunks exist
        spot = (3000, 3000)
        positions = grid(*spot)
        for name in ("Alice", "Bob"):
            server.command(f"tp {name} {spot[0]} 150 {spot[1]}")
        views = {name: seen(bots[name], positions) for name in ("Alice", "Bob")}
        server.command(f"tp Carol {spot[0]} 150 {spot[1]}")
        views["Carol"] = seen(bots["Carol"], positions)
        gaps = differing(views)
        run.check("three clients see identical terrain", sum(gaps.values()) == 0 and None not in views["Alice"],
                  f"{len(positions)} positions, differences {gaps}")
        wrong = server_disagrees(server, OVERWORLD, positions, views["Alice"])
        run.check("client terrain matches the server", not wrong, f"{len(positions) // 3} checked, {wrong[:3]}")
        reference_view = views["Alice"]

        # 2. two players ask for the same new chunks while a third one explores the Nether
        samples = explore(server, [bots["Alice"], bots["Bob"], bots["Carol"]], 30, 1.5)
        stats = server.text("randomblocks stats")
        lag = sum("Can't keep up" in line for line in server.lines)
        run.check("concurrent exploration keeps every client connected",
                  all(not b.ended.is_set() and not b.kicked() for b in bots.values()),
                  [b.kicked() for b in bots.values()])
        run.check("no randomization failures or write conflicts under concurrent generation",
                  "failed: 0" in stats and "write conflicts: 0" in stats, stats)
        run.check("no server errors during concurrent exploration", not exceptions(server), exceptions(server)[:5])
        last = 29 * 330 + 20000, 29 * 170 + 10000
        time.sleep(5)
        end_positions = grid(*last, spread=12)
        both = {n: bots[n].call("blocks", positions=end_positions) for n in ("Alice", "Bob")}
        run.check("two players in the same new chunks see the same terrain", sum(differing(both).values()) == 0,
                  differing(both))
        run.check("the server never stalls while players generate chunks together",
                  samples and max(samples) < 2000, f"{len(samples)} samples, "
                  f"average {sum(samples) / max(1, len(samples)):.1f} ms, worst {max(samples, default=0):.1f} ms, "
                  f"{lag} lag warnings")

        # 3. structures: two players walk into every structure area, one comes from the other side
        wrong_dimension = []
        order = list(areas.items())
        for index, (structure, (dimension, x1, z1, x2, z2)) in enumerate(order):
            x, z = (x1 + x2) * 8 + 8, (z1 + z2) * 8 + 8
            y = 100 if dimension != END else 80
            other_structure, (other_dimension, a1, b1, a2, b2) = order[-1 - index]
            server.command(f"execute in {dimension} run tp Alice {x} {y} {z}")
            server.command(f"execute in {dimension} run tp Bob {x + 4} {y} {z + 4}")
            server.command(f"execute in {other_dimension} run tp Carol {(a1 + a2) * 8 + 8} "
                           f"{100 if other_dimension != END else 80} {(b1 + b2) * 8 + 8}")
            time.sleep(14)
            for name, expected in (("Alice", dimension), ("Bob", dimension), ("Carol", other_dimension)):
                if expected.split(":")[1] not in bots[name].state()["dimension"]:
                    wrong_dimension.append((structure, name, bots[name].state()["dimension"]))
        run.check("players arrive in the requested dimension after each transition", not wrong_dimension,
                  wrong_dimension[:4])

        # a real portal trip, as in single player
        bob = bots["Bob"]
        server.command("tp Bob 0 200 0")
        time.sleep(4)
        server.command("fill -3 199 -3 6 199 6 minecraft:stone")
        server.command("fill 0 199 0 3 203 0 minecraft:obsidian")
        server.command("fill 1 200 0 2 202 0 minecraft:air")
        server.command("setblock 1 200 0 minecraft:fire")
        server.command("tp Bob 1.5 200 0.5")
        arrived = False
        for _ in range(40):
            time.sleep(1)
            if "nether" in bob.state()["dimension"]:
                arrived = True
                break
        run.check("a portal takes the player to the Nether", arrived, bob.state()["dimension"])
        server.command("tp Bob ~6 ~ ~")
        time.sleep(3)
        server.command("execute in minecraft:overworld run tp Bob 8 200 8")
        time.sleep(3)
        run.check("the player returns to the Overworld", "overworld" in bob.state()["dimension"],
                  bob.state()["dimension"])

        # 4. reconnects: a clean leave and rejoin, then a connection that just dies mid-generation
        server.command(f"tp Bob {spot[0]} 150 {spot[1]}")
        time.sleep(8)
        before = bots["Bob"].call("blocks", positions=positions)
        bots["Bob"].quit()
        time.sleep(3)
        connect("Bob")
        server.command(f"tp Bob {spot[0]} 150 {spot[1]}")
        time.sleep(8)
        after = bots["Bob"].call("blocks", positions=positions)
        run.check("a player who rejoins sees the same terrain as before",
                  before == after == reference_view and bots["Bob"].state()["chunksReceived"] > 20,
                  sum(a != b for a, b in zip(before, after)))
        server.command("tp Alice -30000 150 -30000")
        time.sleep(0.4)
        bots["Alice"].kill()
        time.sleep(6)
        connect("Alice")
        server.command(f"tp Alice {spot[0]} 150 {spot[1]}")
        time.sleep(8)
        dropped = bots["Alice"].call("blocks", positions=positions)
        run.check("a connection that dies during generation can come back and sees the same terrain",
                  dropped == reference_view, sum(a != b for a, b in zip(dropped, reference_view)))
        stats = server.text("randomblocks stats")
        run.check("the server is healthy after the disconnects", "failed: 0" in stats and not exceptions(server),
                  exceptions(server)[:3] or stats)

        # 5. restart: everything that was seen is still there, and new terrain is still consistent
        for name in list(bots):
            bots[name].quit()
        time.sleep(3)
        server.command("save-all flush", timeout=900)
        server.stop()
        server.start()
        quiet(server)
        bots.clear()
        connect("Alice")
        connect("Bob")
        for name in ("Alice", "Bob"):
            server.command(f"tp {name} {spot[0]} 150 {spot[1]}")
        time.sleep(10)
        restored = {n: bots[n].call("blocks", positions=positions) for n in ("Alice", "Bob")}
        run.check("terrain is unchanged after a server restart",
                  restored["Alice"] == restored["Bob"] == reference_view,
                  sum(a != b for a, b in zip(restored["Alice"], reference_view)))
        fresh = (-7000, 7000)
        fresh_positions = grid(*fresh)
        for name in ("Alice", "Bob"):
            server.command(f"tp {name} {fresh[0]} 150 {fresh[1]}")
        for _ in range(12):
            time.sleep(6)
            fresh_views = {n: bots[n].call("blocks", positions=fresh_positions) for n in ("Alice", "Bob")}
            if all(name is not None for view in fresh_views.values() for name in view):
                break
        run.check("new terrain after the restart is the same for both players",
                  sum(differing(fresh_views).values()) == 0, differing(fresh_views))
        wrong = server_disagrees(server, OVERWORLD, fresh_positions, fresh_views["Alice"])
        run.check("new terrain after the restart matches the server", not wrong, wrong[:3])
        stats = server.text("randomblocks stats")
        run.check("the server is healthy after the restart", "failed: 0" in stats and not exceptions(server),
                  exceptions(server)[:3] or stats)
        for name in list(bots):
            bots[name].quit()
        time.sleep(2)
        server.command("save-all flush", timeout=900)
        server.stop()

        # 6. what the players generated keeps the natural loot, containers and protected blocks
        cap = 4096 // 64
        natural = generated = 0
        protected_lost = []
        for structure, (dimension, *box) in areas.items():
            reference = cached_chunks(vanilla, dimension, box)
            result = cached_chunks(server, dimension, box)
            shared = {k: v for k, v in reference.items() if k in result}
            summary = compare_containers(run, structure, shared, result, cap)
            natural += summary["natural_with_loot"]
            generated += summary["generated"]
            for key, chunk in shared.items():
                now = dict(result[key].blocks())
                for position, name in chunk.blocks():
                    if name in ESSENTIAL and name != "minecraft:spawner" and now.get(position) != name:
                        protected_lost.append((structure, position, name, now.get(position)))
        run.check("natural loot containers were generated for the players", natural >= 10, natural)
        run.check("portal frames, vaults and bedrock in structures are unchanged", not protected_lost,
                  protected_lost[:3])
    finally:
        for bot in bots.values():
            bot.kill()
        server.stop()

    # 7. performance with three players generating at once, against the same load without the mod
    result = {"vanilla": load_test(run, False), "modded": load_test(run, True),
              "nocontainers": load_test(run, True, config(pool={"containers": False}), "nocontainers")}
    base, modded, plain = result["vanilla"], result["modded"], result["nocontainers"]
    run.check("load test: no one was disconnected and there were no errors",
              base["alive"] and modded["alive"] and modded["errors"] == 0, result)
    # per_block generation costs about half the vanilla rate (BENCHMARKS.md); delivery is slower still when
    # three players flood the server, so this only catches a collapse
    run.check("load test: chunks keep arriving at a fraction of the vanilla rate",
              modded["chunks_per_second"] >= max(1.0, base["chunks_per_second"] * 0.1),
              f"{modded['chunks_per_second']} vs {base['chunks_per_second']} chunks per second")
    run.check("load test: containers add little on top of the rest of the mod",
              modded["chunks_per_second"] >= plain["chunks_per_second"] * 0.6,
              f"{modded['chunks_per_second']} with, {plain['chunks_per_second']} without containers")
    run.check("load test: the server never stalls", modded["mspt_worst"] < 2000, modded["mspt_worst"])
    run.check("load test: no write conflicts or failures",
              "failed: 0" in modded["stats"] and "write conflicts: 0" in modded["stats"], modded["stats"])
    out = ROOT / "test-results" / f"multiplayer-{run.version}.json"
    out.write_text(json.dumps(result, indent=1))
    print("  " + json.dumps(result), flush=True)


SCENARIOS = {name[len("scenario_"):]: function for name, function in list(globals().items())
             if name.startswith("scenario_")}
NEEDS_CLIENT = {"multiplayer", "load_compare", "client", "spawn_survival", "end_portal_and_spawner", "nether_travel"}


def tested_jar(version):
    jar = mod_jar(version)
    return {"minecraft": version, "jar": jar.name, "sha256": hashlib.sha256(jar.read_bytes()).hexdigest()}


def main():
    arguments = [a for a in sys.argv[1:] if a != "--resume"]
    version = arguments[0]
    names = arguments[1:] or list(SCENARIOS)
    out = ROOT / "test-results" / f"integration-{version}.json"
    out.parent.mkdir(exist_ok=True)
    report = {**tested_jar(version), "results": []}
    if out.exists():
        previous = json.loads(out.read_text())
        # results are only carried over while they describe the same jar
        if isinstance(previous, dict) and previous.get("sha256") == report["sha256"]:
            report = previous
    if "--resume" in sys.argv:
        failed = {r["scenario"] for r in report["results"] if not r.get("passed") and not r.get("skipped")}
        done = {r["scenario"] for r in report["results"]} - failed
        names = [n for n in names if n not in done]

    run = Run(version)
    for name in names:
        run.scenario = name
        run.results = []
        print(f"== {version} {name}", flush=True)
        started = time.time()
        try:
            if name in NEEDS_CLIENT and version in UNSUPPORTED:
                run.skip("no mineflayer support for this version")
            else:
                SCENARIOS[name](run)
        except Exception:
            traceback.print_exc()
            run.check("scenario completed", False, traceback.format_exc(limit=3))
        finally:
            # a failed scenario would otherwise keep its files locked for the next one
            run.kill_servers()
        print(f"   {time.time() - started:.0f}s", flush=True)
        report["results"] = [r for r in report["results"] if r["scenario"] != name] + run.results
        out.write_text(json.dumps(report, indent=1))

    checks = [r for r in report["results"] if not r.get("skipped")]
    passed = sum(r["passed"] for r in checks)
    skipped = len(report["results"]) - len(checks)
    print(f"{version}: {passed}/{len(checks)} checks passed, {skipped} scenarios skipped, jar {report['jar']}")
    sys.exit(0 if passed == len(checks) else 1)


if __name__ == "__main__":
    main()
