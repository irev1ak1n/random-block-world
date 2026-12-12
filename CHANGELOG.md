# Changelog

## 1.1.0

- Structures are randomized instead of being protected whole. They keep their
  shape; water, lava, waterlogged blocks, spawners, portal frames, bedrock and
  other essential blocks stay as generated.
- End towers keep a solid obsidian core under a randomized outer layer, so the
  Ender Dragon cannot break them. Crystal bedrock and cages are kept.
- `extreme_chaos` no longer replaces water and lava.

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
