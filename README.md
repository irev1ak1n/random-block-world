# Random Block World

A server-side Fabric mod that randomizes the blocks of newly generated terrain.
Players join with an unmodified vanilla client. Meant for survival challenges,
speedrun variants and videos.

## Supported versions (1.1.0)

| Minecraft | Jar | Java | Fabric API (tested) |
|---|---|---|---|
| 1.20.1 | `random-block-world-1.1.0+mc1.20.1.jar` | 17 or newer | 0.92.13+1.20.1 |
| 1.21.1 | `random-block-world-1.1.0+mc1.21.1.jar` | 21 or newer | 0.116.19+1.21.1 |
| 1.21.11 | `random-block-world-1.1.0+mc1.21.11.jar` | 21 or newer | 0.141.7+1.21.11 |
| 26.3 | `random-block-world-1.1.0+mc26.3.jar` | 25 or newer | 0.169.0+26.3 |

Each jar works on exactly one Minecraft version and behaves the same on all
four: same presets, commands, configuration and progression protections. All
need [Fabric Loader](https://fabricmc.net/use/installer/) and Fabric API.
Loader 0.20.1 is the tested version. Fabric API itself needs loader 0.17.3 or
newer on 1.21.11 and 0.19.3 or newer on 26.3.

Download the jars from the
[releases page](https://github.com/irev1ak1n/random-block-world/releases). Older
Minecraft 1.21.10 players can stay on
[1.0.0](https://github.com/irev1ak1n/random-block-world/releases/tag/v1.0.0).

## Installation

Back up an existing world before adding the mod. For a fully randomized world,
install it **before** the world is created: only chunks generated while the mod
is loaded are randomized.

### Single player

1. Install Fabric Loader for your Minecraft version with the Fabric installer.
2. Put Fabric API and the matching jar into your `mods` folder (`.minecraft/mods`,
   or the profile's own folder).
3. Start the Fabric profile and create a new world.

A laptop is more comfortable with render distance 10 or less.

### Dedicated server

1. Set up a Fabric server for your Minecraft version.
2. Put Fabric API and the matching jar into `mods/`.
3. Start the server. `config/randomblockworld.json` is created.

Players need no mod. On a new 26.3 server the whitelist is on by default: run
`whitelist add <name>` or set `white-list=false`.

## How it plays

- Natural terrain is randomized as each chunk is generated: surface, caves, ores,
  vegetation, structures, the Nether and the End.
- Structures keep their shape but get new materials. Water, lava, spawners,
  portal frames, bedrock and other essential blocks stay as generated. End towers
  keep a solid obsidian core.
- Naturally generated chests, trapped chests, ender chests, barrels and other
  containers keep their place, loot and state.
- Containers can also appear as random blocks. They are empty and work normally,
  and each chunk gets only a limited number.
- Ores, ancient debris, obsidian and other valuable blocks can appear anywhere.
  Reinforced deepslate is never handed out.
- Blocks that players place are never touched. Each chunk is processed once, so
  changing settings or removing the mod leaves a border between old and new terrain.
- The same world seed and settings give the same replacements.

| Mode | Result |
|---|---|
| `per_block` (default) | Every block independently random |
| `weighted` | Like `per_block` with your weights |
| `block_type` | One fixed substitute per original block (all stone becomes the same block) |
| `per_chunk` | One substitute per original block in each chunk |

| Preset | Character |
|---|---|
| `progression_safe` | Keeps main early-game resources |
| `balanced_chaos` | Default |
| `extreme_chaos` | Replaces nearly everything and allows hazards. Expect instability and lag |
| `custom` | A neutral base to build on. **Progression blocks are not protected** |

**No setting guarantees that a world can be finished.**

See [CONFIGURATION.md](CONFIGURATION.md), [COMMANDS.md](COMMANDS.md) and the
ready-made files in [`examples/`](examples/).

## Performance

The default `per_block` mode costs real performance:

- **Generation speed:** with three players generating new terrain at once on a
  dedicated server, the mod delivered between about a quarter (1.21.11: 13.5 vs
  54.8 chunks/s) and two thirds (26.3: 28.6 vs 46.0) of the vanilla rate. Some
  earlier 1.21.11 runs were slower still. Walking is unlikely to notice; several
  players flying with elytra may see chunks arrive late.
- **World size:** saved worlds were about four to seven times larger than vanilla.

`block_type` and `per_chunk` cost less. These are single runs on one laptop; see
[BENCHMARKS.md](BENCHMARKS.md). The 1.20.1 and 1.21.1 builds share the same
engine, but their speed was not measured on an idle machine: their load tests
ran while the laptop was busy, so no figures are given for them. Benchmark
scripts are in `tools/` and will be run on an idle machine before the numbers are added.

## What has been verified

- Manual single-player play testing on 26.3, following [PLAY_TEST.md](PLAY_TEST.md).
- Automated dedicated-server tests on all four versions, 291 checks each on the
  release jars, including 48 multiplayer checks per version with three simulated
  players (shared terrain, structure loot, dimension changes, reconnects and
  server restarts). Results per version are in [TESTING.md](TESTING.md);
  1.20.1 and 1.21.1 were added after 1.1.0 and have had less testing than the
  other two.
- Details and test gaps are in [TESTING.md](TESTING.md).

## Limitations

- Not tested by hand: single player on 1.20.1, 1.21.1 and 1.21.11, and multiplayer with the real game
  client on either version (automated multiplayer used headless clients).
- LAN worlds, remote or laggy connections, more than three players and long
  sessions are untested.
- Nobody has played a randomized world from start to credits.
- Modded blocks and mods that change chunk generation (such as C2ME) are
  untested. If the mod cannot order its generation step it refuses to start the
  server.
- Upgrading a world made with an older Minecraft version is untested.
- Chunks only partly generated before installation are randomized when they are
  finished.
- Vanilla generation is not perfectly repeatable (ore blobs, some trees,
  spawners, air pockets), and the replacements follow it.
- Vanilla game rules still apply afterwards: random ticks, decay, spreading and
  fluid flow.
- Commands that edit the configuration drop its comments.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| Terrain is vanilla | Chunks already existed, or randomization is disabled. Run `/randomblocks status`, then explore new terrain |
| `configuration: last-good` or `disabled` | The file has an error. Run `/randomblocks validate`, fix it, `/randomblocks reload` |
| A block never appears | Check `/randomblocks inspect`; it names the rule that excludes it |
| Server refuses to start, "could not order its generation step" | Another mod changes chunk generation; remove one of them |
| `/randomblocks` is unknown | You are not an operator (in single player, turn cheats on) |
| Slow generation or lag | Use `block_type` or `per_chunk`, lower `intensity`, remove expensive categories from `pool` |
| `failed` above 0 in `/randomblocks stats` | See the server log; those chunks may be partly vanilla |

## Building

```
./gradlew -Pmc=1.20.1,1.21.1,1.21.11,26.3 build
```

Needs JDK 25 (the 1.20.1 build also uses a JDK 17 toolchain). On Windows, `.\gw.ps1` keeps the Gradle cache inside the project.
More in [ARCHITECTURE.md](ARCHITECTURE.md).

## License

[MIT](LICENSE)
