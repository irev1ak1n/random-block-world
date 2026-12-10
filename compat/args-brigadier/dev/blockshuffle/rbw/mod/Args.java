package dev.blockshuffle.rbw.mod;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

final class Args {
    private Args() {
    }

    static ArgumentType<String> word() {
        return StringArgumentType.word();
    }

    static ArgumentType<String> string() {
        return StringArgumentType.string();
    }

    static ArgumentType<String> greedyString() {
        return StringArgumentType.greedyString();
    }

    static SuggestionProvider<CommandSourceStack> suggestions(
            Function<SuggestionsBuilder, CompletableFuture<Suggestions>> source) {
        return (context, builder) -> source.apply(builder);
    }
}
