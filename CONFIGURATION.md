# Configuration

File: `config/randomblockworld.json`, created on first start. `//` and `/* */`
comments are allowed. Ready-made files are in [`examples/`](examples/).

Apply changes with `/randomblocks reload` or a restart. **They affect newly
generated chunks only.** Changing mode, seed, intensity, preset or any block rule
creates a visible boundary between old and new terrain.

## Server-wide keys

| Key | Type | Default | Meaning |
|---|---|---|---|
| `schemaVersion` | integer | 1 | File format version. A missing value is read as an unversioned file; a newer one is rejected |
| `enabled` | boolean | true | Global switch |
| `debugLogging` | boolean | false | Log one line per randomized chunk (very noisy) |
| `commandPermissionLevel` | 2-4 | 2 | Operator level needed for `/randomblocks` |
| `customDimensions` | boolean | false | Also randomize non-vanilla dimensions that are not listed under `dimensions` |
| `dimensions` | object | `{}` | Per-dimension overrides, keyed by dimension id |

## Randomization keys

Valid at the top level and inside a `dimensions` entry.

| Key | Type | Default | Meaning |
|---|---|---|---|
| `mode` | string | `per_block` | `per_block`, `weighted`, `block_type`, `per_chunk` |
| `intensity` | 0-100 | 100 | Percentage of eligible positions replaced |
| `seed` | string or number | `""` | Mixed with the world seed and dimension (max 256 characters) |
| `preset` | string | `balanced_chaos` | Base rules, see below |
| `whitelist` | list | `[]` | If not empty, only these can appear |
| `blacklist` | list | `[]` | These never appear |
| `protectedBlocks` | list | `[]` | Added to the preset: never replaced |
| `unprotectedBlocks` | list | `[]` | Removed from the preset's protected list |
| `protectedStructures` | list | `[]` | Structure ids or tags whose pieces are kept as generated. Off by default: structures are randomized |
| `unprotectedStructures` | list | `[]` | Removed from the preset |
| `weights` | object | `{}` | Block id or `#tag` to weight (0 to 1000000). Default weight is 1; 0 excludes |
| `categoryWeights` | object | `{}` | Category to multiplier |
| `replace` | object | preset | Category to boolean: may existing blocks of this category be replaced |
| `pool` | object | preset | Category to boolean: may blocks of this category appear |
| `maxExpensivePerChunk` | -1 or more | preset | Budget per chunk for light-emitting, ticking, redstone, falling, fluid and block-entity replacements. -1 is unlimited |
| `randomizeOrientation` | boolean | true | Random axis or facing for blocks that have one |

Block selectors are registry ids (`minecraft:stone`, or `stone`) or tags
(`#minecraft:logs`). Unknown ids are ignored and reported by
`/randomblocks validate`.

Weights: an exact id beats a tag; among tags the first one listed wins; category
multipliers are then applied. `per_block` mode is uniform and only honours a
weight of 0. The other three modes use the weights.

A whitelist replaces the `pool` category filter, but can never admit
`technical`, `multiblock`, `supportDependent` or point-of-interest blocks.

## Categories

`air`, `fluids`, `falling`, `supportDependent`, `multiblock`, `redstone`,
`blockEntities`, `containers`, `technical`, `unbreakable`, `lightEmitting`, `plants`,
`nonFull`, `hazards`, `ticking`, `pointsOfInterest`.

- `containers` are blocks that hold items: chests, trapped chests, ender chests,
  barrels, shulker boxes, furnaces, hoppers, dispensers, droppers, brewing
  stands and the like. Every preset keeps generated containers where they are
  (`replace` category) and lets random ones into the pool (`pool` category). Random
  containers are empty. Set `"pool": {"containers": false}` to stop them appearing,
  or `"replace": {"containers": true}` to let generated ones be replaced as well.
  A chunk gets at most one sixty-fourth of `maxExpensivePerChunk` random containers
  (16, 64 or 256 in the presets); only about one position in four may take one, so
  a chunk usually gets 50 to 60 on `balanced_chaos`. Each one is a block entity,
  and hoppers and furnaces tick, so lower the budget if a chunk count matters.
  Ender chests all open the same player inventory.
- Valuable or hard-to-mine blocks (ores, ancient debris, obsidian, netherite and
  other resource blocks) are normal pool blocks. Only reinforced deepslate is kept out
  of the pools outside the custom preset, and `unbreakable` means a hardness below 0
  (bedrock, barriers and similar).
- `pointsOfInterest` blocks are never replaced and never placed, whatever you set.
- `technical`, `multiblock`, `supportDependent` are never placed.
- Coral blocks count as `supportDependent` (they die without water). Ice and
  sponge count as `hazards` (they melt or soak up water).
- `plants` is ignored by the `pool` filter (leaves are a normal building block there).

## Presets

| | `progression_safe` | `balanced_chaos` | `extreme_chaos` | `custom` |
|---|---|---|---|---|
| Essential blocks protected | yes | yes | yes | **no** |
| Also protected | logs, coal, iron and diamond ores, obsidian, gravel | - | - | - |
| Protected structures | none (structures keep their shape and get new materials) | none | none | none |
| Kept categories | air, fluids, block entities, containers, technical | same | air, fluids, containers | same as `progression_safe` |
| Extra pool categories | ticking, containers | ticking, light, containers | ticking, light, containers, falling, redstone, hazards, non-full, block entities, unbreakable | ticking, light, containers |
| Expensive budget per chunk | 1024 | 4096 | 16384 | 4096 |

Essential blocks: End portal frame, End portal, End gateway, Nether portal,
spawner, trial spawner, vault, bedrock, reinforced deepslate.

Every structure (strongholds, fortresses, bastions, villages, ancient cities, End
cities and the rest) is randomized like the terrain around it. Its shape stays
the same, and so do water, lava, waterlogged blocks, block entities and the
essential blocks above.

The ten obsidian towers in the End keep a solid obsidian core: only the outermost
layer of each tower (its rim and its top layer) is randomized. The bedrock under
each End crystal and the iron cage around it are never changed, so the dragon
cannot break the towers apart.

**No preset is proven to produce a completable world.** `progression_safe` keeps
the main resources where vanilla put them; it has not been play-tested from
start to finish.

## Dimension overrides

A dimension entry takes any randomization key plus `enabled`. Scalar and list
values replace the global value. `weights`, `categoryWeights`, `replace` and
`pool` are merged key by key, the dimension winning.

```json
{
  "schemaVersion": 1,
  "mode": "block_type",
  "dimensions": {
    "minecraft:the_nether": { "mode": "per_chunk", "seed": "nether" },
    "minecraft:the_end": { "enabled": false }
  }
}
```

The three vanilla dimensions use the global settings even when not listed.

## When the file is wrong

Any error (bad JSON, wrong type, out-of-range value) rejects the whole file.
**The mod never overwrites it.**

| Situation | Behaviour |
|---|---|
| `reload` with errors | Running settings stay |
| Server start with errors | The last valid configuration (`randomblockworld.last-good.json`) is used |
| No last valid copy either | Randomization is disabled; new chunks generate as vanilla |

Check the log or `/randomblocks status` after editing. Unknown keys are warnings.

## Performance settings

Lighting and ticking cost rises with `lightEmitting`, `fluids`, `falling` and
`redstone` in the pool and with a larger `maxExpensivePerChunk`. `per_block` and
`weighted` produce chunks with very many block types, which makes saved worlds
and chunk packets larger than `block_type` or `per_chunk`. See BENCHMARKS.md.
