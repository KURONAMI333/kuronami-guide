package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class GuideDataReader {

    private GuideDataReader() {
    }

    public static GuideData read(String namespace, Map<String, String> files) {
        Map<String, String> books = new LinkedHashMap<>();
        Map<String, String> chapters = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            String key = e.getKey();
            if (key.startsWith("books/")) {
                books.put(key, e.getValue());
            } else if (key.startsWith("chapters/")) {
                chapters.put(key, e.getValue());
            }
        }
        return read(namespace, books, chapters);
    }

    /** The guide data plus the problems found while folding markdown pages into it. */
    public record ReadResult(GuideData data, List<GuideDataValidator.Problem> problems) {
    }

    public static GuideData read(String namespace, Map<String, String> books, Map<String, String> chapters) {
        return readWithPages(namespace, books, chapters, Map.of()).data();
    }

    /**
     * Reads books and chapters, then folds {@code pages/<path>.md} into the raw JSON before the records are built:
     * a page with frontmatter creates or extends the items of its chapter, and a page without frontmatter fills the
     * description of the item it belongs to. Parse and duplicate-id findings come back next to the data.
     */
    public static ReadResult readWithPages(String namespace, Map<String, String> books,
                                           Map<String, String> chapters, Map<String, String> mdPages) {
        List<GuideDataValidator.Problem> problems = new ArrayList<>();
        Map<String, JsonObject> bookJson = new LinkedHashMap<>();
        Map<String, GuideData.Source> sources = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : books.entrySet()) {
            String name = nameOf(e.getKey());
            String file = "books/" + name + ".json";
            JsonObject json = parse(file, e.getValue());
            bookJson.put(namespace + ":" + name, json);
            sources.put("books/" + name, new GuideData.Source(file, e.getValue()));
        }
        Map<String, JsonObject> chapterJson = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : chapters.entrySet()) {
            String name = nameOf(e.getKey());
            String file = "chapters/" + name + ".json";
            JsonObject json = parse(file, e.getValue());
            chapterJson.put(namespace + ":" + name, json);
            sources.put("chapters/" + name, new GuideData.Source(file, e.getValue()));
        }
        applyPages(namespace, bookJson, chapterJson, mdPages, problems);
        resolveBookExtends(namespace, bookJson, chapterJson, problems);

        Map<String, Features> bookFeatures = new LinkedHashMap<>();
        for (Map.Entry<String, JsonObject> e : bookJson.entrySet()) {
            bookFeatures.put(e.getKey(), Features.ofBookJson(e.getValue()));
        }

        Map<String, Chapter> chapterModels = new LinkedHashMap<>();
        Map<String, Item> itemModels = new LinkedHashMap<>();
        Map<String, Set<String>> members = new LinkedHashMap<>();
        String defaultBookId = namespace + ":default";
        for (Map.Entry<String, JsonObject> e : chapterJson.entrySet()) {
            String id = e.getKey();
            String name = localName(id);
            JsonObject json = e.getValue();
            String declaredBook = JsonHelp.str(json, "book");
            String bookId = declaredBook == null || declaredBook.isEmpty() ? defaultBookId
                    : declaredBook.contains(":") ? declaredBook : namespace + ":" + declaredBook;
            Features features = bookFeatures.getOrDefault(bookId, Features.DEFAULT)
                    .overlay(JsonHelp.obj(json, "features"));
            String chapterValue = null;
            if (JsonHelp.exists(json, "points")) {
                JsonObject pts = json.get("points").isJsonObject() ? json.getAsJsonObject("points") : new JsonObject();
                String pool = JsonHelp.str(pts, "pool");
                chapterValue = qualified(namespace, pool == null || pool.isEmpty() ? name : pool);
            }
            Map<String, Item> items = new LinkedHashMap<>();
            JsonElement itemArray = json.get("items");
            JsonObject itemObject = itemArray != null && itemArray.isJsonObject() ? itemArray.getAsJsonObject()
                    : JsonHelp.obj(json, "nodes");
            if (itemObject != null) {
                for (Map.Entry<String, JsonElement> n : itemObject.entrySet()) {
                    if (n.getValue().isJsonObject()) {
                        Item item = item(n.getKey(), id, namespace, n.getValue().getAsJsonObject(), features, chapterValue);
                        items.put(item.id(), item);
                        itemModels.put(item.key(), item);
                    }
                }
            }
            String layout = JsonHelp.strOr(json, "layout", "tree");
            chapterModels.put(id, new Chapter(id, namespace, name, bookId, layout, json, features,
                    Collections.unmodifiableMap(items)));
            members.computeIfAbsent(bookId, k -> new LinkedHashSet<>()).add(name);
        }

        Map<String, Book> bookModels = new LinkedHashMap<>();
        Set<String> allBookIds = new LinkedHashSet<>(bookJson.keySet());
        allBookIds.addAll(members.keySet());
        for (String id : allBookIds) {
            JsonObject json = bookJson.get(id);
            boolean implicit = json == null;
            JsonObject raw = json == null ? new JsonObject() : json;
            String name = localName(id);
            Map<String, ValueDecl> values = new LinkedHashMap<>();
            JsonObject declared = JsonHelp.obj(raw, "values");
            if (declared != null) {
                for (Map.Entry<String, JsonElement> v : declared.entrySet()) {
                    if (v.getValue().isJsonObject()) {
                        String valueName = qualified(namespace, v.getKey());
                        values.put(valueName, ValueDecl.of(valueName, v.getValue().getAsJsonObject()));
                    }
                }
            }
            for (Map.Entry<String, JsonObject> e : chapterJson.entrySet()) {
                String declaredBook = JsonHelp.str(e.getValue(), "book");
                String ownerId = declaredBook == null || declaredBook.isEmpty() ? defaultBookId
                        : declaredBook.contains(":") ? declaredBook : namespace + ":" + declaredBook;
                if (!ownerId.equals(id) || !JsonHelp.exists(e.getValue(), "points")) {
                    continue;
                }
                JsonObject points = e.getValue().get("points").isJsonObject()
                        ? e.getValue().getAsJsonObject("points") : new JsonObject();
                String pool = JsonHelp.str(points, "pool");
                String valueName = qualified(namespace, pool == null || pool.isEmpty() ? localName(e.getKey()) : pool);
                values.putIfAbsent(valueName, ValueDecl.ofPoints(valueName, points));
            }
            List<String> bookChapters = new ArrayList<>();
            JsonArray declaredChapters = JsonHelp.arr(raw, "chapters");
            if (declaredChapters != null) {
                for (JsonElement c : declaredChapters) {
                    if (c.isJsonPrimitive()) {
                        bookChapters.add(localName(c.getAsString()));
                    }
                }
            }
            Set<String> owned = members.getOrDefault(id, Set.of());
            for (String c : owned) {
                if (!bookChapters.contains(c)) {
                    bookChapters.add(c);
                }
            }
            bookModels.put(id, new Book(id, namespace, name,
                    JsonHelp.obj(raw, "icon") == null ? new JsonObject() : JsonHelp.obj(raw, "icon"),
                    JsonHelp.strOr(raw, "order", "free"), Collections.unmodifiableMap(values),
                    Features.ofBookJson(raw),
                    JsonHelp.obj(raw, "settings") == null ? new JsonObject() : JsonHelp.obj(raw, "settings"),
                    List.copyOf(bookChapters), implicit, raw, macrosOf(raw), extendTarget(namespace, raw)));
            if (implicit) {
                sources.putIfAbsent("books/" + name, new GuideData.Source("books/" + name + ".json", ""));
            }
        }
        GuideData data = new GuideData(Collections.unmodifiableMap(bookModels),
                Collections.unmodifiableMap(chapterModels), Collections.unmodifiableMap(itemModels),
                Collections.unmodifiableMap(sources));
        return new ReadResult(data, List.copyOf(problems));
    }

    /** The qualified book id a book's {@code extend} names (a bare name stays in this namespace), or null. */
    static String extendTarget(String namespace, JsonObject raw) {
        String extend = JsonHelp.str(raw, "extend");
        if (extend == null || extend.isBlank()) {
            return null;
        }
        extend = extend.strip();
        return extend.contains(":") ? extend : namespace + ":" + extend;
    }

    /**
     * Folds every book whose {@code extend} names a book of this same namespace into that target book, so the
     * extending book never stands on its own: its chapters, values, macros, settings and explicit feature keys join
     * the target, and chapters written against it move to the target. A target in another namespace is left for the
     * cross-namespace merge at load; a missing same-namespace target only warns and keeps the book as written.
     */
    private static void resolveBookExtends(String namespace, Map<String, JsonObject> bookJson,
                                           Map<String, JsonObject> chapterJson,
                                           List<GuideDataValidator.Problem> problems) {
        // Resolve every book's final target up front (visited set per chain), so a chain of three or more
        // settles on its last book no matter which book was read first; merging one hop at a time lost the
        // chain when the middle book was folded away before the book extending it was seen.
        Map<String, String> immediate = new LinkedHashMap<>();
        for (Map.Entry<String, JsonObject> e : bookJson.entrySet()) {
            String targetId = extendTarget(namespace, e.getValue());
            if (targetId != null) {
                immediate.put(e.getKey(), targetId);
            }
        }
        Map<String, String> finalOf = new LinkedHashMap<>();
        Map<String, Integer> depthOf = new LinkedHashMap<>();
        for (String id : immediate.keySet()) {
            String targetId = immediate.get(id);
            if (targetId.equals(id)) {
                problems.add(new GuideDataValidator.Problem(GuideDataValidator.Severity.WARNING,
                        "books/" + localName(id) + ".json", id,
                        "book extends itself; the extend is ignored"));
                continue;
            }
            Set<String> visited = new LinkedHashSet<>();
            String current = id;
            String end = null;
            int hops = 0;
            while (true) {
                String next = immediate.get(current);
                if (next == null) {
                    end = current;
                    break;
                }
                if (!visited.add(current)) {
                    end = null;
                    break;
                }
                hops++;
                if (next.equals(current)) {
                    end = null;
                    break;
                }
                if (!bookJson.containsKey(next)) {
                    if (next.startsWith(namespace + ":")) {
                        problems.add(new GuideDataValidator.Problem(GuideDataValidator.Severity.WARNING,
                                "books/" + localName(id) + ".json", id,
                                "extend target '" + next + "' was not found; the book is kept as written"));
                    }
                    end = null;
                    break;
                }
                current = next;
            }
            if (end == null) {
                if (visited.size() > 1) {
                    problems.add(new GuideDataValidator.Problem(GuideDataValidator.Severity.WARNING,
                            "books/" + localName(id) + ".json", id,
                            "book extend forms a cycle; the books are kept as written"));
                }
                continue;
            }
            if (!end.equals(id)) {
                finalOf.put(id, end);
                depthOf.put(id, hops);
            }
        }
        // Fold shallow books first so a deeper extending book's keys win per key, as a chain read in order would.
        List<String> extending = new ArrayList<>(finalOf.keySet());
        extending.sort((a, b) -> Integer.compare(depthOf.getOrDefault(a, 0), depthOf.getOrDefault(b, 0)));
        for (String id : extending) {
            JsonObject target = bookJson.get(finalOf.get(id));
            JsonObject raw = bookJson.get(id);
            if (target == null || raw == null) {
                continue;
            }
            mergeBookJson(target, raw);
        }
        for (String id : extending) {
            bookJson.remove(id);
        }
        for (JsonObject chapter : chapterJson.values()) {
            String declared = JsonHelp.str(chapter, "book");
            if (declared == null || declared.isEmpty()) {
                continue;
            }
            String owner = declared.contains(":") ? declared : namespace + ":" + declared;
            String end = finalOf.get(owner);
            if (end != null) {
                chapter.addProperty("book", end);
            }
        }
    }

    /** Folds one book's JSON into its extend target's: chapters dedup-append, the rest merge per key. */
    private static void mergeBookJson(JsonObject target, JsonObject extra) {
        JsonArray chapters = JsonHelp.arr(target, "chapters");
        JsonArray extraChapters = JsonHelp.arr(extra, "chapters");
        if (extraChapters != null) {
            if (chapters == null) {
                chapters = new JsonArray();
                target.add("chapters", chapters);
            }
            Set<String> present = new LinkedHashSet<>();
            for (JsonElement c : chapters) {
                if (c.isJsonPrimitive()) {
                    present.add(c.getAsString());
                }
            }
            for (JsonElement c : extraChapters) {
                if (c.isJsonPrimitive() && present.add(c.getAsString())) {
                    chapters.add(c.getAsString());
                }
            }
        }
        mergeJsonObject(target, "values", extra, "values");
        mergeJsonObject(target, "features", extra, "features");
        mergeBookSettings(target, extra);
        mergeBookMacros(target, extra);
    }

    /** Copies every key of one object of {@code extra} into the same-named object of {@code target} (created if absent). */
    private static void mergeJsonObject(JsonObject target, String key, JsonObject extra, String extraKey) {
        JsonObject from = JsonHelp.obj(extra, extraKey);
        if (from == null || from.size() == 0) {
            return;
        }
        JsonObject into = JsonHelp.obj(target, key);
        if (into == null) {
            into = new JsonObject();
            target.add(key, into);
        }
        for (Map.Entry<String, JsonElement> e : from.entrySet()) {
            into.add(e.getKey(), e.getValue().deepCopy());
        }
    }

    /** Settings merge per key: the extending book's keys join the target's, its own keys winning. */
    private static void mergeBookSettings(JsonObject target, JsonObject extra) {
        mergeJsonObject(target, "settings", extra, "settings");
    }

    /** Macros merge per key from either place a book may carry them, into the target's top-level macros. */
    private static void mergeBookMacros(JsonObject target, JsonObject extra) {
        // Fold the target's own settings macros into its top level first: a book carrying macros only there
        // would otherwise lose them behind the extending book's top-level macros (macrosOf prefers the top).
        JsonObject targetSettings = JsonHelp.obj(target, "settings");
        JsonObject targetSettingMacros = targetSettings == null ? null : JsonHelp.obj(targetSettings, "macros");
        if (targetSettingMacros != null && targetSettingMacros.size() > 0) {
            JsonObject top = JsonHelp.obj(target, "macros");
            if (top == null) {
                top = new JsonObject();
                target.add("macros", top);
            }
            for (Map.Entry<String, JsonElement> e : targetSettingMacros.entrySet()) {
                if (!top.has(e.getKey())) {
                    top.add(e.getKey(), e.getValue().deepCopy());
                }
            }
        }
        mergeJsonObject(target, "macros", extra, "macros");
        JsonObject settings = JsonHelp.obj(extra, "settings");
        if (settings != null) {
            mergeJsonObject(target, "macros", settings, "macros");
        }
    }

    public static Amount amount(JsonElement e) {
        return Amount.of(e);
    }

    /** The book's page macros as written ({@code "macros": {"key": "value"}}); {@link Book} caps them. */
    private static Map<String, String> macrosOf(JsonObject raw) {
        JsonObject macros = JsonHelp.obj(raw, "macros");
        if (macros == null) {
            // an importer may carry the macros in the book's own settings instead
            JsonObject settings = JsonHelp.obj(raw, "settings");
            macros = settings == null ? null : JsonHelp.obj(settings, "macros");
        }
        if (macros == null) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : macros.entrySet()) {
            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                out.put(e.getKey(), e.getValue().getAsString());
            }
        }
        return out;
    }

    private static Item item(String id, String chapterId, String namespace,
                             JsonObject o, Features features, String chapterValue) {
        String key = chapterId + "/" + id;
        // relative item_stage refs resolve against this chapter here, with the validator's own rule, so the runtime
        // never looks up a spelling the checker accepted but the engine cannot find
        Condition visible = Condition.withItemRefsResolved(Condition.of(o.get("visible")), namespace, chapterId);
        Condition open = Condition.withItemRefsResolved(
                JsonHelp.exists(o, "opens") ? Condition.of(o.get("opens"))
                        : requires(o.get("requires"), namespace, chapterId, chapterValue),
                namespace, chapterId);
        Lifetime lifetime = Lifetime.of(o.get("lifetime"));
        if (lifetime == null) {
            lifetime = Lifetime.fromRepeat(o.get("repeat"));
        }
        List<JsonObject> skeletonTasks = objects(o, "tasks");
        List<JsonObject> skeletonCost = objects(o, "cost");
        List<JsonObject> skeletonRewards = objects(o, "rewards");
        String page = JsonHelp.str(o, "page");
        String summary = JsonHelp.str(o, "summary");

        List<Stage> stages = new ArrayList<>();
        JsonArray stageArray = JsonHelp.arr(o, "stages");
        if (stageArray != null) {
            for (int i = 0; i < stageArray.size(); i++) {
                JsonObject s = stageArray.get(i).isJsonObject() ? stageArray.get(i).getAsJsonObject() : new JsonObject();
                stages.add(new Stage(i,
                        JsonHelp.exists(s, "opens")
                                ? Condition.withItemRefsResolved(Condition.of(s.get("opens")), namespace, chapterId)
                                : i == 0 ? open : null,
                        JsonHelp.exists(s, "tasks") ? objects(s, "tasks") : i == 0 ? skeletonTasks : List.of(),
                        JsonHelp.exists(s, "cost") ? objects(s, "cost") : i == 0 ? skeletonCost : List.of(),
                        JsonHelp.exists(s, "rewards") ? objects(s, "rewards") : i == 0 ? skeletonRewards : List.of(),
                        JsonHelp.strOr(s, "page", i == 0 ? page : null),
                        JsonHelp.strOr(s, "summary", i == 0 ? summary : null),
                        JsonHelp.exists(s, "lifetime") ? Lifetime.of(s.get("lifetime")) : i == 0 ? lifetime : null,
                        s));
            }
        } else {
            JsonArray ranks = JsonHelp.arr(o, "ranks");
            if (ranks != null) {
                for (int i = 0; i < ranks.size(); i++) {
                    JsonObject rank = ranks.get(i).isJsonObject() ? ranks.get(i).getAsJsonObject() : new JsonObject();
                    stages.add(new Stage(i, i == 0 ? open : null, i == 0 ? skeletonTasks : List.of(),
                            objects(rank, "cost"), objects(rank, "rewards"), null, null, null, rank));
                }
            } else {
                stages.add(new Stage(0, open, skeletonTasks, skeletonCost, skeletonRewards, page, summary, lifetime, o));
            }
        }
        Condition reachedWhen = JsonHelp.exists(o, "reached_when")
                ? Condition.withItemRefsResolved(Condition.of(o.get("reached_when")), namespace, chapterId)
                : null;
        return new Item(id, key, chapterId, namespace, o, visible, List.copyOf(stages),
                features.overlay(JsonHelp.obj(o, "features")), JsonHelp.boolOr(o, "shared", true), reachedWhen);
    }

    /**
     * Reads the v1 {@code requires} short form as stage 0's open condition.
     * {@code nodes}/{@code mode}/{@code min} become item_stage leaves, {@code points} becomes a value
     * condition on the chapter's point value, and every entry of {@code mods} becomes mod_loaded.
     * Dropping {@code points} or {@code mods} would open the gate earlier than written, so both are kept.
     * {@code spent_points} has no v2 leaf yet and stays in the raw JSON only.
     */
    private static Condition requires(JsonElement e, String namespace, String chapterId, String chapterValue) {
        JsonObject req = e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
        if (req == null) {
            return null;
        }
        List<Condition> parts = new ArrayList<>();
        JsonArray nodes = JsonHelp.arr(req, "nodes");
        if (nodes != null) {
            List<Condition> children = new ArrayList<>();
            for (JsonElement n : nodes) {
                if (!n.isJsonPrimitive()) {
                    continue;
                }
                String ref = n.getAsString();
                String target = ref.contains(":") ? ref : ref.contains("/") ? namespace + ":" + ref : chapterId + "/" + ref;
                children.add(Condition.itemStage(target, 1, null));
            }
            if (!children.isEmpty()) {
                String mode = JsonHelp.strOr(req, "mode", "all");
                Integer threshold = JsonHelp.integer(req, "min");
                boolean any = mode.startsWith("any") || mode.equals("one");
                if (any && (threshold == null || threshold < 1)) {
                    // only an any gate needs one child; all with min 0 means every child (v1's requireMin)
                    threshold = 1;
                }
                parts.add(any ? Condition.any(children, threshold) : Condition.all(children, threshold));
            }
        }
        Integer points = JsonHelp.integer(req, "points");
        if (points != null && points > 0) {
            // a chapter without a declared point value keeps the requirement as an unsatisfied gate, not dropped
            parts.add(chapterValue == null ? Condition.invalid(req)
                    : Condition.reachable(Condition.value(chapterValue, points.doubleValue(), null)));
        }
        Integer spent = JsonHelp.integer(req, "spent_points");
        if (spent != null && spent > 0) {
            parts.add(chapterValue == null ? Condition.invalid(req)
                    : Condition.spent(chapterValue, spent.doubleValue(), null));
        }
        JsonArray mods = JsonHelp.arr(req, "mods");
        if (mods != null) {
            for (JsonElement m : mods) {
                if (m.isJsonPrimitive()) {
                    parts.add(Condition.modLoaded(m.getAsString()));
                }
            }
        }
        if (parts.isEmpty()) {
            return null;
        }
        return parts.size() == 1 ? parts.get(0) : Condition.all(parts, null);
    }

    private static List<JsonObject> objects(JsonObject o, String key) {
        JsonArray a = JsonHelp.arr(o, key);
        if (a == null) {
            return List.of();
        }
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : a) {
            if (e.isJsonObject()) {
                out.add(e.getAsJsonObject());
            }
        }
        return List.copyOf(out);
    }

    private static JsonObject parse(String file, String raw) {
        try {
            return JsonParser.parseString(raw).getAsJsonObject();
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("could not parse " + file + ": " + ex.getMessage(), ex);
        }
    }

    private static String nameOf(String key) {
        String s = key;
        int slash = s.lastIndexOf('/');
        if (slash >= 0) {
            s = s.substring(slash + 1);
        }
        if (s.endsWith(".json")) {
            s = s.substring(0, s.length() - 5);
        }
        return s;
    }

    private static String localName(String id) {
        int colon = id.lastIndexOf(':');
        return nameOf(colon >= 0 ? id.substring(colon + 1) : id);
    }

    /** A chapter's implicit point value belongs to its book's namespace, so same-named chapters do not share it. */
    private static String qualified(String namespace, String name) {
        return name.contains(":") ? name : namespace + ":" + name;
    }

    /** Folds every markdown page into the chapter JSON: frontmatter pages as items, body-only pages as descriptions. */
    private static void applyPages(String namespace, Map<String, JsonObject> bookJson,
                                   Map<String, JsonObject> chapterJson, Map<String, String> mdPages,
                                   List<GuideDataValidator.Problem> problems) {
        for (Map.Entry<String, String> e : mdPages.entrySet()) {
            String file = "pages/" + e.getKey() + ".md";
            FrontmatterParser.Result page = FrontmatterParser.parse(file, e.getValue());
            problems.addAll(page.problems());
            if (!page.problems().isEmpty()) {
                continue; // a page that failed to parse contributes nothing beyond its problem
            }
            if (page.hasFrontmatter()) {
                mergeFrontmatterPage(namespace, bookJson, chapterJson, e.getKey(), file, page, problems);
            } else {
                fillBodyDescription(chapterJson, e.getKey(), page.body());
            }
        }
    }

    /**
     * Turns one frontmatter page into an item of its chapter: the chapter is created with a book and title when no
     * JSON defines it yet, and an item the chapter JSON already defines keeps its JSON fields (a warning is
     * reported) except for an empty description, which the body fills.
     */
    private static void mergeFrontmatterPage(String namespace, Map<String, JsonObject> bookJson,
                                             Map<String, JsonObject> chapterJson, String key, String file,
                                             FrontmatterParser.Result page,
                                             List<GuideDataValidator.Problem> problems) {
        JsonObject meta = page.meta();
        String base = baseName(key);
        String folder = folderName(key);
        String itemId = textOr(meta, "id", base);
        String chapterName = textOr(meta, "chapter", folder == null ? base : folder);
        String body = page.body();
        JsonObject itemJson = new JsonObject();
        for (Map.Entry<String, JsonElement> field : meta.entrySet()) {
            if (!field.getKey().equals("id") && !field.getKey().equals("chapter")
                    && !field.getKey().equals("book")) {
                itemJson.add(field.getKey(), field.getValue());
            }
        }
        if (!hasText(JsonHelp.str(itemJson, "description")) && !body.isBlank()) {
            itemJson.addProperty("description", body);
        }
        String chapterId = namespace + ":" + chapterName;
        JsonObject chapter = chapterJson.get(chapterId);
        if (chapter == null) {
            chapter = new JsonObject();
            chapter.addProperty("title", chapterName);
            String book = textOr(meta, "book", null);
            if (book == null) {
                book = bookJson.isEmpty()
                        ? namespace + ":default" : localName(bookJson.keySet().iterator().next());
            } else {
                book = qualified(namespace, book);
            }
            chapter.addProperty("book", book);
            JsonObject items = new JsonObject();
            items.add(itemId, itemJson);
            chapter.add("items", items);
            chapterJson.put(chapterId, chapter);
            return;
        }
        JsonObject items = itemsContainer(chapter);
        if (items == null) {
            items = new JsonObject();
            chapter.add("items", items);
        }
        JsonElement existing = items.get(itemId);
        if (existing == null || !existing.isJsonObject()) {
            items.add(itemId, itemJson);
            return;
        }
        problems.add(new GuideDataValidator.Problem(GuideDataValidator.Severity.WARNING, file,
                chapterId + "/" + itemId,
                "markdown page and chapter JSON both define item '" + itemId + "'; the JSON item wins"));
        JsonObject raw = existing.getAsJsonObject();
        if (!hasText(JsonHelp.str(raw, "description")) && !body.isBlank()) {
            raw.addProperty("description", body);
        }
    }

    /** Gives the item a body-only page belongs to the page text, unless the item already has a description. */
    private static void fillBodyDescription(Map<String, JsonObject> chapterJson, String key, String body) {
        if (body.isBlank()) {
            return;
        }
        String base = baseName(key);
        JsonObject raw = findByPage(chapterJson, key, base);
        if (raw == null) {
            String folder = folderName(key);
            if (folder == null) {
                return;
            }
            raw = findByIdentity(chapterJson, folder, base);
        }
        if (raw != null && !hasText(JsonHelp.str(raw, "description"))) {
            raw.addProperty("description", body);
        }
    }

    /** The item that names this page by its full path or bare file name, if any. */
    private static JsonObject findByPage(Map<String, JsonObject> chapterJson, String key, String base) {
        for (JsonObject chapter : chapterJson.values()) {
            JsonObject items = itemsContainer(chapter);
            if (items == null) {
                continue;
            }
            for (Map.Entry<String, JsonElement> e : items.entrySet()) {
                if (e.getValue().isJsonObject()
                        && refersToPage(e.getValue().getAsJsonObject(), key, base)) {
                    return e.getValue().getAsJsonObject();
                }
            }
        }
        return null;
    }

    /** True when the item or one of its stages points at this page by path or by bare name. */
    private static boolean refersToPage(JsonObject raw, String key, String base) {
        if (key.equals(JsonHelp.str(raw, "page")) || base.equals(JsonHelp.str(raw, "page"))) {
            return true;
        }
        JsonArray stages = JsonHelp.arr(raw, "stages");
        if (stages != null) {
            for (JsonElement s : stages) {
                if (!s.isJsonObject()) {
                    continue;
                }
                JsonObject stage = s.getAsJsonObject();
                if (key.equals(JsonHelp.str(stage, "page")) || base.equals(JsonHelp.str(stage, "page"))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The item whose chapter is this page's folder and whose id is the file name. */
    private static JsonObject findByIdentity(Map<String, JsonObject> chapterJson, String folder, String base) {
        for (Map.Entry<String, JsonObject> c : chapterJson.entrySet()) {
            if (!localName(c.getKey()).equals(folder)) {
                continue;
            }
            JsonObject items = itemsContainer(c.getValue());
            JsonElement item = items == null ? null : items.get(base);
            if (item != null && item.isJsonObject()) {
                return item.getAsJsonObject();
            }
        }
        return null;
    }

    /** The object that holds a chapter's items; the v2 name is {@code items}, the v1 fallback {@code nodes}. */
    private static JsonObject itemsContainer(JsonObject chapter) {
        JsonObject items = JsonHelp.obj(chapter, "items");
        return items != null ? items : JsonHelp.obj(chapter, "nodes");
    }

    private static String textOr(JsonObject o, String key, String fallback) {
        String s = JsonHelp.str(o, key);
        return s == null || s.isEmpty() ? fallback : s;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    /** The first path segment of a page key, or null when the page sits at the pages root. */
    private static String folderName(String key) {
        int slash = key.indexOf('/');
        return slash < 0 ? null : key.substring(0, slash);
    }

    private static String baseName(String key) {
        int slash = key.lastIndexOf('/');
        return slash < 0 ? key : key.substring(slash + 1);
    }
}
