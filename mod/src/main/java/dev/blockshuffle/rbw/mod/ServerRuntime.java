package dev.blockshuffle.rbw.mod;

import dev.blockshuffle.rbw.core.DimensionPlan;
import dev.blockshuffle.rbw.core.DimensionSettings;
import dev.blockshuffle.rbw.core.Stats;
import dev.blockshuffle.rbw.core.config.ConfigStore;
import net.minecraft.server.level.ServerLevel;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * State belonging to one running server. Configuration and compiled plans live
 * in an immutable generation that is swapped atomically, so a chunk worker sees
 * either the old rules or the new ones and never a mixture.
 */
public final class ServerRuntime {
    private final Stats stats = new Stats();
    private volatile Generation generation;

    ServerRuntime(ConfigStore.Loaded loaded) {
        this.generation = new Generation(loaded, BlockCatalog.snapshot());
    }

    /** One consistent set of configuration, registry snapshot and plans. */
    public static final class Generation {
        private final ConfigStore.Loaded loaded;
        private final BlockCatalog catalog;
        private final ConcurrentHashMap<String, Optional<Plan>> plans = new ConcurrentHashMap<>();

        private Generation(ConfigStore.Loaded loaded, BlockCatalog catalog) {
            this.loaded = loaded;
            this.catalog = catalog;
        }

        public ConfigStore.Loaded loaded() {
            return loaded;
        }

        public BlockCatalog catalog() {
            return catalog;
        }

        /** The plan for a level, or empty if the dimension is not randomized. */
        public Optional<Plan> plan(ServerLevel level) {
            String dimension = Compat.dimensionId(level);
            return plans.computeIfAbsent(dimension, id -> compile(id, level.getSeed()));
        }

        private Optional<Plan> compile(String dimension, long worldSeed) {
            DimensionSettings settings = loaded.config().activeSettings(dimension);
            if (settings == null) {
                return Optional.empty();
            }
            try {
                return Optional.of(new Plan(DimensionPlan.compile(catalog.infos(), settings, worldSeed, dimension),
                        null));
            } catch (DimensionPlan.EmptyPoolException e) {
                RandomBlockWorld.LOGGER.error("{}; this dimension will not be randomized", e.getMessage());
                return Optional.of(new Plan(null, e.getMessage()));
            }
        }
    }

    /** @param rules null if the settings could not be compiled, in which case {@code problem} says why */
    public record Plan(DimensionPlan rules, String problem) {
    }

    public Generation generation() {
        return generation;
    }

    public Stats stats() {
        return stats;
    }

    synchronized void apply(ConfigStore.Loaded loaded) {
        generation = new Generation(loaded, generation.catalog);
    }

    /** Rebuilds the registry snapshot after data packs changed tags. */
    synchronized void refreshCatalog() {
        generation = new Generation(generation.loaded, BlockCatalog.snapshot());
    }
}
