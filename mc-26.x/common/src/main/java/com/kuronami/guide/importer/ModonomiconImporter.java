package com.kuronami.guide.importer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Converts a Modonomicon book ({@code data/<ns>/modonomicon/books/<book>/}) into guide v2 books, chapters and markdown
 * pages.
 * <p>
 * A category becomes a chapter and an entry becomes a page. Modonomicon already stores entries on a coordinate grid,
 * so a converted entry keeps its {@code x}/{@code y}; the parent edges become {@code requires} and an
 * {@code entry_read} condition keeps the gate instead of losing it. Recipe, spotlight, image and text pages become the
 * guide's embed, item, image and markdown body, and every page type the guide cannot show is counted in the report.
 */
public final class ModonomiconImporter {

    private ModonomiconImporter() {
    }

    /** Converts every book found under {@code root} (a {@code data/} folder, a pack root or one book folder). */
    public static void convert(Path root, ImportOutput out) throws IOException {
        convert(ImportOutput.readFiles(root), out);
    }

    /** Converts a map of pack-relative path to file text. */
    public static void convert(Map<String, String> files, ImportOutput out) {
        Map<String, JsonObject> bookJson = new TreeMap<>();
        Map<String, JsonObject> categories = new TreeMap<>();
        Map<String, JsonObject> entries = new TreeMap<>();
        Map<String, List<JsonObject>> externalPages = new TreeMap<>();

        for (Map.Entry<String, String> file : files.entrySet()) {
            Source source = parse(file.getKey());
            if (source == null) {
                continue;
            }
            JsonObject json;
            try {
                json = JsonParser.parseString(file.getValue()).getAsJsonObject();
            } catch (RuntimeException ex) {
                out.note("modonomicon: " + source.kind + " '" + source.id + "' could not be read: " + ex.getMessage());
                continue;
            }
            switch (source.kind) {
                case "book" -> bookJson.put(source.book, json);
                case "category" -> categories.put(source.book + '\u0000' + source.category, json);
                case "entry" -> entries.put(source.book + '\u0000' + source.category + '\u0000' + source.id, json);
                case "page" -> externalPages
                        .computeIfAbsent(source.book + '\u0000' + source.category + '\u0000' + source.entry,
                                k -> new ArrayList<>())
                        .add(json);
                default -> out.note("modonomicon: unreadable path " + source.id);
            }
        }
        if (entries.isEmpty() && categories.isEmpty()) {
            out.note("modonomicon: no book files found");
            return;
        }

        // a category name is reused across books often; only then is the book prefixed, so one book keeps its ids
        Map<String, Integer> categoryNameCount = new HashMap<>();
        for (Map.Entry<String, JsonObject> e : categories.entrySet()) {
            categoryNameCount.merge(ImportOutput.slug(categoryId(e.getKey())), 1, Integer::sum);
        }
        Map<String, String> chapterIds = new HashMap<>();
        Set<String> books = new LinkedHashSet<>(bookJson.keySet());
        for (String key : categories.keySet()) {
            books.add(bookOf(key));
        }
        for (String key : entries.keySet()) {
            books.add(bookOf(key));
        }
        Map<String, String> bookIds = bookIds(books);
        for (Map.Entry<String, JsonObject> e : categories.entrySet()) {
            String book = bookOf(e.getKey());
            String category = categoryId(e.getKey());
            String slug = categoryNameCount.getOrDefault(ImportOutput.slug(category), 0) > 1
                    ? ImportOutput.slug(bookIds.get(book) + "_" + category) : ImportOutput.slug(category);
            chapterIds.put(e.getKey(), singleSegment(slug));
        }

        // entry page keys are built first, because a parent or condition may point at any entry in the book
        Map<String, String> pageKeys = new LinkedHashMap<>();
        Map<String, Integer> idCounts = new HashMap<>();
        for (Map.Entry<String, JsonObject> e : entries.entrySet()) {
            String book = bookOf(e.getKey());
            String category = categoryId(e.getKey());
            String chapter = chapterIds.computeIfAbsent(book + '\u0000' + category,
                    k -> singleSegment(ImportOutput.slug(category)));
            String base = singleSegment(ImportOutput.slug(entryId(e.getKey())));
            String id = base;
            int n = idCounts.merge(chapter + '\u0000' + base, 1, Integer::sum);
            if (n > 1) {
                id = base + "_" + n;
            }
            pageKeys.put(e.getKey(), chapter + "/" + id);
        }

        for (String book : books) {
            String id = bookIds.get(book);
            JsonObject json = bookJson.getOrDefault(book, new JsonObject());
            JsonObject model = new JsonObject();
            String name = str(json, "name");
            if (name != null && !name.isBlank()) {
                model.addProperty("name", name);
                // the group's display title; "name" stays for the existing book read
                model.addProperty("title", name);
            }
            model.add("icon", sourceIcon(json.get("icon")));
            JsonArray chapters = new JsonArray();
            List<Map.Entry<String, JsonObject>> owned = new ArrayList<>();
            for (Map.Entry<String, JsonObject> c : categories.entrySet()) {
                if (bookOf(c.getKey()).equals(book)) {
                    owned.add(c);
                }
            }
            owned.sort(Comparator.comparingInt((Map.Entry<String, JsonObject> c) -> sort(c.getValue()))
                    .thenComparing(c -> categoryId(c.getKey())));
            for (Map.Entry<String, JsonObject> c : owned) {
                chapters.add(chapterIds.get(c.getKey()));
            }
            model.add("chapters", chapters);
            model.addProperty("order", "free");
            JsonObject features = ImportOutput.readingFeatures();
            features.addProperty("page_layout", "spread");
            String displayMode = str(json, "display_mode");
            features.addProperty("index_layout",
                    displayMode != null && displayMode.trim().equals("index") ? "index" : "tree");
            model.add("features", features);
            String flipSound = str(json, "turn_page_sound");
            if (flipSound != null && !flipSound.isBlank()) {
                model.addProperty("flip_sound", flipSound);
            }
            out.books.put(id, model);
            out.count("books", 1);
        }

        for (Map.Entry<String, JsonObject> e : categories.entrySet()) {
            String book = bookOf(e.getKey());
            String chapterId = chapterIds.get(e.getKey());
            JsonObject category = e.getValue();
            JsonObject chapter = new JsonObject();
            chapter.addProperty("book", bookIds.get(book));
            String name = str(category, "name");
            chapter.addProperty("title", name == null || name.isBlank() ? categoryId(e.getKey()) : name);
            chapter.add("icon", sourceIcon(category.get("icon")));
            if (category.has("sort_number")) {
                chapter.add("order", category.get("sort_number").deepCopy());
            } else if (category.has("sortnum")) {
                chapter.add("order", category.get("sortnum").deepCopy());
            }
            chapter.add("items", new JsonObject());
            out.chapters.put(chapterId, chapter);
            out.count("chapters", 1);
        }

        for (Map.Entry<String, JsonObject> e : entries.entrySet()) {
            String key = e.getKey();
            String book = bookOf(key);
            String category = categoryId(key);
            String chapterId = chapterIds.computeIfAbsent(book + '\u0000' + category,
                    k -> singleSegment(ImportOutput.slug(category)));
            if (!out.chapters.containsKey(chapterId)) {
                JsonObject chapter = new JsonObject();
                chapter.addProperty("book", bookIds.get(book));
                chapter.addProperty("title", category);
                chapter.add("icon", icon("minecraft:book"));
                chapter.add("items", new JsonObject());
                out.chapters.put(chapterId, chapter);
                out.count("chapters", 1);
                out.note("modonomicon: entry category '" + category + "' has no category file");
            }
            JsonObject entry = e.getValue();
            String pageKey = pageKeys.get(key);
            String itemId = pageKey.substring(pageKey.indexOf('/') + 1);

            JsonObject meta = new JsonObject();
            String name = str(entry, "name");
            meta.addProperty("title", name == null || name.isBlank() ? itemId : name);
            meta.add("icon", sourceIcon(entry.get("icon")));
            if (entry.has("x") && entry.get("x").isJsonPrimitive()) {
                meta.add("x", entry.get("x").deepCopy());
            }
            if (entry.has("y") && entry.get("y").isJsonPrimitive()) {
                meta.add("y", entry.get("y").deepCopy());
            }
            meta.addProperty("page", pageKey);

            JsonObject requires = requires(entry, pageKeys, key, out);
            if (requires != null && !requires.isEmpty()) {
                meta.add("requires", requires);
            }

            List<JsonObject> pages = new ArrayList<>();
            JsonElement inline = entry.get("pages");
            if (inline != null && inline.isJsonArray() && !inline.getAsJsonArray().isEmpty()) {
                for (JsonElement page : inline.getAsJsonArray()) {
                    if (page.isJsonObject()) {
                        pages.add(page.getAsJsonObject());
                    }
                }
            } else {
                List<JsonObject> external = externalPages.get(key);
                if (external != null) {
                    external.sort(Comparator.comparingInt(ModonomiconImporter::sort));
                    pages.addAll(external);
                }
            }
            String body = body(pages, out, chapterId, itemId);
            out.pages.put(pageKey, FrontmatterWriter.render(meta, body));
            out.count("nodes", 1);
        }
    }

    /**
     * Reads the entry's parent edges and its condition as the guide's {@code requires}. A condition that names an entry
     * this import did not produce is reported and dropped: keeping it would leave an item no player can ever open.
     */
    private static JsonObject requires(JsonObject entry, Map<String, String> pageKeys, String ownKey,
                                       ImportOutput out) {
        Set<String> nodes = new LinkedHashSet<>();
        Set<String> mods = new LinkedHashSet<>();

        JsonElement parents = entry.get("parents");
        boolean hasParents = parents != null && parents.isJsonArray() && !parents.getAsJsonArray().isEmpty();
        if (hasParents) {
            for (JsonElement parent : parents.getAsJsonArray()) {
                String ref = itemId(parent);
                if (ref == null) {
                    continue;
                }
                addEntryRef(ref, pageKeys, ownKey, nodes, out);
            }
        }
        JsonElement conditionElement = entry.get("condition");
        if (conditionElement != null && conditionElement.isJsonObject()) {
            JsonObject condition = conditionElement.getAsJsonObject();
            if (localType(str(condition, "type")).equals("or")) {
                if (hasParents) {
                    // the guide's requires is one AND list; an OR beside parent edges cannot be expressed, so keep the
                    // parent gates and report the dropped choice instead of turning the OR into an AND
                    out.unknown("modonomicon_condition", "or");
                    out.note("modonomicon: condition 'or' on '" + reference(ownKey)
                            + "' cannot be combined with its parents; kept the parents only");
                } else {
                    return anyCondition(condition, pageKeys, ownKey, out);
                }
            } else {
                collectCondition(conditionElement, pageKeys, ownKey, nodes, mods, out);
            }
        }

        if (nodes.isEmpty() && mods.isEmpty()) {
            return null;
        }
        JsonObject requires = new JsonObject();
        if (!nodes.isEmpty()) {
            JsonArray list = new JsonArray();
            nodes.forEach(list::add);
            requires.add("nodes", list);
        }
        if (!mods.isEmpty()) {
            JsonArray list = new JsonArray();
            mods.forEach(list::add);
            requires.add("mods", list);
        }
        return requires;
    }

    /**
     * A top-level {@code or} of plain {@code entry_read} children becomes the guide's {@code mode:any} list, which
     * means "open when any of these is read". Anything a {@code mode:any} list cannot hold (another condition type,
     * mod gates, nested groups) is reported and dropped rather than turned into a stricter AND.
     */
    private static JsonObject anyCondition(JsonObject condition, Map<String, String> pageKeys, String ownKey,
                                           ImportOutput out) {
        JsonElement children = condition.get("children");
        if (children == null || !children.isJsonArray() || children.getAsJsonArray().isEmpty()) {
            out.unknown("modonomicon_condition", "or");
            out.note("modonomicon: condition 'or' on '" + reference(ownKey) + "' has no children");
            return null;
        }
        Set<String> nodes = new LinkedHashSet<>();
        for (JsonElement child : children.getAsJsonArray()) {
            JsonObject nested = child != null && child.isJsonObject() ? child.getAsJsonObject() : null;
            if (nested == null || !localType(str(nested, "type")).equals("entry_read")) {
                out.unknown("modonomicon_condition", "or");
                out.note("modonomicon: condition 'or' on '" + reference(ownKey)
                        + "' has a child the guide cannot list as a choice; skipped");
                return null;
            }
            String ref = str(nested, "entry");
            if (ref == null) {
                ref = str(nested, "entry_id");
            }
            addEntryRef(ref, pageKeys, ownKey, nodes, out);
        }
        if (nodes.isEmpty()) {
            out.note("modonomicon: condition 'or' on '" + reference(ownKey) + "' named no entry in this book");
            return null;
        }
        JsonObject requires = new JsonObject();
        requires.addProperty("mode", "any");
        JsonArray list = new JsonArray();
        nodes.forEach(list::add);
        requires.add("nodes", list);
        return requires;
    }

    private static void collectCondition(JsonElement element, Map<String, String> pageKeys, String ownKey,
                                         Set<String> nodes, Set<String> mods, ImportOutput out) {
        if (element == null || !element.isJsonObject()) {
            return;
        }
        JsonObject condition = element.getAsJsonObject();
        String type = localType(str(condition, "type"));
        switch (type) {
            case "entry_read" -> {
                String ref = str(condition, "entry");
                if (ref == null) {
                    ref = str(condition, "entry_id");
                }
                addEntryRef(ref, pageKeys, ownKey, nodes, out);
            }
            case "mod_loaded" -> {
                String mod = str(condition, "modid");
                if (mod == null) {
                    mod = str(condition, "mod");
                }
                if (mod != null && !mod.isBlank()) {
                    mods.add(mod.strip());
                }
            }
            case "and" -> {
                JsonElement children = condition.get("children");
                if (children != null && children.isJsonArray()) {
                    for (JsonElement child : children.getAsJsonArray()) {
                        collectCondition(child, pageKeys, ownKey, nodes, mods, out);
                    }
                } else {
                    out.unknown("modonomicon_condition", type);
                }
            }
            case "or" -> {
                // requires holds a single AND list; a nested OR would need its own any-list, so report and drop it
                out.unknown("modonomicon_condition", "or");
                out.note("modonomicon: nested 'or' on '" + reference(ownKey) + "' cannot be combined with an 'and'; skipped");
            }
            default -> out.unknown("modonomicon_condition", type);
        }
    }

    /** The {@code category/entry} reference a reader recognizes, for a note. */
    private static String reference(String ownKey) {
        return categoryId(ownKey) + "/" + entryId(ownKey);
    }

    private static void addEntryRef(String raw, Map<String, String> pageKeys, String ownKey, Set<String> nodes,
                                    ImportOutput out) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        String ref = raw.strip();
        int colon = ref.indexOf(':');
        if (colon >= 0) {
            ref = ref.substring(colon + 1);
        }
        // parents and entry_read name an entry as <category>/<entry>; the book is the one being converted
        String book = bookOf(ownKey);
        String key = null;
        for (String candidate : pageKeys.keySet()) {
            if (!bookOf(candidate).equals(book)) {
                continue;
            }
            String path = categoryId(candidate) + "/" + entryId(candidate);
            if (path.equals(ref) || path.equals(ImportOutput.slug(ref))) {
                key = candidate;
                break;
            }
        }
        if (key == null) {
            out.note("modonomicon: entry reference '" + raw + "' is not in this book");
            out.unknown("modonomicon_condition", "entry_read:" + ref);
            return;
        }
        String pageKey = pageKeys.get(key);
        if (!pageKey.equals(pageKeys.get(ownKey))) {
            nodes.add(pageKey);
        }
    }

    /** One markdown body for an entry, with each source page as its own block. */
    private static String body(List<JsonObject> pages, ImportOutput out, String chapterId, String itemId) {
        List<String> chunks = new ArrayList<>();
        for (JsonObject page : pages) {
            String type = localType(str(page, "type"));
            StringBuilder chunk = new StringBuilder();
            String title = str(page, "title");
            if (title != null && !title.isBlank()) {
                chunk.append("## ").append(title.strip()).append("\n\n");
            }
            if (type == null || type.isEmpty() || type.equals("text")) {
                chunk.append(text(page));
            } else if (type.equals("spotlight")) {
                List<String> items = itemIds(page.get("item"));
                for (String extra : itemIds(page.get("items"))) {
                    if (!items.contains(extra)) {
                        items.add(extra);
                    }
                }
                String direct = str(page, "item_id");
                if (direct != null && !direct.isBlank() && !items.contains(direct.strip())) {
                    items.add(0, direct.strip());
                }
                if (items.isEmpty()) {
                    chunk.append(text(page));
                } else {
                    chunk.append("{spotlight:").append(String.join(",", items));
                    String spotTitle = firstStr(page, "item_title", "header");
                    if (spotTitle != null && !spotTitle.isBlank()) {
                        chunk.append(" title=\"").append(attr(spotTitle)).append('"');
                    }
                    String caption = text(page);
                    if (caption != null && !caption.isBlank()) {
                        chunk.append(" text=\"").append(attr(caption)).append('"');
                    }
                    String linkRecipe = boolStr(page, "link_recipe");
                    if (linkRecipe != null) {
                        chunk.append(" link_recipe=").append(linkRecipe);
                    }
                    chunk.append("}\n\n");
                }
            } else if (type.equals("entity")) {
                String entity = entityIdOf(page);
                if (entity != null && !entity.isBlank()) {
                    chunk.append(entityToken(page, entity));
                }
                chunk.append(text(page));
            } else if (type.contains("recipe")) {
                for (String field : List.of("recipe_id", "recipe", "recipe_id_1", "recipe_1",
                        "recipe_id_2", "recipe_2")) {
                    String recipe = str(page, field);
                    if (recipe != null && !recipe.isBlank()) {
                        chunk.append("{embed:").append(recipe.strip()).append("}\n\n");
                    }
                }
                chunk.append(text(page));
            } else if (type.equals("image")) {
                List<String> images = new ArrayList<>(strings(page.get("images")));
                String single = str(page, "image");
                if (single != null && !single.isBlank() && !images.contains(single.strip())) {
                    images.add(single.strip());
                }
                if (!images.isEmpty()) {
                    chunk.append("{image:").append(String.join(",", images));
                    String caption = str(page, "caption");
                    if (caption != null && !caption.isBlank()) {
                        chunk.append(" caption=\"").append(attr(caption)).append('"');
                    }
                    String border = boolStr(page, "border", "imageBorder", "alsoAsBorder");
                    if (border != null) {
                        chunk.append(" border=").append(border);
                    }
                    chunk.append("}\n\n");
                }
                chunk.append(text(page));
            } else {
                out.unknown("modonomicon_page", type);
                chunk.append(text(page));
            }
            String rendered = chunk.toString().strip();
            if (!rendered.isEmpty()) {
                chunks.add(rendered);
            }
        }
        return String.join("\n\n", chunks);
    }

    private static String text(JsonObject page) {
        JsonElement element = page.get("text");
        if (element == null) {
            return "";
        }
        if (element.isJsonArray()) {
            List<String> parts = new ArrayList<>();
            for (JsonElement e : element.getAsJsonArray()) {
                if (e.isJsonPrimitive() && !e.getAsString().isBlank()) {
                    parts.add(e.getAsString());
                }
            }
            return String.join("\n\n", parts).strip();
        }
        return element.isJsonPrimitive() ? element.getAsString().strip() : "";
    }

    private static String localType(String type) {
        if (type == null || type.isBlank()) {
            return "";
        }
        int colon = type.lastIndexOf(':');
        return (colon >= 0 ? type.substring(colon + 1) : type).toLowerCase(Locale.ROOT);
    }

    private static String itemId(JsonElement element) {
        if (element == null) {
            return null;
        }
        if (element.isJsonPrimitive()) {
            String id = element.getAsString().strip();
            return id.isEmpty() ? null : id;
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            for (String key : List.of("item", "id", "entry", "name")) {
                String id = str(object, key);
                if (id != null && !id.isBlank()) {
                    return id.strip();
                }
            }
        }
        return null;
    }

    /** Every item id of a field that may be one id/object or an array of them, in order, without repeats. */
    private static List<String> itemIds(JsonElement element) {
        List<String> ids = new ArrayList<>();
        if (element != null && element.isJsonArray()) {
            for (JsonElement e : element.getAsJsonArray()) {
                String id = itemId(e);
                if (id != null && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        } else {
            String id = itemId(element);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** The first non-blank string among {@code keys}, or null. */
    private static String firstStr(JsonObject o, String... keys) {
        for (String key : keys) {
            String value = str(o, key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    /** A boolean field as {@code "true"}/{@code "false"} (written or primitive), or null when absent. */
    private static String boolStr(JsonObject o, String... keys) {
        for (String key : keys) {
            JsonElement value = o == null ? null : o.get(key);
            if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
                return value.getAsBoolean() ? "true" : "false";
            }
            String text = str(o, key);
            if (text != null && (text.strip().equalsIgnoreCase("true") || text.strip().equalsIgnoreCase("false"))) {
                return text.strip().toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    /** A numeric field as written, or null when absent or not a number. */
    private static String numStr(JsonObject o, String key) {
        JsonElement value = o == null ? null : o.get(key);
        if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            return value.getAsString().strip();
        }
        String text = str(o, key);
        if (text != null && text.strip().matches("-?\\d+(\\.\\d+)?")) {
            return text.strip();
        }
        return null;
    }

    /** A value safe to write inside a quoted token attribute: one line, no double quote of its own. */
    private static String attr(String value) {
        return value.replace('\n', ' ').replace('\r', ' ').strip().replace('"', '\'')
                .replace('{', '(').replace('}', ')');
    }

    /** The entity an entity page turns: its {@code entity}/{@code entity_id} string, or the id inside it. */
    private static String entityIdOf(JsonObject page) {
        String direct = firstStr(page, "entity", "entity_id");
        if (direct != null) {
            return direct.strip();
        }
        return itemId(page.get("entity"));
    }

    /** An {@code {entity_view:...}} token from an entity page's written scale/offset/rotation/name/rotate. */
    private static String entityToken(JsonObject page, String entity) {
        StringBuilder token = new StringBuilder("{entity_view:").append(entity.strip());
        String scale = numStr(page, "scale");
        if (scale != null) {
            token.append(" scale=").append(scale);
        }
        String offset = numStr(page, "offset");
        if (offset != null) {
            token.append(" offset=").append(offset);
        }
        String rotate = boolStr(page, "rotate");
        if (rotate != null) {
            token.append(" rotate=").append(rotate);
        }
        String rotation = numStr(page, "rotation");
        if (rotation == null) {
            rotation = numStr(page, "rotation_degrees");
        }
        if (rotation != null) {
            token.append(" rotation=").append(rotation);
        }
        String name = str(page, "name");
        if (name != null && !name.isBlank()) {
            token.append(" name=\"").append(attr(name)).append('"');
        }
        return token.append("}\n\n").toString();
    }

    private static List<String> strings(JsonElement element) {
        List<String> list = new ArrayList<>();
        if (element == null) {
            return list;
        }
        if (element.isJsonArray()) {
            for (JsonElement e : element.getAsJsonArray()) {
                list.addAll(strings(e));
            }
        } else if (element.isJsonPrimitive() && !element.getAsString().isBlank()) {
            list.add(element.getAsString().strip());
        } else if (element.isJsonObject()) {
            String image = itemId(element);
            if (image != null) {
                list.add(image);
            }
        }
        return list;
    }

    /** The source icon: an item id, or a texture reference the guide draws as a texture. */
    private static JsonObject sourceIcon(JsonElement element) {
        String texture = textureOf(element);
        if (texture != null) {
            return textureIcon(texture);
        }
        String id = itemId(element);
        if (id != null && isTexture(id)) {
            return textureIcon(id);
        }
        return icon(id == null || id.isBlank() ? "minecraft:book" : id);
    }

    /** A texture reference ({@code #...}, a {@code .png} or a {@code textures/} path) inside an icon value, if any. */
    private static String textureOf(JsonElement element) {
        if (element == null) {
            return null;
        }
        if (element.isJsonPrimitive()) {
            String id = element.getAsString().strip();
            return isTexture(id) ? id : null;
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            for (String key : List.of("texture", "path")) {
                String id = str(object, key);
                if (id != null && isTexture(id.strip())) {
                    return id.strip();
                }
            }
        }
        return null;
    }

    private static JsonObject textureIcon(String id) {
        JsonObject icon = new JsonObject();
        icon.addProperty("type", "texture");
        icon.addProperty("texture", id.startsWith("#") ? id.substring(1) : id);
        return icon;
    }

    private static JsonObject icon(String id) {
        JsonObject icon = new JsonObject();
        icon.addProperty("id", id);
        return icon;
    }

    private static boolean isTexture(String id) {
        return id.startsWith("#") || id.endsWith(".png") || id.contains("/textures/");
    }

    private static int sort(JsonObject o) {
        JsonElement value = o.get("sort_number");
        if (value == null) {
            value = o.get("sortnum");
        }
        return value != null && value.isJsonPrimitive() ? value.getAsInt() : 0;
    }

    private static String str(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement value = o.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    private static String singleSegment(String slug) {
        int slash = slug.lastIndexOf('/');
        return slash < 0 ? slug : slug.substring(slash + 1);
    }

    /**
     * The book's output id. A book folder name reused in another namespace would overwrite the first book, so only a
     * collision adds the namespace; a numeric suffix covers the remaining cases.
     */
    private static Map<String, String> bookIds(Set<String> bookKeys) {
        Map<String, String> base = new TreeMap<>();
        Map<String, Integer> counts = new HashMap<>();
        for (String key : bookKeys) {
            String id = singleSegment(ImportOutput.slug(bookName(key)));
            base.put(key, id);
            counts.merge(id, 1, Integer::sum);
        }
        Map<String, String> ids = new TreeMap<>();
        Set<String> used = new LinkedHashSet<>();
        for (String key : new TreeSet<>(bookKeys)) {
            String id = base.get(key);
            if (counts.getOrDefault(id, 0) > 1) {
                id = singleSegment(ImportOutput.slug(namespaceOf(key) + "_" + bookName(key)));
            }
            String unique = id;
            int n = 1;
            while (!used.add(unique)) {
                n++;
                unique = id + "_" + n;
            }
            ids.put(key, unique);
        }
        return ids;
    }

    private static String bookName(String bookKey) {
        int end = bookKey.indexOf('\u0001');
        return end < 0 ? bookKey : bookKey.substring(end + 1);
    }

    private static String namespaceOf(String bookKey) {
        int end = bookKey.indexOf('\u0001');
        String namespace = end < 0 ? "" : bookKey.substring(0, end);
        return namespace.isEmpty() ? "local" : namespace;
    }

    /** A folder that names the pack layout rather than the mod's namespace. */
    private static boolean isLayoutRoot(String segment) {
        return segment.equals("data") || segment.equals("assets") || segment.equals("config");
    }

    private static String bookOf(String key) {
        int end = key.indexOf('\u0000');
        return end < 0 ? key : key.substring(0, end);
    }

    private static String categoryId(String key) {
        String[] parts = key.split("\u0000", -1);
        return parts.length > 1 ? parts[1] : "";
    }

    private static String entryId(String key) {
        String[] parts = key.split("\u0000", -1);
        return parts.length > 2 ? parts[2] : "";
    }

    private static Source parse(String key) {
        String[] parts = key.replace('\\', '/').split("/");
        int start = -1;
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].equals("modonomicon")) {
                start = i;
                break;
            }
        }
        if (start < 0 || start + 2 >= parts.length || !parts[start + 1].equals("books")) {
            return null;
        }
        String namespace = start >= 1 && !isLayoutRoot(parts[start - 1]) ? parts[start - 1] : "";
        String book = namespace + '\u0001' + parts[start + 2];
        List<String> rest = new ArrayList<>(List.of(parts).subList(start + 3, parts.length));
        if (rest.isEmpty()) {
            return null;
        }
        if (rest.size() == 1 && rest.get(0).equals("book.json")) {
            return new Source(book, "book", "", book, "", key);
        }
        if (rest.get(0).equals("categories") && rest.size() == 2 && rest.get(1).endsWith(".json")) {
            String name = rest.get(1).substring(0, rest.get(1).length() - 5);
            return new Source(book, "category", name, name, "", key);
        }
        if (!rest.get(0).equals("entries") || rest.size() < 3) {
            return null;
        }
        String category = rest.get(1);
        int pages = rest.indexOf("pages");
        if (pages > 2 && pages == rest.size() - 2 && rest.get(rest.size() - 1).endsWith(".json")) {
            String entry = rest.get(pages - 1);
            String page = rest.get(rest.size() - 1);
            return new Source(book, "page", category, page, entry, key);
        }
        if (rest.size() == 3 && rest.get(2).endsWith(".json")) {
            String entry = rest.get(2).substring(0, rest.get(2).length() - 5);
            return new Source(book, "entry", category, entry, "", key);
        }
        return null;
    }

    private record Source(String book, String kind, String category, String id, String entry, String path) {
    }
}
