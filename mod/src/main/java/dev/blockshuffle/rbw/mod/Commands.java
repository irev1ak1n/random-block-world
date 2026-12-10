package dev.blockshuffle.rbw.mod;

import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.blockshuffle.rbw.core.BlockInfo;
import dev.blockshuffle.rbw.core.DimensionPlan;
import dev.blockshuffle.rbw.core.DimensionSettings;
import dev.blockshuffle.rbw.core.Preset;
import dev.blockshuffle.rbw.core.RandomMode;
import dev.blockshuffle.rbw.core.Stats;
import dev.blockshuffle.rbw.core.config.ConfigParser;
import dev.blockshuffle.rbw.core.config.ConfigStore;
import dev.blockshuffle.rbw.core.config.ModConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

// Only vanilla argument types, so unmodded clients understand the command tree.
final class Commands {
    private static final SimpleCommandExceptionType NOT_RUNNING =
            new SimpleCommandExceptionType(Component.literal("Random Block World is not running"));
    private static final DynamicCommandExceptionType BAD_VALUE =
            new DynamicCommandExceptionType(message -> Component.literal(String.valueOf(message)));

    private static final String ONLY_NEW = "Applies to chunks generated from now on; existing chunks do not change.";

    private Commands() {
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = literal("randomblocks").requires(source -> {
            ServerRuntime runtime = RandomBlockWorld.runtime();
            int level = runtime == null ? 2 : runtime.generation().loaded().config().commandPermissionLevel();
            return Compat.hasPermission(source, level);
        });

        root.executes(Commands::help);
        root.then(literal("help").executes(Commands::help));
        root.then(literal("status").executes(Commands::status));
        root.then(literal("reload").executes(Commands::reload));
        root.then(literal("stats").executes(Commands::stats));
        root.then(literal("validate").executes(Commands::validate));
        root.then(toggle("enable", true));
        root.then(toggle("disable", false));

        root.then(setting("mode", "mode",
                Arrays.stream(RandomMode.values()).map(RandomMode::id).toList()));
        root.then(setting("preset", "preset",
                Arrays.stream(Preset.values()).map(Preset::id).toList()));

        root.then(literal("seed")
                .executes(Commands::showSeed)
                .then(literal("set").then(argument("value", StringArgumentType.string())
                        .executes(c -> set(c, "seed", StringArgumentType.getString(c, "value"), null))
                        .then(argument("dimension", DimensionArgument.dimension())
                                .executes(c -> set(c, "seed", StringArgumentType.getString(c, "value"),
                                        dimension(c))))))
                .then(literal("clear").executes(c -> set(c, "seed", "", null))));

        root.then(literal("inspect")
                .executes(c -> inspect(c, BlockPos.containing(c.getSource().getPosition()), null))
                .then(argument("pos", BlockPosArgument.blockPos())
                        .executes(c -> inspect(c, BlockPosArgument.getBlockPos(c, "pos"), null))
                        .then(argument("original", StringArgumentType.greedyString())
                                .suggests((c, builder) -> suggest(
                                        BuiltInRegistries.BLOCK.keySet().stream().map(Object::toString), builder))
                                .executes(c -> inspect(c, BlockPosArgument.getBlockPos(c, "pos"),
                                        StringArgumentType.getString(c, "original"))))));

        dispatcher.register(root);
    }

    private static CompletableFuture<Suggestions> suggest(Stream<String> values, SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        values.filter(value -> value.startsWith(typed) || value.substring(value.indexOf(':') + 1).startsWith(typed))
                .forEach(builder::suggest);
        return builder.buildFuture();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> toggle(String name, boolean value) {
        return literal(name)
                .executes(c -> set(c, "enabled", value, null))
                .then(argument("dimension", DimensionArgument.dimension())
                        .executes(c -> set(c, "enabled", value, dimension(c))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> setting(String name, String key, List<String> values) {
        return literal(name)
                .executes(Commands::status)
                .then(argument("value", StringArgumentType.word())
                        .suggests((c, builder) -> suggest(values.stream(), builder))
                        .executes(c -> setChoice(c, key, values, null))
                        .then(argument("dimension", DimensionArgument.dimension())
                                .executes(c -> setChoice(c, key, values, dimension(c)))));
    }

    private static String dimension(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return Compat.dimensionId(DimensionArgument.getDimension(context, "dimension"));
    }

    private static ServerRuntime runtime() throws CommandSyntaxException {
        ServerRuntime runtime = RandomBlockWorld.runtime();
        if (runtime == null) {
            throw NOT_RUNNING.create();
        }
        return runtime;
    }

    private static void say(CommandContext<CommandSourceStack> context, String message) {
        context.getSource().sendSuccess(() -> Component.literal(message), false);
    }

    private static void fail(CommandContext<CommandSourceStack> context, String message) {
        context.getSource().sendFailure(Component.literal(message));
    }

    private static int help(CommandContext<CommandSourceStack> context) {
        for (String line : new String[]{
                "/randomblocks status - active settings per dimension",
                "/randomblocks enable|disable [dimension]",
                "/randomblocks mode <per_block|weighted|block_type|per_chunk> [dimension]",
                "/randomblocks preset <progression_safe|balanced_chaos|extreme_chaos|custom> [dimension]",
                "/randomblocks seed [set <value> [dimension] | clear]",
                "/randomblocks reload - read the configuration file again",
                "/randomblocks inspect [pos] [original block]",
                "/randomblocks stats - counters since the server started",
                "/randomblocks validate - check the configuration file without applying it"}) {
            say(context, line);
        }
        say(context, "Changes never regenerate existing chunks and need no restart.");
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerRuntime.Generation generation = runtime().generation();
        ConfigStore.Loaded loaded = generation.loaded();
        ModConfig config = loaded.config();
        say(context, "Random Block World: " + (config.enabled() ? "enabled" : "disabled")
                + " (configuration: " + loaded.source().name().toLowerCase(Locale.ROOT).replace('_', '-') + ")");
        loaded.errors().forEach(error -> fail(context, "config error: " + error));
        for (ServerLevel level : context.getSource().getServer().getAllLevels()) {
            Optional<ServerRuntime.Plan> plan = generation.plan(level);
            String name = Compat.dimensionId(level);
            if (plan.isEmpty()) {
                say(context, name + ": not randomized");
            } else if (plan.get().rules() == null) {
                fail(context, name + ": not randomized, " + plan.get().problem());
            } else {
                DimensionPlan rules = plan.get().rules();
                DimensionSettings settings = rules.settings();
                say(context, name + ": mode=" + settings.mode().id() + " preset=" + settings.preset().id()
                        + " intensity=" + settings.intensity() + "% pool=" + rules.pool().size()
                        + " rules=" + rules.fingerprint());
            }
        }
        return 1;
    }

    private static int showSeed(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ModConfig config = runtime().generation().loaded().config();
        ServerLevel level = context.getSource().getLevel();
        DimensionSettings settings = config.activeSettings(Compat.dimensionId(level));
        say(context, "configured seed: '" + config.defaults().seed() + "'");
        if (settings != null) {
            say(context, "seed in " + Compat.dimensionId(level) + ": '" + settings.seed() + "', derived value "
                    + DimensionPlan.deriveSeed(level.getSeed(), settings.seed(), Compat.dimensionId(level)));
        }
        return 1;
    }

    private static int setChoice(CommandContext<CommandSourceStack> context, String key, List<String> values,
                                 String dimension) throws CommandSyntaxException {
        String value = StringArgumentType.getString(context, "value");
        if (!values.contains(value)) {
            throw BAD_VALUE.create("Unknown " + key + " '" + value + "'. Expected one of: "
                    + String.join(", ", values));
        }
        return set(context, key, value, dimension);
    }

    private static int set(CommandContext<CommandSourceStack> context, String key, Object value, String dimension)
            throws CommandSyntaxException {
        Consumer<JsonObject> change = document -> {
            JsonObject target = document;
            if (dimension != null) {
                JsonObject dimensions = child(document, "dimensions");
                target = child(dimensions, dimension);
            }
            if (value instanceof Boolean flag) {
                target.addProperty(key, flag);
            } else {
                target.addProperty(key, value.toString());
            }
        };
        ServerRuntime runtime = runtime();
        try {
            RandomBlockWorld.store().edit(change);
        } catch (IOException e) {
            throw BAD_VALUE.create("Nothing changed: " + e.getMessage());
        }
        ConfigStore.Loaded loaded = apply(context.getSource().getServer(), runtime);
        RandomBlockWorld.LOGGER.info("{} set {}={} for {}", context.getSource().getTextName(), key, value,
                dimension == null ? "all dimensions" : dimension);
        context.getSource().sendSuccess(() -> Component.literal("Set " + key + " to '" + value + "' for "
                + (dimension == null ? "the global default" : dimension) + ". " + ONLY_NEW), true);
        say(context, "The previous file was saved as randomblockworld.json.bak (comments are not kept).");
        if (dimension == null && !key.equals("enabled")
                && loaded.config().dimensions().values().stream().anyMatch(s -> overrides(s, key, value))) {
            say(context, "Note: at least one dimension has its own " + key + ", which still takes precedence.");
        }
        return 1;
    }

    private static boolean overrides(DimensionSettings settings, String key, Object value) {
        String actual = switch (key) {
            case "mode" -> settings.mode().id();
            case "preset" -> settings.preset().id();
            case "seed" -> settings.seed();
            default -> String.valueOf(value);
        };
        return !actual.equals(String.valueOf(value));
    }

    private static JsonObject child(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonObject()) {
            parent.add(key, new JsonObject());
        }
        return parent.getAsJsonObject(key);
    }

    private static ConfigStore.Loaded apply(MinecraftServer server, ServerRuntime runtime) {
        ConfigStore.Loaded loaded = RandomBlockWorld.reload(runtime);
        // The permission level may have changed, which alters each player's command tree.
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            server.getCommands().sendCommands(player);
        }
        return loaded;
    }

    private static int reload(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ConfigStore.Loaded loaded = apply(context.getSource().getServer(), runtime());
        loaded.warnings().forEach(warning -> say(context, "warning: " + warning));
        if (loaded.source() != ConfigStore.Source.FILE) {
            loaded.errors().forEach(error -> fail(context, "error: " + error));
            fail(context, "Reload rejected; the running configuration is unchanged and the file was not touched.");
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Configuration reloaded. " + ONLY_NEW), true);
        return 1;
    }

    private static int stats(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Stats.Snapshot stats = runtime().stats().snapshot();
        say(context, "chunks randomized: " + stats.chunks() + ", skipped: " + stats.skipped()
                + ", failed: " + stats.failures());
        say(context, "blocks examined: " + stats.examined() + ", replaced: " + stats.replaced()
                + ", kept by structures: " + stats.keptByStructure() + ", budget fallbacks: "
                + stats.budgetFallbacks());
        say(context, String.format(Locale.ROOT, "average time per chunk: %.3f ms", stats.averageMillisPerChunk()));
        return 1;
    }

    private static int validate(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerRuntime.Generation generation = runtime().generation();
        ConfigParser.Result result;
        try {
            result = RandomBlockWorld.store().check();
        } catch (IOException e) {
            throw BAD_VALUE.create("Cannot read the configuration file: " + e.getMessage());
        }
        result.warnings().forEach(warning -> say(context, "warning: " + warning));
        if (!result.ok()) {
            result.errors().forEach(error -> fail(context, "error: " + error));
            return 0;
        }

        MinecraftServer server = context.getSource().getServer();
        Registry<Structure> structures = ChunkCompat.structures(server.registryAccess());
        Set<String> blockSelectors = new HashSet<>();
        for (BlockInfo block : generation.catalog().infos()) {
            blockSelectors.add(block.id());
            block.tags().forEach(tag -> blockSelectors.add("#" + tag));
        }
        Set<String> structureSelectors = new HashSet<>();
        for (Structure structure : structures) {
            structureSelectors.add(String.valueOf(structures.getKey(structure)));
            structures.wrapAsHolder(structure).tags()
                    .forEach(tag -> structureSelectors.add("#" + tag.location()));
        }

        int problems = 0;
        ModConfig config = result.config();
        for (ServerLevel level : server.getAllLevels()) {
            String name = Compat.dimensionId(level);
            DimensionSettings settings = config.activeSettings(name);
            if (settings == null) {
                say(context, name + ": not randomized");
                continue;
            }
            List<String> unknown = new ArrayList<>();
            List<String> blocks = new ArrayList<>(settings.whitelist());
            blocks.addAll(settings.blacklist());
            blocks.addAll(settings.protectedBlocks());
            blocks.addAll(settings.weights().keySet());
            blocks.stream().filter(s -> !blockSelectors.contains(s)).forEach(unknown::add);
            settings.protectedStructures().stream().filter(s -> !structureSelectors.contains(s)).forEach(unknown::add);
            // Presets name some blocks and structures that older versions lack.
            unknown.removeIf(id -> settings.preset().protectedBlocks().contains(id)
                    || settings.preset().protectedStructures().contains(id));
            if (!unknown.isEmpty()) {
                problems++;
                fail(context, name + ": unknown ids or tags (ignored): "
                        + String.join(", ", unknown.stream().distinct().limit(10).toList()));
            }
            try {
                DimensionPlan plan = DimensionPlan.compile(generation.catalog().infos(), settings, level.getSeed(),
                        name);
                say(context, name + ": " + plan.pool().size() + " blocks can appear");
            } catch (DimensionPlan.EmptyPoolException e) {
                problems++;
                fail(context, name + ": " + e.getMessage());
            }
            List<String> exposed = Preset.ESSENTIAL_BLOCKS.stream()
                    .filter(id -> generation.catalog().infos().stream().anyMatch(
                            b -> b.id().equals(id) && DimensionPlan.isReplaceable(b, settings)))
                    .toList();
            if (!exposed.isEmpty()) {
                problems++;
                fail(context, name + ": progression blocks that CAN be replaced: " + String.join(", ", exposed));
            }
        }
        say(context, (problems == 0 ? "No problems found." : problems + " problem(s) found.")
                + " This does not prove the game can be finished with these settings.");
        return problems == 0 ? 1 : 0;
    }

    private static int inspect(CommandContext<CommandSourceStack> context, BlockPos pos, String originalId)
            throws CommandSyntaxException {
        ServerRuntime.Generation generation = runtime().generation();
        ServerLevel level = context.getSource().getLevel();
        // Never generate terrain just to answer a diagnostic question.
        if (level.isOutsideBuildHeight(pos) || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
            throw BAD_VALUE.create("That position is outside the world or its chunk is not loaded.");
        }
        BlockCatalog catalog = generation.catalog();
        int current = BuiltInRegistries.BLOCK.getId(level.getBlockState(pos).getBlock());
        BlockInfo block = catalog.infos().get(current);
        ChunkAccess chunk = level.getChunk(pos);
        String mark = ChunkMarks.get(chunk);

        say(context, pos.toShortString() + " in " + Compat.dimensionId(level) + ": " + block.id());
        say(context, mark == null ? "chunk was not randomized" : "chunk was randomized with rules " + mark);

        Optional<ServerRuntime.Plan> found = generation.plan(level);
        if (found.isEmpty() || found.get().rules() == null) {
            say(context, "this dimension is currently not randomized");
            return 1;
        }
        DimensionPlan rules = found.get().rules();
        DimensionSettings settings = rules.settings();
        if (mark != null && !mark.equals(rules.fingerprint())) {
            say(context, "current rules are " + rules.fingerprint() + ", so predictions below may not match");
        }
        String keep = DimensionPlan.keepReason(block, settings);
        say(context, keep == null ? "this block type can be replaced" : "never replaced: " + keep);
        String pool = DimensionPlan.poolRejection(block, settings);
        say(context, pool == null ? "this block can appear as a replacement" : "never placed: " + pool);

        boolean inStructure = StructureProtection.boxes(level, chunk, settings.protectedStructures(),
                        (x, z) -> Pipeline.structureStarts(level, x, z))
                .stream().anyMatch(box -> box.contains(pos.getX(), pos.getY(), pos.getZ()));
        say(context, inStructure ? "inside a protected structure" : "not inside a protected structure");

        say(context, "intensity selects this position: " + (rules.selects(pos.getX(), pos.getY(), pos.getZ())
                ? "yes" : "no"));
        int original = -1;
        if (originalId != null) {
            for (int i = 0; i < catalog.infos().size(); i++) {
                if (catalog.infos().get(i).id().equals(originalId.contains(":") ? originalId
                        : "minecraft:" + originalId)) {
                    original = i;
                }
            }
            if (original < 0) {
                throw BAD_VALUE.create("Unknown block '" + originalId + "'");
            }
        }
        boolean needsOriginal = settings.mode() == RandomMode.BLOCK_TYPE || settings.mode() == RandomMode.PER_CHUNK;
        if (needsOriginal && original < 0) {
            say(context, "mode " + settings.mode().id() + " depends on the original block; add its id to see the result");
        } else {
            int choice = rules.choose(Math.max(original, 0), pos.getX(), pos.getY(), pos.getZ());
            say(context, "deterministic replacement: " + catalog.infos().get(choice).id()
                    + (rules.isExpensive(choice) ? " (may fall back if the chunk's budget was spent)" : ""));
        }
        return 1;
    }
}
