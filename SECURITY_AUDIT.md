# Security and reliability audit

A review of the source by its author, supported by the unit, property and server
tests. It is not an independent or external audit. Version 1.0.0.

## Result

No open critical or high severity finding is known.

## Surface

The mod opens no network connections or ports, adds no packets and runs no
external processes. Its inputs are the configuration file (written by the server
administrator), `/randomblocks` commands (operators only) and the terrain that
vanilla generates. It writes three files in `config/` and one tag per chunk.

## Findings fixed during development

| Severity | Finding | Fix | Guarded by |
|---|---|---|---|
| Medium | A failure in the middle of a chunk left heightmaps disagreeing with the blocks | Heightmaps are rebuilt and the chunk marked unsaved in a `finally` block | review only |
| Medium | Live coral, ice and sponge could be placed and then died, melted or turned wet | Excluded from the default pool | server test |
| Low | Brackets inside strings bypassed the nesting limit, so a crafted configuration file raised `StackOverflowError` | The error is caught and the file rejected | unit test |
| Low | `validate` read the configuration file without a size limit | Uses the same bounded read as loading | review only |
| Low | JSON syntax errors showed library developer hints instead of a position | Own message with line and column | unit test |

## Areas reviewed

**Thread safety.** Chunk workers read one immutable `Generation` through a
volatile reference. A worker writes only to the chunk it is generating, with the
section lock detector held. Counters are `LongAdder`s. Reload and tag refresh are
synchronized on the server side only.

**Permissions.** The whole command tree requires operator level 2 to 4; the level
cannot be configured lower. A headless client test confirms that a non-operator
is neither offered nor able to run the command.

**Command abuse.** Arguments are vanilla types or checked against fixed lists.
Commands never generate terrain. Settings changes are logged with the source.

**Configuration abuse and extreme values.** Limits: 1,000,000 characters, 64
dimensions, 4096 entries per list, 256 characters per identifier or seed,
numeric ranges on every number, nesting depth. Any error rejects the whole file.
The file is never overwritten while invalid. Writes go to a temporary file and
are moved into place.

**Resource exhaustion and leaks.** The only caches are compiled plans, one per
dimension per configuration generation, and old generations are released when
replaced. Failure logging stops after ten messages. Per-chunk work is bounded by
the chunk size.

**Invalid states and corruption.** Only registry states are placed. Multiblock,
support-dependent, technical and point-of-interest blocks are never placed.
Block entities are removed and created with their blocks. Tests read the saved
region files back and reload them with and without the mod.

**Crash recovery.** Killing and stopping the server during generation left every
chunk complete, and a section by section comparison found none processed twice or
left unprocessed. The mark and
the blocks are saved in one chunk record. Corruption caused by the operating
system or disk during a write is outside the mod's control.

## Dependencies

The shipped jars contain only this project's classes. At run time they use
Fabric Loader, Fabric API and the libraries Minecraft already includes.

The test client (`tools/bot`, never shipped) depends on `mineflayer`;
`npm audit` reports 6 moderate findings through its authentication libraries. It
is used only in offline mode against a local test server.

No vulnerability database scan was run against the Java build dependencies.

## Accepted risks and limitations

- Command blocks and functions run at level 2, so with the default level a
  data pack or command block can change the mod's settings. Raise
  `commandPermissionLevel` to 3 to prevent it.
- The configuration reader is lenient: with duplicate keys the last one wins.
- `inspect` may read structure data of nearby chunks on the server thread.
- The mixin changes chunk dependencies. Other mods that alter the chunk system
  are untested. The server refuses to start if the ordering is missing.
- A failed chunk can be left partly randomized. It is counted in `stats`.
- `extreme_chaos` can place falling blocks, fluids, redstone and hazards, which
  can cause heavy tick load. That is the purpose of the preset, but it is not
  safe for a server that must stay responsive.
