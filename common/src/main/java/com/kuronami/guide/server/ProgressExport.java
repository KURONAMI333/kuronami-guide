package com.kuronami.guide.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.importer.ImportOutput;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The data half of {@code /kguide export}: picks one namespace out of the validated bundle (2026-10-20).
 * <p>
 * The namespace is matched as the bundle spells it. Sanitising it before matching turned {@code my-pack} and
 * {@code my.pack} into {@code my_pack}, which then matched no chapter at all. Minecraft's own namespace rule is
 * {@code [a-z0-9_.-]} (minus the two path segments that would escape a folder), and that is what a data pack folder
 * can hold, so only the display folder name is cleaned up.
 */
final class ProgressExport {

    static final String PACK_PREFIX = "kguide_export_";

    private ProgressExport() {
    }

    /** The namespace as Minecraft spells it, lower-cased; null when it cannot be a resource namespace. */
    static String validNamespace(String requested) {
        if (requested == null || requested.isEmpty()) {
            return null;
        }
        String ns = requested.toLowerCase(Locale.ROOT);
        if (ns.equals(".") || ns.equals("..")) {
            return null;
        }
        return ns.chars().allMatch(c -> c == '_' || c == '-' || c == '.'
                || c >= 'a' && c <= 'z' || c >= '0' && c <= '9') ? ns : null;
    }

    /** The datapack folder for a namespace; only this name is sanitised, never the namespace used for matching. */
    static String packFolder(String namespace) {
        return PACK_PREFIX + namespace.replaceAll("[^a-z0-9_.-]", "_");
    }

    /**
     * Collects the namespace's chapters, reward tables, groups, translations and dropped-node count. The validated
     * bundle has already lost the nodes the validator marked as ERROR; {@code dropped} says how many belonged here so
     * the command can report them instead of dropping them silently.
     */
    static ImportOutput collect(String namespace, JsonObject bundle, Map<String, JsonObject> langs, Set<String> dropped) {
        ImportOutput out = new ImportOutput(namespace);
        String prefix = namespace + ":";
        JsonObject chapters = bundle.has("chapters") && bundle.get("chapters").isJsonObject()
                ? bundle.getAsJsonObject("chapters") : new JsonObject();
        int nodes = 0;
        for (Map.Entry<String, JsonElement> e : chapters.entrySet()) {
            if (!e.getKey().startsWith(prefix) || !e.getValue().isJsonObject()) {
                continue;
            }
            JsonObject chapter = e.getValue().getAsJsonObject().deepCopy();
            out.chapters.put(e.getKey().substring(prefix.length()), chapter);
            JsonElement chapterNodes = chapter.get("nodes");
            if (chapterNodes != null && chapterNodes.isJsonObject()) {
                nodes += chapterNodes.getAsJsonObject().size();
            }
        }
        JsonObject tables = bundle.has("reward_tables") && bundle.get("reward_tables").isJsonObject()
                ? bundle.getAsJsonObject("reward_tables") : new JsonObject();
        for (Map.Entry<String, JsonElement> e : tables.entrySet()) {
            if (e.getKey().startsWith(prefix) && e.getValue().isJsonObject()) {
                out.tables.put(e.getKey().substring(prefix.length()), e.getValue().getAsJsonObject().deepCopy());
            }
        }
        JsonElement groups = bundle.get("groups");
        if (groups != null && groups.isJsonArray()) {
            for (JsonElement el : groups.getAsJsonArray()) {
                if (el.isJsonObject() && belongsToNamespace(el.getAsJsonObject(), namespace, prefix)) {
                    out.groups.add(el.deepCopy());
                }
            }
        }
        collectBooks(out, bundle, namespace, prefix);
        collectPagesAndScenes(out, bundle, prefix);
        int droppedHere = 0;
        for (String key : dropped) {
            if (key.startsWith(prefix)) {
                droppedHere++;
            }
        }
        // translations carry the namespace inside their key ("progression.<ns>...."); copy only this namespace's text
        int langKeys = 0;
        for (Map.Entry<String, JsonObject> locale : langs.entrySet()) {
            JsonObject selected = new JsonObject();
            for (Map.Entry<String, JsonElement> e : locale.getValue().entrySet()) {
                if (belongsTo(e.getKey(), namespace)) {
                    selected.add(e.getKey(), e.getValue().deepCopy());
                }
            }
            if (selected.size() > 0) {
                out.lang.put(locale.getKey(), selected);
                langKeys += selected.size();
            }
        }
        out.count("chapters", out.chapters.size());
        out.count("nodes", nodes);
        out.count("dropped_nodes", droppedHere);
        out.count("lang", langKeys);
        out.count("books", out.books.size());
        out.count("pages", out.pages.size());
        out.count("scenes", out.scenes.size());
        return out;
    }

    /** A group belongs here when it names the namespace, or when its id is a book of the namespace ({@code ns:...}). */
    private static boolean belongsToNamespace(JsonObject group, String namespace, String prefix) {
        if (group.has("namespace") && group.get("namespace").isJsonPrimitive()
                && namespace.equals(group.get("namespace").getAsString())) {
            return true;
        }
        return group.has("id") && group.get("id").isJsonPrimitive()
                && group.get("id").getAsString().startsWith(prefix);
    }

    /** Book files ride in {@code book_settings} as one flat object per book: the book's own {@code settings}
     *  contents spread out beside its top-level keys, with {@code features} and the derived auto-claim beside them.
     *  Rebuilding the book file puts the spread settings back under {@code settings}, drops the derived flag
     *  (features carries it), and recovers the title from {@code groups} and the chapter list from the chapters. */
    private static final Set<String> BOOK_TOP_LEVEL = Set.of("icon", "theme", "accent", "features", "macros",
            "palette", "backdrop", "sounds", "frame", "screen", "book_texture", "filler_texture", "open_sound",
            "flip_sound", "landing_text", "book_model", "recipe_panel", "recipe_panel_edge",
            "recipe_panel_texture");

    private static void collectBooks(ImportOutput out, JsonObject bundle, String namespace, String prefix) {
        if (!bundle.has("book_settings") || !bundle.get("book_settings").isJsonObject()) {
            return;
        }
        JsonObject bookSettings = bundle.getAsJsonObject("book_settings");
        for (Map.Entry<String, JsonElement> e : bookSettings.entrySet()) {
            if (!e.getKey().startsWith(prefix) || !e.getValue().isJsonObject()) {
                continue;
            }
            String bookId = e.getKey();
            String local = bookId.substring(prefix.length());
            JsonObject book = new JsonObject();
            JsonObject settings = new JsonObject();
            JsonObject source = e.getValue().getAsJsonObject();
            for (Map.Entry<String, JsonElement> kv : source.entrySet()) {
                String key = kv.getKey();
                if ("default_autoclaim_rewards".equals(key)) {
                    continue;
                }
                if ("settings".equals(key) && kv.getValue().isJsonObject()) {
                    for (Map.Entry<String, JsonElement> sv : kv.getValue().getAsJsonObject().entrySet()) {
                        settings.add(sv.getKey(), sv.getValue().deepCopy());
                    }
                } else if (BOOK_TOP_LEVEL.contains(key)) {
                    book.add(key, kv.getValue().deepCopy());
                } else {
                    settings.add(key, kv.getValue().deepCopy());
                }
            }
            String title = groupTitle(bundle, bookId);
            if (title != null && !title.isBlank()) {
                book.addProperty("title", title);
            }
            JsonArray chapterList = new JsonArray();
            for (Map.Entry<String, JsonObject> chapter : out.chapters.entrySet()) {
                JsonElement owner = chapter.getValue().get("book");
                if (owner != null && owner.isJsonPrimitive() && bookId.equals(owner.getAsString())) {
                    chapterList.add(chapter.getKey());
                }
            }
            if (chapterList.size() > 0) {
                book.add("chapters", chapterList);
            }
            if (settings.size() > 0) {
                book.add("settings", settings);
            }
            out.books.put(local, book);
        }
    }

    private static String groupTitle(JsonObject bundle, String bookId) {
        JsonElement groups = bundle.get("groups");
        if (groups == null || !groups.isJsonArray()) {
            return null;
        }
        for (JsonElement el : groups.getAsJsonArray()) {
            if (el.isJsonObject() && el.getAsJsonObject().has("id") && el.getAsJsonObject().has("title")
                    && bookId.equals(el.getAsJsonObject().get("id").getAsString())) {
                return el.getAsJsonObject().get("title").getAsString();
            }
        }
        return null;
    }

    /** Markdown bodies and scene files of this namespace, when the bundle copy carries them (export adds both). */
    private static void collectPagesAndScenes(ImportOutput out, JsonObject bundle, String prefix) {
        if (bundle.has("pages") && bundle.get("pages").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : bundle.getAsJsonObject("pages").entrySet()) {
                if (e.getKey().startsWith(prefix) && e.getValue().isJsonPrimitive()
                        && e.getValue().getAsJsonPrimitive().isString()) {
                    out.pages.put(e.getKey().substring(prefix.length()), e.getValue().getAsString());
                }
            }
        }
        if (bundle.has("scenes") && bundle.get("scenes").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : bundle.getAsJsonObject("scenes").entrySet()) {
                if (e.getKey().startsWith(prefix) && e.getValue().isJsonObject()) {
                    out.scenes.put(e.getKey().substring(prefix.length()),
                            e.getValue().getAsJsonObject().deepCopy());
                }
            }
        }
    }

    /** {@code progression.<ns>.} is how the readers and importers build every translation key. */
    private static boolean belongsTo(String key, String namespace) {
        return key.startsWith("progression." + namespace + ".")
                || key.startsWith(namespace + ".");
    }

    /** Writes the pack, refusing to replace a folder that is already there unless the caller passed {@code force}. */
    static void write(ImportOutput out, Path root, boolean force) throws IOException {
        if (Files.exists(root) && !force) {
            throw new FileAlreadyExistsException(root.toString());
        }
        out.writeV2To(root);
    }
}
