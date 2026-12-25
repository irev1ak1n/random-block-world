# Testing

## What kind of verification this is

| Level | What it covers | Status for 1.1.0 |
|---|---|---|
| Unit and property tests | The engine and configuration in `core/`, shared by all versions | 94 passed |
| Automated server tests | Real dedicated servers; saved region files are read back | 291 checks per version on the release jars of 1.20.1, 1.21.1, 1.21.11 and 26.3 |
| Multiplayer | A dedicated server with three headless clients (part of the 291) | 48 checks per version |
| Manual play with the real game client | [PLAY_TEST.md](PLAY_TEST.md), single player | passed on 26.3; **not done** on 1.20.1, 1.21.1 and 1.21.11 |

Nobody has played a randomized world through to the end, and nobody has played
multiplayer with the real game client. A passing headless client does not prove
that the real client behaves the same.

## Running the tests

Unit and property tests, and the four release builds (JDK 25; the 1.20.1 build
also needs a JDK 17 toolchain, and the 1.20.1 server needs Java 17):

```
./gradlew -Pmc=1.20.1,1.21.1,1.21.11,26.3 build
```

On Windows, `.\gw.ps1` instead of `./gradlew`.

Server tests need the built jars, Python 3, Node.js and the test client's
dependencies. Running them means you accept the
[Minecraft EULA](https://aka.ms/MinecraftEULA) for the throwaway servers created
under `test-servers/`.

```
npm ci --prefix tools/bot
export ACCEPT_MINECRAFT_EULA=true
python tools/package.py
python tools/integration.py 1.20.1
python tools/integration.py 1.21.1
python tools/integration.py 1.21.11
python tools/integration.py 26.3
```

In PowerShell, set the variable with `$env:ACCEPT_MINECRAFT_EULA = 'true'`.
Name scenarios after the version to run only those. The servers use port 25599.
A full run took about an hour per version on the development laptop.

## Unit and property tests

| Class | Tests | Covers |
|---|---|---|
| `ConfigTest` | 47 | Parsing, validation, limits, migration, last-good fallback, writing |
| `EngineTest` | 42 | Modes, determinism, filtering, protection, budget, the chunk pass |
| `PropertyTest` | 5 | Generated inputs (jqwik) |

The code in `mod/` that touches Minecraft classes has no unit tests. It is
covered only by the server tests.

## Server tests

| Scenario | Checks |
|---|---|
| `generation` | Chunks are randomized and marked in all three dimensions; essential blocks, fluids and block entities match vanilla |
| `determinism` | Same seed, different load order |
| `persistence` | Nothing changes after restart and reload |
| `player_builds` | Placed blocks survive, also after the rules change |
| `existing_world` | Chunks generated before installation are not touched |
| `removal` | A server without the mod reads the world unchanged |
| `interrupted` | Server killed or stopped during generation |
| `config_and_commands` | Every command, invalid input, broken configuration files |
| `client` | Join, permissions, place, break, synchronization, exploration, disconnects |
| `spawn_survival` | A player spawns and is unharmed for 20 seconds, 3 seeds, 2 presets |
| `structures` | Structures keep their shape and essential blocks, and get new materials |
| `end_portal_and_spawner` | End portal frames, activation, travel to the End, a protected spawner |
| `nether_travel` | Building a portal, travel there and back |
| `settings` | Presets, weights, intensity, per-dimension settings, a data pack dimension |
| `containers` | Natural containers and loot unchanged, random ones empty, per-chunk cap |
| `protected_blocks` | Protected blocks match vanilla across seeds |
| `end_towers` | Obsidian cores, crystal bedrock and cages |
| `multiplayer` | Three clients: shared terrain, loot, dimensions, reconnects, restart, load |

## Vanilla is not perfectly repeatable

Several checks compare a modded world with a vanilla world of the same seed.
Vanilla does not produce identical terrain twice, so those checks need a
tolerance. Each tolerance comes from a measurement without the mod:

| Observation without the mod | Amount | Effect on the check |
|---|---|---|
| Two load orders, overworld 12x12 chunks | about 55,000-58,000 of 14,155,776 positions differ | Modded difference is compared with vanilla's own |
| A tree and its bee nest exists in one load order only | seen on 1.21.10 | Only block entities present in both vanilla runs are expected |
| Reloading a saved world | a few hundred air blocks filled by fluid flow; 3 grass blocks turned to dirt | Only these kinds of change, in similar amounts |
| Stronghold generated again in another order | 379 of 20,815 positions, mostly brick variants | The four stronghold brick variants count as equal; other differences at most 0.5% |
| Hard kill during generation | up to 3.2% of a chunk, 0.11% overall | Compared section by section, see below |

For the stronghold, a repeated vanilla run differed from the first one in the
same positions and by the same blocks as the failing modded run had.

In `interrupted`, a section processed twice or left unprocessed would differ
almost everywhere. The check requires at most 0.5% differing positions overall
and no section with half or more of its positions different. It is a statistical
check, not a proof for every single block.

In `per_block` mode, positions replaced in two different load orders were
identical in every dimension, except for 1 of 3,881,221 in one earlier run.

## Results

Run in December 2026 against the 1.1.0 release jars, on one Windows 11 laptop.
Results are in `test-results/integration-<version>.json`, keyed by jar SHA-256.

| Scenario | 1.20.1 | 1.21.1 | 1.21.11 | 26.3 |
|---|--:|--:|--:|--:|
| `multiplayer` | 48 | 48 | 48 | 48 |
| `containers` | 48 | 48 | 48 | 48 |
| `config_and_commands` | 40 | 40 | 40 | 40 |
| `structures` | 36 | 36 | 36 | 36 |
| `generation` | 26 | 26 | 26 | 26 |
| `end_towers` | 14 | 14 | 14 | 14 |
| `settings` | 10 | 10 | 10 | 10 |
| `protected_blocks` | 8 | 8 | 8 | 8 |
| `determinism` | 6 | 6 | 6 | 6 |
| `client` | 15 | 15 | 15 | 15 |
| `persistence` | 7 | 7 | 7 | 7 |
| `interrupted` | 6 | 6 | 6 | 6 |
| `spawn_survival` | 6 | 6 | 6 | 6 |
| `end_portal_and_spawner` | 6 | 6 | 6 | 6 |
| `nether_travel` | 5 | 5 | 5 | 5 |
| `removal` | 4 | 4 | 4 | 4 |
| `player_builds` | 3 | 3 | 3 | 3 |
| `existing_world` | 3 | 3 | 3 | 3 |
| **Total** | **291** | **291** | **291** | **291** |

All 18 scenarios ran on the release jars, with no skips. The numbers are the
latest result of each scenario, all against the same jar hash.

- **1.20.1 and 1.21.1** (added after 1.1.0) needed reruns because the laptop was
  shared with other test servers. On 1.20.1 the End portal and Nether travel
  scenarios failed once and passed on the rerun; the multiplayer, load and
  restart checks were rerun after the test harness was fixed (see below). On
  1.21.1 the multiplayer stall and throughput checks failed twice while the
  machine was busy and passed on a later run. None of the reruns changed the jar.
- **1.21.11 and 26.3** were rerun for regression (`generation`, `determinism`,
  `persistence`, `config_and_commands`, `client`, `multiplayer`) with the
  unchanged jars. 26.3 failed one load comparison once, on a busy machine, and
  passed on the rerun.
- **Final validation of 1.20.1 and 1.21.1** (no performance work): `config_and_commands`,
  `settings`, `generation`, `client` and `spawn_survival` were run again on both
  release jars, with every other scenario kept from the earlier passing runs of the
  same jar hash. Failures on the way, none of them in the mod: a server could not start
  once because Windows was out of virtual memory (other programs were using it);
  `client` failed on a fixed two-second wait for a given item, on a fixed wait before
  a placement target chunk had arrived, on a platform built before its chunk was
  loaded (the server was 3.5 s behind, so the player fell), and on a six-second wait
  after a rejoin to far terrain. Each wait now polls with the same pass thresholds;
  the platform chunk is force-loaded first. Nothing in the mod or any threshold changed.
- Test harness changes made for 1.20.1 and 1.21.1: 1.20.1 has no `tick query`
  command, so the stall check there times a command round trip instead; clients
  are given time to receive chunks on a slow machine; a world that is only
  thrown away after a load test is killed instead of saved for many minutes.
  None of this touches the mod.

Files for other Minecraft versions in `test-results/` come from development
builds and do not make those versions supported.

## Published release files

All four jars are attached to the GitHub v1.1.0 release. Downloading them back gave the
same SHA-256 as the tested files in `dist/`:

| Jar | SHA-256 |
|---|---|
| 1.20.1 | `953b9c1a305be1e418d19c7f4d8d220649a70b53051616d87318d1ab13f4b9ae` |
| 1.21.1 | `6ed9b0885854342d548074200c5bb40bf9f707ca7f4ee887ef7d51ee1714ae80` |
| 1.21.11 | `f8b0d79a287ec47fa78f499e06fd1909aa1658244fc11c6a8cb4abb2c73a8e00` |
| 26.3 | `c631adce2b855fdfb21a942de008ebb59c6b8b9c36a10c9ad1b0d4b8cf72a556` |

Still pending for 1.20.1 and 1.21.1: the benchmarks below, three repeats each of the
timing-sensitive scenarios (End portal, Nether travel, multiplayer stall and throughput),
and manual play.

## Performance benchmarks (pending)

`tools/bench_versions.py` (chunk generation against vanilla) and
`tools/bench_runtime.py` (tick time, TPS, memory, shutdown time and chunk delivery
to three players, with and without the mod) are meant for an idle machine. The
runtime benchmark waits until CPU use stays under 12% and records the background
load. They were not run for 1.20.1 and 1.21.1: other programs kept the laptop at
80-90% CPU, so no numbers are published. A single partial run was discarded.

## Not tested

- LAN worlds, remote or laggy connections, more than three players.
- Multiplayer with the real game client, and 1.20.1, 1.21.1 and 1.21.11 by hand.
- Completing the game on a randomized world.
- Modded blocks, and mods that change the chunk system (such as C2ME).
- Long-running servers or very large worlds beyond the
  [benchmarks](BENCHMARKS.md).
- Upgrading a world from an older Minecraft version.
- A failure in the middle of a chunk (the heightmap repair is review only).
