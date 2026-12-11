package com.kuronami.guide.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.Constants;
import com.kuronami.guide.platform.Services;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The player's bookmarks in each book ({@code config/kuronami_guide-bookmarks.json}): at most {@link #MAX_BOOKMARKS}
 * pages per book, kept in the order they were pinned. Written beside itself and moved over, like the other client
 * stores, so a crash mid-write never leaves a cut-off file.
 */
public final class BookBookmarks {

    /** How many pages one book may hold: the fore-edge tabs are ten. */
    public static final int MAX_BOOKMARKS = 10;

    private final Path file;
    private final Map<String, List<String>> marks = new LinkedHashMap<>();

    private static BookBookmarks shared;

    /** A store over one file; the file is read now (a missing or broken one reads as no bookmarks). */
    public BookBookmarks(Path file) {
        this.file = file;
        load();
    }

    /** The store over the client's own file, made on first use. */
    public static synchronized BookBookmarks get() {
        if (shared == null) {
            shared = new BookBookmarks(Services.PLATFORM.getGameDir().resolve("config")
                    .resolve(Constants.MOD_ID + "-bookmarks.json"));
        }
        return shared;
    }

    /** This book's bookmarked pages, in the order they were pinned. */
    public synchronized List<String> list(String bookId) {
        List<String> held = bookId == null ? null : marks.get(bookId);
        return held == null ? List.of() : List.copyOf(held);
    }

    public synchronized boolean contains(String bookId, String nodeKey) {
        List<String> held = bookId == null ? null : marks.get(bookId);
        return held != null && nodeKey != null && held.contains(nodeKey);
    }

    /**
     * Pins a page, or unpins it when it is pinned already; returns whether the page is pinned afterwards. A book
     * already holding {@link #MAX_BOOKMARKS} pages keeps them all: the new pin is refused, never pushed over the
     * oldest.
     */
    public synchronized boolean toggle(String bookId, String nodeKey) {
        if (bookId == null || nodeKey == null) {
            return false;
        }
        List<String> held = marks.computeIfAbsent(bookId, k -> new ArrayList<>());
        if (held.remove(nodeKey)) {
            save();
            return false;
        }
        if (held.size() >= MAX_BOOKMARKS) {
            return false;
        }
        held.add(nodeKey);
        save();
        return true;
    }

    public synchronized void remove(String bookId, String nodeKey) {
        List<String> held = bookId == null ? null : marks.get(bookId);
        if (held != null && held.remove(nodeKey)) {
            save();
        }
    }

    /** The colour of a bookmark tab: the four tab colours rotate by slot, any slot included. */
    public static int colorIndex(int slot) {
        return Math.floorMod(slot, 4);
    }

    private void load() {
        if (file == null || !Files.exists(file)) {
            return;
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (parsed != null && parsed.isJsonObject()
                    && parsed.getAsJsonObject().has("bookmarks")
                    && parsed.getAsJsonObject().get("bookmarks").isJsonObject()) {
                for (Map.Entry<String, JsonElement> book : parsed.getAsJsonObject()
                        .getAsJsonObject("bookmarks").entrySet()) {
                    if (!book.getValue().isJsonArray()) {
                        continue;
                    }
                    List<String> held = new ArrayList<>();
                    for (JsonElement e : book.getValue().getAsJsonArray()) {
                        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()
                                && held.size() < MAX_BOOKMARKS) {
                            held.add(e.getAsString());
                        }
                    }
                    marks.put(book.getKey(), held);
                }
            }
        } catch (IOException | RuntimeException ex) {
            warn("Could not read the bookmarks {}, starting fresh: {}", file, ex.toString());
            marks.clear();
        }
    }

    private void save() {
        if (file == null) {
            return;
        }
        try {
            JsonObject out = new JsonObject();
            JsonObject books = new JsonObject();
            for (Map.Entry<String, List<String>> book : marks.entrySet()) {
                JsonArray keys = new JsonArray();
                book.getValue().forEach(keys::add);
                books.add(book.getKey(), keys);
            }
            out.add("bookmarks", books);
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
            warn("Could not write the bookmarks {}: {}", file, ex.toString());
        }
    }

    /** A failure to write the log must never fail the store itself. */
    private static void warn(String format, Object... args) {
        try {
            Constants.LOG.warn(format, args);
        } catch (Throwable ignored) {
            // no logger on this classpath (unit tests): the store goes on without a word
        }
    }
}
