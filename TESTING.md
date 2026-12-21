# Testing

## What kind of verification this is

| Level | What it covers | Status for 1.1.0 |
|---|---|---|
| Unit and property tests | The engine and configuration in `core/` | 94 passed |
| Automated server tests | Real dedicated servers; saved region files are read back | 236 checks per version on the release jars |
| Multiplayer | A dedicated server with three headless clients (part of the 236) | 48 checks per version |
| Manual play with the real game client | [PLAY_TEST.md](PLAY_TEST.md), single player | passed on 26.3; **not done** on 1.21.11 |

Nobody has played a randomized world through to the end, and nobody has played
multiplayer with the real game client. A passing headless client does not prove
that the real client behaves the same.

## Running the tests

Unit and property tests, and both release builds (JDK 25):

```
./gradlew -Pmc=1.21.11,26.3 build
```

On Windows, `.\gw.ps1` instead of `./gradlew`.

Server tests need the built jars, Python 3, Node.js and the test client's
dependencies. Running them means you accept the
[Minecraft EULA](https://aka.ms/MinecraftEULA) for the throwaway servers created
under `test-servers/`.

```
npm ci --prefix tools/bot
export ACCEPT_MINECRAFT_EULA=true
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

| Scenario | 1.21.11 | 26.3 |
|---|--:|--:|
| `multiplayer` | 48 | 48 |
| `containers` | 48 | 48 |
| `config_and_commands` | 40 | 40 |
| `structures` | 36 | 36 |
| `generation` | 26 | 26 |
| `end_towers` | 14 | 14 |
| `settings` | 10 | 10 |
| `protected_blocks` | 8 | 8 |
| `determinism` | 6 | 6 |
| **Total, all passed** | **236** | **236** |

`persistence`, `player_builds`, `existing_world`, `removal`, `interrupted`,
`client`, `spawn_survival`, `end_portal_and_spawner` and `nether_travel` were
**not rerun on the release jars**. They last passed on an earlier 1.1.0 build,
before the container changes. `multiplayer` covers a server restart, client
joins and Nether travel on the release jars.

Files for other Minecraft versions in `test-results/` come from development
builds and do not make those versions supported.

## Not tested

- LAN worlds, remote or laggy connections, more than three players.
- Multiplayer with the real game client, and 1.21.11 by hand.
- Completing the game on a randomized world.
- Modded blocks, and mods that change the chunk system (such as C2ME).
- Long-running servers or very large worlds beyond the
  [benchmarks](BENCHMARKS.md).
- Upgrading a world from an older Minecraft version.
- A failure in the middle of a chunk (the heightmap repair is review only).
