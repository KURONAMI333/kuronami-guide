package com.kuronami.guide.importer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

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
 * Converts a Patchouli book ({@code data/<ns>/patchouli_books/<book>/}) into guide v2 books, chapters and markdown
 * pages.
 * <p>
 * A category becomes a chapter and an entry becomes a page whose item sits on a four-column grid. The entry's pages
 * are concatenated into one markdown body: text keeps its {@code $(...)} formatting as plain markdown, a recipe page
 * becomes an {@code {embed:...}} token, a spotlight an {@code {item:...}} token, an image an {@code {image:...}} token
 * and an inline multiblock becomes a static scene. Everything the guide has no place for is counted in the report
 * instead of being dropped silently.
 */
public final class PatchouliImporter {

    /** Columns used by the guide's map, so a converted entry lands on the same kind of grid. */
    private static final int COLUMNS = 4;

    private PatchouliImporter() {
    }

    /** Converts every book found under {@code root} (a {@code data/} folder, a pack root or one book folder). */
    public static void convert(Path root, ImportOutput out) throws IOException {
        convert(ImportOutput.readFiles(root), out);
    }

    /** Converts a map of pack-relative path to file text. */
    public static void convert(Map<String, String> files, ImportOutput out) {
        // every locale of one source file is kept: the structure comes from the base locale (en_us when it is
        // there, else the first locale read) and a multi-locale book writes its texts to the lang files instead
        // of keeping only the English wording
        Map<String, Source> representatives = new LinkedHashMap<>();
        Map<String, Map<String, Source>> byGroup = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            Source source = parse(e.getKey(), e.getValue());
            if (source == null) {
                continue;
            }
            String key = source.bookKey() + '\u0000' + source.kind + '\u0000' + source.id;
            String locale = source.locale.isEmpty() ? "en_us" : source.locale;
            Map<String, Source> locales = byGroup.computeIfAbsent(key, k -> new LinkedHashMap<>());
            Source previous = locales.get(locale);
            if (previous == null || (previous.locale.isEmpty() && !source.locale.isEmpty())) {
                locales.put(locale, source);
            }
            representatives.putIfAbsent(key, source);
        }
        if (byGroup.isEmpty()) {
            out.note("patchouli: no book files found");
            return;
        }

        Map<String, ParsedGroup> groups = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Source>> e : byGroup.entrySet()) {
            Map<String, JsonObject> byLocale = new TreeMap<>();
            for (Map.Entry<String, Source> localeSource : e.getValue().entrySet()) {
                JsonObject json = read(localeSource.getValue(), out);
                if (json != null) {
                    byLocale.put(localeSource.getKey(), json);
                }
            }
            if (byLocale.isEmpty()) {
                continue;
            }
            String baseLocale = byLocale.containsKey("en_us") ? "en_us" : byLocale.keySet().iterator().next();
            groups.put(e.getKey(), new ParsedGroup(representatives.get(e.getKey()),
                    byLocale, baseLocale, byLocale.get(baseLocale)));
        }
        if (groups.isEmpty()) {
            out.note("patchouli: no book files found");
            return;
        }

        Set<String> bookKeys = new TreeSet<>();
        for (ParsedGroup group : groups.values()) {
            bookKeys.add(group.repr().bookKey());
        }
        Map<String, String> bookIds = bookIds(bookKeys);

        Map<String, List<JsonObject>> baseCategories = new TreeMap<>();
        for (ParsedGroup group : groups.values()) {
            if (group.repr().kind().equals("category")) {
                baseCategories.computeIfAbsent(group.repr().bookKey(), k -> new ArrayList<>()).add(group.base());
            }
        }
        List<Category> all = new ArrayList<>();
        for (Map.Entry<String, List<JsonObject>> e : baseCategories.entrySet()) {
            e.getValue().sort(Comparator.comparingInt((JsonObject c) -> sort(c)).thenComparing(c -> id(c)));
            for (JsonObject c : e.getValue()) {
                all.add(new Category(e.getKey(), id(c), c));
            }
        }
        // two books may use the same category name; only then is the book prefixed, so one book keeps its own ids
        Map<String, Integer> nameCount = new HashMap<>();
        for (Category c : all) {
            nameCount.merge(c.id, 1, Integer::sum);
        }
        Map<String, String> chapterIds = new HashMap<>();
        for (Category c : all) {
            String slug = nameCount.get(c.id) > 1
                    ? ImportOutput.slug(bookIds.get(c.book) + "_" + c.id) : ImportOutput.slug(c.id);
            chapterIds.put(c.book + '\u0000' + c.id, singleSegment(slug));
        }

        Map<String, JsonObject> bookJson = new TreeMap<>();
        Map<String, List<JsonObject>> categories = new TreeMap<>();
        Map<String, List<JsonObject>> entries = new TreeMap<>();
        for (ParsedGroup group : groups.values()) {
            JsonObject chosen = group.base();
            if (group.byLocale().size() > 1) {
                chosen = localize(group, chapterIds, out);
            }
            switch (group.repr().kind()) {
                case "book" -> bookJson.put(group.repr().bookKey(), chosen);
                case "category" -> categories.computeIfAbsent(group.repr().bookKey(), k -> new ArrayList<>()).add(chosen);
                case "entry" -> entries.computeIfAbsent(group.repr().bookKey(), k -> new ArrayList<>()).add(chosen);
                default -> out.note("patchouli: unreadable path " + group.repr().id());
            }
        }
        for (List<JsonObject> list : categories.values()) {
            list.sort(Comparator.comparingInt((JsonObject c) -> sort(c)).thenComparing(c -> id(c)));
        }
        for (List<JsonObject> list : entries.values()) {
            list.sort(Comparator.comparingInt((JsonObject e) -> sort(e)).thenComparing(e -> id(e)));
        }

        for (Map.Entry<String, JsonObject> e : bookJson.entrySet()) {
            book(e.getKey(), bookIds.get(e.getKey()), e.getValue(), categories.get(e.getKey()), chapterIds, bookIds, out);
        }
        for (Map.Entry<String, List<JsonObject>> e : categories.entrySet()) {
            chapter(e.getKey(), bookIds.get(e.getKey()), e.getValue(), chapterIds, out);
        }
        for (Map.Entry<String, List<JsonObject>> e : entries.entrySet()) {
            entryPages(e.getKey(), e.getValue(), chapterIds, out);
        }
    }

    /** One source file in every readable locale: the representative source, each locale's JSON and the base locale. */
    private record ParsedGroup(Source repr, Map<String, JsonObject> byLocale, String baseLocale, JsonObject base) {
    }

    /** The book key and fallback chapter an internal {@code $(l:...)} link resolves against while text converts. */
    private record LinkCtx(String bookKey, String chapterId, Map<String, String> chapterIds) {
    }

    /**
     * Rewrites one multi-locale source onto its base locale: every text field the base wording carries is replaced by
     * a {@code patchouli.<ns>.<book>...} key (bare for a title field, {@code $(key)} inside markdown and token
     * attributes) and the wording of every locale is written to the lang files under that same key, a locale that
     * lacks the field keeping the base wording. The structure (pages, order, ids) stays the base locale's.
     */
    private static JsonObject localize(ParsedGroup group, Map<String, String> chapterIds, ImportOutput out) {
        Source repr = group.repr();
        Map<String, JsonObject> byLocale = group.byLocale();
        JsonObject base = group.base();
        JsonObject transformed = base.deepCopy();
        String prefix = "patchouli." + langSegment(namespaceOf(repr.bookKey()))
                + "." + langSegment(bookName(repr.bookKey()));
        switch (repr.kind()) {
            case "book" -> {
                String name = str(base, "name");
                if (name != null && !name.isBlank()) {
                    String key = prefix + ".name";
                    for (String locale : byLocale.keySet()) {
                        String value = str(byLocale.get(locale), "name");
                        out.text(locale, key, new JsonPrimitive(value == null || value.isBlank() ? name.strip() : value.strip()));
                    }
                    transformed.addProperty("name", key);
                }
                String landing = str(base, "landing_text");
                if (landing != null && !landing.isBlank()) {
                    String key = prefix + ".landing_text";
                    LinkCtx ctx = new LinkCtx(repr.bookKey(), firstChapter(repr.bookKey(), chapterIds), chapterIds);
                    for (String locale : byLocale.keySet()) {
                        String value = str(byLocale.get(locale), "landing_text");
                        out.text(locale, key, new JsonPrimitive(
                                patchouliText(value == null || value.isBlank() ? landing : value, ctx)));
                    }
                    transformed.addProperty("landing_text", "$(" + key + ")");
                }
            }
            case "category" -> {
                String name = str(base, "name");
                if (name != null && !name.isBlank()) {
                    String key = prefix + ".category." + langSegment(repr.id()) + ".name";
                    for (String locale : byLocale.keySet()) {
                        String value = str(byLocale.get(locale), "name");
                        out.text(locale, key, new JsonPrimitive(value == null || value.isBlank() ? name.strip() : value.strip()));
                    }
                    transformed.addProperty("name", key);
                }
            }
            case "entry" -> {
                String name = str(base, "name");
                String entryPrefix = prefix + ".entry." + langSegment(repr.id());
                if (name != null && !name.isBlank()) {
                    String key = entryPrefix + ".name";
                    for (String locale : byLocale.keySet()) {
                        String value = str(byLocale.get(locale), "name");
                        out.text(locale, key, new JsonPrimitive(value == null || value.isBlank() ? name.strip() : value.strip()));
                    }
                    transformed.addProperty("name", key);
                }
                String chapterId = chapterFor(chapterIds, repr.bookKey(), chapterOf(base));
                LinkCtx ctx = new LinkCtx(repr.bookKey(),
                        chapterId == null ? ImportOutput.slug(chapterOf(base)) : chapterId, chapterIds);
                JsonArray basePages = pagesOf(base);
                JsonArray newPages = transformed.has("pages") && transformed.get("pages").isJsonArray()
                        ? transformed.getAsJsonArray("pages") : new JsonArray();
                for (int i = 0; i < basePages.size(); i++) {
                    if (!basePages.get(i).isJsonObject() || i >= newPages.size()
                            || !newPages.get(i).isJsonObject()) {
                        continue;
                    }
                    JsonObject basePage = basePages.get(i).getAsJsonObject();
                    JsonObject newPage = newPages.get(i).getAsJsonObject();
                    String pageType = typeOf(basePage);
                    for (String field : List.of("title", "text", "name", "caption", "item_title", "header", "link_text")) {
                        String rawBase = str(basePage, field);
                        if (rawBase == null || rawBase.isBlank()) {
                            continue;
                        }
                        String key = entryPrefix + ".page." + i + "." + field;
                        for (String locale : byLocale.keySet()) {
                            JsonObject localePage = pageAt(byLocale.get(locale), i);
                            String raw = localePage == null ? null : str(localePage, field);
                            if (raw == null || raw.isBlank()) {
                                raw = rawBase;
                            }
                            String value = switch (field) {
                                case "text" -> pageType.equals("spotlight")
                                        ? oneLine(patchouliText(raw, ctx)) : patchouliText(raw, ctx);
                                case "title" -> raw.strip();
                                case "caption", "name", "item_title", "header" -> attr(raw);
                                default -> oneLine(raw);
                            };
                            out.text(locale, key, new JsonPrimitive(value));
                        }
                        newPage.addProperty(field, "$(" + key + ")");
                    }
                }
            }
            default -> {
                // an unknown kind keeps the base wording; convert() reports the path
            }
        }
        return transformed;
    }

    private static JsonArray pagesOf(JsonObject entry) {
        return entry.has("pages") && entry.get("pages").isJsonArray()
                ? entry.getAsJsonArray("pages") : new JsonArray();
    }

    private static JsonObject pageAt(JsonObject entry, int index) {
        JsonArray pages = pagesOf(entry);
        return index < pages.size() && pages.get(index).isJsonObject() ? pages.get(index).getAsJsonObject() : null;
    }

    /** The first chapter id (in name order) of one book, as the fallback chapter of a book-level link. */
    private static String firstChapter(String bookKey, Map<String, String> chapterIds) {
        String prefix = bookKey + '\u0000';
        String first = null;
        for (Map.Entry<String, String> e : chapterIds.entrySet()) {
            if (e.getKey().startsWith(prefix) && (first == null || e.getValue().compareTo(first) < 0)) {
                first = e.getValue();
            }
        }
        return first == null ? "general" : first;
    }

    /** One key segment: letters, digits, {@code _} and {@code -} only, so the whole key stays a lang key. */
    private static String langSegment(String value) {
        StringBuilder b = new StringBuilder();
        String raw = value == null ? "" : value;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            b.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' ? c : '_');
        }
        return b.isEmpty() ? "x" : b.toString();
    }

    /**
     * The book's output id. Two books with the same folder name in different namespaces would otherwise overwrite each
     * other, so only a collision adds the namespace; a numeric suffix covers the remaining cases.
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

    /**
     * The output id a Patchouli {@code extend} names: the book it resolves to among the converted books, by full key
     * or by folder name either way, else the slugged last segment so an outside target still reads as one.
     */
    private static String mappedExtend(String raw, Map<String, String> bookIds) {
        String direct = bookIds.get(raw);
        if (direct != null) {
            return direct;
        }
        String name = raw.contains(":") ? raw.substring(raw.indexOf(':') + 1) : raw;
        name = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
        for (Map.Entry<String, String> e : bookIds.entrySet()) {
            if (bookName(e.getKey()).equals(name)) {
                return e.getValue();
            }
        }
        return name.isBlank() ? null : singleSegment(ImportOutput.slug(name));
    }

    private static void book(String bookKey, String id, JsonObject json, List<JsonObject> categories,
                             Map<String, String> chapterIds, Map<String, String> bookIds, ImportOutput out) {
        JsonObject book = new JsonObject();
        String name = str(json, "name");
        if (name != null && !name.isBlank()) {
            book.addProperty("name", name);
            // the group's display title; "name" stays for the existing book read
            book.addProperty("title", name);
        }
        String icon = str(json, "icon");
        if (icon == null || icon.isBlank()) {
            icon = str(json, "model");
        }
        book.add("icon", icon(icon == null || icon.isBlank() ? "minecraft:book" : icon));
        JsonArray chapters = new JsonArray();
        if (categories != null) {
            List<JsonObject> ordered = new ArrayList<>(categories);
            ordered.sort(Comparator.comparingInt(PatchouliImporter::sort).thenComparing(PatchouliImporter::id));
            for (JsonObject category : ordered) {
                chapters.add(chapterIds.get(bookKey + '\u0000' + id(category)));
            }
        }
        book.add("chapters", chapters);
        String extend = str(json, "extend");
        if (extend != null && !extend.isBlank()) {
            String target = mappedExtend(extend.strip(), bookIds);
            if (target != null && !target.isBlank()) {
                book.addProperty("extend", target);
            }
        }
        book.addProperty("order", "free");
        JsonObject features = ImportOutput.readingFeatures();
        features.addProperty("page_layout", "spread");
        // a pamphlet is a flat list in Patchouli, so its index is the guide's flat index instead of the spread tree
        features.addProperty("index_layout", boolTrue(json, "pamphlet") ? "index" : "spread");
        book.add("features", features);
        // the book's own form, carried over when Patchouli wrote it: its sheet, its sounds and its landing text;
        // the landing text goes through the page markup conversion so no raw $(...) code reaches the cover
        for (String key : List.of("book_texture", "filler_texture", "open_sound", "flip_sound")) {
            String meta = str(json, key);
            if (meta != null && !meta.isBlank()) {
                book.addProperty(key, meta);
            }
        }
        String landing = str(json, "landing_text");
        if (landing != null && !landing.isBlank()) {
            String value = landing.strip();
            if (!isLangRef(value)) {
                String firstChapter = chapters.size() > 0 ? chapters.get(0).getAsString() : "general";
                value = patchouliText(value, new LinkCtx(bookKey, firstChapter, chapterIds));
            }
            book.addProperty("landing_text", value);
        }
        if (json.has("show_progress")) {
            out.unknown("patchouli_book", "show_progress");
        }
        String model = str(json, "model");
        if (model != null && !model.isBlank()) {
            book.addProperty("book_model", model);
        }
        if (json.has("use_resource_pack")) {
            out.unknown("patchouli_book", "use_resource_pack");
        }
        if (json.has("macros") && json.get("macros").isJsonObject()) {
            JsonObject macros = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("macros").entrySet()) {
                if (macros.size() >= 128) {
                    break;
                }
                String key = entry.getKey() == null ? "" : entry.getKey().strip();
                if (key.isEmpty() || !entry.getValue().isJsonPrimitive()
                        || !entry.getValue().getAsJsonPrimitive().isString()) {
                    continue;
                }
                String value = entry.getValue().getAsString();
                macros.addProperty(key, value.length() > 1024 ? value.substring(0, 1024) : value);
            }
            if (macros.size() > 0) {
                book.add("macros", macros);
            }
        } else if (json.has("macros")) {
            out.unknown("patchouli_book", "macros");
        }
        out.books.put(id, book);
        out.count("books", 1);
    }

    private static void chapter(String bookKey, String bookId, List<JsonObject> categories,
                                Map<String, String> chapterIds, ImportOutput out) {
        for (JsonObject category : categories) {
            String chapterId = chapterIds.get(bookKey + '\u0000' + id(category));
            JsonObject chapter = new JsonObject();
            chapter.addProperty("book", bookId);
            String name = str(category, "name");
            chapter.addProperty("title", name == null || name.isBlank() ? id(category) : name);
            String icon = str(category, "icon");
            chapter.add("icon", icon(icon == null || icon.isBlank() ? "minecraft:book" : icon));
            if (category.has("sortnum")) {
                chapter.add("order", category.get("sortnum").deepCopy());
            }
            if (category.has("parent")) {
                String parent = str(category, "parent");
                String group = parent == null ? null : chapterFor(chapterIds, bookKey, parent);
                if (group != null) {
                    chapter.addProperty("group", group);
                } else {
                    out.note("patchouli: category '" + id(category) + "' parent '" + parent
                            + "' has no category file");
                }
            }
            chapter.add("items", new JsonObject());
            out.chapters.put(chapterId, chapter);
            out.count("chapters", 1);
        }
    }

    /** One markdown page per entry, with the item metadata in frontmatter and every source page in the body. */
    private static void entryPages(String bookId, List<JsonObject> entries, Map<String, String> chapterIds,
                                   ImportOutput out) {
        Map<String, List<JsonObject>> byChapter = new LinkedHashMap<>();
        Set<String> warned = new LinkedHashSet<>();
        for (JsonObject entry : entries) {
            String rawCategory = chapterOf(entry);
            String chapterId = chapterFor(chapterIds, bookId, rawCategory);
            if (chapterId == null) {
                if (warned.add(rawCategory)) {
                    out.note("patchouli: entry category '" + rawCategory + "' has no category file");
                }
                chapterId = ImportOutput.slug(rawCategory);
            }
            byChapter.computeIfAbsent(chapterId, k -> new ArrayList<>()).add(entry);
        }
        for (List<JsonObject> list : byChapter.values()) {
            list.sort(Comparator.comparingInt(PatchouliImporter::sort).thenComparing(PatchouliImporter::id));
        }
        for (Map.Entry<String, List<JsonObject>> group : byChapter.entrySet()) {
            String chapterId = group.getKey();
            int index = 0;
            for (JsonObject entry : group.getValue()) {
                String itemId = singleSegment(id(entry));
                String pageKey = chapterId + "/" + itemId;
                JsonObject meta = new JsonObject();
                String name = str(entry, "name");
                meta.addProperty("title", name == null || name.isBlank() ? itemId : name);
                String icon = str(entry, "icon");
                meta.add("icon", icon(icon == null || icon.isBlank() ? "minecraft:book" : icon));
                meta.addProperty("x", (index % COLUMNS) * 2);
                meta.addProperty("y", (index / COLUMNS) * 2);
                meta.addProperty("page", pageKey);
                // the entry's own gates: an advancement asks the server for it, a flag for a mod or a pack value;
                // both present combine under "all". A turn-in becomes an advancement task on the entry.
                JsonArray opens = new JsonArray();
                String advancement = str(entry, "advancement");
                if (advancement != null && !advancement.isBlank()) {
                    JsonObject cond = new JsonObject();
                    cond.addProperty("type", "advancement");
                    cond.addProperty("advancement", advancement.strip());
                    opens.add(cond);
                }
                String flag = str(entry, "flag");
                if (flag != null && !flag.isBlank()) {
                    opens.add(flagCondition(flag.strip()));
                }
                if (opens.size() == 1) {
                    meta.add("opens", opens.get(0));
                } else if (opens.size() > 1) {
                    JsonObject all = new JsonObject();
                    all.add("all", opens);
                    meta.add("opens", all);
                }
                String turnin = str(entry, "turnin");
                if (turnin != null && !turnin.isBlank()) {
                    JsonObject task = new JsonObject();
                    task.addProperty("type", "advancement");
                    task.addProperty("advancement", turnin.strip());
                    JsonArray tasks = new JsonArray();
                    tasks.add(task);
                    meta.add("tasks", tasks);
                }
                JsonElement readByDefault = entry.get("read_by_default");
                if (readByDefault != null && readByDefault.isJsonPrimitive()
                        && readByDefault.getAsJsonPrimitive().isBoolean() && readByDefault.getAsBoolean()) {
                    meta.addProperty("read_by_default", true);
                }
                String body = body(entry, out, bookId, chapterId, itemId, chapterIds);
                out.pages.put(pageKey, FrontmatterWriter.render(meta, body));
                out.count("nodes", 1);
                index++;
            }
        }
    }

    /**
     * A Patchouli entry flag as a guide condition: {@code mod:x} asks for the mod to be loaded, {@code !mod:x} for
     * its absence, and any other name is a {@code flag_<name>} value the pack sets itself (negated the same way).
     */
    private static JsonObject flagCondition(String flag) {
        boolean negated = flag.startsWith("!");
        String name = negated ? flag.substring(1).strip() : flag;
        JsonObject base = new JsonObject();
        if (name.startsWith("mod:")) {
            base.addProperty("type", "mod_loaded");
            base.addProperty("mod", name.substring(4).strip());
        } else {
            base.addProperty("type", "value");
            base.addProperty("value", "flag_" + name);
            base.addProperty("min", 1);
        }
        if (!negated) {
            return base;
        }
        JsonObject not = new JsonObject();
        not.add("not", base);
        return not;
    }

    private static String body(JsonObject entry, ImportOutput out, String bookId, String chapterId,
                               String itemId, Map<String, String> chapterIds) {
        LinkCtx ctx = new LinkCtx(bookId, chapterId, chapterIds);
        List<String> chunks = new ArrayList<>();
        JsonArray pages = entry.has("pages") && entry.get("pages").isJsonArray()
                ? entry.getAsJsonArray("pages") : new JsonArray();
        int index = 0;
        for (JsonElement element : pages) {
            if (!element.isJsonObject()) {
                index++;
                continue;
            }
            JsonObject page = element.getAsJsonObject();
            String type = typeOf(page);
            if (type.equals("empty")) {
                // a blank page exists only to turn the sheet; it carries no text and is not an unknown page type
                index++;
                continue;
            }
            StringBuilder chunk = new StringBuilder();
            String title = str(page, "title");
            if (title != null && !title.isBlank()) {
                chunk.append("## ").append(title.strip()).append("\n\n");
            }
            switch (type) {
                case "text" -> chunk.append(text(page, out, ctx));
                case "spotlight" -> {
                    List<String> items = itemIds(page.get("item"));
                    for (String extra : itemIds(page.get("items"))) {
                        if (!items.contains(extra)) {
                            items.add(extra);
                        }
                    }
                    if (items.isEmpty()) {
                        chunk.append(text(page, out, ctx));
                    } else {
                        chunk.append("{spotlight:").append(String.join(",", items));
                        String spotTitle = firstStr(page, "item_title", "header");
                        if (spotTitle != null && !spotTitle.isBlank()) {
                            chunk.append(" title=\"").append(attr(spotTitle)).append('"');
                        }
                        String caption = str(page, "text");
                        if (caption != null && !caption.isBlank()) {
                            chunk.append(" text=\"").append(attr(patchouliText(oneLine(caption), ctx))).append('"');
                        }
                        String linkRecipe = boolStr(page, "link_recipe");
                        if (linkRecipe != null) {
                            chunk.append(" link_recipe=").append(linkRecipe);
                        }
                        chunk.append("}\n\n");
                    }
                }
                case "crafting", "smelting", "blasting", "smoking", "campfire", "campfire_cooking",
                        "stonecutting", "smithing" -> {
                    for (String key : List.of("recipe", "recipe2")) {
                        String recipe = str(page, key);
                        if (recipe != null && !recipe.isBlank()) {
                            chunk.append("{embed:").append(recipe.strip()).append("}\n\n");
                        }
                    }
                    chunk.append(text(page, out, ctx));
                }
                case "image" -> {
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
                    chunk.append(text(page, out, ctx));
                }
                case "entity" -> {
                    String entity = entityIdOf(page);
                    if (entity != null && !entity.isBlank()) {
                        chunk.append(entityToken(page, entity));
                    }
                    chunk.append(text(page, out, ctx));
                }
                case "link" -> {
                    String url = str(page, "url");
                    String label = str(page, "link_text");
                    if (url != null && !url.isBlank()) {
                        chunk.append("{open_url:").append(url.strip());
                        if (label != null && !label.isBlank()) {
                            chunk.append(' ').append(oneLine(label));
                        }
                        chunk.append("}\n\n");
                    }
                    chunk.append(text(page, out, ctx));
                }
                case "relations" -> {
                    for (String target : strings(page.get("entries"))) {
                        String reference = entryReference(target, bookId, chapterId, chapterIds);
                        if (reference != null) {
                            chunk.append("{quest:").append(reference).append(' ')
                                    .append(reference.substring(reference.indexOf('/') + 1).replace('_', ' '))
                                    .append("}\n\n");
                        }
                    }
                    chunk.append(text(page, out, ctx));
                }
                case "multiblock" -> {
                    String scene = scene(page, out, chapterId, itemId, index);
                    if (scene != null) {
                        chunk.append("{scene:").append(out.namespace).append(':').append(scene).append("}\n\n");
                    }
                    chunk.append(text(page, out, ctx));
                }
                case "quest" -> {
                    String trigger = str(page, "trigger");
                    if (trigger != null && !trigger.isBlank()) {
                        chunk.append("{quest_card:").append(trigger.strip());
                        if (title != null && !title.isBlank()) {
                            chunk.append(" title=\"").append(attr(title.strip())).append('"');
                        }
                        chunk.append("}\n\n");
                    }
                    chunk.append(text(page, out, ctx));
                }
                default -> {
                    out.unknown("patchouli_page", type);
                    chunk.append(text(page, out, ctx));
                }
            }
            String rendered = chunk.toString().strip();
            if (!rendered.isEmpty()) {
                chunks.add(rendered);
            }
            index++;
        }
        return String.join("\n\n", chunks);
    }

    /**
     * Reads one Patchouli page's text into plain markdown. Line and list codes survive as markdown, a link keeps its
     * label, styling codes become the guide's own decorations, colours become legacy codes, and the keybind, tooltip
     * and command codes become the guide's tokens; anything else is dropped.
     */
    static String patchouliText(String raw) {
        return patchouliText(raw, null);
    }

    /** As {@link #patchouliText(String)}, with the entry an internal {@code $(l:...)} link resolves against. */
    static String patchouliText(String raw, LinkCtx ctx) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        List<Span> open = new ArrayList<>();
        int i = 0;
        while (i < raw.length()) {
            if (raw.charAt(i) != '$' || i + 1 >= raw.length() || raw.charAt(i + 1) != '(') {
                out.append(raw.charAt(i));
                i++;
                continue;
            }
            int close = raw.indexOf(')', i + 2);
            if (close < 0) {
                out.append(raw.charAt(i));
                i++;
                continue;
            }
            String code = raw.substring(i + 2, close);
            i = close + 1;
            switch (code) {
                case "br2" -> out.append("\n\n");
                case "br" -> out.append('\n');
                case "li" -> out.append("\n- ");
                case "" -> closeThrough(out, open, 0);
                case "b", "l", "bold", "item", "thing" -> {
                    open.add(new Span('b', null, out.length()));
                    out.append("**");
                }
                case "i", "o", "italic" -> {
                    open.add(new Span('i', null, out.length()));
                    out.append("*");
                }
                case "n", "underline" -> {
                    open.add(new Span('n', null, out.length()));
                    out.append("__");
                }
                case "m", "strike" -> {
                    open.add(new Span('m', null, out.length()));
                    out.append("~~");
                }
                default -> patchouliCode(code, out, open, ctx);
            }
        }
        closeThrough(out, open, 0);
        return out.toString().strip();
    }

    /** One open {@code $(...)} span: its kind, its argument (colour digit, tooltip or command text) and where the
     *  span's label starts in the output, for the spans that wrap their label in a token when they close. */
    private record Span(char kind, String arg, int start) {
    }

    private static void patchouliCode(String code, StringBuilder out, List<Span> open, LinkCtx ctx) {
        if (code.startsWith("k:")) {
            out.append("{key:").append(code.substring(2)).append("}");
        } else if (code.startsWith("t:")) {
            open.add(new Span('t', code.substring(2), out.length()));
        } else if (code.startsWith("command:")) {
            open.add(new Span('c', code.substring(8), out.length()));
        } else if (code.startsWith("c:")) {
            open.add(new Span('c', code.substring(2), out.length()));
        } else if (code.startsWith("l:")) {
            // an internal entry link becomes a quest link to the converted page; an outside URL keeps its label
            // only. Either way the closing code pops the span.
            String target = questTarget(code.substring(2), ctx);
            open.add(target == null ? new Span('l', null, out.length()) : new Span('q', target, out.length()));
        } else if (code.startsWith("/")) {
            closeNamed(code.substring(1), out, open);
        } else if (looksLikeLangKey(code)) {
            // a translation key written as $(key): kept as written so the client resolves it from the lang files
            out.append("$(").append(code).append(')');
        } else if (code.length() == 1 && Character.digit(code.charAt(0), 16) >= 0) {
            open.add(new Span('x', code, out.length()));
            out.append('&').append(code);
        }
        // any other code has no guide equivalent and is dropped
    }

    /**
     * The converted {@code <chapter>/<item>} an internal {@code $(l:...)} link points at, or null for an outside URL
     * (or when no book context is at hand, so the link keeps its label only as it always did).
     */
    private static String questTarget(String arg, LinkCtx ctx) {
        if (ctx == null || arg == null) {
            return null;
        }
        String target = arg.strip();
        if (target.isEmpty() || target.startsWith("http://") || target.startsWith("https://")) {
            return null;
        }
        return entryReference(target, ctx.bookKey(), ctx.chapterId(), ctx.chapterIds());
    }

    private static void closeNamed(String name, StringBuilder out, List<Span> open) {
        if (name.equals("l")) {
            // a quest link, a plain link and the bold shorthand all close with /l: close whichever sits nearer
            // the top, a quest link first so an entry link inside a bold span still closes its own span
            if (!closeNearest(out, open, 'q', 'q')) {
                closeNearest(out, open, 'l', 'b');
            }
            return;
        }
        char kind = switch (name) {
            case "b", "bold", "item", "thing" -> 'b';
            case "i", "o", "italic" -> 'i';
            case "n", "underline" -> 'n';
            case "m", "strike" -> 'm';
            case "t" -> 't';
            case "c", "command" -> 'c';
            default -> name.length() == 1 && Character.digit(name.charAt(0), 16) >= 0 ? 'x' : '\0';
        };
        if (kind == '\0') {
            // an unknown closer pops the innermost span, as it always did
            if (!open.isEmpty()) {
                closeThrough(out, open, open.size() - 1);
            }
            return;
        }
        closeNearest(out, open, kind, kind);
    }

    private static boolean closeNearest(StringBuilder out, List<Span> open, char first, char second) {
        for (int index = open.size() - 1; index >= 0; index--) {
            char kind = open.get(index).kind();
            if (kind == first || kind == second) {
                closeThrough(out, open, index);
                return true;
            }
        }
        return false;
    }

    /** Closes every span from the top of the stack down to {@code index} inclusive, innermost first. */
    private static void closeThrough(StringBuilder out, List<Span> open, int index) {
        while (open.size() > index) {
            emitClose(out, open.remove(open.size() - 1));
        }
    }

    private static void emitClose(StringBuilder out, Span span) {
        switch (span.kind()) {
            case 'b' -> out.append("**");
            case 'i' -> out.append("*");
            case 'n' -> out.append("__");
            case 'm' -> out.append("~~");
            case 'x' -> out.append("&r");
            case 't' -> {
                String label = out.substring(span.start());
                out.setLength(span.start());
                out.append("{tip:").append(label).append('|')
                        .append(span.arg() == null ? "" : span.arg()).append('}');
            }
            case 'c' -> {
                String label = out.substring(span.start());
                out.setLength(span.start());
                out.append("{command:").append(span.arg() == null ? "" : span.arg()).append('|')
                        .append(label).append('}');
            }
            case 'q' -> {
                String label = out.substring(span.start());
                out.setLength(span.start());
                out.append("{quest:").append(span.arg() == null ? "" : span.arg());
                if (!label.isBlank()) {
                    out.append(' ').append(label.strip());
                }
                out.append('}');
            }
            default -> {
                // a link span leaves only its label behind
            }
        }
    }

    /** Turns an inline Patchouli multiblock into a static guide scene, or reports an external one. */
    private static String scene(JsonObject page, ImportOutput out, String chapterId, String itemId, int index) {
        JsonObject multiblock = page.has("multiblock") && page.get("multiblock").isJsonObject()
                ? page.getAsJsonObject("multiblock") : null;
        if (multiblock == null) {
            if (page.has("multiblock_id")) {
                out.unknown("patchouli_multiblock", "external");
            }
            return null;
        }
        JsonArray pattern = multiblock.has("pattern") && multiblock.get("pattern").isJsonArray()
                ? multiblock.getAsJsonArray("pattern") : null;
        JsonObject mapping = multiblock.has("mapping") && multiblock.get("mapping").isJsonObject()
                ? multiblock.getAsJsonObject("mapping") : new JsonObject();
        if (pattern == null || pattern.isEmpty()) {
            return null;
        }
        List<List<String>> layers = new ArrayList<>();
        for (JsonElement layer : pattern) {
            List<String> rows = new ArrayList<>();
            if (layer.isJsonArray()) {
                for (JsonElement row : layer.getAsJsonArray()) {
                    rows.add(row.isJsonPrimitive() ? row.getAsString() : "");
                }
            }
            layers.add(rows);
        }
        JsonArray blocks = new JsonArray();
        int width = 0;
        int depth = 0;
        for (List<String> rows : layers) {
            width = Math.max(width, rows.size());
            for (String row : rows) {
                depth = Math.max(depth, row.length());
            }
        }
        int height = layers.size();
        int size = Math.max(1, Math.min(64, Math.max(width, Math.max(depth, height))));
        for (int layer = 0; layer < layers.size(); layer++) {
            List<String> rows = layers.get(layer);
            int y = layers.size() - 1 - layer; // the first layer of the pattern is the top one
            for (int x = 0; x < rows.size(); x++) {
                String row = rows.get(x);
                for (int z = 0; z < row.length(); z++) {
                    String state = state(mapping, row.charAt(z));
                    if (state == null) {
                        continue;
                    }
                    JsonObject block = new JsonObject();
                    JsonArray pos = new JsonArray();
                    pos.add(x);
                    pos.add(y);
                    pos.add(z);
                    block.add("pos", pos);
                    block.addProperty("state", state);
                    blocks.add(block);
                }
            }
        }
        if (blocks.isEmpty()) {
            return null;
        }
        String name = str(page, "title");
        if (name != null && isLangRef(name.strip())) {
            // a localized page title stays a key in the heading; the scene file has no lang lookup of its own
            name = null;
        }
        JsonObject scene = new JsonObject();
        scene.addProperty("title", name == null || name.isBlank() ? itemId.replace('_', ' ') : name);
        scene.addProperty("size", size);
        scene.add("blocks", blocks);
        scene.addProperty("static", true);
        String id = ImportOutput.slug(chapterId + "_" + itemId + "_" + index);
        out.scenes.put(id, scene);
        out.count("scenes", 1);
        return id;
    }

    /** The block state a pattern character stands for; blank, unmapped and {@code 0} mean air. */
    private static String state(JsonObject mapping, char c) {
        if (c == ' ' || c == '_') {
            return null;
        }
        JsonElement value = mapping.get(String.valueOf(c));
        if (value == null) {
            return null;
        }
        if (value.isJsonPrimitive()) {
            String state = value.getAsString().strip();
            return state.isEmpty() ? null : state;
        }
        if (value.isJsonObject()) {
            JsonObject object = value.getAsJsonObject();
            String name = str(object, "name");
            if (name == null || name.isBlank()) {
                name = str(object, "block");
            }
            return name == null || name.isBlank() ? null : name;
        }
        return null;
    }

    /**
     * Maps a Patchouli {@code category/entry} reference to the converted {@code <chapter>/<item>} key, so a relations
     * page points at the page this import actually wrote.
     */
    private static String entryReference(String raw, String bookId, String chapterId,
                                         Map<String, String> chapterIds) {
        String value = raw == null ? "" : raw.strip();
        int colon = value.indexOf(':');
        if (colon >= 0) {
            value = value.substring(colon + 1); // the source namespace is the pack's, not the guide's
        }
        if (value.isEmpty()) {
            return null;
        }
        int slash = value.lastIndexOf('/');
        String category = slash < 0 ? null : value.substring(0, slash);
        String entry = slash < 0 ? value : value.substring(slash + 1);
        String targetChapter = category == null ? chapterId
                : chapterFor(chapterIds, bookId, category);
        if (targetChapter == null) {
            targetChapter = singleSegment(ImportOutput.slug(category));
        }
        return targetChapter + "/" + singleSegment(ImportOutput.slug(entry));
    }

    /**
     * The chapter a Patchouli category belongs to. An entry's {@code category} is the namespaced id
     * ({@code justdirethings:items}) while the chapter map is keyed by the category file's own id ({@code items}), so
     * the exact key is tried first, then the part after the namespace, then its slug.
     */
    private static String chapterFor(Map<String, String> chapterIds, String bookId, String category) {
        if (category == null || category.isBlank()) {
            return null;
        }
        String key = bookId + '\u0000';
        String raw = category.strip();
        String chapter = chapterIds.get(key + raw);
        if (chapter != null) {
            return chapter;
        }
        int colon = raw.indexOf(':');
        String local = colon >= 0 ? raw.substring(colon + 1).strip() : raw;
        if (colon >= 0) {
            chapter = chapterIds.get(key + local);
            if (chapter != null) {
                return chapter;
            }
        }
        chapter = chapterIds.get(key + singleSegment(ImportOutput.slug(local)));
        if (chapter != null) {
            return chapter;
        }
        return chapterIds.get(key + singleSegment(ImportOutput.slug(raw)));
    }

    /** The first string of a page field that may be a single id or a small object like {@code {"item": "..."}}. */
    private static String itemOf(JsonElement element) {
        if (element == null) {
            return null;
        }
        if (element.isJsonPrimitive()) {
            String id = element.getAsString().strip();
            return id.isEmpty() ? null : id;
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            for (String key : List.of("item", "id", "name")) {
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
                String id = itemOf(e);
                if (id != null && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        } else {
            String id = itemOf(element);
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
        return oneLine(value).replace('"', '\'').replace('{', '(').replace('}', ')');
    }

    /** The entity an entity page turns: its {@code entity}/{@code entity_id} string, or the id inside it. */
    private static String entityIdOf(JsonObject page) {
        String direct = firstStr(page, "entity", "entity_id");
        if (direct != null) {
            return direct.strip();
        }
        return itemOf(page.get("entity"));
    }

    /**
     * An {@code {entity_view:...}} token from an entity page's written scale/offset/rotation/name/rotate. An entity
     * written with its NBT ({@code minecraft:armor_stand{ArmorItems:[...]}}) splits into the id and an
     * {@code nbt="..."} attribute, so the preview can dress the entity it shows.
     */
    private static String entityToken(JsonObject page, String entity) {
        String raw = entity.strip();
        int brace = raw.indexOf('{');
        String id = brace < 0 ? raw : raw.substring(0, brace).strip();
        String nbt = brace < 0 ? null : raw.substring(brace).strip();
        StringBuilder token = new StringBuilder("{entity_view:").append(id);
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
        if (nbt != null && !nbt.isEmpty()) {
            token.append(" nbt=\"").append(nbt.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        String name = str(page, "name");
        if (name != null && !name.isBlank()) {
            token.append(" name=\"").append(attr(name)).append('"');
        }
        return token.append("}\n\n").toString();
    }

    /**
     * A source icon: an item id, or a texture reference ({@code #...}, a {@code .png} path or a {@code textures/}
     * path) that the guide draws as a texture instead of an item.
     */
    private static JsonObject icon(String id) {
        String raw = id == null ? "" : id.strip();
        if (isTexture(raw)) {
            JsonObject icon = new JsonObject();
            icon.addProperty("type", "texture");
            icon.addProperty("texture", raw.startsWith("#") ? raw.substring(1) : raw);
            return icon;
        }
        JsonObject icon = new JsonObject();
        icon.addProperty("id", raw.isEmpty() ? "minecraft:book" : raw);
        return icon;
    }

    private static boolean isTexture(String id) {
        return id.startsWith("#") || id.endsWith(".png") || id.contains("/textures/");
    }

    private static String text(JsonObject page, ImportOutput out, LinkCtx ctx) {
        return patchouliText(str(page, "text"), ctx);
    }

    private static String oneLine(String value) {
        return value.replaceAll("\\s+", " ").strip();
    }

    /** A {@code true} written as a boolean or as the word itself; anything else (or absent) reads false. */
    private static boolean boolTrue(JsonObject o, String key) {
        JsonElement value = o.get(key);
        if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
            return value.getAsBoolean();
        }
        String text = str(o, key);
        return text != null && text.strip().equalsIgnoreCase("true");
    }

    /** Whether the whole string is one {@code $(lang.key)} reference to a key this import wrote itself. */
    private static boolean isLangRef(String value) {
        return value != null && value.length() > 3 && value.startsWith("$(") && value.endsWith(")")
                && looksLikeLangKey(value.substring(2, value.length() - 1).strip());
    }

    /** A dotted, space-free name is a translation key; a sentence, a number or a path is not. */
    private static boolean looksLikeLangKey(String s) {
        if (s == null || s.length() < 3 || s.indexOf('.') < 0 || !Character.isLetter(s.charAt(0))) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-')) {
                return false;
            }
        }
        return true;
    }

    private static List<String> strings(JsonElement element) {
        List<String> list = new ArrayList<>();
        if (element == null) {
            return list;
        }
        if (element.isJsonArray()) {
            for (JsonElement e : element.getAsJsonArray()) {
                if (e.isJsonPrimitive() && !e.getAsString().isBlank()) {
                    list.add(e.getAsString().strip());
                }
            }
        } else if (element.isJsonPrimitive() && !element.getAsString().isBlank()) {
            list.add(element.getAsString().strip());
        }
        return list;
    }

    private static String typeOf(JsonObject page) {
        String type = str(page, "type");
        if (type == null || type.isBlank()) {
            return "text";
        }
        int colon = type.lastIndexOf(':');
        return (colon >= 0 ? type.substring(colon + 1) : type).toLowerCase(Locale.ROOT);
    }

    private static String chapterOf(JsonObject entry) {
        String category = str(entry, "category");
        return category == null || category.isBlank() ? "general" : category;
    }

    private static int sort(JsonObject o) {
        JsonElement value = o.get("sortnum");
        return value != null && value.isJsonPrimitive() ? value.getAsInt() : 0;
    }

    private static String id(JsonObject o) {
        return o.has("__id") ? o.get("__id").getAsString() : "x";
    }

    /** A slug used as one path segment; a nested entry keeps only its last name so the page base name matches. */
    private static String singleSegment(String slug) {
        int slash = slug.lastIndexOf('/');
        return slash < 0 ? slug : slug.substring(slash + 1);
    }

    private static JsonObject read(Source source, ImportOutput out) {
        try {
            JsonObject json = JsonParser.parseString(source.text).getAsJsonObject();
            // the file name is the id Patchouli itself uses, so keep it without trusting a hand-written field
            json.addProperty("__id", source.id);
            return json;
        } catch (RuntimeException ex) {
            out.note("patchouli: " + source.kind + " '" + source.id + "' could not be read: " + ex.getMessage());
            return null;
        }
    }

    private static Source parse(String key, String text) {
        String[] parts = key.replace('\\', '/').split("/");
        int start = -1;
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].equals("patchouli_books")) {
                start = i;
                break;
            }
        }
        if (start < 0 || start + 2 >= parts.length) {
            return null;
        }
        String book = parts[start + 1];
        String namespace = start >= 1 && !isLayoutRoot(parts[start - 1]) ? parts[start - 1] : "";
        int index = start + 2;
        String locale = "";
        if (index < parts.length && isLocale(parts[index])) {
            locale = parts[index];
            index++;
        }
        List<String> rest = new ArrayList<>(List.of(parts).subList(index, parts.length));
        if (rest.isEmpty()) {
            return null;
        }
        if (rest.size() == 1 && rest.get(0).equals("book.json")) {
            return new Source(book, namespace, locale, "book", book, text);
        }
        if (rest.size() < 2) {
            return null;
        }
        String folder = rest.get(0);
        String file = rest.get(rest.size() - 1);
        if (!file.endsWith(".json")) {
            return null;
        }
        String name = file.substring(0, file.length() - 5);
        String kind = switch (folder) {
            case "categories" -> "category";
            case "entries" -> "entry";
            default -> null;
        };
        if (kind == null) {
            return null;
        }
        return new Source(book, namespace, locale, kind, name, text);
    }

    /** A folder that names the pack layout rather than the mod's namespace. */
    private static boolean isLayoutRoot(String segment) {
        return segment.equals("data") || segment.equals("assets") || segment.equals("config");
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

    private static boolean isLocale(String value) {
        return value.matches("[a-z]{2}_[a-z]{2}");
    }

    private static String str(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement value = o.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    private record Source(String book, String namespace, String locale, String kind, String id, String text) {
        private String bookKey() {
            return namespace + '\u0001' + book;
        }
    }

    private record Category(String book, String id, JsonObject json) {
    }
}
