package dev.blockshuffle.rbw.core;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Fully resolved, immutable settings for one dimension.
 *
 * @param intensity percentage of eligible blocks that are replaced, 0 to 100
 * @param weights   selector to weight, in configuration order
 */
public record DimensionSettings(
        boolean enabled,
        RandomMode mode,
        double intensity,
        String seed,
        Preset preset,
        List<String> whitelist,
        List<String> blacklist,
        List<String> protectedBlocks,
        List<String> protectedStructures,
        Map<String, Double> weights,
        Map<Trait, Double> traitWeights,
        Set<Trait> keptTraits,
        Set<Trait> poolTraits,
        int maxExpensivePerChunk,
        boolean randomizeOrientation) {

    public DimensionSettings {
        whitelist = List.copyOf(whitelist);
        blacklist = List.copyOf(blacklist);
        protectedBlocks = List.copyOf(protectedBlocks);
        protectedStructures = List.copyOf(protectedStructures);
        weights = Collections.unmodifiableMap(new LinkedHashMap<>(weights));
        EnumMap<Trait, Double> traitCopy = new EnumMap<>(Trait.class);
        traitCopy.putAll(traitWeights);
        traitWeights = Collections.unmodifiableMap(traitCopy);
        keptTraits = Collections.unmodifiableSet(copyOf(keptTraits));
        poolTraits = Collections.unmodifiableSet(copyOf(poolTraits));
    }

    private static EnumSet<Trait> copyOf(Set<Trait> traits) {
        EnumSet<Trait> copy = EnumSet.noneOf(Trait.class);
        copy.addAll(traits);
        return copy;
    }

    public static DimensionSettings of(Preset preset) {
        return new DimensionSettings(true, RandomMode.PER_BLOCK, 100, "", preset, List.of(), List.of(),
                preset.protectedBlocks(), preset.protectedStructures(), Map.of(), Map.of(),
                preset.keptTraits(), preset.poolTraits(), preset.maxExpensivePerChunk(), true);
    }

    /** Short stable identifier of everything that influences generated terrain. */
    public String fingerprint() {
        String canonical = enabled + "|" + mode + "|" + intensity + "|" + seed + "|" + whitelist + "|" + blacklist
                + "|" + protectedBlocks + "|" + protectedStructures + "|" + weights + "|"
                + new TreeMap<>(traitWeights) + "|" + keptTraits + "|" + poolTraits + "|" + maxExpensivePerChunk
                + "|" + randomizeOrientation;
        return String.format("%016x", Hashing.string(canonical));
    }
}
