package dev.blockshuffle.rbw.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

final class Fixtures {
    static final List<BlockInfo> CATALOG = List.of(
            block("air", Set.of(), Trait.AIR),
            block("stone", Set.of("minecraft:base_stone_overworld")),
            block("dirt", Set.of("minecraft:dirt")),
            block("oak_log", Set.of("minecraft:logs")),
            block("diamond_block", Set.of()),
            block("gold_block", Set.of()),
            block("glowstone", Set.of(), Trait.LIGHT_EMITTING),
            block("water", Set.of(), Trait.FLUID),
            block("sand", Set.of(), Trait.FALLING),
            block("spawner", Set.of(), Trait.BLOCK_ENTITY, Trait.TECHNICAL),
            block("bedrock", Set.of(), Trait.UNBREAKABLE),
            block("poppy", Set.of(), Trait.PLANT, Trait.NON_FULL, Trait.SUPPORT_DEPENDENT),
            block("oak_door", Set.of(), Trait.MULTIBLOCK, Trait.NON_FULL),
            block("lectern", Set.of(), Trait.BLOCK_ENTITY, Trait.POINT_OF_INTEREST),
            block("end_portal_frame", Set.of(), Trait.TECHNICAL, Trait.UNBREAKABLE),
            block("tnt", Set.of(), Trait.HAZARD),
            block("barrier", Set.of(), Trait.TECHNICAL, Trait.UNBREAKABLE),
            block("reinforced_deepslate", Set.of(), Trait.UNBREAKABLE),
            block("chest", Set.of(), Trait.BLOCK_ENTITY, Trait.NON_FULL, Trait.CONTAINER),
            block("ender_chest", Set.of(), Trait.BLOCK_ENTITY, Trait.NON_FULL, Trait.CONTAINER),
            block("ancient_debris", Set.of()),
            block("obsidian", Set.of()),
            block("sign", Set.of(), Trait.BLOCK_ENTITY, Trait.NON_FULL));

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

    static final class FakeChunk implements ChunkView {
        final int chunkX;
        final int chunkZ;
        final int minY;
        final int height;
        final int[] blocks;
        final List<Integer> writes = new ArrayList<>();
        final boolean[] upper;
        final java.util.Set<Integer> fluidLogged = new java.util.HashSet<>();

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
        public boolean holdsFluid(int x, int y, int z) {
            return fluidLogged.contains(at(x, y, z));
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
