# Testing

## What kind of verification this is

| Level | What it covers | Status |
|---|---|---|
| Automated unit and property tests | The engine and configuration in `core/` | 84 tests |
| Automated server tests | Real dedicated servers; saved region files are read back | 14 scenarios per version |
| Simulated player | A headless protocol client ([mineflayer](https://github.com/PrismarineJS/mineflayer)) in offline mode | part of the server tests |
| Multiplayer | A dedicated server with three headless clients (`integration.py <version> multiplayer`) | 236/236 checks on 1.21.11 and 26.3 |
| Manual play with the real game client | - | **not done** |

Nobody has looked at the mod's terrain in the game, and nobody has played a
randomized world through to the end. A passing headless client does not prove
that the real client behaves the same.

## Running the tests

Unit and property tests (JDK 21):

```
./gradlew build
```

On Windows, `.\gw.ps1 build`.

Server tests need the built jars, Python 3, Node.js and the test client's
dependencies. Running them means you accept the
[Minecraft EULA](https://aka.ms/MinecraftEULA) for the throwaway servers created
under `test-servers/`.

```
npm ci --prefix tools/bot
export ACCEPT_MINECRAFT_EULA=true
python tools/integration.py 1.21.11
python tools/integration.py 1.21.10
```

In PowerShell, set the variable with `$env:ACCEPT_MINECRAFT_EULA = 'true'`.
Name scenarios after the version to run only those. The servers use port 25599.
A full run took about an hour per version on the development laptop.

## Unit and property tests

| Class | Tests | Covers |
|---|---|---|
| `ConfigTest` | 47 | Parsing, validation, limits, migration, last-good fallback, writing |
| `EngineTest` | 33 | Modes, determinism, filtering, protection, budget, the chunk pass |
| `PropertyTest` | 4 | Generated inputs (jqwik) |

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
| `structures` | Stronghold and fortress pieces match vanilla |
| `end_portal_and_spawner` | End portal frames, activation, travel to the End, a protected spawner |
| `nether_travel` | Building a portal, travel there and back |
| `settings` | Presets, weights, intensity, per-dimension settings, a data pack dimension |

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

Run on 2026-12-08 against the release jars, on one Windows 11 laptop.

| | 1.21.10 | 1.21.11 |
|---|---|---|
| Unit and property tests (shared code) | 84 passed | 84 passed |
| Server checks, full run | 137 of 139 | 138 of 139 |
| Four affected scenarios, rerun | 37 of 37 | 37 of 37 |

No full run passed in one go. The three failures were the bee nest, the grass
blocks and the stronghold bricks in the table above. All three were differences
vanilla produces by itself, so the **test checks were changed, not the mod**, and
`generation`, `existing_world`, `removal` and `structures` were run again.

On 1.21.10 the rerun took two attempts: the laptop slept, and three scenarios
then failed to start because the server launcher could not download Minecraft
(a certificate error). They passed when run again. All of this is kept in
`test-results/`:

| File | Contents |
|---|---|
| `integration-<version>.json` | The full run |
| `integration-<version>-generation-existing_world-removal-structures.json` | The rerun; on 1.21.10 it holds the three start failures |
| `integration-1.21.10-existing_world-removal-structures.json` | The second attempt |

## Not tested

- The real game client, single player and LAN worlds.
- Completing the game on a randomized world.
- Modded blocks, and mods that change the chunk system (such as C2ME).
- Long-running servers, many players, or very large worlds beyond the
  [benchmarks](BENCHMARKS.md).
- Upgrading a world from an older Minecraft version.
- A failure in the middle of a chunk (the heightmap repair is review only).
