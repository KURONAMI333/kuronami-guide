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
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Which nodes the player has already opened ({@code config/kuronami_guide-read.json}), kept on the client like the
 * client settings: written beside itself and moved over, so a crash mid-write never leaves a cut-off file, and a
 * file that cannot be read starts empty instead of stopping the guide.
 */
public final class BookReadState {

    private final Path file;
    private final Set<String> read = new LinkedHashSet<>();

    private static BookReadState shared;

    /** A store over one file; the file is read now (a missing or broken one reads as nothing read yet). */
    public BookReadState(Path file) {
        this.file = file;
        load();
    }

    /** The store over the client's own file, made on first use. */
    public static synchronized BookReadState get() {
        if (shared == null) {
            shared = new BookReadState(Services.PLATFORM.getGameDir().resolve("config")
                    .resolve(Constants.MOD_ID + "-read.json"));
        }
        return shared;
    }

    public synchronized boolean isRead(String nodeKey) {
        return nodeKey != null && read.contains(nodeKey);
    }

    /** Patchouli {@code read_by_default} entries count as read before they are opened. */
    public synchronized boolean isRead(String nodeKey, boolean readByDefault) {
        return readByDefault || isRead(nodeKey);
    }

    public synchronized void markRead(String nodeKey) {
        if (nodeKey != null && read.add(nodeKey)) {
            save();
        }
    }

    public synchronized void markAllRead(Collection<String> nodeKeys) {
        markAllRead(nodeKeys, Set.of());
    }

    /** {@code readByDefault} keys are already read, so they are skipped instead of persisted. */
    public synchronized void markAllRead(Collection<String> nodeKeys, Set<String> readByDefault) {
        if (nodeKeys == null) {
            return;
        }
        boolean changed = false;
        for (String key : nodeKeys) {
            if (key != null && (readByDefault == null || !readByDefault.contains(key))) {
                changed |= read.add(key);
            }
        }
        if (changed) {
            save();
        }
    }

    public synchronized int unreadCount(Collection<String> nodeKeys) {
        return unreadCount(nodeKeys, Set.of());
    }

    /** Keys in {@code readByDefault} count as read here too. */
    public synchronized int unreadCount(Collection<String> nodeKeys, Set<String> readByDefault) {
        if (nodeKeys == null) {
            return 0;
        }
        int unseen = 0;
        for (String key : nodeKeys) {
            if (key == null || (readByDefault == null || !readByDefault.contains(key)) && !read.contains(key)) {
                unseen++;
            }
        }
        return unseen;
    }

    public synchronized int readCount(Collection<String> nodeKeys) {
        return readCount(nodeKeys, Set.of());
    }

    public synchronized int readCount(Collection<String> nodeKeys, Set<String> readByDefault) {
        if (nodeKeys == null) {
            return 0;
        }
        int seen = 0;
        for (String key : nodeKeys) {
            if (key != null && (read.contains(key) || readByDefault != null && readByDefault.contains(key))) {
                seen++;
            }
        }
        return seen;
    }

    public synchronized void clear() {
        read.clear();
        save();
    }

    private void load() {
        if (file == null || !Files.exists(file)) {
            return;
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (parsed != null && parsed.isJsonObject()) {
                JsonArray saved = parsed.getAsJsonObject().has("read")
                        && parsed.getAsJsonObject().get("read").isJsonArray()
                        ? parsed.getAsJsonObject().getAsJsonArray("read") : null;
                if (saved != null) {
                    for (JsonElement e : saved) {
                        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                            read.add(e.getAsString());
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException ex) {
            warn("Could not read the read record {}, starting fresh: {}", file, ex.toString());
            read.clear();
        }
    }

    private void save() {
        if (file == null) {
            return;
        }
        try {
            JsonObject out = new JsonObject();
            JsonArray keys = new JsonArray();
            read.forEach(keys::add);
            out.add("read", keys);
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
            warn("Could not write the read record {}: {}", file, ex.toString());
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
