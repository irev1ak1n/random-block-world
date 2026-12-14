# Random Block World

A server-side Fabric mod that randomizes the blocks of newly generated terrain.
Players join with an unmodified vanilla client. Meant for survival challenges,
speedrun variants and videos.

## Supported versions

| Minecraft | Jar | Needs |
|---|---|---|
| 1.21.10 | `random-block-world-mc1.21.10-<version>.jar` | Java 21, Fabric Loader, Fabric API |
| 1.21.11 | `random-block-world-mc1.21.11-<version>.jar` | Java 21, Fabric Loader, Fabric API |

Built and tested with Fabric Loader 0.20.1 and Fabric API 0.138.4+1.21.10 and
0.141.7+1.21.11. The jars accept Fabric Loader 0.17.0 or later, but versions
other than 0.20.1 are untested.

## Installation

1. Set up a Fabric dedicated server for your Minecraft version.
2. Put Fabric API and the matching jar into `mods/`.
3. Start the server. `config/randomblockworld.json` is created.
4. For a fully randomized world, install the mod **before** the world is first
   created, because spawn chunks are generated on first start.

Back up an existing world before adding the mod.

## How it plays

- Natural terrain is randomized as each chunk is generated: surface, caves,
  ores, vegetation, structures that are not protected, Nether and End.
- By default air, fluids, block entities, and progression blocks (portal
  frames, spawners, vaults, bedrock and so on) are left alone. Naturally
  generated chests, trapped chests, ender chests, barrels and other containers
  keep their place, loot and state in every preset.
- Chests and other containers can appear as random blocks: they are empty and
  work normally, and each chunk gets only a limited number of them.
  Strongholds, fortresses, bastions and End cities are kept intact.
- Blocks that players place are never touched. Chunks are processed once.
- Already generated terrain never changes, so changing settings or removing the
  mod leaves a visible border between old and new terrain.
- The same world seed and settings give the same replacements.

| Mode | Result |
|---|---|
| `per_block` | Every block independently random |
| `weighted` | Like `per_block` with your weights |
| `block_type` | One fixed substitute per original block (all stone becomes the same block) |
| `per_chunk` | One substitute per original block in each chunk |

| Preset | Character |
|---|---|
| `progression_safe` | Keeps main early-game resources and more structures |
| `balanced_chaos` | Default |
| `extreme_chaos` | Replaces nearly everything and allows hazards. Expect instability and lag |
| `custom` | A neutral base to build on. **Progression blocks are not protected** |

**No setting guarantees that a world can be finished.** Protection keeps key
blocks in place, but nobody has played a randomized world from start to the
credits to prove it.

## Configuration and commands

See [CONFIGURATION.md](CONFIGURATION.md), [COMMANDS.md](COMMANDS.md) and the
ready-made files in [`examples/`](examples/).

## Compatibility

- Vanilla clients: yes. Only vanilla blocks and command argument types are used.
- Removing the mod: the world stays loadable; new chunks generate as vanilla.
- Data pack and mod blocks take part according to their detected properties.
  Modded blocks have not been tested.
- Mods that replace the chunk generation pipeline (for example threading
  rewrites such as C2ME) are untested. If the mod cannot order its step it
  refuses to start the server.
- Single player and LAN worlds are not tested.

## Known limitations

- Tested with a headless protocol client, not with the real game client.
- Progression is not proven to be completable.
- Chunks that were only partly generated before the mod was installed are
  randomized when they are finished.
- Vanilla generation is not perfectly repeatable between runs (ore and stone
  blobs, some trees, stronghold brick variants, air in some places), and the
  replacements follow it. See [TESTING.md](TESTING.md).
- Vanilla game rules still apply to placed blocks afterwards: random ticks,
  decay, spreading and fluid flow continue to change things.
- Commands that edit the configuration drop its comments.
- Performance was measured on 1.21.11 only, see [BENCHMARKS.md](BENCHMARKS.md).

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| Terrain is vanilla | Chunks already existed, or randomization is disabled. Run `/randomblocks status`, then explore new terrain |
| `configuration: last-good` or `disabled` | The file has an error. Run `/randomblocks validate`, fix it, `/randomblocks reload` |
| A block never appears | Check `/randomblocks inspect`; it names the rule that excludes it |
| Server refuses to start, "could not order its generation step" | Another mod changes chunk generation; remove one of them |
| `/randomblocks` is unknown | You are not an operator at the configured level |
| Slow generation or lag | Use `block_type` or `per_chunk`, lower `intensity`, remove expensive categories from `pool` |
| `failed` above 0 in `/randomblocks stats` | See the server log; those chunks may be partly vanilla |

## Building

```
./gradlew build
```

Needs JDK 21. On Windows, `.\gw.ps1 build` keeps the Gradle cache inside the
project. Jars are written to `versions/<minecraft>/build/libs/`.

## Documentation

[ARCHITECTURE.md](ARCHITECTURE.md) · [TESTING.md](TESTING.md) ·
[BENCHMARKS.md](BENCHMARKS.md) · [SECURITY_AUDIT.md](SECURITY_AUDIT.md) ·
[CHANGELOG.md](CHANGELOG.md)

## License

[MIT](LICENSE)
