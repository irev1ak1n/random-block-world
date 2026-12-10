package dev.blockshuffle.rbw.core;

import java.math.BigInteger;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PropertyTest {
    @Provide
    Arbitrary<Integer> anyInt() {
        return Arbitraries.integers();
    }

    @Property
    void boundedStaysInRange(@ForAll long hash, @ForAll @IntRange(min = 1, max = 1_000_000) int bound) {
        int value = Hashing.bounded(hash, bound);
        assertTrue(value >= 0 && value < bound);
    }

    @Property
    void choicesAlwaysComeFromThePoolAndRepeat(@ForAll long worldSeed, @ForAll("anyInt") int x,
                                               @ForAll("anyInt") int y, @ForAll("anyInt") int z,
                                               @ForAll RandomMode mode) {
        DimensionSettings s = Fixtures.settings().mode(mode).build();
        DimensionPlan plan = DimensionPlan.compile(Fixtures.CATALOG, s, worldSeed, "minecraft:overworld");
        int choice = plan.choose(Fixtures.STONE, x, y, z);
        assertTrue(plan.pool().probabilityOf(choice) > 0);
        assertEquals(choice, plan.choose(Fixtures.STONE, x, y, z));
    }

    @Property
    void aliasTableReturnsOnlyItsValues(@ForAll @Size(min = 1, max = 40) List<@DoubleRange(min = 0.01, max = 1000) Double> weights,
                                        @ForAll long hash) {
        int[] values = new int[weights.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = 100 + i;
        }
        WeightedTable table = new WeightedTable(values, weights.stream().mapToDouble(Double::doubleValue).toArray());
        int sampled = table.sample(hash);
        assertTrue(sampled >= 100 && sampled < 100 + values.length);
        double total = 0;
        for (int value : values) {
            total += table.probabilityOf(value);
        }
        assertEquals(1.0, total, 1e-9);
    }

    @Property(tries = 50)
    void aliasTableFrequenciesMatchWeights(@ForAll @Size(min = 2, max = 8) List<@DoubleRange(min = 0.5, max = 20) Double> weights) {
        int[] values = new int[weights.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = i;
        }
        WeightedTable table = new WeightedTable(values, weights.stream().mapToDouble(Double::doubleValue).toArray());
        int samples = 100_000;
        int[] counts = new int[values.length];
        for (int i = 0; i < samples; i++) {
            counts[table.sample(Hashing.mix(i * 0x9E3779B97F4A7C15L))]++;
        }
        for (int value : values) {
            assertEquals(table.probabilityOf(value), counts[value] / (double) samples, 0.01);
        }
    }

    @Property
    void boundedMatchesTheExactUnsignedProduct(@ForAll long hash, @ForAll @IntRange(min = 1) int bound) {
        BigInteger unsigned = BigInteger.valueOf(hash).add(hash < 0 ? BigInteger.ONE.shiftLeft(64) : BigInteger.ZERO);
        assertEquals(unsigned.multiply(BigInteger.valueOf(bound)).shiftRight(64).intValueExact(),
                Hashing.bounded(hash, bound));
    }
}
