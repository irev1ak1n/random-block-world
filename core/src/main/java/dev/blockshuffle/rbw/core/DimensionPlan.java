package dev.blockshuffle.rbw.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Immutable and array-backed so chunk workers can share it without locking. */
public final class DimensionPlan {
    private static final long INTENSITY_SALT = Hashing.string("rbw:intensity");
    private static final long CHOICE_SALT = Hashing.string("rbw:choice");
    private static final long VARIANT_SALT = Hashing.string("rbw:variant");
    private static final long CONTAINER_SALT = Hashing.string("rbw:container");
    private static final int SCALE = 1_000_000;
    private static final List<Trait> NEVER_IN_POOL = List.of(
            Trait.TECHNICAL, Trait.MULTIBLOCK, Trait.SUPPORT_DEPENDENT, Trait.POINT_OF_INTEREST);

    private final DimensionSettings settings;
    private final boolean[] replaceable;
    private final boolean[] supportDependent;
    private final boolean[] expensive;
    private final boolean[] container;
    private final long[] idHash;
    private final int[] typeMapping;
    private final WeightedTable pool;
    private final WeightedTable inertPool;
    private final long choiceSeed;
    private final long intensitySeed;
    private final long variantSeed;
    private final int intensityThreshold;
    private final String fingerprint;

    private DimensionPlan(DimensionSettings settings, long seed, List<BlockInfo> catalog, WeightedTable pool,
                          WeightedTable inertPool) {
        this.settings = settings;
        this.pool = pool;
        this.inertPool = inertPool;
        this.choiceSeed = Hashing.combine(seed, CHOICE_SALT);
        this.intensitySeed = Hashing.combine(seed, INTENSITY_SALT);
        this.variantSeed = Hashing.combine(seed, VARIANT_SALT);
        this.intensityThreshold = (int) Math.round(settings.intensity() / 100.0 * SCALE);
        this.fingerprint = settings.fingerprint();

        int n = catalog.size();
        replaceable = new boolean[n];
        supportDependent = new boolean[n];
        expensive = new boolean[n];
        container = new boolean[n];
        idHash = new long[n];
        for (int i = 0; i < n; i++) {
            BlockInfo block = catalog.get(i);
            replaceable[i] = isReplaceable(block, settings);
            supportDependent[i] = block.has(Trait.SUPPORT_DEPENDENT);
            expensive[i] = isExpensive(block);
            container[i] = block.has(Trait.CONTAINER);
            idHash[i] = Hashing.string(block.id());
        }
        if (settings.mode() == RandomMode.BLOCK_TYPE) {
            typeMapping = new int[n];
            for (int i = 0; i < n; i++) {
                typeMapping[i] = pool.sample(Hashing.combine(choiceSeed, idHash[i]));
            }
        } else {
            typeMapping = null;
        }
    }

    /** A catalog index is the runtime id; throws {@link EmptyPoolException} if nothing is eligible. */
    public static DimensionPlan compile(List<BlockInfo> catalog, DimensionSettings settings, long worldSeed,
                                        String dimension) {
        record Entry(int index, String id, double weight, boolean expensive) {
        }
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < catalog.size(); i++) {
            BlockInfo block = catalog.get(i);
            if (!isPoolEligible(block, settings)) {
                continue;
            }
            double weight = weightOf(block, settings);
            if (weight <= 0) {
                continue;
            }
            if (settings.mode() == RandomMode.PER_BLOCK) {
                weight = 1.0;
            }
            entries.add(new Entry(i, block.id(), weight, isExpensive(block)));
        }
        if (entries.isEmpty()) {
            throw new EmptyPoolException("no block is eligible as a replacement in " + dimension);
        }
        // Sorting by id keeps results independent of registry numbering.
        entries.sort(Comparator.comparing(Entry::id));

        WeightedTable pool = new WeightedTable(
                entries.stream().mapToInt(Entry::index).toArray(),
                entries.stream().mapToDouble(Entry::weight).toArray());
        List<Entry> inert = entries.stream().filter(e -> !e.expensive()).toList();
        WeightedTable inertPool = inert.isEmpty() ? null : new WeightedTable(
                inert.stream().mapToInt(Entry::index).toArray(),
                inert.stream().mapToDouble(Entry::weight).toArray());

        return new DimensionPlan(settings, deriveSeed(worldSeed, settings.seed(), dimension), catalog, pool,
                inertPool);
    }

    public static long deriveSeed(long worldSeed, String configuredSeed, String dimension) {
        return Hashing.combine(Hashing.combine(Hashing.mix(worldSeed), Hashing.string(configuredSeed)),
                Hashing.string(dimension));
    }

    public static boolean isReplaceable(BlockInfo block, DimensionSettings settings) {
        return keepReason(block, settings) == null;
    }

    /** Returns null if the block may be replaced. */
    public static String keepReason(BlockInfo block, DimensionSettings settings) {
        // Replacing these would leave vanilla's point-of-interest index stale.
        if (block.has(Trait.POINT_OF_INTEREST)) {
            return "point of interest block";
        }
        for (String selector : settings.protectedBlocks()) {
            if (block.matches(selector)) {
                return "protected by rule " + selector;
            }
        }
        for (Trait trait : settings.keptTraits()) {
            if (block.has(trait)) {
                return "category '" + trait.key() + "' is not replaced";
            }
        }
        return null;
    }

    public static boolean isPoolEligible(BlockInfo block, DimensionSettings settings) {
        return poolRejection(block, settings) == null;
    }

    /** Returns null if the block may appear. */
    public static String poolRejection(BlockInfo block, DimensionSettings settings) {
        // No setting makes these safe at arbitrary positions.
        for (Trait trait : NEVER_IN_POOL) {
            if (block.has(trait)) {
                return "category '" + trait.key() + "' can never be a replacement";
            }
        }
        if (settings.preset() != Preset.CUSTOM) {
            for (String selector : Preset.NEVER_REPLACEMENT) {
                if (block.matches(selector)) {
                    return "never a replacement outside the custom preset";
                }
            }
        }
        for (String selector : settings.blacklist()) {
            if (block.matches(selector)) {
                return "blacklisted by " + selector;
            }
        }
        if (!settings.whitelist().isEmpty()) {
            // A whitelist replaces the category filter instead of adding to it.
            for (String selector : settings.whitelist()) {
                if (block.matches(selector)) {
                    return null;
                }
            }
            return "not in the whitelist";
        }
        boolean container = block.has(Trait.CONTAINER);
        for (Trait trait : block.traits()) {
            // A container is judged by its own category, not by its block entity or odd shape.
            if (container && (trait == Trait.BLOCK_ENTITY || trait == Trait.NON_FULL)) {
                continue;
            }
            if (trait != Trait.PLANT && !settings.poolTraits().contains(trait)) {
                return "category '" + trait.key() + "' is not allowed in the pool";
            }
        }
        return null;
    }

    /** Exact ids win over tags; category weights multiply the result. */
    public static double weightOf(BlockInfo block, DimensionSettings settings) {
        Double weight = settings.weights().get(block.id());
        if (weight == null) {
            for (var entry : settings.weights().entrySet()) {
                if (entry.getKey().startsWith("#") && block.matches(entry.getKey())) {
                    weight = entry.getValue();
                    break;
                }
            }
        }
        double result = weight == null ? 1.0 : weight;
        for (var entry : settings.traitWeights().entrySet()) {
            if (block.has(entry.getKey())) {
                result *= entry.getValue();
            }
        }
        return result;
    }

    private static boolean isExpensive(BlockInfo block) {
        return block.has(Trait.LIGHT_EMITTING) || block.has(Trait.TICKING) || block.has(Trait.BLOCK_ENTITY)
                || block.has(Trait.REDSTONE) || block.has(Trait.FALLING) || block.has(Trait.FLUID);
    }

    public DimensionSettings settings() {
        return settings;
    }

    public String fingerprint() {
        return fingerprint;
    }

    public WeightedTable pool() {
        return pool;
    }

    public boolean isReplaceable(int block) {
        return replaceable[block];
    }

    public boolean isContainer(int block) {
        return container[block];
    }

    public boolean isSupportDependent(int block) {
        return supportDependent[block];
    }

    public boolean isExpensive(int block) {
        return expensive[block];
    }

    public boolean selects(int x, int y, int z) {
        return intensityThreshold >= SCALE
                || Hashing.bounded(Hashing.position(intensitySeed, x, y, z), SCALE) < intensityThreshold;
    }

    public int choose(int original, int x, int y, int z) {
        return switch (settings.mode()) {
            case PER_BLOCK, WEIGHTED -> pool.sample(Hashing.position(choiceSeed, x, y, z));
            case BLOCK_TYPE -> typeMapping[original];
            case PER_CHUNK -> pool.sample(
                    Hashing.combine(Hashing.position(choiceSeed, x >> 4, 0, z >> 4), idHash[original]));
        };
    }

    /** Used once the expensive-block budget is spent; -1 if there is no fallback. */
    public int chooseInert(int x, int y, int z) {
        if (inertPool == null) {
            return -1;
        }
        return inertPool.sample(Hashing.position(choiceSeed, x, y, z));
    }

    /** Only one position in four may take a random container, so the per-chunk cap rarely decides. */
    public boolean containerSpot(int x, int y, int z) {
        return (Hashing.position(Hashing.combine(variantSeed, CONTAINER_SALT), x, y, z) & 3) == 0;
    }

    public long variantHash(int x, int y, int z) {
        return Hashing.position(variantSeed, x, y, z);
    }

    public static final class EmptyPoolException extends RuntimeException {
        EmptyPoolException(String message) {
            super(message);
        }
    }
}
