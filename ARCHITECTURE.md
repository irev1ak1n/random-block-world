# Architecture

## Layout

| Path | Contents | Minecraft types |
|---|---|---|
| `core/` | Hashing, block rules, replacement plans, the chunk pass, configuration | none |
| `mod/` | Mixins, registry snapshot, chunk adapter, structure protection, commands | yes (shared) |
| `versions/<mc>/` | `Compat.java`: the few APIs that differ between versions | yes |
| `bench/` | Test-only benchmark driver, never shipped | yes |
| `tools/` | Server harness, region reader, headless client, integration and benchmark scripts | - |

Both version projects compile `core/` and `mod/` from source against official
Mojang mappings and produce one self-contained jar each. The only differences
between 1.21.10 and 1.21.11 that affect this mod are the `ResourceLocation` to
`Identifier` rename and the new command permission API; both are in `Compat`.

## Generation pipeline

Vanilla builds a chunk through ordered statuses:

```
structure_starts > structure_references > biomes > noise > surface > carvers
  > features > initialize_light > light > spawn > full
```

`features` places ores, vegetation, trees and structures, and may write **into
neighbouring chunks**. So a chunk's own blocks are only final once all eight
neighbours have run `features`. Vanilla does not wait for that before
`initialize_light`.

The mod therefore does two things:

1. `ChunkPyramidMixin` adds requirements to the *generation* pyramid's
   `initialize_light` step: neighbours at `features` (radius 1) and structure
   starts (radius 8).
2. `ChunkStatusTasksMixin` runs the randomizer at the head of that task.

At that moment:

- no feature can write into the chunk any more, and no feature has seen a
  randomized block (every neighbour that reads this chunk has already finished);
- no light has been computed from the chunk (neighbours' `light` step requires
  this chunk's `initialize_light`), so no relighting is ever needed;
- only the centre chunk is modified, on the worker that owns it.

The *loading* pyramid is untouched. Saved chunks are never processed again.

The server refuses to start if the added ordering is not present, which would
happen if another mod replaced the chunk pipeline.

**Cost of the ordering change:** each finished chunk needs one more ring of
neighbours at `features`. This is included in the benchmark numbers.

### The chunk pass

`ChunkRandomizer` walks the chunk once, bottom to top, skipping all-air sections.
For each position: replaceable? inside a protected structure box? selected by
intensity? choose a replacement, apply the expensive-block budget, write.

Writes go straight into the section palette (`McChunkView`), so there are no
neighbour updates, block callbacks, falling blocks or fluid ticks. Afterwards it:

- removes block entities of replaced blocks and creates them for new ones;
- drops queued post-processing entries for replaced positions;
- rebuilds the four final heightmaps.

### Once only

Each processed chunk gets a persistent Fabric data attachment
`randomblockworld:processed` holding the fingerprint of the rules used. It is set
before the first block write and saved in the same record as the blocks. A chunk
is skipped if it is already past `initialize_light`, carries the mark, or is
being upgraded from an old world format. Vanilla ignores the extra tag if the
mod is removed.

## Determinism

```
dimensionSeed = combine(combine(mix(worldSeed), hash(configuredSeed)), hash(dimensionId))
choiceSeed    = combine(dimensionSeed, hash("rbw:choice"))
```

| Mode | Replacement is a function of |
|---|---|
| `per_block` | `choiceSeed`, x, y, z (uniform over the pool) |
| `weighted` | `choiceSeed`, x, y, z (configured weights) |
| `block_type` | `choiceSeed`, id of the original block |
| `per_chunk` | `choiceSeed`, chunk x, chunk z, id of the original block |

Intensity and orientation use separate salts, so changing the mode does not move
which positions are selected. Hashing is SplitMix64 mixing and FNV-1a over
strings. Pools are sorted by block id, so registry numbering does not matter.
Sampling uses the alias method (constant time).

No decision uses shared mutable state, load order or thread identity. Two limits:

- The **expensive-block budget** is counted in the pass order within one chunk.
  That order is fixed, so it is reproducible, but `inspect` cannot predict a
  budget fallback for a single position.
- The result depends on the blocks vanilla generated there. Vanilla feature
  placement is itself not perfectly order-independent (see TESTING.md for the
  measured amount).

## Block classification and filtering

`BlockCatalog` snapshots the registry after tags are bound, and again after a
data pack reload. Every block gets traits (`air`, `fluids`, `falling`,
`supportDependent`, `multiblock`, `redstone`, `blockEntities`, `containers`, `technical`,
`unbreakable`, `lightEmitting`, `plants`, `nonFull`, `hazards`, `ticking`,
`pointsOfInterest`) and a "safe state" (persistent leaves, not waterlogged).

Two independent questions:

- **May it be replaced?** Not a point-of-interest block, not protected, none of
  its traits in the kept set.
- **May it appear?** Never `technical`, `multiblock`, `supportDependent` or
  point-of-interest; then blacklist, then whitelist, otherwise every trait except
  `plants` must be allowed.

Point-of-interest blocks (beds, workstations, nether portals, bee homes...) are
excluded both ways because vanilla keeps a separate index of them.

`supportDependent` is deliberately broad: any non-full block that is not a slab,
stair, fence, gate, wall, pane or block entity. Coral blocks are included too,
because they die without water; ice and sponge are `hazards` for a similar reason.

Plants whose soil is replaced are replaced too, even if intensity did not select
them. Both halves of a tall block share one intensity roll.

Structure protection reads the chunk's structure references and keeps every
block inside the bounding boxes of the matching structure's pieces.

## Concurrency model

- A `Generation` object holds configuration, registry snapshot and compiled
  `DimensionPlan`s. Reload swaps one volatile reference; a chunk in flight keeps
  the generation it started with.
- Plans are immutable arrays, built at most once per dimension per generation
  (`ConcurrentHashMap.computeIfAbsent`). There is no global lock on the
  generation path.
- Counters are `LongAdder`s.
- The only mutable data written by a worker is the chunk it is generating.
- Caches are bounded by the number of dimensions.

## Failure behaviour

An exception while randomizing a chunk is caught, counted (`/randomblocks stats`)
and logged (first ten only). The server keeps running; that chunk may be left
partly or wholly vanilla.

## Decisions

| Decision | Reason | Cost |
|---|---|---|
| Hook at `initialize_light` | Features are complete, light not yet computed | Changes the pipeline's dependencies |
| Direct palette writes | No physics cascades, fast | Block entities and heightmaps handled by hand |
| Only vanilla blocks and argument types | Vanilla clients connect; removable | - |
| JSON via Minecraft's Gson | No extra dependency | Commands cannot keep comments |
| Invalid config never partially applied | Terrain is permanent | A typo falls back to the last good file |
| Engine free of Minecraft types | Fast, thorough unit tests | A small adapter layer |
