package dev.blockshuffle.rbw.mod;

import net.minecraft.world.flag.FeatureFlagSet;
import dev.blockshuffle.rbw.core.DimensionPlan;
import dev.blockshuffle.rbw.core.DimensionSettings;
import dev.blockshuffle.rbw.core.Stats;
import dev.blockshuffle.rbw.core.config.ConfigStore;
import net.minecraft.server.level.ServerLevel;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Rules are swapped atomically, so a chunk worker never sees a mix of old and new. */
public final class ServerRuntime {
    private final Stats stats = new Stats();
    private final FeatureFlagSet features;
    private volatile Generation generation;

    ServerRuntime(ConfigStore.Loaded loaded, FeatureFlagSet features) {
        this.features = features;
        this.generation = new Generation(loaded, BlockCatalog.snapshot(features));
    }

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

        /** Empty if the dimension is not randomized. */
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

    /** {@code rules} is null if compiling failed, and {@code problem} says why. */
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

    // Data pack reloads can change tags.
    synchronized void refreshCatalog() {
        generation = new Generation(generation.loaded, BlockCatalog.snapshot(features));
    }
}
