package dev.blockshuffle.rbw.core;

import java.util.Locale;
import java.util.Optional;

public enum RandomMode {
    /** Uniform; weights only decide whether a block is excluded. */
    PER_BLOCK,
    WEIGHTED,
    /** One replacement per original block type in each dimension. */
    BLOCK_TYPE,
    /** One replacement per original block type in each chunk. */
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
