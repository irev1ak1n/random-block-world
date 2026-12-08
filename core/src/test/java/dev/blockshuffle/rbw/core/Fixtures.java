package dev.blockshuffle.rbw.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** A small synthetic block catalog and an in-memory chunk. */
final class Fixtures {
    static final List<BlockInfo> CATALOG = List.of(
            block("air", Set.of(), Trait.AIR),                                   // 0
            block("stone", Set.of("minecraft:base_stone_overworld")),            // 1
            block("dirt", Set.of("minecraft:dirt")),                             // 2
            block("oak_log", Set.of("minecraft:logs")),                          // 3
            block("diamond_block", Set.of()),                                    // 4
            block("gold_block", Set.of()),                                       // 5
            block("glowstone", Set.of(), Trait.LIGHT_EMITTING),                  // 6
            block("water", Set.of(), Trait.FLUID),                               // 7
            block("sand", Set.of(), Trait.FALLING),                              // 8
            block("spawner", Set.of(), Trait.BLOCK_ENTITY, Trait.TECHNICAL),     // 9
            block("bedrock", Set.of(), Trait.UNBREAKABLE),                       // 10
            block("poppy", Set.of(), Trait.PLANT, Trait.NON_FULL, Trait.SUPPORT_DEPENDENT), // 11
            block("oak_door", Set.of(), Trait.MULTIBLOCK, Trait.NON_FULL),       // 12
            block("lectern", Set.of(), Trait.BLOCK_ENTITY, Trait.POINT_OF_INTEREST), // 13
            block("end_portal_frame", Set.of(), Trait.TECHNICAL, Trait.UNBREAKABLE), // 14
            block("tnt", Set.of(), Trait.HAZARD),                                // 15
            block("barrier", Set.of(), Trait.TECHNICAL, Trait.UNBREAKABLE));     // 16

    static final int AIR = 0;
    static final int STONE = 1;
    static final int DIRT = 2;
    static final int LOG = 3;
    static final int GLOWSTONE = 6;
    static final int WATER = 7;
    static final int SPAWNER = 9;
    static final int BEDROCK = 10;
    static final int POPPY = 11;
    static final int DOOR = 12;
    static final int LECTERN = 13;

    private Fixtures() {
    }

    private static BlockInfo block(String name, Set<String> tags, Trait... traits) {
        EnumSet<Trait> set = EnumSet.noneOf(Trait.class);
        set.addAll(Arrays.asList(traits));
        return new BlockInfo("minecraft:" + name, set, tags);
    }

    static int index(String name) {
        for (int i = 0; i < CATALOG.size(); i++) {
            if (CATALOG.get(i).id().equals("minecraft:" + name)) {
                return i;
            }
        }
        throw new IllegalArgumentException(name);
    }

    static Settings settings() {
        return new Settings(DimensionSettings.of(Preset.BALANCED_CHAOS));
    }

    static DimensionPlan plan(DimensionSettings settings) {
        return DimensionPlan.compile(CATALOG, settings, 42L, "minecraft:overworld");
    }

    /** Copy-with builder for the settings record. */
    static final class Settings {
        private DimensionSettings s;

        Settings(DimensionSettings s) {
            this.s = s;
        }

        DimensionSettings build() {
            return s;
        }

        Settings mode(RandomMode mode) {
            s = copy(mode, s.intensity(), s.seed(), s.whitelist(), s.blacklist(), s.weights(), s.maxExpensivePerChunk());
            return this;
        }

        Settings intensity(double intensity) {
            s = copy(s.mode(), intensity, s.seed(), s.whitelist(), s.blacklist(), s.weights(), s.maxExpensivePerChunk());
            return this;
        }

        Settings seed(String seed) {
            s = copy(s.mode(), s.intensity(), seed, s.whitelist(), s.blacklist(), s.weights(), s.maxExpensivePerChunk());
            return this;
        }

        Settings whitelist(String... ids) {
            s = copy(s.mode(), s.intensity(), s.seed(), List.of(ids), s.blacklist(), s.weights(),
                    s.maxExpensivePerChunk());
            return this;
        }

        Settings blacklist(String... ids) {
            s = copy(s.mode(), s.intensity(), s.seed(), s.whitelist(), List.of(ids), s.weights(),
                    s.maxExpensivePerChunk());
            return this;
        }

        Settings weights(java.util.Map<String, Double> weights) {
            s = copy(s.mode(), s.intensity(), s.seed(), s.whitelist(), s.blacklist(), weights,
                    s.maxExpensivePerChunk());
            return this;
        }

        Settings budget(int budget) {
            s = copy(s.mode(), s.intensity(), s.seed(), s.whitelist(), s.blacklist(), s.weights(), budget);
            return this;
        }

        private DimensionSettings copy(RandomMode mode, double intensity, String seed, List<String> whitelist,
                                       List<String> blacklist, java.util.Map<String, Double> weights, int budget) {
            return new DimensionSettings(s.enabled(), mode, intensity, seed, s.preset(), whitelist, blacklist,
                    s.protectedBlocks(), s.protectedStructures(), weights, s.traitWeights(), s.keptTraits(),
                    s.poolTraits(), budget, s.randomizeOrientation());
        }
    }

    /** Sixteen-wide column of blocks held in an array. */
    static final class FakeChunk implements ChunkView {
        final int chunkX;
        final int chunkZ;
        final int minY;
        final int height;
        final int[] blocks;
        final List<Integer> writes = new ArrayList<>();
        final boolean[] upper;

        FakeChunk(int chunkX, int chunkZ, int minY, int height) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.minY = minY;
            this.height = height;
            this.blocks = new int[height * 256];
            this.upper = new boolean[height * 256];
        }

        FakeChunk fill(int block) {
            Arrays.fill(blocks, block);
            return this;
        }

        int at(int x, int y, int z) {
            return (y - minY) * 256 + z * 16 + x;
        }

        void put(int x, int y, int z, int block) {
            blocks[at(x, y, z)] = block;
        }

        @Override
        public int chunkX() {
            return chunkX;
        }

        @Override
        public int chunkZ() {
            return chunkZ;
        }

        @Override
        public int minY() {
            return minY;
        }

        @Override
        public int maxY() {
            return minY + height;
        }

        @Override
        public boolean isSectionEmpty(int bottomY) {
            for (int i = at(0, bottomY, 0); i < at(0, bottomY, 0) + 4096; i++) {
                if (blocks[i] != AIR) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int get(int x, int y, int z) {
            return blocks[at(x, y, z)];
        }

        @Override
        public boolean isUpperHalf(int x, int y, int z) {
            return upper[at(x, y, z)];
        }

        @Override
        public void set(int x, int y, int z, int block, long variantHash) {
            blocks[at(x, y, z)] = block;
            writes.add(at(x, y, z));
        }
    }
}
