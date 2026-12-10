package dev.blockshuffle.rbw.mod;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

final class Args {
    private Args() {
    }

    static ArgumentType<String> word() {
        return StringArgument.word();
    }

    static ArgumentType<String> string() {
        return StringArgument.string();
    }

    static ArgumentType<String> greedyString() {
        return StringArgument.greedyString();
    }

    static SuggestionProvider<CommandSourceStack> suggestions(
            Function<SuggestionsBuilder, CompletableFuture<Suggestions>> source) {
        return SuggestionProviders.serverOnly((server, context, builder) -> source.apply(builder));
    }
}
