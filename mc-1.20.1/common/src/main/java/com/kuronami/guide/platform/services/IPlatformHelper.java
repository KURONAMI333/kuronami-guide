package com.kuronami.guide.platform.services;

import org.jetbrains.annotations.Nullable;
import com.kuronami.guide.network.GuidePayload;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.util.Map;

public interface IPlatformHelper {

    String getPlatformName();

    boolean isModLoaded(String modId);

    /** The display name the mod gives itself, or null when that mod is not loaded. */
    @Nullable
    default String modDisplayName(String modId) {
        return null;
    }

    boolean isDevelopmentEnvironment();

    /** The game directory (instance folder on the client, server folder on a dedicated server). */
    Path getGameDir();

    /** Sends a payload that was registered on both loaders as server-to-client. */
    void sendToPlayer(ServerPlayer player, GuidePayload payload);

    /** Opens the progression screen. Called from the guide book on the client only. */
    void openProgressionScreen();

    /** Opens the progression screen on one quest; an empty key opens the usual last-viewed place. */
    default void openProgressionScreen(String node) {
        openProgressionScreen();
    }

    /**
     * Opens one book directly, or — with a null or empty id — the library when several books are visible and the
     * usual progression screen otherwise. Called from the guide book item on the client only.
     */
    default void openBookScreen(String bookId) {
        openProgressionScreen();
    }

    /** The display title for a bound book id; the raw id on a dedicated server or when no client model exists. */
    default String boundBookTitle(String bookId) {
        return bookId;
    }

    /**
     * Whether using the guide book may open a book at all ({@code features.book_item}), read from the synced
     * client model. A bound copy opens only its own book, a plain copy only when some book in the pack may open
     * from an item. Without a synced model the item still opens. Default (dedicated server): always allowed.
     */
    default boolean allowsBookItemOpen(String boundBookId) {
        return true;
    }

    /**
     * Reads files of a client resource pack folder into memory, keyed by {@code assets/<namespace>/<path>}.
     * <p>
     * Import commands need the books a client mod ships (Patchouli, Modonomicon, GuideME), which exist only in the
     * client's resource manager. A dedicated server has no client assets, so the default returns an empty map.
     *
     * @param folder the resource pack folder to read, for example {@code patchouli_books}
     * @param suffix only files whose path ends with this suffix are read
     * @return the file contents keyed by their pack path; empty when unavailable
     */
    default Map<String, String> readClientAssets(String folder, String suffix) {
        return Map.of();
    }

    default String getEnvironmentName() {
        return isDevelopmentEnvironment() ? "development" : "production";
    }
}
