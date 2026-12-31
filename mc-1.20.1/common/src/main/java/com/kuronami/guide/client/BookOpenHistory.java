package com.kuronami.guide.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.Constants;
import com.kuronami.guide.platform.Services;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Lightweight client-side book opening history ({@code config/kuronami_guide-history.json}), mirroring
 * {@link BookReadState}: remembers which books the player has opened (for {@code first_open: "cover"} one-shot
 * welcomes) and the most recently opened book (for {@code settings.library.open_mode}). Stored atomically on the
 * client so server saves never grow.
 */
public final class BookOpenHistory {

    private final Path file;
    private final Set<String> openedBooks = new LinkedHashSet<>();
    private @Nullable String lastBookId;

    private static BookOpenHistory shared;

    public BookOpenHistory(@Nullable Path file) {
        this.file = file;
        load();
    }

    public static synchronized BookOpenHistory get() {
        if (shared == null) {
            shared = new BookOpenHistory(Services.PLATFORM.getGameDir().resolve("config")
                    .resolve(Constants.MOD_ID + "-history.json"));
        }
        return shared;
    }

    /** Whether the player has previously opened this book at least once. */
    public synchronized boolean hasOpenedBook(@Nullable String bookId) {
        return bookId != null && !bookId.isBlank() && openedBooks.contains(bookId);
    }

    /** Records that {@code bookId} was opened now, updating both the opened set and {@code lastBookId}. */
    public synchronized void recordOpen(@Nullable String bookId) {
        if (bookId == null || bookId.isBlank()) {
            return;
        }
        boolean changed = openedBooks.add(bookId);
        if (!bookId.equals(lastBookId)) {
            lastBookId = bookId;
            changed = true;
        }
        if (changed) {
            save();
        }
    }

    /** The most recently opened book id, or null when the player has not opened any book yet. */
    public synchronized @Nullable String lastBookId() {
        return lastBookId;
    }

    /** Clears recorded history (used by tests or explicit client reset). */
    public synchronized void clear() {
        openedBooks.clear();
        lastBookId = null;
        save();
    }

    /**
     * Pure selection rule for {@code settings.library.open_mode} when 2+ books are available:
     * <ul>
     *   <li>{@code "library"} (default): always returns {@code null} (open {@link BookLibraryScreen}).</li>
     *   <li>{@code "last_or_library"}: returns {@code lastBookId} when it is in {@code openableBookIds}, else {@code null}.</li>
     *   <li>{@code "featured_or_last"}: returns {@code lastBookId} when openable, else {@code featuredBookId} when
     *       openable, else the first openable book.</li>
     * </ul>
     */
    @Nullable
    static String selectInitialBook(@Nullable String openMode, @Nullable String lastBookId,
                                    List<String> openableBookIds, @Nullable String featuredBookId) {
        if (openableBookIds == null || openableBookIds.isEmpty()) {
            return null;
        }
        String mode = ClientModel.LibrarySettings.normalizeOpenMode(openMode);
        if ("library".equals(mode)) {
            return null;
        }
        if (lastBookId != null && openableBookIds.contains(lastBookId)) {
            return lastBookId;
        }
        if ("featured_or_last".equals(mode)) {
            if (featuredBookId != null && openableBookIds.contains(featuredBookId)) {
                return featuredBookId;
            }
            return openableBookIds.get(0);
        }
        return null;
    }

    private void load() {
        if (file == null || !Files.exists(file)) {
            return;
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (parsed != null && parsed.isJsonObject()) {
                JsonObject obj = parsed.getAsJsonObject();
                if (obj.has("opened") && obj.get("opened").isJsonArray()) {
                    for (JsonElement e : obj.getAsJsonArray("opened")) {
                        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                            String id = e.getAsString().trim();
                            if (!id.isEmpty()) {
                                openedBooks.add(id);
                            }
                        }
                    }
                }
                if (obj.has("last_book") && obj.get("last_book").isJsonPrimitive()
                        && obj.get("last_book").getAsJsonPrimitive().isString()) {
                    String last = obj.get("last_book").getAsString().trim();
                    lastBookId = last.isEmpty() ? null : last;
                }
            }
        } catch (IOException | RuntimeException ex) {
            warn("Could not read book history {}, starting fresh: {}", file, ex.toString());
            openedBooks.clear();
            lastBookId = null;
        }
    }

    private void save() {
        if (file == null) {
            return;
        }
        try {
            JsonObject out = new JsonObject();
            JsonArray arr = new JsonArray();
            openedBooks.forEach(arr::add);
            out.add("opened", arr);
            if (lastBookId != null) {
                out.addProperty("last_book", lastBookId);
            }
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(out), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            warn("Could not write book history {}: {}", file, ex.toString());
        }
    }

    private static void warn(String format, Object... args) {
        try {
            Constants.LOG.warn(format, args);
        } catch (Throwable ignored) {
            // no logger on this classpath (unit tests)
        }
    }
}
