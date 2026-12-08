package dev.blockshuffle.rbw.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Protection presets. A preset supplies the starting rules; explicit settings in
 * the configuration file add to or override them.
 */
public enum Preset {
    PROGRESSION_SAFE,
    BALANCED_CHAOS,
    EXTREME_CHAOS,
    CUSTOM;

    /** Blocks whose loss would break portals, dungeons or the world floor. */
    public static final List<String> ESSENTIAL_BLOCKS = List.of(
            "minecraft:end_portal_frame", "minecraft:end_portal", "minecraft:end_gateway",
            "minecraft:nether_portal", "minecraft:spawner", "minecraft:trial_spawner",
            "minecraft:vault", "minecraft:bedrock");

    private static final List<String> CORE_STRUCTURES = List.of(
            "minecraft:stronghold", "minecraft:fortress", "minecraft:bastion_remnant", "minecraft:end_city");

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<Preset> byId(String id) {
        for (Preset preset : values()) {
            if (preset.id().equals(id)) {
                return Optional.of(preset);
            }
        }
        return Optional.empty();
    }

    public List<String> protectedBlocks() {
        if (this == CUSTOM) {
            return List.of();
        }
        List<String> blocks = new ArrayList<>(ESSENTIAL_BLOCKS);
        if (this == PROGRESSION_SAFE) {
            // Keeps wood and the early-game ore chain where vanilla put them.
            blocks.addAll(List.of("#minecraft:logs", "#minecraft:coal_ores", "#minecraft:iron_ores",
                    "#minecraft:diamond_ores", "minecraft:obsidian", "minecraft:gravel"));
        }
        return List.copyOf(blocks);
    }

    public List<String> protectedStructures() {
        return switch (this) {
            case PROGRESSION_SAFE -> {
                List<String> structures = new ArrayList<>(CORE_STRUCTURES);
                structures.addAll(List.of("minecraft:trial_chambers", "#minecraft:village",
                        "#minecraft:ruined_portal"));
                yield List.copyOf(structures);
            }
            case BALANCED_CHAOS -> CORE_STRUCTURES;
            case EXTREME_CHAOS, CUSTOM -> List.of();
        };
    }

    /** Traits of existing blocks that stay untouched. */
    public Set<Trait> keptTraits() {
        return switch (this) {
            case EXTREME_CHAOS -> EnumSet.of(Trait.AIR);
            case PROGRESSION_SAFE, BALANCED_CHAOS, CUSTOM ->
                    EnumSet.of(Trait.AIR, Trait.FLUID, Trait.BLOCK_ENTITY, Trait.TECHNICAL);
        };
    }

    /** Traits a block may have and still appear as a replacement. */
    public Set<Trait> poolTraits() {
        return switch (this) {
            case PROGRESSION_SAFE -> EnumSet.of(Trait.TICKING);
            case BALANCED_CHAOS, CUSTOM -> EnumSet.of(Trait.TICKING, Trait.LIGHT_EMITTING);
            case EXTREME_CHAOS -> EnumSet.of(Trait.TICKING, Trait.LIGHT_EMITTING, Trait.FALLING, Trait.REDSTONE,
                    Trait.HAZARD, Trait.NON_FULL, Trait.BLOCK_ENTITY, Trait.UNBREAKABLE);
        };
    }

    /** Cap on light-emitting, ticking, falling, redstone, fluid and block-entity replacements; -1 is unlimited. */
    public int maxExpensivePerChunk() {
        return switch (this) {
            case PROGRESSION_SAFE -> 1024;
            case BALANCED_CHAOS, CUSTOM -> 4096;
            case EXTREME_CHAOS -> 16384;
        };
    }
}
