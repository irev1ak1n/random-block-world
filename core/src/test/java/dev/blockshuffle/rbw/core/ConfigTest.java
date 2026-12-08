package dev.blockshuffle.rbw.core;

import dev.blockshuffle.rbw.core.config.ConfigParser;
import dev.blockshuffle.rbw.core.config.ConfigStore;
import dev.blockshuffle.rbw.core.config.DefaultConfig;
import dev.blockshuffle.rbw.core.config.ModConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigTest {
    private static ModConfig ok(String json) {
        ConfigParser.Result result = ConfigParser.parse(json);
        assertTrue(result.ok(), () -> String.join("; ", result.errors()));
        return result.config();
    }

    @Test
    void defaultFileParsesCleanly() {
        ConfigParser.Result result = ConfigParser.parse(DefaultConfig.TEXT);
        assertTrue(result.ok(), () -> result.errors().toString());
        assertTrue(result.warnings().isEmpty(), () -> result.warnings().toString());
        assertEquals(RandomMode.PER_BLOCK, result.config().defaults().mode());
        assertEquals(Preset.BALANCED_CHAOS, result.config().defaults().preset());
        assertEquals(3, result.config().dimensions().size());
    }

    @Test
    void shippedExampleFilesParse() throws IOException {
        Path examples = Path.of("..", "examples");
        try (var files = Files.list(examples)) {
            var list = files.filter(f -> f.toString().endsWith(".json")).toList();
            assertFalse(list.isEmpty());
            for (Path file : list) {
                ConfigParser.Result result = ConfigParser.parse(Files.readString(file));
                assertTrue(result.ok(), () -> file + ": " + result.errors());
                assertTrue(result.warnings().isEmpty(), () -> file + ": " + result.warnings());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "{", "[]", "null", "{\"mode\": }", "{\"mode\": \"chaos\"}", "{\"preset\": 3}",
            "{\"intensity\": -1}", "{\"intensity\": 101}", "{\"intensity\": \"50\"}", "{\"intensity\": 1e999}",
            "{\"enabled\": \"yes\"}", "{\"commandPermissionLevel\": 0}", "{\"commandPermissionLevel\": 9}",
            "{\"blacklist\": \"minecraft:stone\"}", "{\"blacklist\": [1]}", "{\"blacklist\": [\"Not An Id\"]}",
            "{\"weights\": {\"minecraft:stone\": -1}}", "{\"weights\": {\"minecraft:stone\": 1e300}}",
            "{\"weights\": []}", "{\"pool\": {\"nonsense\": true}}", "{\"replace\": {\"air\": 1}}",
            "{\"maxExpensivePerChunk\": -2}", "{\"maxExpensivePerChunk\": 999999999}",
            "{\"dimensions\": {\"minecraft:overworld\": 5}}", "{\"dimensions\": {\"bad id!\": {}}}",
            "{\"schemaVersion\": 2}", "{\"schemaVersion\": \"1\"}", "{\"seed\": true}",
    })
    void invalidInputIsRejected(String json) {
        ConfigParser.Result result = ConfigParser.parse(json);
        assertNull(result.config(), json);
        assertFalse(result.errors().isEmpty(), json);
    }

    @Test
    void bracketsInsideStringsCannotHideDeepNesting() {
        String json = "{\"a\":\"" + "]".repeat(200_000) + "\",\"b\":" + "[".repeat(200_000)
                + "]".repeat(200_000) + "}";
        ConfigParser.Result result = ConfigParser.parse(json);
        assertNull(result.config());
        assertFalse(result.errors().isEmpty());
    }

    @Test
    void syntaxErrorsNameThePositionWithoutProgrammerHints() {
        String error = ConfigParser.parse("""
                {
                  "mode": "weighted",,,
                }
                """).errors().get(0);
        assertTrue(error.matches("not valid JSON at line [0-9]+ column [0-9]+"), error);
    }

    @Test
    void abusiveSizesAreRejectedWithoutCrashing() {
        assertFalse(ConfigParser.parse("[".repeat(100_000)).ok());
        assertFalse(ConfigParser.parse("{\"a\":".repeat(100_000)).ok());
        assertFalse(ConfigParser.parse("{\"seed\": \"" + "x".repeat(300) + "\"}").ok());
        assertFalse(ConfigParser.parse(" ".repeat(2_000_000) + "{}").ok());
        assertFalse(ConfigParser.parse("{\"blacklist\": [" + "\"a:b\",".repeat(5000) + "\"a:c\"]}").ok());
    }

    @Test
    void unversionedFilesAreMigrated() {
        ConfigParser.Result result = ConfigParser.parse("{\"mode\": \"block_type\", \"intensity\": 40}");
        assertTrue(result.ok());
        assertEquals(RandomMode.BLOCK_TYPE, result.config().defaults().mode());
        assertEquals(40, result.config().defaults().intensity());
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("schemaVersion")));
    }

    @Test
    void unknownKeysWarnInsteadOfFailing() {
        ConfigParser.Result result = ConfigParser.parse("{\"schemaVersion\":1, \"intensty\": 5, "
                + "\"dimensions\": {\"minecraft:overworld\": {\"modee\": 1}}}");
        assertTrue(result.ok());
        assertEquals(2, result.warnings().size());
    }

    @Test
    void identifiersAreNormalized() {
        ModConfig config = ok("{\"schemaVersion\":1, \"blacklist\": [\"stone\", \"#logs\", \"mymod:thing\"]}");
        assertEquals(java.util.List.of("minecraft:stone", "#minecraft:logs", "mymod:thing"),
                config.defaults().blacklist());
    }

    @Test
    void dimensionOverridesLayerOverGlobalSettings() {
        ModConfig config = ok("""
                {"schemaVersion":1, "mode":"block_type", "intensity":80, "seed": 12,
                 "weights": {"minecraft:stone": 3, "minecraft:dirt": 4},
                 "blacklist": ["minecraft:tnt"],
                 "dimensions": {
                   "minecraft:the_nether": {"mode":"per_chunk", "weights": {"minecraft:dirt": 9},
                                            "blacklist": [], "seed": "hell", "preset": "extreme_chaos"},
                   "minecraft:the_end": {"enabled": false},
                   "mymod:moon": {}
                 }}
                """);
        DimensionSettings overworld = config.activeSettings("minecraft:overworld");
        DimensionSettings nether = config.activeSettings("minecraft:the_nether");
        assertEquals(RandomMode.BLOCK_TYPE, overworld.mode());
        assertEquals("12", overworld.seed());
        assertEquals(RandomMode.PER_CHUNK, nether.mode());
        assertEquals(80, nether.intensity());
        assertEquals("hell", nether.seed());
        assertEquals(Preset.EXTREME_CHAOS, nether.preset());
        assertEquals(3.0, nether.weights().get("minecraft:stone"));
        assertEquals(9.0, nether.weights().get("minecraft:dirt"));
        assertTrue(nether.blacklist().isEmpty());
        assertNull(config.activeSettings("minecraft:the_end"));
        assertNotNull(config.activeSettings("mymod:moon"));
        assertNull(config.activeSettings("mymod:other"));
    }

    @Test
    void customDimensionsAreOptInAndGlobalSwitchWins() {
        assertNull(ok("{\"schemaVersion\":1}").activeSettings("mymod:moon"));
        assertNotNull(ok("{\"schemaVersion\":1,\"customDimensions\":true}").activeSettings("mymod:moon"));
        ModConfig off = ok("{\"schemaVersion\":1,\"enabled\":false,\"dimensions\":{\"minecraft:overworld\":{}}}");
        assertNull(off.activeSettings("minecraft:overworld"));
    }

    @Test
    void presetRulesCanBeExtendedAndRemoved() {
        ModConfig config = ok("""
                {"schemaVersion":1, "protectedBlocks": ["minecraft:clay"], "unprotectedBlocks": ["minecraft:bedrock"],
                 "unprotectedStructures": ["minecraft:end_city"], "protectedStructures": ["minecraft:mansion"],
                 "replace": {"fluids": true, "plants": false}, "pool": {"falling": true, "lightEmitting": false},
                 "categoryWeights": {"ticking": 0.5}}
                """);
        DimensionSettings s = config.defaults();
        assertTrue(s.protectedBlocks().contains("minecraft:clay"));
        assertFalse(s.protectedBlocks().contains("minecraft:bedrock"));
        assertTrue(s.protectedBlocks().contains("minecraft:spawner"));
        assertTrue(s.protectedStructures().contains("minecraft:mansion"));
        assertFalse(s.protectedStructures().contains("minecraft:end_city"));
        assertFalse(s.keptTraits().contains(Trait.FLUID));
        assertTrue(s.keptTraits().contains(Trait.PLANT));
        assertTrue(s.poolTraits().contains(Trait.FALLING));
        assertFalse(s.poolTraits().contains(Trait.LIGHT_EMITTING));
        assertEquals(0.5, s.traitWeights().get(Trait.TICKING));
    }

    @Test
    void missingFileIsCreated(@TempDir Path dir) {
        ConfigStore.Loaded loaded = new ConfigStore(dir).load();
        assertEquals(ConfigStore.Source.FILE, loaded.source());
        assertTrue(Files.exists(dir.resolve("randomblockworld.json")));
        assertTrue(Files.exists(dir.resolve("randomblockworld.last-good.json")));
    }

    @Test
    void brokenFileFallsBackToLastGoodAndIsNotTouched(@TempDir Path dir) throws IOException {
        ConfigStore store = new ConfigStore(dir);
        Files.writeString(store.file(), "{\"schemaVersion\":1,\"mode\":\"per_chunk\"}");
        store.load();
        String broken = "{\"schemaVersion\":1,\"mode\":\"per_chunk\",,,";
        Files.writeString(store.file(), broken);
        ConfigStore.Loaded loaded = store.load();
        assertEquals(ConfigStore.Source.LAST_GOOD, loaded.source());
        assertEquals(RandomMode.PER_CHUNK, loaded.config().defaults().mode());
        assertFalse(loaded.errors().isEmpty());
        assertEquals(broken, Files.readString(store.file()));
    }

    @Test
    void brokenFileWithoutHistoryDisablesRandomization(@TempDir Path dir) throws IOException {
        ConfigStore store = new ConfigStore(dir);
        Files.writeString(store.file(), "not json {");
        ConfigStore.Loaded loaded = store.load();
        assertEquals(ConfigStore.Source.DISABLED, loaded.source());
        assertFalse(loaded.config().enabled());
        assertEquals("not json {", Files.readString(store.file()));
    }

    @Test
    void byteOrderMarkIsAccepted(@TempDir Path dir) throws IOException {
        ConfigStore store = new ConfigStore(dir);
        Files.writeString(store.file(), "﻿{\"schemaVersion\":1}");
        assertEquals(ConfigStore.Source.FILE, store.load().source());
    }

    @Test
    void editWritesValidResultAndKeepsBackup(@TempDir Path dir) throws IOException {
        ConfigStore store = new ConfigStore(dir);
        store.load();
        String before = Files.readString(store.file());
        store.edit(document -> document.addProperty("mode", "weighted"));
        assertEquals(RandomMode.WEIGHTED, store.load().config().defaults().mode());
        assertEquals(before, Files.readString(dir.resolve("randomblockworld.json.bak")));
    }

    @Test
    void checkReportsWithoutApplyingOrWriting(@TempDir Path dir) throws IOException {
        ConfigStore store = new ConfigStore(dir);
        Files.writeString(store.file(), "{broken");
        assertFalse(store.check().ok());
        assertEquals("{broken", Files.readString(store.file()));
        assertFalse(Files.exists(dir.resolve("randomblockworld.last-good.json")));
    }

    @Test
    void editRefusesInvalidResultsAndInvalidFiles(@TempDir Path dir) throws IOException {
        ConfigStore store = new ConfigStore(dir);
        store.load();
        String before = Files.readString(store.file());
        assertThrows(IOException.class, () -> store.edit(d -> d.addProperty("intensity", 500)));
        assertEquals(before, Files.readString(store.file()));
        Files.writeString(store.file(), "{oops");
        assertThrows(IOException.class, () -> store.edit(d -> d.addProperty("enabled", false)));
        assertEquals("{oops", Files.readString(store.file()));
    }
}
