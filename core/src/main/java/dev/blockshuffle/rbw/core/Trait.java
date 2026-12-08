package dev.blockshuffle.rbw.core;

import java.util.Optional;

/** Behavioural properties of a block, derived from the registry at server start. */
public enum Trait {
    AIR("air"),
    FLUID("fluids"),
    FALLING("falling"),
    SUPPORT_DEPENDENT("supportDependent"),
    MULTIBLOCK("multiblock"),
    REDSTONE("redstone"),
    BLOCK_ENTITY("blockEntities"),
    TECHNICAL("technical"),
    UNBREAKABLE("unbreakable"),
    LIGHT_EMITTING("lightEmitting"),
    PLANT("plants"),
    NON_FULL("nonFull"),
    HAZARD("hazards"),
    TICKING("ticking"),
    POINT_OF_INTEREST("pointsOfInterest");

    private final String key;

    Trait(String key) {
        this.key = key;
    }

    /** Name used in the configuration file. */
    public String key() {
        return key;
    }

    public static Optional<Trait> byKey(String key) {
        for (Trait trait : values()) {
            if (trait.key.equals(key)) {
                return Optional.of(trait);
            }
        }
        return Optional.empty();
    }
}
