package dev.blockshuffle.rbw.core;

import java.util.concurrent.atomic.LongAdder;

/** Contention-free counters updated by chunk workers. */
public final class Stats {
    private final LongAdder chunks = new LongAdder();
    private final LongAdder examined = new LongAdder();
    private final LongAdder replaced = new LongAdder();
    private final LongAdder keptByStructure = new LongAdder();
    private final LongAdder budgetFallbacks = new LongAdder();
    private final LongAdder skipped = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final LongAdder nanos = new LongAdder();

    public void record(ChunkRandomizer.Result result, long elapsedNanos) {
        chunks.increment();
        examined.add(result.examined());
        replaced.add(result.replaced());
        keptByStructure.add(result.keptByStructure());
        budgetFallbacks.add(result.budgetFallbacks());
        nanos.add(elapsedNanos);
    }

    public void recordSkipped() {
        skipped.increment();
    }

    public void recordFailure() {
        failures.increment();
    }

    public Snapshot snapshot() {
        return new Snapshot(chunks.sum(), examined.sum(), replaced.sum(), keptByStructure.sum(),
                budgetFallbacks.sum(), skipped.sum(), failures.sum(), nanos.sum());
    }

    public record Snapshot(long chunks, long examined, long replaced, long keptByStructure, long budgetFallbacks,
                           long skipped, long failures, long nanos) {
        public double averageMillisPerChunk() {
            return chunks == 0 ? 0 : nanos / 1e6 / chunks;
        }
    }
}
