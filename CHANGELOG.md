# Changelog

## 1.1.0 addendum (December 2026)

The 1.20.1 and 1.21.1 jars were attached to the existing v1.1.0 release; the tag and the
1.21.11 and 26.3 jars are unchanged. Minecraft 1.20.1 (Java 17) and 1.21.1 (Java 21) jars, built from the same engine
as 1.1.0 with the existing per-version adapters. Presets, commands,
configuration, generation rules and progression protections are unchanged.

- `random-block-world-1.1.0+mc1.20.1.jar` and `random-block-world-1.1.0+mc1.21.1.jar`.
- Each passed the same 291 automated server checks as 1.21.11 and 26.3,
  including three-player multiplayer, structures, all three dimensions, loot
  preservation and spawn survival. Not played by hand.
- `tools/package.py` keeps the other jars in `dist/` when versions are named.

## 1.1.0

2026-12-21. For Minecraft 1.21.11 and 26.3. There is no 1.21.10 jar; 1.0.0 stays
available for it. Jar names are now `random-block-world-1.1.0+mc<version>.jar`.

- Minecraft 26.3 support (Java 25).
- Structures are randomized instead of being protected whole. They keep their
  shape; water, lava, waterlogged blocks, spawners, portal frames, bedrock and
  other essential blocks stay as generated.
- End towers keep a solid obsidian core under a randomized outer layer, so the
  Ender Dragon cannot break them. Crystal bedrock and cages are kept.
- `extreme_chaos` no longer replaces water and lava.
- Reinforced deepslate is no longer handed out as a replacement, except in the
  custom preset with the `unbreakable` pool category switched on. Naturally
  generated reinforced deepslate stays as it is. Obsidian, netherite blocks,
  ancient debris, ores and other valuable blocks remain normal pool blocks.
- New `containers` category (chests, trapped chests, ender chests, barrels,
  shulker boxes, furnaces, hoppers and so on). Generated containers are never
  replaced in any preset, including `extreme_chaos`, so village, stronghold and
  End city loot is untouched. Random containers may appear in the default pools,
  empty and with a proper block entity, capped per chunk at one sixty-fourth of the
  expensive-block budget and thinned to one position in four. Both rules can be switched with the `containers` key.
- A block another thread wrote while a chunk was being randomized is now kept,
  and `/randomblocks stats` counts these write conflicts. None showed up in testing.
- Added automated multiplayer tests. Per-block generation is noticeably slower
  than vanilla, see the README.
- Spawners that seemed to disappear between runs come from vanilla itself:
  dungeon and mineshaft spawners move or vanish with chunk load order, with the
  mod off too. The mod never removed one that vanilla had in the same order.

## 1.0.0

First release, for Minecraft 1.21.10 and 1.21.11.

- Server-side randomization of newly generated chunks; vanilla clients can join.
- Modes `per_block`, `weighted`, `block_type` and `per_chunk`, reproducible from
  the world seed, configured seed, dimension and position.
- Presets `progression_safe`, `balanced_chaos`, `extreme_chaos` and `custom`.
- Progression block and structure protection.
- Per-dimension settings, block and tag lists, block and category weights.
- Versioned configuration with validation and last-good fallback.
- `/randomblocks` commands for status, settings, reload, inspection, statistics
  and validation.
