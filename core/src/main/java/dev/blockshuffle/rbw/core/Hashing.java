package dev.blockshuffle.rbw.core;

/** Results depend only on inputs, so generation is independent of chunk scheduling. */
public final class Hashing {
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;
    private static final long FNV_OFFSET = 0xCBF29CE484222325L;
    private static final long FNV_PRIME = 0x100000001B3L;

    private Hashing() {
    }

    /** SplitMix64 finalizer. */
    public static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static long combine(long state, long value) {
        return mix(state + GOLDEN + mix(value + GOLDEN));
    }

    public static long position(long seed, int x, int y, int z) {
        return combine(combine(combine(seed, x), y), z);
    }

    /** FNV-1a, stable across JVMs. */
    public static long string(String text) {
        long hash = FNV_OFFSET;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            hash = (hash ^ (c & 0xFF)) * FNV_PRIME;
            hash = (hash ^ (c >>> 8)) * FNV_PRIME;
        }
        return mix(hash);
    }

    /** Range [0, bound). */
    public static int bounded(long hash, int bound) {
        // Math.unsignedMultiplyHigh needs Java 18, and Minecraft 1.20 runs on 17.
        return (int) (Math.multiplyHigh(hash, bound) + ((hash >> 63) & bound));
    }

    /** Range [0, 1). */
    public static double unit(long hash) {
        return (hash >>> 11) * 0x1.0p-53;
    }
}
