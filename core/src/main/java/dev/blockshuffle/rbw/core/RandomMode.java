package dev.blockshuffle.rbw.core;

import java.util.Locale;
import java.util.Optional;

public enum RandomMode {
    /** Every position draws uniformly and independently. Weights only decide whether a block is excluded. */
    PER_BLOCK,
    /** Every position draws independently using the configured weights. */
    WEIGHTED,
    /** Each original block type maps to one replacement per dimension. */
    BLOCK_TYPE,
    /** Each original block type maps to one replacement per chunk. */
    PER_CHUNK;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<RandomMode> byId(String id) {
        for (RandomMode mode : values()) {
            if (mode.id().equals(id)) {
                return Optional.of(mode);
            }
        }
        return Optional.empty();
    }
}
