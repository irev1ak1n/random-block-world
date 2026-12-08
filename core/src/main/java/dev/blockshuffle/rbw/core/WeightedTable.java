package dev.blockshuffle.rbw.core;

/** Immutable O(1) weighted sampling over integer values (Walker/Vose alias method). */
public final class WeightedTable {
    private final int[] values;
    private final double[] threshold;
    private final int[] alias;
    private final double[] probability;

    public WeightedTable(int[] values, double[] weights) {
        if (values.length == 0 || values.length != weights.length) {
            throw new IllegalArgumentException("table needs matching, non-empty values and weights");
        }
        int n = values.length;
        double total = 0;
        for (double w : weights) {
            if (!(w > 0) || Double.isInfinite(w)) {
                throw new IllegalArgumentException("weights must be positive and finite: " + w);
            }
            total += w;
        }
        this.values = values.clone();
        this.threshold = new double[n];
        this.alias = new int[n];
        this.probability = new double[n];

        double[] scaled = new double[n];
        int[] small = new int[n];
        int[] large = new int[n];
        int smallCount = 0;
        int largeCount = 0;
        for (int i = 0; i < n; i++) {
            probability[i] = weights[i] / total;
            scaled[i] = probability[i] * n;
            if (scaled[i] < 1.0) {
                small[smallCount++] = i;
            } else {
                large[largeCount++] = i;
            }
        }
        while (smallCount > 0 && largeCount > 0) {
            int s = small[--smallCount];
            int l = large[--largeCount];
            threshold[s] = scaled[s];
            alias[s] = l;
            scaled[l] = scaled[l] + scaled[s] - 1.0;
            if (scaled[l] < 1.0) {
                small[smallCount++] = l;
            } else {
                large[largeCount++] = l;
            }
        }
        while (largeCount > 0) {
            threshold[large[--largeCount]] = 1.0;
        }
        while (smallCount > 0) {
            threshold[small[--smallCount]] = 1.0;
        }
    }

    public int sample(long hash) {
        int column = Hashing.bounded(hash, values.length);
        return Hashing.unit(Hashing.mix(hash)) < threshold[column] ? values[column] : values[alias[column]];
    }

    public int size() {
        return values.length;
    }

    public int[] values() {
        return values.clone();
    }

    /** Configured probability of the entry holding {@code value}, or 0. */
    public double probabilityOf(int value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == value) {
                return probability[i];
            }
        }
        return 0;
    }
}
