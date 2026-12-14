package dev.blockshuffle.rbw.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static dev.blockshuffle.rbw.core.Fixtures.AIR;
import static dev.blockshuffle.rbw.core.Fixtures.CATALOG;
import static dev.blockshuffle.rbw.core.Fixtures.DIRT;
import static dev.blockshuffle.rbw.core.Fixtures.FakeChunk;
import static dev.blockshuffle.rbw.core.Fixtures.GLOWSTONE;
import static dev.blockshuffle.rbw.core.Fixtures.POPPY;
import static dev.blockshuffle.rbw.core.Fixtures.STONE;
import static dev.blockshuffle.rbw.core.Fixtures.plan;
import static dev.blockshuffle.rbw.core.Fixtures.settings;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineTest {
    private static int[] choices(DimensionPlan plan, int original) {
        int[] result = new int[2000];
        for (int i = 0; i < result.length; i++) {
            result[i] = plan.choose(original, i - 1000, (i % 384) - 64, -3 * i);
        }
        return result;
    }

    @ParameterizedTest
    @EnumSource(RandomMode.class)
    void sameInputsGiveSameResults(RandomMode mode) {
        DimensionSettings s = settings().mode(mode).seed("abc").build();
        assertArrayEquals(choices(plan(s), STONE), choices(plan(s), STONE));
    }

    @ParameterizedTest
    @EnumSource(RandomMode.class)
    void worldSeedConfiguredSeedAndDimensionAllMatter(RandomMode mode) {
        DimensionSettings s = settings().mode(mode).build();
        DimensionPlan base = DimensionPlan.compile(CATALOG, s, 1, "minecraft:overworld");
        List<DimensionPlan> others = List.of(
                DimensionPlan.compile(CATALOG, s, 2, "minecraft:overworld"),
                DimensionPlan.compile(CATALOG, s, 1, "minecraft:the_nether"),
                DimensionPlan.compile(CATALOG, settings().mode(mode).seed("x").build(), 1, "minecraft:overworld"));
        for (DimensionPlan other : others) {
            boolean differs = false;
            for (int original = 1; original < CATALOG.size(); original++) {
                differs |= !Arrays.equals(choices(base, original), choices(other, original));
            }
            assertTrue(differs);
        }
    }

    @Test
    void generationDoesNotDependOnRegistryNumbering() {
        List<BlockInfo> shuffled = new ArrayList<>(CATALOG);
        Collections.shuffle(shuffled, new Random(7));
        for (RandomMode mode : RandomMode.values()) {
            DimensionSettings s = settings().mode(mode).build();
            DimensionPlan a = DimensionPlan.compile(CATALOG, s, 5, "minecraft:overworld");
            DimensionPlan b = DimensionPlan.compile(shuffled, s, 5, "minecraft:overworld");
            for (int i = 0; i < 500; i++) {
                String first = CATALOG.get(a.choose(STONE, i, i, -i)).id();
                String second = shuffled.get(b.choose(shuffled.indexOf(CATALOG.get(STONE)), i, i, -i)).id();
                assertEquals(first, second, mode.id());
            }
        }
    }

    // Changing the seed derivation would put seams into existing worlds.
    @Test
    void hashingIsStable() {
        assertEquals(0L, Hashing.mix(0));
        assertEquals(0xE220A8397B1DCDAFL, Hashing.mix(0x9E3779B97F4A7C15L));
        long derived = DimensionPlan.deriveSeed(8675309L, "", "minecraft:overworld");
        assertEquals(derived, DimensionPlan.deriveSeed(8675309L, "", "minecraft:overworld"));
        assertNotEquals(derived, DimensionPlan.deriveSeed(-8675309L, "", "minecraft:overworld"));
    }

    @Test
    void negativeAndExtremeCoordinatesDoNotMirrorPositiveOnes() {
        DimensionPlan p = plan(settings().build());
        int equal = 0;
        for (int i = 1; i <= 2000; i++) {
            if (p.choose(STONE, i, 10, i) == p.choose(STONE, -i, 10, -i)) {
                equal++;
            }
        }
        // 7 pool blocks, so chance agreement is about 1 in 7.
        assertTrue(equal < 450, "equal=" + equal);
        p.choose(STONE, Integer.MIN_VALUE, -2048, Integer.MAX_VALUE);
        p.selects(-30_000_000, -64, 30_000_000);
    }

    @Test
    void blockTypeModeMapsEachTypeToOneBlockEverywhere() {
        DimensionPlan p = plan(settings().mode(RandomMode.BLOCK_TYPE).build());
        int forStone = p.choose(STONE, 0, 0, 0);
        for (int i = -500; i < 500; i++) {
            assertEquals(forStone, p.choose(STONE, i * 31, i, -i * 17));
        }
    }

    @Test
    void perChunkModeIsConstantInsideAChunkAndVariesBetweenChunks() {
        DimensionPlan p = plan(settings().mode(RandomMode.PER_CHUNK).build());
        Map<Integer, Integer> seen = new HashMap<>();
        for (int cx = -20; cx < 20; cx++) {
            int first = p.choose(STONE, cx * 16, 0, -16);
            for (int dx = 0; dx < 16; dx++) {
                assertEquals(first, p.choose(STONE, cx * 16 + dx, 70, -1 - dx));
            }
            seen.merge(first, 1, Integer::sum);
        }
        assertTrue(seen.size() > 2);
    }

    @Test
    void weightedModeFollowsConfiguredWeights() {
        DimensionSettings s = settings().mode(RandomMode.WEIGHTED)
                .whitelist("minecraft:stone", "minecraft:dirt", "minecraft:gold_block", "minecraft:diamond_block")
                .weights(Map.of("minecraft:stone", 60.0, "minecraft:dirt", 30.0, "minecraft:gold_block", 9.0,
                        "minecraft:diamond_block", 1.0))
                .build();
        DimensionPlan p = plan(s);
        int samples = 1_000_000;
        int[] counts = new int[CATALOG.size()];
        for (int i = 0; i < samples; i++) {
            counts[p.choose(STONE, i % 1000, i / 1000, -(i % 777))]++;
        }
        double chiSquare = 0;
        for (var entry : Map.of("stone", 0.60, "dirt", 0.30, "gold_block", 0.09, "diamond_block", 0.01).entrySet()) {
            double expected = entry.getValue() * samples;
            double observed = counts[Fixtures.index(entry.getKey())];
            chiSquare += (observed - expected) * (observed - expected) / expected;
        }
        // 3 degrees of freedom; 16.27 is the 99.9th percentile.
        assertTrue(chiSquare < 16.27, "chi-square " + chiSquare);
    }

    @Test
    void perBlockModeIsUniformAndIgnoresWeights() {
        DimensionSettings s = settings().mode(RandomMode.PER_BLOCK)
                .weights(Map.of("minecraft:stone", 1000.0)).build();
        DimensionPlan p = plan(s);
        int size = p.pool().size();
        int samples = 200_000 * size;
        int[] counts = new int[CATALOG.size()];
        for (int i = 0; i < samples; i++) {
            counts[p.choose(STONE, i, 64, 3)]++;
        }
        for (int value : p.pool().values()) {
            assertEquals(1.0 / size, counts[value] / (double) samples, 0.003);
        }
    }

    @Test
    void zeroWeightExcludesABlockInEveryMode() {
        for (RandomMode mode : RandomMode.values()) {
            DimensionPlan p = plan(settings().mode(mode).weights(Map.of("minecraft:dirt", 0.0)).build());
            assertEquals(0, p.pool().probabilityOf(DIRT), mode.id());
        }
    }

    @Test
    void tagAndIdWeightPrecedence() {
        DimensionSettings s = settings().weights(Map.of("#minecraft:logs", 5.0, "minecraft:oak_log", 2.0)).build();
        assertEquals(2.0, DimensionPlan.weightOf(CATALOG.get(Fixtures.LOG), s));
        DimensionSettings tagOnly = settings().weights(Map.of("#minecraft:logs", 5.0)).build();
        assertEquals(5.0, DimensionPlan.weightOf(CATALOG.get(Fixtures.LOG), tagOnly));
        assertEquals(1.0, DimensionPlan.weightOf(CATALOG.get(STONE), tagOnly));
    }

    @Test
    void emptyPoolIsReportedNotGenerated() {
        assertThrows(DimensionPlan.EmptyPoolException.class,
                () -> plan(settings().whitelist("minecraft:does_not_exist").build()));
        assertThrows(DimensionPlan.EmptyPoolException.class,
                () -> plan(settings().whitelist("minecraft:stone").blacklist("minecraft:stone").build()));
    }

    @ParameterizedTest
    @EnumSource(value = Preset.class)
    void dangerousCategoriesNeverEnterThePool(Preset preset) {
        DimensionPlan p = plan(DimensionSettings.of(preset));
        for (int value : p.pool().values()) {
            BlockInfo block = CATALOG.get(value);
            assertFalse(block.has(Trait.TECHNICAL) || block.has(Trait.MULTIBLOCK)
                    || block.has(Trait.SUPPORT_DEPENDENT) || block.has(Trait.POINT_OF_INTEREST), block.id());
        }
    }

    @Test
    void whitelistCannotOverrideHardExclusions() {
        DimensionPlan p = plan(settings().whitelist("minecraft:stone", "minecraft:barrier", "minecraft:oak_door",
                "minecraft:poppy", "minecraft:lectern", "minecraft:water").build());
        // water is blocked only by category, which a whitelist replaces
        assertEquals(2, p.pool().size());
        assertTrue(p.pool().probabilityOf(Fixtures.WATER) > 0);
        assertTrue(p.pool().probabilityOf(STONE) > 0);
    }

    @Test
    void presetsProtectAsDocumented() {
        for (Preset preset : List.of(Preset.PROGRESSION_SAFE, Preset.BALANCED_CHAOS, Preset.EXTREME_CHAOS)) {
            DimensionPlan p = plan(DimensionSettings.of(preset));
            assertFalse(p.isReplaceable(Fixtures.SPAWNER), preset.id());
            assertFalse(p.isReplaceable(Fixtures.BEDROCK), preset.id());
            assertFalse(p.isReplaceable(Fixtures.index("end_portal_frame")), preset.id());
            assertFalse(p.isReplaceable(Fixtures.LECTERN), preset.id());
            assertFalse(p.isReplaceable(AIR), preset.id());
            assertTrue(p.isReplaceable(STONE), preset.id());
        }
        assertFalse(plan(DimensionSettings.of(Preset.PROGRESSION_SAFE)).isReplaceable(Fixtures.LOG));
        assertTrue(plan(DimensionSettings.of(Preset.BALANCED_CHAOS)).isReplaceable(Fixtures.LOG));
        assertFalse(plan(DimensionSettings.of(Preset.BALANCED_CHAOS)).isReplaceable(Fixtures.WATER));
        assertFalse(plan(DimensionSettings.of(Preset.EXTREME_CHAOS)).isReplaceable(Fixtures.WATER));
        assertTrue(plan(DimensionSettings.of(Preset.CUSTOM)).isReplaceable(Fixtures.BEDROCK));
    }

    @Test
    void intensityIsHonoured() {
        for (double intensity : new double[]{0, 1, 25, 50, 90, 100}) {
            DimensionPlan p = plan(settings().intensity(intensity).build());
            int selected = 0;
            int total = 400_000;
            for (int i = 0; i < total; i++) {
                if (p.selects(i % 640 - 320, i / 640 % 384 - 64, i % 91)) {
                    selected++;
                }
            }
            assertEquals(intensity / 100, selected / (double) total, 0.005, "intensity " + intensity);
        }
    }

    @Test
    void randomizerLeavesAirAndProtectedBlocksAlone() {
        DimensionPlan p = plan(settings().build());
        FakeChunk chunk = new FakeChunk(-3, 5, -64, 64).fill(STONE);
        chunk.put(0, -64, 0, Fixtures.BEDROCK);
        chunk.put(1, -63, 1, Fixtures.SPAWNER);
        chunk.put(2, -62, 2, AIR);
        chunk.put(3, -61, 3, Fixtures.WATER);
        ChunkRandomizer.Result result = ChunkRandomizer.randomize(p, chunk, List.of());
        assertEquals(Fixtures.BEDROCK, chunk.get(0, -64, 0));
        assertEquals(Fixtures.SPAWNER, chunk.get(1, -63, 1));
        assertEquals(AIR, chunk.get(2, -62, 2));
        assertEquals(Fixtures.WATER, chunk.get(3, -61, 3));
        assertEquals(64 * 256 - 4, result.examined());
        assertEquals(chunk.writes.size(), result.replaced());
    }

    @Test
    void protectedBlocksSurviveEverySeedAndPreset() {
        int[] protectedIds = {Fixtures.BEDROCK, Fixtures.SPAWNER, Fixtures.index("end_portal_frame"), Fixtures.LECTERN};
        for (Preset preset : Preset.values()) {
            // Custom starts with no protected blocks; the player lists them.
            if (preset == Preset.CUSTOM) {
                continue;
            }
            for (int seed = 0; seed < 60; seed++) {
                DimensionPlan p = plan(new Fixtures.Settings(DimensionSettings.of(preset)).seed("s" + seed).build());
                FakeChunk chunk = new FakeChunk(seed, -seed, -64, 64).fill(STONE);
                java.util.Map<Integer, Integer> placed = new java.util.HashMap<>();
                for (int i = 0; i < 200; i++) {
                    int id = protectedIds[i % protectedIds.length];
                    int x = (i * 7) % 16;
                    int z = (i * 13) % 16;
                    int y = -60 + (i * 3) % 60;
                    chunk.put(x, y, z, id);
                    placed.put(chunk.at(x, y, z), id);
                }
                ChunkRandomizer.randomize(p, chunk, List.of());
                for (var entry : placed.entrySet()) {
                    assertEquals(entry.getValue(), chunk.blocks[entry.getKey()], preset.id() + " seed " + seed);
                }
                // Extreme chaos may hand out unbreakable and block entity blocks on purpose.
                if (preset == Preset.EXTREME_CHAOS) {
                    continue;
                }
                int expected = placed.size();
                int found = 0;
                for (int block : chunk.blocks) {
                    for (int id : protectedIds) {
                        found += block == id ? 1 : 0;
                    }
                }
                assertEquals(expected, found, preset.id() + " seed " + seed);
            }
        }
    }

    @Test
    void reinforcedDeepslateIsOnlyHandedOutByCustom() {
        int reinforced = Fixtures.index("reinforced_deepslate");
        for (Preset preset : Preset.values()) {
            DimensionSettings base = DimensionSettings.of(preset);
            java.util.Set<Trait> allowed = java.util.EnumSet.noneOf(Trait.class);
            allowed.addAll(base.poolTraits());
            allowed.add(Trait.UNBREAKABLE);
            DimensionSettings unbreakableAllowed = new DimensionSettings(true, base.mode(), 100, "x", preset,
                    List.of(), List.of(), base.protectedBlocks(), base.protectedStructures(), Map.of(), Map.of(),
                    base.keptTraits(), allowed, base.maxExpensivePerChunk(), true);
            for (DimensionSettings settings : List.of(base, unbreakableAllowed)) {
                int found = 0;
                for (int seed = 0; seed < 20; seed++) {
                    DimensionPlan p = plan(new Fixtures.Settings(settings).seed("s" + seed).build());
                    FakeChunk chunk = new FakeChunk(seed, seed, -64, 64).fill(STONE);
                    ChunkRandomizer.randomize(p, chunk, List.of());
                    for (int block : chunk.blocks) {
                        found += block == reinforced ? 1 : 0;
                    }
                }
                // Only a custom world that switches unbreakable blocks on may get it.
                boolean expected = preset == Preset.CUSTOM && settings == unbreakableAllowed;
                assertEquals(expected, found > 0, preset.id() + " allows unbreakable=" + (settings != base));
            }
        }
    }

    @Test
    void valuableAndHardBlocksStayInEveryDefaultPool() {
        String[] wanted = {"gold_block", "diamond_block", "ancient_debris", "obsidian", "chest", "ender_chest"};
        for (Preset preset : Preset.values()) {
            DimensionSettings base = DimensionSettings.of(preset);
            for (String name : wanted) {
                BlockInfo info = Fixtures.CATALOG.get(Fixtures.index(name));
                assertTrue(DimensionPlan.isPoolEligible(info, base), name + " in " + preset.id());
            }
        }
    }

    @Test
    void naturalContainersAreNeverReplaced() {
        for (Preset preset : Preset.values()) {
            for (String name : new String[]{"chest", "ender_chest"}) {
                BlockInfo info = Fixtures.CATALOG.get(Fixtures.index(name));
                assertTrue(DimensionPlan.keepReason(info, DimensionSettings.of(preset)) != null,
                        name + " in " + preset.id());
            }
        }
    }

    @Test
    void randomContainersStayWithinTheirOwnBudget() {
        int chest = Fixtures.index("chest");
        int ender = Fixtures.index("ender_chest");
        DimensionPlan p = plan(settings().budget(3200).build());
        FakeChunk chunk = new FakeChunk(0, 0, 0, 64).fill(STONE);
        ChunkRandomizer.randomize(p, chunk, List.of());
        long containers = Arrays.stream(chunk.blocks).filter(b -> b == chest || b == ender).count();
        assertTrue(containers > 0, "chests do appear");
        assertTrue(containers <= 100, "got " + containers);
    }

    @Test
    void chunkWithChestsKeepsThemUnderEveryPreset() {
        int chest = Fixtures.index("chest");
        for (Preset preset : Preset.values()) {
            DimensionPlan p = plan(new Fixtures.Settings(DimensionSettings.of(preset)).intensity(100).build());
            FakeChunk chunk = new FakeChunk(0, 0, 0, 16).fill(STONE);
            chunk.put(3, 4, 5, chest);
            ChunkRandomizer.randomize(p, chunk, List.of());
            assertEquals(chest, chunk.get(3, 4, 5), preset.id());
        }
    }

    @Test
    void randomizerKeepsStructureBoxes() {
        DimensionPlan p = plan(settings().build());
        FakeChunk chunk = new FakeChunk(-1, -1, 0, 32).fill(STONE);
        // World x/z -16..-1 belong to chunk -1.
        Box box = new Box(-10, 5, -10, -5, 12, -5);
        ChunkRandomizer.Result result = ChunkRandomizer.randomize(p, chunk, List.of(box, new Box(500, 0, 500, 600, 9, 600)));
        assertEquals(6 * 8 * 6, result.keptByStructure());
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 32; y++) {
                for (int z = 0; z < 16; z++) {
                    if (box.contains(x - 16, y, z - 16)) {
                        assertEquals(STONE, chunk.get(x, y, z));
                    }
                }
            }
        }
    }

    @Test
    void presetsNoLongerProtectWholeStructures() {
        for (Preset preset : Preset.values()) {
            assertTrue(preset.protectedStructures().isEmpty(), preset.id());
        }
    }

    @Test
    void pillarShellChangesButCoreStaysObsidian() {
        DimensionPlan p = plan(settings().build());
        Pillar pillar = new Pillar(8, 8, 3, 30);
        FakeChunk chunk = new FakeChunk(0, 0, 0, 40).fill(STONE);
        ChunkRandomizer.randomize(p, chunk, List.of(), List.of(pillar));
        int core = 0;
        int shellChanged = 0;
        int shell = 0;
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 30; y++) {
                for (int z = 0; z < 16; z++) {
                    int dx = x - 8;
                    int dz = z - 8;
                    if (dx * dx + dz * dz > 10) {
                        continue;
                    }
                    if (pillar.isCore(x, y, z)) {
                        core++;
                        assertEquals(STONE, chunk.get(x, y, z));
                    } else {
                        shell++;
                        shellChanged += chunk.get(x, y, z) != STONE ? 1 : 0;
                    }
                }
            }
        }
        assertTrue(core > 0 && shell > 0);
        assertTrue(shellChanged > shell * 0.8, shellChanged + "/" + shell);
        // Every column of the tower keeps a core, and its rim is never core.
        assertFalse(pillar.isCore(8 + 3, 10, 8));
        assertFalse(pillar.isCore(8, 29, 8));
        assertTrue(pillar.isCore(8, 28, 8));
    }

    @Test
    void waterloggedBlocksKeepTheirWater() {
        DimensionPlan p = plan(settings().build());
        FakeChunk chunk = new FakeChunk(0, 0, 0, 8).fill(STONE);
        chunk.fluidLogged.add(chunk.at(4, 3, 4));
        ChunkRandomizer.randomize(p, chunk, List.of());
        assertEquals(STONE, chunk.get(4, 3, 4));
    }

    @Test
    void plantsAreReplacedWhenTheirSoilIsAndTallBlocksStayWhole() {
        DimensionPlan p = plan(settings().intensity(50).build());
        FakeChunk chunk = new FakeChunk(0, 0, 0, 16).fill(AIR);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                chunk.put(x, 0, z, DIRT);
                chunk.put(x, 1, z, POPPY);
                chunk.put(x, 4, z, Fixtures.DOOR);
                chunk.put(x, 5, z, Fixtures.DOOR);
                chunk.upper[chunk.at(x, 5, z)] = true;
            }
        }
        ChunkRandomizer.randomize(p, chunk, List.of());
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (chunk.writes.contains(chunk.at(x, 0, z))) {
                    assertNotEquals(POPPY, chunk.get(x, 1, z), "plant left on replaced soil");
                }
                assertEquals(chunk.get(x, 4, z) == Fixtures.DOOR, chunk.get(x, 5, z) == Fixtures.DOOR,
                        "half a door was replaced");
            }
        }
    }

    @Test
    void expensiveBlocksStayWithinTheChunkBudget() {
        DimensionPlan p = plan(settings().budget(100)
                .whitelist("minecraft:glowstone", "minecraft:gold_block").build());
        FakeChunk chunk = new FakeChunk(0, 0, 0, 64).fill(STONE);
        ChunkRandomizer.Result result = ChunkRandomizer.randomize(p, chunk, List.of());
        assertEquals(100, Arrays.stream(chunk.blocks).filter(b -> b == GLOWSTONE).count());
        assertTrue(result.budgetFallbacks() > 0);
        assertEquals(chunk.blocks.length, result.replaced());
    }

    @Test
    void budgetWithOnlyExpensiveBlocksStopsReplacing() {
        DimensionPlan p = plan(settings().budget(10).whitelist("minecraft:glowstone").build());
        FakeChunk chunk = new FakeChunk(0, 0, 0, 16).fill(STONE);
        assertEquals(10, ChunkRandomizer.randomize(p, chunk, List.of()).replaced());
    }

    @Test
    void intensityZeroTouchesNothing() {
        FakeChunk chunk = new FakeChunk(0, 0, 0, 16).fill(STONE);
        assertEquals(ChunkRandomizer.Result.NONE,
                ChunkRandomizer.randomize(plan(settings().intensity(0).build()), chunk, List.of()));
        assertTrue(chunk.writes.isEmpty());
    }

    @Test
    void resultsAreIndependentOfChunkOrderAndThreads() throws Exception {
        for (RandomMode mode : RandomMode.values()) {
            DimensionPlan p = plan(settings().mode(mode).intensity(80).budget(200).build());
            List<int[]> positions = new ArrayList<>();
            for (int x = -6; x < 6; x++) {
                for (int z = -6; z < 6; z++) {
                    positions.add(new int[]{x, z});
                }
            }
            Map<String, int[]> sequential = new HashMap<>();
            for (int[] pos : positions) {
                FakeChunk chunk = new FakeChunk(pos[0], pos[1], -16, 48).fill(STONE);
                ChunkRandomizer.randomize(p, chunk, List.of());
                sequential.put(pos[0] + "," + pos[1], chunk.blocks);
            }
            Collections.shuffle(positions, new Random(3));
            var pool = Executors.newFixedThreadPool(8);
            try {
                List<Future<FakeChunk>> futures = new ArrayList<>();
                for (int[] pos : positions) {
                    futures.add(pool.submit(() -> {
                        FakeChunk chunk = new FakeChunk(pos[0], pos[1], -16, 48).fill(STONE);
                        ChunkRandomizer.randomize(p, chunk, List.of());
                        return chunk;
                    }));
                }
                for (Future<FakeChunk> future : futures) {
                    FakeChunk chunk = future.get();
                    assertArrayEquals(sequential.get(chunk.chunkX + "," + chunk.chunkZ), chunk.blocks, mode.id());
                }
            } finally {
                pool.shutdown();
            }
        }
    }

    @Test
    void fingerprintChangesWithAnythingThatAffectsTerrain() {
        String base = settings().build().fingerprint();
        assertEquals(base, settings().build().fingerprint());
        assertNotEquals(base, settings().seed("a").build().fingerprint());
        assertNotEquals(base, settings().intensity(99).build().fingerprint());
        assertNotEquals(base, settings().mode(RandomMode.PER_CHUNK).build().fingerprint());
        assertNotEquals(base, settings().blacklist("minecraft:dirt").build().fingerprint());
    }
}
