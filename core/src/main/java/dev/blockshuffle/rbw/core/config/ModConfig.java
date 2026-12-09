package dev.blockshuffle.rbw.core.config;

import dev.blockshuffle.rbw.core.DimensionSettings;
import dev.blockshuffle.rbw.core.Preset;

import java.util.Map;
import java.util.Set;

/** Immutable; a reload replaces it as a whole. */
public record ModConfig(
        boolean enabled,
        boolean debugLogging,
        int commandPermissionLevel,
        boolean customDimensions,
        DimensionSettings defaults,
        Map<String, DimensionSettings> dimensions) {

    public static final Set<String> VANILLA_DIMENSIONS =
            Set.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end");

    public ModConfig {
        dimensions = Map.copyOf(dimensions);
    }

    /** Fallback when no valid configuration exists; randomizes nothing. */
    public static ModConfig disabled() {
        return new ModConfig(false, false, 2, false, DimensionSettings.of(Preset.BALANCED_CHAOS), Map.of());
    }

    /** Returns null if the dimension is not randomized. */
    public DimensionSettings activeSettings(String dimension) {
        if (!enabled) {
            return null;
        }
        DimensionSettings settings = dimensions.get(dimension);
        if (settings == null && (customDimensions || VANILLA_DIMENSIONS.contains(dimension))) {
            settings = defaults;
        }
        return settings == null || !settings.enabled() ? null : settings;
    }
}
