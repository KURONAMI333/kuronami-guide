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

    public static GuideData read(String namespace, Map<String, String> books, Map<String, String> chapters) {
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

        Map<String, Features> bookFeatures = new LinkedHashMap<>();
        for (Map.Entry<String, JsonObject> e : bookJson.entrySet()) {
            bookFeatures.put(e.getKey(), Features.of(JsonHelp.obj(e.getValue(), "features")));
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
                    Features.of(JsonHelp.obj(raw, "features")),
                    JsonHelp.obj(raw, "settings") == null ? new JsonObject() : JsonHelp.obj(raw, "settings"),
                    List.copyOf(bookChapters), implicit, raw));
            if (implicit) {
                sources.putIfAbsent("books/" + name, new GuideData.Source("books/" + name + ".json", ""));
            }
        }
        return new GuideData(Collections.unmodifiableMap(bookModels),
                Collections.unmodifiableMap(chapterModels), Collections.unmodifiableMap(itemModels),
                Collections.unmodifiableMap(sources));
    }

    public static Amount amount(JsonElement e) {
        return Amount.of(e);
    }

    private static Item item(String id, String chapterId, String namespace,
                             JsonObject o, Features features, String chapterValue) {
        String key = chapterId + "/" + id;
        Condition visible = Condition.of(o.get("visible"));
        Condition open = JsonHelp.exists(o, "opens") ? Condition.of(o.get("opens"))
                : requires(o.get("requires"), namespace, chapterId, chapterValue);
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
                        JsonHelp.exists(s, "opens") ? Condition.of(s.get("opens")) : i == 0 ? open : null,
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
        return new Item(id, key, chapterId, namespace, o, visible, List.copyOf(stages),
                features.overlay(JsonHelp.obj(o, "features")), JsonHelp.boolOr(o, "shared", true));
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
                    : Condition.reachable(Condition.value(chapterValue, points, null)));
        }
        Integer spent = JsonHelp.integer(req, "spent_points");
        if (spent != null && spent > 0) {
            parts.add(chapterValue == null ? Condition.invalid(req)
                    : Condition.spent(chapterValue, spent, null));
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
}
