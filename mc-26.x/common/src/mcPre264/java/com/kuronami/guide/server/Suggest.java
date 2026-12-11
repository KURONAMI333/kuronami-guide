package com.kuronami.guide.server;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.SharedSuggestionProvider;

import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/** Version adapter: 26.1.2-26.3 expose {@code SharedSuggestionProvider.suggest}; 26.4 removed that class. */
public final class Suggest {

    private Suggest() {
    }

    public static CompletableFuture<Suggestions> suggest(Iterable<String> values, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(values, builder);
    }

    public static CompletableFuture<Suggestions> suggest(Stream<String> values, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(values, builder);
    }
}
