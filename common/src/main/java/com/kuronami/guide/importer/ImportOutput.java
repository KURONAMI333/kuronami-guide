package com.kuronami.guide.importer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Collects converted data and writes it as a data pack ({@code data/<ns>/progression/...}), plus a report of
 * everything that was counted, skipped on purpose, or could not be mapped.
 * <p>
 * {@link #writeV2To(Path)} writes the guide v2 layout ({@code books/}, {@code chapters/}, markdown {@code pages/} and
 * scene files) from the same collected data, so every source importer fills one output and the caller chooses the
 * format to write. The slug and file-reading helpers are shared by the text-based importers (Patchouli, Modonomicon,
 * GuideME) that build their keys and bodies here.
 */
public final class ImportOutput {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public final String namespace;
    public final Map<String, JsonObject> chapters = new LinkedHashMap<>();
    public final Map<String, JsonObject> books = new LinkedHashMap<>();
    /** Markdown pages keyed by {@code <chapter>/<id>}, written as {@code pages/<chapter>/<id>.md}. */
    public final Map<String, String> pages = new LinkedHashMap<>();
    /** Guide scenes keyed by scene id, written as {@code data/<ns>/kuronami_guide/scenes/<id>.json}. */
    public final Map<String, JsonObject> scenes = new LinkedHashMap<>();
    public final Map<String, JsonObject> patches = new LinkedHashMap<>();
    public final Map<String, JsonObject> tables = new LinkedHashMap<>();
    public final JsonArray groups = new JsonArray();
    public final Map<String, JsonObject> lang = new TreeMap<>();
    public final Map<String, Integer> counts = new TreeMap<>();
    public final Map<String, Integer> unmapped = new TreeMap<>();
    public final Map<String, Integer> notes = new TreeMap<>();
    /** Lang prefix of every task and reward by its (lower-case) id, so lang-file text lands next to its quest. */
    public final Map<String, String> textPrefix = new java.util.HashMap<>();
    /** File-level defaults (FTB Quests data.snbt) kept as settings.json. */
    public JsonObject settings;

    public ImportOutput(String namespace) {
        this.namespace = namespace;
    }

    public void count(String key, int n) {
        counts.merge(key, n, Integer::sum);
    }

    public void unknown(String where, String key) {
        unmapped.merge(where + "." + key, 1, Integer::sum);
    }

    public void note(String what) {
        notes.merge(what, 1, Integer::sum);
    }

    public void text(String locale, String key, JsonElement value) {
        String v;
        if (value.isJsonArray()) {
            StringBuilder b = new StringBuilder();
            for (JsonElement e : value.getAsJsonArray()) {
                if (!b.isEmpty()) {
                    b.append('\n');
                }
                b.append(e.isJsonPrimitive() ? e.getAsString() : e.toString());
            }
            v = b.toString();
        } else {
            v = value.isJsonPrimitive() ? value.getAsString() : value.toString();
        }
        lang.computeIfAbsent(locale, k -> new JsonObject()).addProperty(key, v);
    }

    /** Writes a data pack folder at {@code root} (replacing files with the same names, leaving others alone). */
    public void writeTo(Path root) throws IOException {
        Path base = root.resolve("data").resolve(namespace).resolve("progression");
        // a re-import replaces the previous one: chapters deleted or renamed in the source must not linger
        deleteTree(base);
        Files.createDirectories(base);
        write(root.resolve("pack.mcmeta"), mcmeta());
        for (Map.Entry<String, JsonObject> e : chapters.entrySet()) {
            write(base.resolve("chapters").resolve(e.getKey() + ".json"), e.getValue());
        }
        for (Map.Entry<String, JsonObject> e : patches.entrySet()) {
            write(base.resolve("patches").resolve(e.getKey() + ".json"), e.getValue());
        }
        for (Map.Entry<String, JsonObject> e : tables.entrySet()) {
            write(base.resolve("reward_tables").resolve(e.getKey() + ".json"), e.getValue());
        }
        if (!groups.isEmpty()) {
            write(base.resolve("groups.json"), groups);
        }
        if (settings != null) {
            write(base.resolve("settings.json"), settings);
        }
        for (Map.Entry<String, JsonObject> e : lang.entrySet()) {
            write(base.resolve("lang").resolve(e.getKey() + ".json"), e.getValue());
        }
        write(root.resolve("import_report_" + namespace + ".json"), report());
    }

    /**
     * Writes the guide v2 layout at {@code root}: books, chapters, markdown pages and scene JSON under
     * {@code data/<ns>/kuronami_guide/} ({@code pages/<chapter>/<id>.md}, {@code scenes/<id>.json}), plus
     * {@code pack.mcmeta} and the import report.
     * <p>
     * Scenes live in {@code data/} because the server reads them from the guide data and sends them to clients with the
     * rest of the bundle; they are written below the same folder {@link #deleteTree} clears, so a re-import replaces
     * them along with the chapters instead of leaving an old scene behind.
     * <p>
     * A source that only has quests (FTB Quests, Pufferfish's Skills) gets a synthesized {@code books/default.json}
     * whose chapters keep their nodes as {@code items}, so the same reader handles every format. The collected
     * {@link #chapters} map is copied before it is rewritten, so the caller can inspect the original afterwards.
     */
    public void writeV2To(Path root) throws IOException {
        Path data = root.resolve("data").resolve(namespace).resolve("kuronami_guide");
        // a re-import replaces the previous one: chapters deleted or renamed in the source must not linger
        deleteTree(data);
        Files.createDirectories(data);
        write(root.resolve("pack.mcmeta"), mcmeta());
        boolean synthesizeBook = books.isEmpty() && !chapters.isEmpty();
        if (synthesizeBook) {
            write(data.resolve("books").resolve("default.json"), defaultBook());
        } else {
            for (Map.Entry<String, JsonObject> e : books.entrySet()) {
                write(safeFile(data.resolve("books"), e.getKey(), ".json"), e.getValue());
            }
        }
        for (Map.Entry<String, JsonObject> e : chapters.entrySet()) {
            JsonObject chapter = synthesizeBook ? withItemsAndDefaultBook(e.getValue()) : e.getValue();
            write(safeFile(data.resolve("chapters"), e.getKey(), ".json"), chapter);
        }
        for (Map.Entry<String, String> e : pages.entrySet()) {
            write(safeFile(data.resolve("pages"), e.getKey(), ".md"), e.getValue());
        }
        for (Map.Entry<String, JsonObject> e : tables.entrySet()) {
            write(safeFile(data.resolve("reward_tables"), e.getKey(), ".json"), e.getValue());
        }
        for (Map.Entry<String, JsonObject> e : patches.entrySet()) {
            write(safeFile(data.resolve("patches"), e.getKey(), ".json"), e.getValue());
        }
        // chapter groups and book-wide settings keep their own files in v2, as they do in v1's progression/ tree
        if (!groups.isEmpty()) {
            write(data.resolve("groups.json"), groups);
        }
        if (settings != null) {
            write(data.resolve("settings.json"), settings);
        }
        for (Map.Entry<String, JsonObject> e : lang.entrySet()) {
            write(safeFile(data.resolve("lang"), e.getKey(), ".json"), e.getValue());
        }
        // scenes are removed with the rest of the guide data above, so a re-import never leaves an old scene behind
        for (Map.Entry<String, JsonObject> e : scenes.entrySet()) {
            write(safeFile(data.resolve("scenes"), e.getKey(), ".json"), e.getValue());
        }
        write(root.resolve("import_report_" + namespace + ".json"), report());
    }

    /** The conversion report: how much was converted, and everything that had no place in the guide. */
    public JsonObject report() {
        JsonObject r = new JsonObject();
        r.add("counts", GSON.toJsonTree(counts));
        r.add("unmapped", GSON.toJsonTree(unmapped));
        r.add("notes", GSON.toJsonTree(notes));
        return r;
    }

    /** The book a quest-only source gets, matching the features the shipped guide books rely on. */
    private JsonObject defaultBook() {
        JsonObject book = new JsonObject();
        JsonObject icon = new JsonObject();
        icon.addProperty("id", "minecraft:book");
        book.add("icon", icon);
        JsonArray list = new JsonArray();
        for (String id : chapters.keySet()) {
            list.add(id);
        }
        book.add("chapters", list);
        if (settings != null) {
            book.add("settings", settings.deepCopy());
        }
        book.add("features", defaultFeatures());
        book.addProperty("order", "free");
        return book;
    }

    /** The features of a book written by the quest importers (FTB Quests, Pufferfish, editor). */
    public static JsonObject defaultFeatures() {
        JsonObject features = new JsonObject();
        features.addProperty("open_without_book", true);
        features.addProperty("book_item", true);
        features.addProperty("lookup_key", true);
        features.addProperty("sign", true);
        features.addProperty("hud", true);
        features.addProperty("quest_with_text", true);
        features.addProperty("reveal", "same_tier");
        features.addProperty("auto_claim", true);
        features.addProperty("tasks", true);
        features.addProperty("rewards", true);
        features.addProperty("points", true);
        return features;
    }

    /**
     * The features of a book imported from a reading format (Modonomicon, Patchouli, GuideME): its pages carry text and
     * scenes only, so nothing may auto-complete a page or claim a reward for it.
     */
    public static JsonObject readingFeatures() {
        JsonObject features = new JsonObject();
        features.addProperty("hud", false);
        features.addProperty("tasks", false);
        features.addProperty("rewards", false);
        features.addProperty("points", false);
        features.addProperty("auto_claim", false);
        return features;
    }

    /** A copy of the chapter with its v1 {@code nodes} renamed to v2 {@code items} and owned by the default book. */
    private static JsonObject withItemsAndDefaultBook(JsonObject source) {
        JsonObject chapter = source.deepCopy();
        JsonElement nodes = chapter.remove("nodes");
        if (nodes != null && nodes.isJsonObject() && !chapter.has("items")) {
            chapter.add("items", nodes);
        }
        chapter.addProperty("book", "default");
        return chapter;
    }

    /**
     * A source key to a lower-case id under {@code [a-z0-9_/-]}. Empty input still yields {@code x}, so a missing
     * title never produces an empty file or directory name. Callers that use the slug as a single path segment
     * flatten {@code /} themselves.
     */
    public static String slug(String value) {
        if (value == null) {
            return "x";
        }
        String lower = value.toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '/';
            b.append(ok ? c : '_');
        }
        String s = b.toString().replaceAll("/+", "/").replaceAll("^[-_/]+|[-_/]+$", "");
        return s.isEmpty() ? "x" : s;
    }

    /** Every regular file under {@code root} keyed by its {@code /}-separated relative path, in sorted order. */
    public static Map<String, String> readFiles(Path root) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        if (root == null || !Files.isDirectory(root)) {
            return files;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : walk.filter(Files::isRegularFile).sorted().toList()) {
                String key = root.relativize(file).toString().replace('\\', '/');
                files.put(key, Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        return files;
    }

    /** Resolves {@code key} below {@code root}, refusing absolute, parent and Windows-separator segments. */
    private static Path safeFile(Path root, String key, String suffix) {
        String[] parts = key.split("/", -1);
        Path path = root;
        for (int i = 0; i < parts.length; i++) {
            String segment = parts[i];
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")
                    || segment.indexOf('\\') >= 0 || segment.indexOf(':') >= 0) {
                throw new IllegalArgumentException("unsafe guide file key: " + key);
            }
            if (i == parts.length - 1) {
                segment = segment + suffix;
            }
            path = path.resolve(segment);
        }
        return path;
    }

    private static JsonObject mcmeta() {
        JsonObject pack = new JsonObject();
        pack.addProperty("pack_format", 48);
        pack.addProperty("description", "Kuronami's Guide: imported quests and skills");
        JsonObject root = new JsonObject();
        root.add("pack", pack);
        return root;
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    private static void write(Path file, JsonElement json) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(json), StandardCharsets.UTF_8);
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}
