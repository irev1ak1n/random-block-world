# Commands

All commands start with `/randomblocks` and need operator permission level
`commandPermissionLevel` (default 2, allowed 2 to 4). The server console always
has access. Players without permission are not offered the command.

**No command changes existing chunks.** Changes apply to chunks generated
afterwards and need no restart.

| Command | Effect |
|---|---|
| `help` | List the commands |
| `status` | Enabled state, which configuration is in use, errors, and per dimension: mode, preset, intensity, pool size, rules fingerprint |
| `enable [dimension]` | Turn randomization on, globally or for one dimension |
| `disable [dimension]` | Turn it off |
| `mode [<mode> [dimension]]` | Without a value, same as `status`. Modes: `per_block`, `weighted`, `block_type`, `per_chunk` |
| `preset [<preset> [dimension]]` | `progression_safe`, `balanced_chaos`, `extreme_chaos`, `custom` |
| `seed` | Show the configured seed and the derived value for your dimension |
| `seed set <value> [dimension]` | Set the extra seed. Quote values with spaces |
| `seed clear` | Remove the extra seed |
| `reload` | Read the configuration file again. A file with errors is rejected and the running settings stay |
| `inspect [pos [original block]]` | Diagnose a loaded position: block, whether the chunk was randomized and with which rules, protection and pool rules, structure protection, intensity selection, and the deterministic replacement. `block_type` and `per_chunk` need the original block id |
| `stats` | Chunks and blocks processed since the server started, failures, average time per chunk |
| `validate` | Check the file on disk without applying it: errors, unknown ids and tags, pool size, essential blocks left unprotected |

`enable`, `disable`, `mode`, `preset` and `seed` edit
`config/randomblockworld.json`, keep the previous text in
`randomblockworld.json.bak`, then reload. Rewriting the file removes comments.
They refuse to edit a file that is already invalid. The global form does not
override a value that a dimension sets for itself; the command says so.

`inspect` never loads or generates a chunk to answer (structure lookups may read
structure data of nearby chunks).

Dimension arguments use vanilla's dimension argument, so only dimensions that
exist on the server are accepted and tab completion works for vanilla clients.

`validate` does **not** prove that a world can be completed.
