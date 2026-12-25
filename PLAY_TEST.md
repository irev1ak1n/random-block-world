# Play-test guide: Minecraft 1.20.1, 1.21.1, 1.21.11 and 26.3

Use the jars from the v1.1.0 release. Automated results are in
[TESTING.md](TESTING.md). This checklist passed by hand in single player on 26.3 only;
**1.20.1 and 1.21.1 still need a person to run it** (see the short list below).

| Minecraft | Jar | Java | Fabric API |
|---|---|---|---|
| 1.20.1 | `random-block-world-1.1.0+mc1.20.1.jar` | 17 or newer | `0.92.13+1.20.1` |
| 1.21.1 | `random-block-world-1.1.0+mc1.21.1.jar` | 21 or newer | `0.116.19+1.21.1` |
| 1.21.11 | `random-block-world-1.1.0+mc1.21.11.jar` | 21 or newer | `0.141.7+1.21.11` |
| 26.3 | `random-block-world-1.1.0+mc26.3.jar` | 25 or newer | `0.169.0+26.3` |

## Install

1. Install Fabric Loader **0.20.1** (the tested one) for the Minecraft version from
   https://fabricmc.net/use/installer/. The mod needs loader 0.17.0 or newer. Fabric API itself needs 0.17.3 or
   newer on 1.21.11 and 0.19.3 or newer on 26.3.
2. Put **Fabric API** (version above) and the mod jar in the `mods` folder of the
   profile. Use only the jar for your version.
3. Start the game. Players joining a server need no mod. In single player keep
   render distance at 10 or less on a laptop.
4. Create a **new world**. Only chunks generated after the mod loads are
   randomized, so existing explored areas stay as they were.

On a dedicated 26.3 server, vanilla turns the whitelist **on** by default. Run
`whitelist add <name>` or set `white-list=false` before joining.

Config file: `config/randomblockworld.json` (created on first start). Commands
need operator rights (cheats on in single player): `/randomblocks help`.

## Manual checklist (about 30 minutes)

1. **Starts clean.** Game reaches the title screen, the world loads, no crash.
   `/randomblocks status` shows enabled with mode `per_block` and preset `balanced_chaos`.
2. **Overworld looks randomized.** Terrain is a mix of unexpected blocks, but
   air, water and lava stay where they were, and chests and spawners are not scrambled.
3. **Safe to play.** You do not spawn in a wall or in lava, and you take no damage standing still for 30 s.
4. **Modes.** For each of `per_block`, `weighted`, `block_type`, `per_chunk`:
   `/randomblocks mode <name>`, then fly 1000+ blocks away and look at the new
   terrain. `block_type` should turn all of one block into the same other block.
   `per_chunk` should make each chunk use one replacement.
5. **Presets.** `/randomblocks preset progression_safe`, then explore new
   terrain: logs, coal, iron, diamond, obsidian and gravel should still be normal.
   Try `extreme_chaos` for something wilder.
6. **Same seed, same world.** Make a second world with the same seed and
   settings, go to the same coordinates, and compare.
7. **Nether.** Light a portal. The destination should be reachable, with a return portal.
   Look for a fortress or bastion.
8. **Structures.** Strongholds, fortresses, villages and the like are built from
   random blocks but keep their layout. Lava, water, spawners and the 12 portal
   frames stay unchanged.
9. **End.** Find a stronghold (`/locate structure minecraft:stronghold`). All 12
   portal frames should be there. Place eyes of ender, step in, reach the End.
   The towers have a random outer layer; mine into one and you hit obsidian. The
   crystals sit on bedrock and caged ones keep their iron bars. Fight the dragon:
   the towers stay standing.
10. **Building.** Place and break blocks. Sand and gravel should still fall.
   Torches, doors and redstone you place should work.
11. **Containers.** Open a village chest, a stronghold library chest and an End
   city chest: loot is intact and they open normally (`/locate` the structure).
   Find a chest or barrel inside plain terrain, e.g. while digging: it must be empty,
   open, accept items and keep them after leaving and rejoining. Ores, ancient
   debris and obsidian should show up as ordinary terrain blocks. Stand in a cave
   with many random containers for a minute: no tick lag. Reinforced deepslate in
   an ancient city stays, and none appears elsewhere.
12. **Save and quit.** Quit to the title, reopen the world: your builds are still there and there are no errors in the log.
13. **Multiplayer (optional).** Join a second client. Both see the same terrain and each other's block changes. Walk or fly into the same new chunks together, leave and rejoin, and restart the server: terrain stays the same and loot chests in villages stay full.
14. **Commands.** `/randomblocks inspect` while looking at a block, `/randomblocks stats`, `/randomblocks validate`.

Report anything odd with the version, preset, mode, seed and coordinates, plus
`logs/latest.log`.

## Short checklist for 1.20.1 and 1.21.1 (about 15 minutes)

Do this once per version, in a new single-player world, then once on a server
with a second player. Tick each line only if you saw it yourself.

- [ ] The game starts with the mod and Fabric API; `/randomblocks status` shows enabled, `per_block`, `balanced_chaos`.
- [ ] You spawn safely and take no damage standing still for 30 s.
- [ ] Fly 1000 blocks: new terrain is randomized; water, lava and air stay; chests are not scrambled.
- [ ] `/randomblocks mode` works for `per_block`, `weighted`, `block_type` and `per_chunk` (look at newly generated terrain after each).
- [ ] `/randomblocks preset progression_safe`: logs, coal, iron, diamond and obsidian are normal in new terrain.
- [ ] `/randomblocks inspect`, `stats` and `validate` print sensible output; `help` lists every command.
- [ ] A village chest and a stronghold library chest keep their loot; a chest in plain terrain is empty and usable.
- [ ] Nether: build a portal, go there and back; a fortress or bastion still has its layout.
- [ ] End: find a stronghold, all 12 frames are there, enter the End; towers have obsidian cores and the crystals sit on bedrock.
- [ ] Place and break blocks, sand falls, a torch and a door work; quit and reopen: your builds are still there.
- [ ] Server only: a second player sees the same terrain, leaves and rejoins, and after a server restart nothing changed.
- [ ] `logs/latest.log` has no errors from `randomblockworld`.
