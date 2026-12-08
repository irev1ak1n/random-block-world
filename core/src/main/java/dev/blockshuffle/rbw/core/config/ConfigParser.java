package dev.blockshuffle.rbw.core.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.blockshuffle.rbw.core.DimensionSettings;
import dev.blockshuffle.rbw.core.Preset;
import dev.blockshuffle.rbw.core.RandomMode;
import dev.blockshuffle.rbw.core.Trait;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses and validates configuration text. Any error rejects the whole file so
 * that a partially understood configuration never shapes terrain.
 */
public final class ConfigParser {
    public static final int SCHEMA_VERSION = 1;

    static final int MAX_TEXT_LENGTH = 1_000_000;
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_DIMENSIONS = 64;
    private static final int MAX_SEED_LENGTH = 256;
    private static final double MAX_WEIGHT = 1_000_000;
    /** More blocks than a chunk of the tallest supported world holds. */
    private static final int MAX_EXPENSIVE = 16 * 16 * 4096;

    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern POSITION = Pattern.compile("at line [0-9]+ column [0-9]+");
    private static final Set<String> SETTING_KEYS = Set.of("mode", "intensity", "seed", "preset", "whitelist",
            "blacklist", "protectedBlocks", "unprotectedBlocks", "protectedStructures", "unprotectedStructures",
            "weights", "categoryWeights", "replace", "pool", "maxExpensivePerChunk", "randomizeOrientation");
    private static final Set<String> ROOT_KEYS = Set.of("schemaVersion", "enabled", "debugLogging",
            "commandPermissionLevel", "customDimensions", "dimensions");
    private static final Set<String> MERGED_OBJECTS = Set.of("weights", "categoryWeights", "replace", "pool");

    /** Upgrades a document from schema version {@code i} to {@code i + 1}. */
    private static final List<UnaryOperator<JsonObject>> MIGRATIONS = List.of(
            // 0 -> 1: files written without a schemaVersion use the version 1 layout.
            document -> document);

    private final List<String> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    private ConfigParser() {
    }

    /** @param config null exactly when {@code errors} is not empty */
    public record Result(ModConfig config, List<String> errors, List<String> warnings) {
        public boolean ok() {
            return config != null;
        }
    }

    public static Result parse(String text) {
        ConfigParser parser = new ConfigParser();
        ModConfig config = null;
        try {
            JsonObject document = readObject(text);
            config = parser.read(parser.migrate(document));
        } catch (Invalid e) {
            parser.errors.add(e.getMessage());
        } catch (StackOverflowError e) {
            // Brackets inside strings or comments can slip past the depth check.
            parser.errors.add("configuration is nested too deeply");
        }
        if (!parser.errors.isEmpty()) {
            config = null;
        }
        return new Result(config, List.copyOf(parser.errors), List.copyOf(parser.warnings));
    }

    static JsonObject readObject(String text) {
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new Invalid("configuration is larger than " + MAX_TEXT_LENGTH + " characters");
        }
        // Reject deep nesting before the recursive JSON parser can overflow the stack.
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c == '{' || c == '[') && ++depth > 64) {
                throw new Invalid("configuration is nested too deeply");
            } else if (c == '}' || c == ']') {
                depth--;
            }
        }
        try {
            JsonElement root = JsonParser.parseString(text);
            if (!root.isJsonObject()) {
                throw new Invalid("the configuration must be a JSON object");
            }
            return root.getAsJsonObject();
        } catch (JsonParseException e) {
            String message = String.valueOf(e.getCause() != null ? e.getCause().getMessage() : e.getMessage());
            // Gson's own text is aimed at programmers; administrators need the position.
            Matcher position = POSITION.matcher(message);
            throw new Invalid("not valid JSON" + (position.find() ? " " + position.group() : ""));
        }
    }

    private JsonObject migrate(JsonObject document) {
        int version = 0;
        if (document.has("schemaVersion")) {
            version = integer(document, "schemaVersion", "schemaVersion", 0, Integer.MAX_VALUE, 0);
        } else {
            warnings.add("schemaVersion is missing; reading the file as an unversioned configuration");
        }
        if (version > SCHEMA_VERSION) {
            throw new Invalid("schemaVersion " + version + " was written by a newer release (this one reads up to "
                    + SCHEMA_VERSION + ")");
        }
        JsonObject current = document.deepCopy();
        for (int v = version; v < SCHEMA_VERSION; v++) {
            current = MIGRATIONS.get(v).apply(current);
        }
        current.addProperty("schemaVersion", SCHEMA_VERSION);
        return current;
    }

    private ModConfig read(JsonObject root) {
        JsonObject base = new JsonObject();
        for (var entry : root.entrySet()) {
            if (SETTING_KEYS.contains(entry.getKey())) {
                base.add(entry.getKey(), entry.getValue());
            } else if (!ROOT_KEYS.contains(entry.getKey())) {
                warnings.add("unknown key '" + entry.getKey() + "' is ignored");
            }
        }
        boolean enabled = bool(root, "enabled", "enabled", true);
        boolean debug = bool(root, "debugLogging", "debugLogging", false);
        boolean custom = bool(root, "customDimensions", "customDimensions", false);
        int level = integer(root, "commandPermissionLevel", "commandPermissionLevel", 2, 4, 2);
        DimensionSettings defaults = settings(base, true, "");

        Map<String, DimensionSettings> dimensions = new LinkedHashMap<>();
        JsonObject overrides = object(root, "dimensions", "dimensions");
        if (overrides.size() > MAX_DIMENSIONS) {
            throw new Invalid("more than " + MAX_DIMENSIONS + " dimensions are configured");
        }
        for (var entry : overrides.entrySet()) {
            String path = "dimensions." + entry.getKey();
            String id = identifier(entry.getKey(), false, path);
            if (id == null) {
                continue;
            }
            if (!entry.getValue().isJsonObject()) {
                errors.add(path + " must be an object");
                continue;
            }
            JsonObject override = entry.getValue().getAsJsonObject();
            JsonObject merged = base.deepCopy();
            for (var setting : override.entrySet()) {
                String key = setting.getKey();
                if (key.equals("enabled")) {
                    continue;
                }
                if (!SETTING_KEYS.contains(key)) {
                    warnings.add("unknown key '" + path + "." + key + "' is ignored");
                } else if (MERGED_OBJECTS.contains(key) && setting.getValue().isJsonObject()
                        && merged.has(key) && merged.get(key).isJsonObject()) {
                    // Dimension entries add to the global object and win on conflicts.
                    JsonObject combined = setting.getValue().getAsJsonObject().deepCopy();
                    for (var global : merged.getAsJsonObject(key).entrySet()) {
                        if (!combined.has(global.getKey())) {
                            combined.add(global.getKey(), global.getValue());
                        }
                    }
                    merged.add(key, combined);
                } else {
                    merged.add(key, setting.getValue());
                }
            }
            dimensions.put(id, settings(merged, bool(override, "enabled", path + ".enabled", true), path + "."));
        }
        return new ModConfig(enabled, debug, level, custom, defaults, dimensions);
    }

    private DimensionSettings settings(JsonObject json, boolean enabled, String path) {
        Preset preset = choice(json, "preset", path, Preset.BALANCED_CHAOS, Preset::byId, Preset.values().length);
        RandomMode mode = choice(json, "mode", path, RandomMode.PER_BLOCK, RandomMode::byId,
                RandomMode.values().length);

        double intensity = number(json.get("intensity"), path + "intensity", 0, 100, 100);

        String seed = "";
        JsonElement seedElement = json.get("seed");
        if (seedElement != null) {
            if (seedElement.isJsonPrimitive() && !seedElement.getAsJsonPrimitive().isBoolean()) {
                seed = seedElement.getAsString();
            } else {
                errors.add(path + "seed must be a string or a number");
            }
            if (seed.length() > MAX_SEED_LENGTH) {
                errors.add(path + "seed is longer than " + MAX_SEED_LENGTH + " characters");
            }
        }

        List<String> protectedBlocks = adjust(preset.protectedBlocks(),
                selectors(json, "protectedBlocks", path), selectors(json, "unprotectedBlocks", path));
        List<String> structures = adjust(preset.protectedStructures(),
                selectors(json, "protectedStructures", path), selectors(json, "unprotectedStructures", path));

        Map<String, Double> weights = new LinkedHashMap<>();
        for (var entry : object(json, "weights", path + "weights").entrySet()) {
            String key = identifier(entry.getKey(), true, path + "weights");
            double weight = number(entry.getValue(), path + "weights." + entry.getKey(), 0, MAX_WEIGHT, 1);
            if (key != null) {
                weights.put(key, weight);
            }
        }
        if (weights.size() > MAX_ENTRIES) {
            errors.add(path + "weights has more than " + MAX_ENTRIES + " entries");
        }

        Map<Trait, Double> traitWeights = new EnumMap<>(Trait.class);
        for (var entry : object(json, "categoryWeights", path + "categoryWeights").entrySet()) {
            Trait trait = trait(entry.getKey(), path + "categoryWeights");
            double weight = number(entry.getValue(), path + "categoryWeights." + entry.getKey(), 0, MAX_WEIGHT, 1);
            if (trait != null) {
                traitWeights.put(trait, weight);
            }
        }

        // "replace": true means existing blocks of that category may be replaced.
        Set<Trait> kept = traits(preset.keptTraits());
        for (var entry : toggles(json, "replace", path).entrySet()) {
            if (entry.getValue()) {
                kept.remove(entry.getKey());
            } else {
                kept.add(entry.getKey());
            }
        }
        Set<Trait> pool = traits(preset.poolTraits());
        for (var entry : toggles(json, "pool", path).entrySet()) {
            if (entry.getValue()) {
                pool.add(entry.getKey());
            } else {
                pool.remove(entry.getKey());
            }
        }

        JsonElement budgetElement = json.get("maxExpensivePerChunk");
        int budget = (int) number(budgetElement, path + "maxExpensivePerChunk", -1, MAX_EXPENSIVE,
                preset.maxExpensivePerChunk());
        boolean orientation = bool(json, "randomizeOrientation", path + "randomizeOrientation", true);

        return new DimensionSettings(enabled, mode, intensity, seed, preset,
                selectors(json, "whitelist", path), selectors(json, "blacklist", path),
                protectedBlocks, structures, weights, traitWeights, kept, pool, budget, orientation);
    }

    private static Set<Trait> traits(Set<Trait> source) {
        Set<Trait> copy = EnumSet.noneOf(Trait.class);
        copy.addAll(source);
        return copy;
    }

    private static List<String> adjust(List<String> preset, List<String> added, List<String> removed) {
        Set<String> result = new LinkedHashSet<>(preset);
        result.addAll(added);
        removed.forEach(result::remove);
        return List.copyOf(result);
    }

    private Map<Trait, Boolean> toggles(JsonObject json, String key, String path) {
        Map<Trait, Boolean> result = new EnumMap<>(Trait.class);
        JsonObject toggles = object(json, key, path + key);
        for (var entry : toggles.entrySet()) {
            Trait trait = trait(entry.getKey(), path + key);
            boolean value = bool(toggles, entry.getKey(), path + key + "." + entry.getKey(), false);
            if (trait != null) {
                result.put(trait, value);
            }
        }
        return result;
    }

    private Trait trait(String key, String path) {
        Trait trait = Trait.byKey(key).orElse(null);
        if (trait == null) {
            errors.add(path + " has no category named '" + key + "'");
        }
        return trait;
    }

    private <T extends Enum<T>> T choice(JsonObject json, String key, String path, T fallback,
                                         java.util.function.Function<String, java.util.Optional<T>> lookup,
                                         int count) {
        JsonElement element = json.get(key);
        if (element == null) {
            return fallback;
        }
        if (element.isJsonPrimitive()) {
            var found = lookup.apply(element.getAsString());
            if (found.isPresent()) {
                return found.get();
            }
        }
        List<String> names = new ArrayList<>();
        for (T value : fallback.getDeclaringClass().getEnumConstants()) {
            names.add(value.name().toLowerCase(java.util.Locale.ROOT));
        }
        errors.add(path + key + " must be one of " + String.join(", ", names));
        return fallback;
    }

    private List<String> selectors(JsonObject json, String key, String path) {
        JsonElement element = json.get(key);
        if (element == null) {
            return List.of();
        }
        if (!element.isJsonArray()) {
            errors.add(path + key + " must be a list");
            return List.of();
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_ENTRIES) {
            errors.add(path + key + " has more than " + MAX_ENTRIES + " entries");
            return List.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (JsonElement item : array) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                errors.add(path + key + " may only contain strings");
                continue;
            }
            String selector = identifier(item.getAsString(), true, path + key);
            if (selector != null) {
                result.add(selector);
            }
        }
        return List.copyOf(result);
    }

    /** Normalizes an id (or tag selector) by adding the default namespace. */
    private String identifier(String raw, boolean tagsAllowed, String path) {
        boolean tag = tagsAllowed && raw.startsWith("#");
        String body = tag ? raw.substring(1) : raw;
        if (body.indexOf(':') < 0) {
            body = "minecraft:" + body;
        }
        if (raw.length() > 256 || !IDENTIFIER.matcher(body).matches()) {
            String shown = raw.length() > 64 ? raw.substring(0, 64) + "..." : raw;
            errors.add(path + ": '" + shown + "' is not a valid identifier");
            return null;
        }
        return tag ? "#" + body : body;
    }

    private JsonObject object(JsonObject json, String key, String path) {
        JsonElement element = json.get(key);
        if (element == null) {
            return new JsonObject();
        }
        if (!element.isJsonObject()) {
            errors.add(path + " must be an object");
            return new JsonObject();
        }
        return element.getAsJsonObject();
    }

    private boolean bool(JsonObject json, String key, String path, boolean fallback) {
        JsonElement element = json.get(key);
        if (element == null) {
            return fallback;
        }
        if (element instanceof JsonPrimitive primitive && primitive.isBoolean()) {
            return primitive.getAsBoolean();
        }
        errors.add(path + " must be true or false");
        return fallback;
    }

    private int integer(JsonObject json, String key, String path, int min, int max, int fallback) {
        return (int) number(json.get(key), path, min, max, fallback);
    }

    private double number(JsonElement element, String path, double min, double max, double fallback) {
        if (element == null) {
            return fallback;
        }
        if (element instanceof JsonPrimitive primitive && primitive.isNumber()) {
            double value = primitive.getAsDouble();
            if (value >= min && value <= max) {
                return value;
            }
        }
        errors.add(path + " must be a number from " + format(min) + " to " + format(max));
        return fallback;
    }

    private static String format(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    static final class Invalid extends RuntimeException {
        Invalid(String message) {
            super(message);
        }
    }
}
