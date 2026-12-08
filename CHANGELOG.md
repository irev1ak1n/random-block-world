# Changelog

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
