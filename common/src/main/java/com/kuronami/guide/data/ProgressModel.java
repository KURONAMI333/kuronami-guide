package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Side-independent model of the progression data (DATA_MODEL.md), used by the server for progress checks and
 * rewards. Holds ids, links and raw JSON for tasks/rewards; resolving items and text is left to the caller so this
 * class has no client or registry dependency (and stays testable without the game).
 * <p>
 * Node keys are global: {@code <chapter id>/<node id>} where the chapter id is {@code <namespace>:<path>}.
 */
public final class ProgressModel {

    public final Map<String, Chapter> chapters = new LinkedHashMap<>();
    /** Every node by global key. */
    public final Map<String, Node> nodes = new LinkedHashMap<>();
    public final Map<String, JsonObject> rewardTables = new LinkedHashMap<>();
    /** The pack's file settings (from the same bundle), for defaults that are not the chapter's business. */
    public final FileSettings file;
    /** Each book's feature switches by book id ({@code book_settings.<id>.features}); absent books default all-on. */
    public final Map<String, Features> bookFeatures = new LinkedHashMap<>();

    public static ProgressModel of(JsonObject bundle) {
        ProgressModel m = new ProgressModel(FileSettings.of(obj(bundle, "settings")));
        for (Map.Entry<String, JsonElement> e : obj(bundle, "book_settings").entrySet()) {
            if (e.getValue().isJsonObject()) {
                JsonObject book = e.getValue().getAsJsonObject();
                m.bookFeatures.put(e.getKey(), Features.of(featuresObject(book)));
            }
        }
        JsonObject chapters = obj(bundle, "chapters");
        for (Map.Entry<String, JsonElement> e : chapters.entrySet()) {
            if (e.getValue().isJsonObject()) {
                Chapter c = new Chapter(m, e.getKey(), e.getValue().getAsJsonObject());
                m.chapters.put(c.id, c);
                c.nodes.values().forEach(n -> m.nodes.put(n.key, n));
            }
        }
        for (Map.Entry<String, JsonElement> e : obj(bundle, "reward_tables").entrySet()) {
            if (e.getValue().isJsonObject()) {
                m.rewardTables.put(e.getKey(), e.getValue().getAsJsonObject());
            }
        }
        // resolve requirement references: "node" (same chapter) or "chapter/node" (another chapter of the same namespace)
        for (Node n : m.nodes.values()) {
            for (String r : n.requiresRaw) {
                String key = r.contains("/") ? n.chapter.namespace + ":" + r : n.chapter.id + "/" + r;
                if (m.nodes.containsKey(key)) {
                    n.requires.add(key);
                }
            }
            for (String x : n.exclusiveWithRaw) {
                String key = n.chapter.id + "/" + x;
                if (m.nodes.containsKey(key)) {
                    n.exclusiveWith.add(key);
                }
            }
        }
        // exclusive groups ("exclusive": {"group", "max"}) — nodes sharing a group within a chapter
        for (Chapter c : m.chapters.values()) {
            Map<String, List<Node>> groups = new LinkedHashMap<>();
            for (Node n : c.nodes.values()) {
                if (n.exclusiveGroup != null) {
                    groups.computeIfAbsent(n.exclusiveGroup, k -> new ArrayList<>()).add(n);
                }
            }
            c.exclusiveGroups.putAll(groups);
            // Pufferfish's Skills exclusive_root: with 2+ roots in the chapter, completing one root closes the rest.
            // A root is a node with no same-chapter prerequisite: the resolved requires list (the bundle mapper
            // already folds visible + first-stage opens into it) plus the node's own visible condition, with
            // relative refs normalised and refs inside a not(...) never counting — the server's definition.
            if (c.points != null && boolOf(c.points, "exclusive_root")) {
                List<String> roots = new ArrayList<>();
                for (Node n : c.nodes.values()) {
                    boolean hasSameChapterReq = false;
                    for (String req : n.requires) {
                        if (req.startsWith(c.id + "/")) {
                            hasSameChapterReq = true;
                            break;
                        }
                    }
                    if (!hasSameChapterReq && referencesChapterItem(Condition.of(n.json.get("visible")), c)) {
                        hasSameChapterReq = true;
                    }
                    if (!hasSameChapterReq) {
                        roots.add(n.key);
                    }
                }
                if (roots.size() >= 2) {
                    c.exclusiveRoots.addAll(roots);
                }
            }
        }
        return m;
    }

    /** Whether this condition tree names an {@code item_stage} of the chapter (relative refs normalised, {@code not} skipped). */
    private static boolean referencesChapterItem(Condition condition, Chapter chapter) {
        if (condition == null || condition.op() == Condition.Op.NOT) {
            return false;
        }
        if (condition.leaf() != null && "item_stage".equals(condition.leaf().type()) && condition.leaf().item() != null) {
            String resolved = Condition.resolveItemRef(condition.leaf().item(), chapter.namespace, chapter.id);
            if (resolved != null && resolved.startsWith(chapter.id + "/")) {
                return true;
            }
        }
        if (condition.children() != null) {
            for (Condition child : condition.children()) {
                if (referencesChapterItem(child, chapter)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A node that exists only while one crate entry is paid. Loot crate entries are rewards without a quest, but the
     * reward pay-out still needs a node for attribute slots, points chapters and custom reward callbacks.
     */
    public static Node crateNode(String tableId, JsonObject reward) {
        JsonObject node = new JsonObject();
        JsonArray rewards = new JsonArray();
        rewards.add(reward);
        node.add("rewards", rewards);
        ProgressModel model = new ProgressModel(FileSettings.EMPTY);
        Chapter chapter = new Chapter(model, "kuronami_guide:crates", new JsonObject());
        String id = tableId == null ? "table" : tableId.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9_./-]", "_");
        return new Node(chapter, id, node);
    }

    private ProgressModel(FileSettings file) {
        this.file = file;
    }

    /** The {@code features} object of a bundle entry, or null when it wrote none. */
    static JsonObject featuresObject(JsonObject o) {
        return o != null && o.has("features") && o.get("features").isJsonObject()
                ? o.getAsJsonObject("features") : null;
    }

    /** One book's feature switches; a book the bundle never named keeps every switch on. */
    public Features bookFeatures(String bookId) {
        Features f = bookId == null ? null : bookFeatures.get(bookId);
        return f == null ? Features.DEFAULT : f;
    }

    /** The features in force for a chapter: its book's switches with the chapter's own laid over. */
    public Features featuresForChapter(Chapter chapter) {
        return chapter == null ? Features.DEFAULT : chapter.features;
    }

    /** The features in force for a node: book, then chapter, then the node's own switches. */
    public Features featuresForNode(Node node) {
        return node == null ? Features.DEFAULT : node.features;
    }

    /** The features in force for the node with this global key; an unknown key keeps every switch on. */
    public Features featuresForNode(String nodeKey) {
        Node node = nodeKey == null ? null : nodes.get(nodeKey);
        return node == null ? Features.DEFAULT : node.features;
    }

    public static final class Chapter {
        public final ProgressModel model;
        public final String id;
        public final String namespace;
        public final String path;
        public final Map<String, Node> nodes = new LinkedHashMap<>();
        /** Skill chapters have a points block (experience sources, curve, limits). */
        public final JsonObject points;
        public final Map<String, List<Node>> exclusiveGroups = new LinkedHashMap<>();
        /** Pufferfish's Skills exclusive_root roots (global keys), empty unless the chapter opted in with 2+ roots. */
        public final List<String> exclusiveRoots = new ArrayList<>();
        /** Chapter defaults for its nodes ("hidden_until", "shape", ...). */
        public final JsonObject defaults;
        /** {@code defaults.consume_items}, else the file's {@code default_consume_items}. */
        public final boolean defaultConsume;
        /** The whole chapter is hidden from the list (FTB Quests "always invisible"). */
        public final boolean alwaysHidden;
        /** The book this chapter belongs to (the bundle's {@code book}), or null when the bundle names none. */
        public final String bookId;
        /** Feature switches in force for this chapter: its book's, with its own laid over. */
        public final Features features;
        Chapter(ProgressModel model, String id, JsonObject o) {
            this.model = model;
            this.id = id;
            int colon = id.indexOf(':');
            this.namespace = id.substring(0, colon);
            this.path = id.substring(colon + 1);
            this.bookId = o.has("book") && o.get("book").isJsonPrimitive() && !o.get("book").getAsString().isBlank()
                    ? o.get("book").getAsString() : null;
            this.features = model.bookFeatures(bookId).overlay(featuresObject(o));
            this.points = o.has("points") && o.get("points").isJsonObject() ? o.getAsJsonObject("points") : null;
            this.defaults = obj(o, "defaults");
            this.defaultConsume = boolOf(defaults, "consume_items") || model.file.consumeItems;
            JsonObject visibility = obj(o, "visibility");
            this.alwaysHidden = boolOf(visibility, "always_hidden");
            for (Map.Entry<String, JsonElement> e : obj(o, "nodes").entrySet()) {
                if (e.getValue().isJsonObject()) {
                    nodes.put(e.getKey(), new Node(this, e.getKey(), e.getValue().getAsJsonObject()));
                }
            }
        }

        public boolean isSkills() {
            return points != null;
        }
    }

    public static final class Node {
        public final Chapter chapter;
        public final String id;
        public final String key;
        public final JsonObject json;
        public final List<JsonObject> tasks;
        public final List<JsonObject> rewards;
        public final int cost;
        public final boolean optional;
        public final boolean root;
        /** Whether the node's completion and task counters are shared with the team (default true; FTBQ "shared: false"). */
        public final boolean shared;
        /** "all" (default), "any", "all_started", "any_started" */
        public final String requireMode;
        public final int requireMin;
        /** Pufferfish's Skills: points that must be left, and points already spent in the tree, before unlocking. */
        public final int requiredPoints;
        public final int requiredSpentPoints;
        /** Pufferfish's Skills: how many exclusive neighbours must be unlocked to close this skill (default 1). */
        public final int requiredExclusions;
        public final List<String> requiredMods;
        public final int tasksRequired;
        /**
         * FTB Quests' {@code require_sequential_tasks} (2026-10-20): only the first task that is not done yet may move,
         * so a quest can ask for its steps in order. Read by {@link com.kuronami.guide.progress.ProgressRules#taskOpen}.
         */
        public final boolean sequentialTasks;
        public final String exclusiveGroup;
        public final int exclusiveMax;
        public final int ranks;
        /**
         * Pufferfish's Skills' {@code definition} id, kept so rewards shared by several skills can count how many of
         * them are unlocked (its scoreboard reward uses that count, 2026-10-20). Empty for native quests and for data
         * written before the importer carried it.
         */
        public final String definition;
        final List<String> requiresRaw = new ArrayList<>();
        final List<String> exclusiveWithRaw = new ArrayList<>();
        public final List<String> requires = new ArrayList<>();
        public final List<String> exclusiveWith = new ArrayList<>();
        /** Feature switches in force for this node: book, then chapter, then its own. */
        public final Features features;

        Node(Chapter chapter, String id, JsonObject o) {
            this.chapter = chapter;
            this.id = id;
            this.key = chapter.id + "/" + id;
            this.json = o;
            this.features = chapter.features.overlay(featuresObject(o));
            List<JsonObject> t = new ArrayList<>();
            for (JsonElement e : arr(o, "tasks")) {
                if (e.isJsonObject()) {
                    t.add(e.getAsJsonObject());
                }
            }
            this.tasks = Collections.unmodifiableList(t);
            List<JsonObject> r = new ArrayList<>();
            for (JsonElement e : arr(o, "rewards")) {
                if (e.isJsonObject()) {
                    r.add(e.getAsJsonObject());
                }
            }
            this.rewards = Collections.unmodifiableList(r);
            this.cost = intOf(o, "cost", 0);
            this.optional = boolOf(o, "optional");
            this.root = boolOf(o, "root");
            this.shared = boolOr(o, "shared", true);
            JsonObject req = obj(o, "requires");
            for (JsonElement e : arr(req, "nodes")) {
                requiresRaw.add(e.getAsString());
            }
            for (JsonElement e : arr(o, "exclusive_with")) {
                exclusiveWithRaw.add(e.getAsString());
            }
            this.requireMode = req.has("mode") ? req.get("mode").getAsString() : "all";
            this.requireMin = intOf(req, "min", 0);
            this.requiredPoints = intOf(req, "points", 0);
            this.requiredSpentPoints = intOf(req, "spent_points", 0);
            this.requiredExclusions = intOf(req, "exclusions", 1);
            List<String> mods = new ArrayList<>();
            for (JsonElement e : arr(req, "mods")) {
                if (e.isJsonPrimitive()) {
                    mods.add(e.getAsString());
                }
            }
            this.requiredMods = Collections.unmodifiableList(mods);
            this.tasksRequired = intOf(o, "tasks_required", 0);
            // a quest without its own value inherits the chapter's; an explicit false overrides it (FTB Quests)
            this.sequentialTasks = boolOr(o, "sequential_tasks", boolOf(chapter.defaults, "sequential_tasks"));
            JsonObject ex = obj(o, "exclusive");
            this.exclusiveGroup = ex.has("group") ? ex.get("group").getAsString() : null;
            this.exclusiveMax = intOf(ex, "max", 1);
            this.ranks = o.has("ranks") && o.get("ranks").isJsonArray() ? o.getAsJsonArray("ranks").size() : 0;
            this.definition = o.has("definition") && o.get("definition").isJsonPrimitive()
                    ? o.get("definition").getAsString() : "";
        }
    }

    /**
     * The shape a node takes from what it is when neither the node nor its chapter names one: pentagon for a milestone,
     * diamond for one side of a pick-one choice ("exclusive" or "exclusive_with"), circle for a repeatable quest,
     * square otherwise.
     */
    public static String roleShape(JsonObject o) {
        if (boolOf(o, "milestone")) {
            return "pentagon";
        }
        if (obj(o, "exclusive").has("group") || !arr(o, "exclusive_with").isEmpty()) {
            return "diamond";
        }
        JsonElement rep = o.get("repeat");
        if (rep != null && (rep.isJsonObject() || rep.isJsonPrimitive() && rep.getAsJsonPrimitive().isBoolean() && rep.getAsBoolean())) {
            return "circle";
        }
        return "square";
    }

    /**
     * Pufferfish's Skills {@code frame} onto a node shape: shape names pass through ({@code hex} is
     * {@code hexagon}, {@code rounded} is {@code rsquare}), and the advancement-style frames map
     * {@code goal} to circle, {@code challenge} to diamond and {@code task} to square. The object form
     * {@code {"type":"advancement","data":{"frame":...}}} reads its {@code data.frame}. Null when absent
     * or unknown, so an explicit shape or the chapter default still wins.
     */
    public static String frameShape(JsonElement frame) {
        String name = null;
        if (frame != null && frame.isJsonPrimitive() && frame.getAsJsonPrimitive().isString()) {
            name = frame.getAsString();
        } else if (frame != null && frame.isJsonObject()) {
            JsonElement inner = frame.getAsJsonObject().get("frame");
            if (inner == null && frame.getAsJsonObject().has("data") && frame.getAsJsonObject().get("data").isJsonObject()) {
                inner = frame.getAsJsonObject().getAsJsonObject("data").get("frame");
            }
            if (inner != null && inner.isJsonPrimitive() && inner.getAsJsonPrimitive().isString()) {
                name = inner.getAsString();
            }
        }
        if (name == null) {
            return null;
        }
        String value = name.strip().toLowerCase(java.util.Locale.ROOT);
        int colon = value.indexOf(':');
        if (colon >= 0) {
            value = value.substring(colon + 1);
        }
        return switch (value) {
            case "square" -> "square";
            case "diamond" -> "diamond";
            case "circle" -> "circle";
            case "octagon" -> "octagon";
            case "hex", "hexagon" -> "hexagon";
            case "gear" -> "gear";
            case "rounded" -> "rsquare";
            case "goal" -> "circle";
            case "challenge" -> "diamond";
            case "task" -> "square";
            default -> null;
        };
    }

    static JsonObject obj(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : new JsonObject();
    }

    static JsonArray arr(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray();
    }

    static int intOf(JsonObject o, String k, int def) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : def;
    }

    /** Whether "claim all" leaves this node alone (FTB Quests' exclude_from_claim_all on any of its rewards). */
    public static boolean excludedFromClaimAll(Node n) {
        return n.rewards.stream().anyMatch(rw -> boolOf(rw, "exclude_from_claim_all"));
    }

    public static boolean boolOf(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isBoolean() && o.get(k).getAsBoolean();
    }

    /** A boolean with a fallback: an explicit {@code false} is a value, not "unset" (FTB Quests' Tristate). */
    public static boolean boolOr(JsonObject o, String k, boolean def) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isBoolean()
                ? o.get(k).getAsBoolean() : def;
    }
}
