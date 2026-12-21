# Benchmarks

All numbers come from the JSON files in [`test-results/`](test-results/), which
hold every run, including outliers. Minecraft 1.21.11 only; 1.21.10 was not
benchmarked.

The single-player generation figures below were measured before the 1.1.0
structure and container changes. The newest figures are the
[multiplayer load test](#three-players-generating-at-once-multiplayer) at the end.

## Environment

- Laptop: Intel Core Ultra 9 185H (16 cores, 22 threads), 31.4 GB RAM, NVMe SSD
- Windows 11 Home, JetBrains Runtime 21, `-Xms4G -Xmx4G`
- Power plan "Balanced". Browser and chat programs were open during part of the
  runs. This is not an isolated benchmark machine, and its speed drifted.

## Method

`tools/benchmark.py` starts a real dedicated server for every measurement, with a
fresh world and the same seed. The test-only mod in `bench/` first generates a
400-chunk warm-up area, then requests a square of new overworld chunks to full
status, keeping a fixed number in flight (64 unless stated), each held by a ticket
until it is done. Variants are interleaved.

| Variant | Meaning |
|---|---|
| `vanilla` | Fabric, Fabric API and the benchmark driver only |
| `disabled` | Mod installed, `enabled: false` (only the changed chunk dependencies) |
| `per_block`, `block_type`, `per_chunk` | Mod with that mode, other settings default |

Latency is from request to full chunk and **includes waiting in the queue**, so it
grows with the number in flight. "Block pass" is the mod's own timer around its
work in one chunk. Heap is sampled used heap, not retained memory.

## Reproduce

```
./gradlew build
ACCEPT_MINECRAFT_EULA=true python tools/benchmark.py --label baseline --chunks 100 1000 --reps 3
ACCEPT_MINECRAFT_EULA=true python tools/benchmark.py --label large --chunks 10000 --reps 1
ACCEPT_MINECRAFT_EULA=true python tools/benchmark.py --label concurrency --chunks 1000 --in-flight 1 16 256 --reps 1 --variants vanilla per_block block_type
```

In PowerShell, set `$env:ACCEPT_MINECRAFT_EULA = "true"` first. Setting it means
you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA). Results are appended
to an existing file with the same label.

## Summary

From the 10,000-chunk runs (one run per variant):

| Variant | Chunks/s | Change from vanilla | CPU seconds | Region size |
|---|--:|--:|--:|--:|
| vanilla | 51.1 | - | 450 | 126 MiB |
| disabled | 43.0 | -16% | 564 | 132 MiB |
| per_block | 24.7 | -52% | 1522 | 837 MiB |
| block_type | 39.4 | -23% | 553 | 130 MiB |
| per_chunk | 37.2 | -27% | 627 | 204 MiB |

- **`per_block` is expensive:** about half the vanilla generation rate, over three
  times the CPU time, far more garbage collection and a world about 6.6 times
  larger on disk.
- `block_type` and `per_chunk` were 23% and 27% slower in this run. In the
  smaller runs their difference from vanilla was often within the noise.
- The mod's own block pass (about 3 to 10 ms per chunk) does not account for the
  whole difference. The rest is not broken down by measurement here; chunks with
  hundreds of block types are costlier to store, compress and collect.
- The cost of the changed chunk dependencies alone (`disabled`) is **not
  established**: it measured 16% slower at 10,000 chunks and faster than vanilla
  at 1,000.
- The server tick stayed short on average with no players online. The longest
  tick in the 10,000-chunk `per_block` run was about 550 ms, against about 180 ms
  for vanilla.
- No chunk failed in any run.

Single runs on a drifting machine can easily be off by 20% or more.

## 100 and 1,000 chunks (medians of 3)

Measured before the optimization below. One vanilla 1,000-chunk run came in at
5.9 chunks/s against 30.0 and 23.6 for the other two; the cause is unknown and it
was not removed.

| Chunks | Variant | Runs | Chunks/s | Range | Latency mean | median | p95 | CPU s | Peak heap MiB | GC ms | Tick mean/p95 ms | Region MiB | Block pass ms | M blocks/s/thread |
|---|---|--:|--:|--|--:|--:|--:|--:|--:|--:|--|--:|--:|--:|
| 100 | vanilla | 3 | 16.5 | 15.7-20.3 | 3513 | 4710 | 4780 | 17 | 2457 | 55 | 1.90 / 1.82 | 16 | - | - |
| 100 | disabled | 3 | 13.9 | 10.6-16.0 | 4183 | 5814 | 5889 | 20 | 1984 | 45 | 0.48 / 0.70 | 19 | - | - |
| 100 | per_block | 3 | 7.4 | 6.5-8.4 | 8152 | 11598 | 11980 | 41 | 3005 | 646 | 0.96 / 0.54 | 60 | 11.1 | 3.3 |
| 100 | block_type | 3 | 12.4 | 10.9-15.3 | 4649 | 6374 | 6629 | 20 | 2169 | 118 | 0.68 / 0.94 | 18 | 4.8 | 7.6 |
| 100 | per_chunk | 3 | 12.1 | 8.5-13.0 | 4670 | 6452 | 6636 | 21 | 2259 | 103 | 0.65 / 1.01 | 23 | 6.5 | 5.7 |
| 1000 | vanilla | 3 | 23.6 | 5.9-30.0 | 2692 | 2172 | 7361 | 105 | 2710 | 259 | 0.64 / 0.99 | 29 | - | - |
| 1000 | disabled | 3 | 31.2 | 26.2-34.7 | 2028 | 1647 | 7181 | 75 | 2658 | 330 | 0.66 / 0.81 | 32 | - | - |
| 1000 | per_block | 3 | 16.4 | 16.2-23.9 | 3810 | 2673 | 14903 | 161 | 3487 | 1722 | 0.81 / 0.78 | 142 | 13.1 | 2.7 |
| 1000 | block_type | 3 | 19.0 | 18.6-25.4 | 3356 | 2790 | 9379 | 118 | 2687 | 415 | 0.57 / 1.03 | 32 | 6.0 | 6.0 |
| 1000 | per_chunk | 3 | 24.1 | 21.2-26.0 | 2616 | 2129 | 9274 | 94 | 2706 | 361 | 0.61 / 0.84 | 44 | 6.0 | 6.0 |

## 10,000 chunks (1 run each, after the optimization)

| Chunks | Variant | Runs | Chunks/s | Range | Latency mean | median | p95 | CPU s | Peak heap MiB | GC ms | Tick mean/p95 ms | Region MiB | Block pass ms | M blocks/s/thread |
|---|---|--:|--:|--|--:|--:|--:|--:|--:|--:|--|--:|--:|--:|
| 10000 | vanilla | 1 | 51.1 | - | 1249 | 1132 | 1618 | 450 | 3625 | 3839 | 0.84 / 1.12 | 126 | - | - |
| 10000 | disabled | 1 | 43.0 | - | 1479 | 1337 | 2143 | 564 | 3451 | 3940 | 1.17 / 1.34 | 132 | - | - |
| 10000 | per_block | 1 | 24.7 | - | 2571 | 2135 | 4912 | 1522 | 3889 | 29532 | 1.81 / 0.74 | 837 | 9.8 | 3.3 |
| 10000 | block_type | 1 | 39.4 | - | 1624 | 1466 | 2460 | 553 | 3415 | 4131 | 0.69 / 0.69 | 130 | 3.3 | 9.8 |
| 10000 | per_chunk | 1 | 37.2 | - | 1709 | 1550 | 2584 | 627 | 3331 | 4957 | 0.88 / 0.65 | 204 | 4.5 | 7.3 |

## Concurrency (1,000 chunks, 1 run each, after the optimization)

| In flight | Variant | Runs | Chunks/s | Range | Latency mean | median | p95 | CPU s | Peak heap MiB | GC ms | Tick mean/p95 ms | Region MiB | Block pass ms | M blocks/s/thread |
|---|---|--:|--:|--|--:|--:|--:|--:|--:|--:|--|--:|--:|--:|
| 1 | vanilla | 1 | 12.5 | - | 79 | 51 | 152 | 101 | 2746 | 698 | 0.77 / 1.53 | 30 | - | - |
| 1 | per_block | 1 | 6.5 | - | 155 | 147 | 300 | 302 | 3567 | 3599 | 0.70 / 0.96 | 148 | 8.6 | 4.2 |
| 1 | block_type | 1 | 11.3 | - | 88 | 53 | 199 | 112 | 2684 | 616 | 0.81 / 1.64 | 32 | 2.9 | 12.4 |
| 16 | vanilla | 1 | 30.0 | - | 528 | 481 | 908 | 96 | 2692 | 666 | 2.14 / 10.49 | 29 | - | - |
| 16 | per_block | 1 | 17.3 | - | 918 | 814 | 1514 | 199 | 3561 | 2569 | 1.30 / 3.38 | 142 | 10.4 | 3.4 |
| 16 | block_type | 1 | 27.3 | - | 582 | 498 | 886 | 90 | 2753 | 375 | 1.36 / 5.06 | 32 | 3.5 | 10.2 |
| 256 | vanilla | 1 | 38.5 | - | 6364 | 5597 | 10016 | 62 | 2614 | 335 | 0.97 / 0.79 | 29 | - | - |
| 256 | per_block | 1 | 23.7 | - | 10113 | 7492 | 21060 | 116 | 3669 | 1753 | 1.40 / 0.95 | 142 | 8.2 | 4.4 |
| 256 | block_type | 1 | 32.8 | - | 7459 | 6307 | 12426 | 64 | 2667 | 318 | 0.80 / 0.78 | 32 | 3.1 | 11.6 |

## Profiling and optimization

A JDK Flight Recorder profile of a `per_block` run showed the mod's pass in about
8% of execution samples. Within the pass:

- 28% were registry lookups of block ids while reading;
- 18% were removing queued shape updates, one linear search per replaced block.

The change caches ids in a small table and removes queued updates once per
section. Verified with the profiler on alternating builds:

| Run | Samples in the pass | In list removal | In registry lookup | Block pass ms |
|---|--:|--:|--:|--:|
| before | 462 (8.77%) | 15 | 149 | 9.01 |
| after | 464 (7.31%) | 0 | 1 | 9.13 |
| after | 452 (7.57%) | 0 | 1 | 8.30 |
| before | 485 (8.26%) | 42 | 148 | 8.83 |

**No speed improvement is claimed.** The two targeted hot spots disappeared from
the profile, but the pass's absolute sample count and its time per chunk barely
moved in those four runs. In the A/B timing runs below, the new build had the
lower block pass time in 6 of 8 pairs (medians 14% lower for `per_block`, 12% for
`block_type`). With pairs that disagree and a machine whose speed varied almost
twofold, that is suggestive, not established.

| Mode | Pair | Order | Before: ms/chunk | After: ms/chunk | Before: chunks/s | After: chunks/s |
|---|--:|---|--:|--:|--:|--:|
| per_block | 1 | before first | 14.35 | 11.44 | 15.7 | 18.9 |
| per_block | 2 | after first | 10.92 | 7.91 | 19.7 | 24.3 |
| per_block | 3 | before first | 8.56 | 8.19 | 23.5 | 24.3 |
| per_block | 4 | after first | 7.68 | 8.51 | 24.9 | 23.7 |
| per_block | median | before | 9.74 ms | | 21.6 chunks/s | |
| per_block | median | after | 8.35 ms | | 24.0 chunks/s | |
| block_type | 1 | before first | 5.09 | 3.15 | 22.6 | 33.2 |
| block_type | 2 | after first | 3.21 | 3.38 | 33.3 | 30.7 |
| block_type | 3 | before first | 3.34 | 2.99 | 32.2 | 34.5 |
| block_type | 4 | after first | 3.71 | 3.08 | 29.6 | 33.4 |
| block_type | median | before | 3.52 ms | | 30.9 chunks/s | |
| block_type | median | after | 3.11 ms | | 33.3 chunks/s | |

These A/B runs are in `test-results/bench-optimization.json`; the profiler runs
above were not saved as files in the repository.

## Three players generating at once (multiplayer)

`integration.py <version> multiplayer` ends with a load test: three bots on a
dedicated server, view distance 10, teleporting into new terrain every 2.5 s for
about a minute, with and without the mod. Chunks delivered to the clients per
second, from `test-results/multiplayer-<version>.json` (one run each, the machine
was shared, so treat as a range):

| Version | Vanilla | Mod, default | Mod, no containers |
|---|--:|--:|--:|
| 1.21.11 | 54.8 | 13.5 | 10.2 |
| 26.3 | 46.0 | 28.6 | 29.9 |

Earlier 1.21.11 runs gave 3 to 6 chunks/s with the mod against about 20 for
vanilla. Under this flood the mod delivers roughly a quarter to two thirds of the
vanilla rate, which fits the per-block cost above. Containers made no clear
difference. Server tick time stayed under 100 ms in the final runs and nobody
was disconnected. Normal walking asks for far fewer chunks than this test, but
fast flight (elytra) with several players can outrun the mod.
