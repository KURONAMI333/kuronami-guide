package com.kuronami.guide.server;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Version adapter: 26.1.2-26.3 expose {@code SharedSuggestionProvider.suggest} and accept plain
 * {@code SuggestionProvider} lambdas. 26.4 removed that class and refuses unwrapped lambdas, so the
 * {@code mc264} copy of this file wraps them with {@code SuggestionProviders.serverOnly} instead.
 */
public final class Suggest {

    private Suggest() {
    }

    /** A suggestion callback that already has the source unpacked. */
    @FunctionalInterface
    public interface Provider {
        CompletableFuture<Suggestions> get(@Nullable MinecraftServer server, @Nullable ServerPlayer player,
                                           CommandContext<?> context, SuggestionsBuilder builder) throws CommandSyntaxException;
    }

    public static SuggestionProvider<CommandSourceStack> provider(Provider fn) {
        return (c, b) -> {
            CommandSourceStack src = c.getSource();
            ServerPlayer p = src.getEntity() instanceof ServerPlayer sp ? sp : null;
            return fn.get(src.getServer(), p, c, b);
        };
    }

    public static SuggestionProvider<CommandSourceStack> provider(
            Function<SuggestionsBuilder, CompletableFuture<Suggestions>> fn) {
        return provider((server, player, c, b) -> fn.apply(b));
    }

    public static CompletableFuture<Suggestions> suggest(Iterable<String> values, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(values, builder);
    }

    public static CompletableFuture<Suggestions> suggest(Stream<String> values, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(values, builder);
    }
}
