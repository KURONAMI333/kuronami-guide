package com.kuronami.guide.server;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Version adapter: 26.4 removed {@code SharedSuggestionProvider} (the static helpers now live on
 * {@code SuggestionContext}) and rejects bare {@code SuggestionProvider} lambdas when commands are
 * registered, so every custom suggester goes through {@code SuggestionProviders.serverOnly}.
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
        return SuggestionProviders.serverOnly((server, ctx, b) -> {
            SuggestionContext sc = ctx.getSource();
            ServerPlayer p = sc.entity() instanceof ServerPlayer sp ? sp : null;
            MinecraftServer srv = server != null ? server : sc.server();
            return fn.get(srv, p, ctx, b);
        });
    }

    public static SuggestionProvider<CommandSourceStack> provider(
            Function<SuggestionsBuilder, CompletableFuture<Suggestions>> fn) {
        return provider((server, player, c, b) -> fn.apply(b));
    }

    public static CompletableFuture<Suggestions> suggest(Iterable<String> values, SuggestionsBuilder builder) {
        return SuggestionContext.suggest(values, builder);
    }

    public static CompletableFuture<Suggestions> suggest(Stream<String> values, SuggestionsBuilder builder) {
        return SuggestionContext.suggest(values, builder);
    }
}
