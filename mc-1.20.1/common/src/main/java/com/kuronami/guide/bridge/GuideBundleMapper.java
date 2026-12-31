package com.kuronami.guide.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.kuronami.guide.data.Amount;
import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.data.Features;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataValidator;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Lifetime;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.data.ValueDecl;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes v2 guide data into the v1 bundle the existing screens and engine read (STAGE1C 1c-1).
 * <p>
 * The mapper is game independent: it only reads the guide records and writes Gson. Everything v1 does not understand
 * stays on the node as raw JSON, and anything that would open a gate earlier than v2 wrote it is reported instead of
 * dropped. A condition v1 cannot express becomes a points gate no player can meet and a mod id nothing loads, so both
 * the server's unlock check and the client's reachability check fail closed.
 */
public final class GuideBundleMapper {
    /** Marks ranks[0] of a staged item: it repeats the node's own stage-0 cost and rewards for v1's rank lookups. */
    public static final String NODE_STAGE = "node_stage";


    /** A mod id nothing loads: the client's reachability check fails closed on it. */
    public static final String UNKNOWN_GATE_MOD = "kuronami_guide:unsupported_condition";
    /** A points requirement larger than any chapter can hold: the server's unlock check fails closed on it. */
    private static final int UNKNOWN_GATE_POINTS = Integer.MAX_VALUE;

    public record Result(JsonObject bundle, List<GuideDataValidator.Problem> problems) {
    }

    private GuideBundleMapper() {
    }

    private static String nonBlankString(JsonElement element) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String value = element.getAsString().trim();
            if (!value.isEmpty()) {
                return value;
            }
        }
        return null;
    }

    public static Result map(GuideData data, JsonObject rewardTables) {
        JsonObject bundle = new JsonObject();
        JsonObject chapters = new JsonObject();
        JsonArray groups = new JsonArray();
        JsonObject settings = new JsonObject();
        // Every book's own settings, keyed by book id: v1 only reads the first book's settings, so the rest used to be
        // lost. This map keeps each book's auto-claim and its features side by side for the screens that show them.
        JsonObject bookSettings = new JsonObject();
        List<GuideDataValidator.Problem> problems = new ArrayList<>();
        Set<String> mappedPoints = new LinkedHashSet<>();
        int order = 0;
        boolean settingsCopied = false;
        // v1 reads one global settings object. With several books (another mod's guide beside ours) copying the
        // first book's settings there leaks its pause_game, theme and the rest into every other book, so the copy
        // is kept only when there is exactly one book; each book's own settings live in book_settings.<id>.
        boolean singleBook = data.books().size() == 1;
        for (Book book : data.books().values()) {
            JsonObject group = new JsonObject();
            group.addProperty("id", book.id());
            group.addProperty("order", order++);
            String bookTitle = nonBlankString(book.raw().get("title"));
            if (bookTitle == null) {
                // older and imported books keep their name under "name"
                bookTitle = nonBlankString(book.raw().get("name"));
            }
            if (bookTitle != null) {
                group.addProperty("title", bookTitle);
            }
            groups.add(group);
            if (!settingsCopied && singleBook) {
                // the v1 compatibility copy: only a single-book pack has one book to copy from
                settings = book.settings().deepCopy();
                settings.addProperty("default_autoclaim_rewards",
                        book.features().autoClaim() ? "enabled" : "disabled");
                settingsCopied = true;
            }
            JsonObject perBook = book.settings().deepCopy();
            if (book.icon() != null && book.icon().size() > 0) {
                perBook.add("icon", book.icon().deepCopy());
            } else if (book.raw().has("icon") && !book.raw().get("icon").isJsonNull()) {
                perBook.add("icon", book.raw().get("icon").deepCopy());
            }
            String bookTheme = nonBlankString(book.raw().get("theme"));
            if (bookTheme != null) {
                perBook.addProperty("theme", bookTheme);
            }
            String bookAccent = nonBlankString(book.raw().get("accent"));
            if (bookAccent != null) {
                perBook.addProperty("accent", bookAccent);
            }
            // the book's own form (its sheet, sounds, landing text, library hub metadata and onboarding), carried through untouched
            for (String key : List.of("book_texture", "filler_texture", "open_sound", "flip_sound",
                    "landing_text", "book_model", "recipe_panel", "recipe_panel_edge", "recipe_panel_texture",
                    "summary", "role", "category", "first_open", "node_labels")) {
                String meta = nonBlankString(book.raw().get(key));
                if (meta != null) {
                    perBook.addProperty(key, meta);
                }
            }
            // the book's vessel travels whole: palette, backdrop, sounds and frame may be an object or a
            // resource id string, so the element is copied as written instead of flattened to text
            for (String key : List.of("palette", "backdrop", "sounds", "frame", "screen")) {
                JsonElement vessel = book.raw().get(key);
                if (vessel != null && !vessel.isJsonNull()) {
                    perBook.add(key, vessel.deepCopy());
                }
            }
            // the book's page macros travel with its settings, already capped by the book model
            if (book.macros() != null && !book.macros().isEmpty()) {
                JsonObject macros = new JsonObject();
                for (Map.Entry<String, String> macro : book.macros().entrySet()) {
                    macros.addProperty(macro.getKey(), macro.getValue());
                }
                perBook.add("macros", macros);
            }
            perBook.addProperty("default_autoclaim_rewards",
                    book.features().autoClaim() ? "enabled" : "disabled");
            perBook.add("features", features(book.features()));
            bookSettings.add(book.id(), perBook);
        }
        for (Chapter chapter : data.chapters().values()) {
            Book book = data.books().get(chapter.bookId());
            String valueName = chapterValueName(chapter);
            JsonObject out = chapter.raw().deepCopy();
            out.addProperty("book", chapter.bookId());
            out.addProperty("layout", chapter.layout());
            // a chapter keeps the group its own source wrote: an empty id is FTB Quests' default first group, and a
            // book id would flatten every imported group back into one book-wide list
            if (!out.has("group")) {
                out.addProperty("group", chapter.bookId());
            }
            out.add("features", features(chapter.features()));
            if (book != null) {
                ValueDecl decl = book.values().get(valueName);
                if (decl != null && decl.isPoints()) {
                    JsonObject points = decl.raw().deepCopy();
                    points.remove("owner");
                    out.add("points", points);
                    mappedPoints.add(valueName);
                }
            }
            JsonObject nodes = new JsonObject();
            for (Item item : chapter.items().values()) {
                nodes.add(item.id(), item(item, chapter, data, valueName, problems));
            }
            out.add("nodes", nodes);
            chapters.add(chapter.id(), out);
        }
        for (Book book : data.books().values()) {
            for (Map.Entry<String, ValueDecl> e : book.values().entrySet()) {
                if (e.getValue().isPoints() && !mappedPoints.contains(e.getKey())) {
                    problems.add(warning("books/" + book.name(), "values." + e.getKey(),
                            "point value is not the value of any chapter, so v1 has no chapter to hold it"));
                }
            }
        }
        bundle.add("chapters", chapters);
        bundle.add("reward_tables", rewardTables == null ? new JsonObject() : rewardTables.deepCopy());
        bundle.add("groups", groups);
        bundle.add("settings", settings);
        bundle.add("book_settings", bookSettings);
        bundle.add("restrictions", new JsonArray());
        return new Result(bundle, List.copyOf(problems));
    }

    private static JsonObject item(Item item, Chapter chapter, GuideData data, String valueName,
                                   List<GuideDataValidator.Problem> problems) {
        String file = file(data, chapter);
        String path = "chapters." + chapter.name() + ".items." + item.id();
        JsonObject node = item.raw().deepCopy();
        for (String key : List.of("stages", "ranks", "tasks", "rewards", "cost", "requires", "opens",
                "lifetime", "repeat", "page", "summary")) {
            node.remove(key);
        }
        Stage first = item.stages().isEmpty() ? null : item.stages().get(0);

        Requires visible = map(item.visible(), chapter);
        Requires open = first == null ? null : map(first.opens(), chapter);
        if (item.visible() != null && visible == null) {
            problems.add(warning(file, path + ".visible",
                    "visible condition cannot be expressed in v1; the item is gated by an unknown condition"));
        }
        if (first != null && first.opens() != null && open == null) {
            problems.add(warning(file, path + ".stages[0].opens",
                    "open condition cannot be expressed in v1; the item is gated by an unknown condition"));
        }
        Requires combined = combine(visible, open);
        if (combined.isUnknown() && visible != null && !visible.isUnknown()
                && open != null && !open.isUnknown()) {
            // two gates v1 can read on their own but cannot compose (overlapping k-of-n) must not silently close
            // the item: report it as an error so the data is fixed instead of leaving a dead tile
            problems.add(new GuideDataValidator.Problem(GuideDataValidator.Severity.ERROR, file, path + ".requires",
                    "overlapping k-of-n gates cannot be combined in v1; the item stays locked"));
        }
        node.add("requires", combined.json());

        node.add("tasks", array(first == null ? List.of() : first.tasks()));
        node.add("rewards", rewards(first == null ? List.of() : first.rewards(), problems, file, path + ".rewards"));
        node.add("cost", cost(first == null ? List.of() : first.cost(), valueName, problems, file, path + ".cost"));
        Lifetime life = first == null ? null : first.lifetime();
        if (life != null) {
            node.add("repeat", repeat(life));
        }
        if (first != null && first.page() != null) {
            node.addProperty("page", first.page());
            // KQT 1.1's guide_page opens a Patchouli/GuideME id, a URL or a command; a bare page key is not one
            String page = first.page();
            if (page.contains(":") || page.startsWith("http") || page.startsWith("/")) {
                node.addProperty("guide_page", page);
            }
        }
        if (first != null && first.summary() != null) {
            node.addProperty("summary", first.summary());
        }
        node.add("features", features(item.features()));
        node.remove("reached_when");
        if (item.reachedWhen() != null) {
            node.addProperty("has_reached_when", true);
        }

        if (item.stages().size() > 1) {
            JsonArray ranks = new JsonArray();
            for (int i = 0; i < item.stages().size(); i++) {
                Stage stage = item.stages().get(i);
                // ranks[k] is stage k, so v1's "ranks[r] is rank r" holds. Stage 0's tasks, opens and page already sit
                // on the node itself; its rank carries only what a rank means to v1: the cost and the rewards.
                JsonObject rank = i == 0 ? new JsonObject() : stage.raw().deepCopy();
                rank.remove("cost");
                rank.remove("rewards");
                rank.add("cost", cost(stage.cost(), valueName, problems, file,
                        path + ".stages[" + i + "].cost"));
                rank.add("rewards", rewards(stage.rewards(), problems, file,
                        path + ".stages[" + i + "].rewards"));
                if (i == 0) {
                    // the node itself already holds stage 0's cost and rewards; the validator and the editor's
                    // reward list skip a rank marked so, or they would show those rewards twice
                    rank.addProperty(NODE_STAGE, true);
                }
                if (i > 0) {
                    List<String> unsupported = new ArrayList<>();
                    for (String key : List.of("opens", "tasks", "page", "summary", "lifetime")) {
                        if (stage.raw().has(key)) {
                            unsupported.add(key);
                        }
                    }
                    if (!unsupported.isEmpty()) {
                        problems.add(warning(file, path + ".stages[" + i + "]",
                                "v1 ranks cannot hold " + String.join(", ", unsupported)
                                        + "; the fields stay on the rank but v1 cannot enforce them"));
                    }
                }
                ranks.add(rank);
            }
            node.add("ranks", ranks);
        }
        return node;
    }

    private static JsonElement cost(List<JsonObject> entries, String valueName,
                                    List<GuideDataValidator.Problem> problems, String file, String path) {
        long total = 0;
        String localValue = valueName == null ? "" : valueName.substring(valueName.lastIndexOf(':') + 1);
        for (JsonObject entry : entries) {
            String named = str(entry, "value");
            if (!"value".equals(str(entry, "type"))
                    || !(valueName.equals(named) || localValue.equals(named))) {
                problems.add(warning(file, path, "a cost other than the chapter's point value cannot be paid by v1; "
                        + "it stays in the bundle and is paid in the next stage"));
                return array(entries);
            }
            Amount amount = Amount.of(entry.get("amount"));
            if (amount.ranged() || amount.min() < 0) {
                problems.add(warning(file, path, "a ranged or negative cost cannot be paid by v1; "
                        + "it stays in the bundle and is paid in the next stage"));
                return array(entries);
            }
            total += amount.min();
        }
        return new JsonPrimitive(total);
    }

    private static JsonArray rewards(List<JsonObject> entries, List<GuideDataValidator.Problem> problems,
                                     String file, String path) {
        JsonArray out = new JsonArray();
        boolean unsupported = false;
        for (JsonObject entry : entries) {
            out.add(entry.deepCopy());
            String type = str(entry, "type");
            if ("value".equals(type) || "goto".equals(type)) {
                unsupported = true;
            }
        }
        if (unsupported) {
            problems.add(warning(file, path, "value and goto rewards are not paid by v1; "
                    + "they stay in the bundle and are paid in the next stage"));
        }
        return out;
    }

    private static JsonObject repeat(Lifetime life) {
        JsonObject repeat = new JsonObject();
        repeat.addProperty("cooldown", life.resetAfterSeconds() == null ? 0 : life.resetAfterSeconds());
        if (life.max() != null) {
            repeat.addProperty("max", life.max());
        }
        if (life.reset() != null) {
            repeat.addProperty("reset", life.reset());
        }
        return repeat;
    }

    private static JsonObject features(Features f) {
        JsonObject out = new JsonObject();
        out.addProperty("open_without_book", f.openWithoutBook());
        out.addProperty("book_item", f.bookItem());
        out.addProperty("lookup_key", f.lookupKey());
        out.addProperty("sign", f.sign());
        out.addProperty("hud", f.hud());
        out.addProperty("quest_with_text", f.questWithText());
        out.addProperty("reveal", f.reveal());
        out.addProperty("auto_claim", f.autoClaim());
        out.addProperty("tasks", f.tasks());
        out.addProperty("rewards", f.rewards());
        out.addProperty("points", f.points());
        out.addProperty("item_tooltips", f.itemTooltips());
        out.addProperty("viewer_tabs", f.viewerTabs());
        out.addProperty("progress_bar", f.progressBar());
        out.addProperty("recipe_embeds", f.recipeEmbeds());
        out.addProperty("scene_controls", f.sceneControls());
        out.addProperty("scene_materials", f.sceneMaterials());
        out.addProperty("scene_layers", f.sceneLayers());
        out.addProperty("scene_reset", f.sceneReset());
        out.addProperty("scene_tooltip", f.sceneTooltip());
        out.addProperty("scene_rotate", f.sceneRotate());
        out.addProperty("scene_expand", f.sceneExpand());
        out.addProperty("unread_marks", f.unreadMarks());
        out.addProperty("page_layout", f.pageLayout());
        out.addProperty("index_layout", f.indexLayout());
        if (f.relatedLinks() != null) {
            out.addProperty("related_links", f.relatedLinks());
        }
        out.addProperty("inventory_button", f.inventoryButton());
        out.addProperty("soft_progress", f.softProgress());
        out.addProperty("show_goal_hint", f.showGoalHint());
        return out;
    }

    private static JsonArray array(List<JsonObject> entries) {
        JsonArray out = new JsonArray();
        entries.forEach(e -> out.add(e.deepCopy()));
        return out;
    }

    /** Null when v1 cannot express the condition; the caller must then gate the item with an unknown condition. */
    private static Requires map(Condition c, Chapter chapter) {
        if (c == null) {
            return new Requires(Set.of(), "all", 0, Set.of(), null);
        }
        Buf buf = new Buf(chapter);
        if (!collect(c, buf)) {
            return null;
        }
        return buf.build();
    }

    private static boolean collect(Condition c, Buf buf) {
        if (c.op() == Condition.Op.NOT) {
            return false;
        }
        if (c.op() == Condition.Op.LEAF) {
            Condition.Leaf leaf = c.leaf();
            if (leaf == null) {
                return false;
            }
            if ("item_stage".equals(leaf.type())) {
                if (leaf.item() == null || leaf.item().isEmpty() || leaf.max() != null
                        || leaf.min() == null || leaf.min() != 1) {
                    return false;
                }
                String ref = buf.resolve(leaf.item());
                if (ref == null) {
                    return false;
                }
                buf.nodes.add(ref);
                return true;
            }
            if ("mod_loaded".equals(leaf.type())) {
                if (leaf.mod() == null || leaf.mod().isEmpty()) {
                    return false;
                }
                buf.mods.add(leaf.mod());
                return true;
            }
            if ("advancement".equals(leaf.type())) {
                // v1 has no advancement gate: the condition stays a server-evaluated gate in the v2 rules, and the
                // v1 projection fails closed on it (an unknown gate) rather than dropping it and opening early
                return false;
            }
            return false;
        }
        if (c.children().isEmpty()) {
            // an all gate with a positive threshold and no children can never be met; it must not become open
            return c.op() == Condition.Op.ALL && (c.threshold() == null || c.threshold() <= 0);
        }
        for (Condition child : c.children()) {
            // a nested gate changes which leaves count together; v1 has only one flat requires object
            if (child.op() != Condition.Op.LEAF || !collect(child, buf)) {
                return false;
            }
        }
        Integer threshold = c.threshold();
        if (threshold != null && (threshold < 0 || threshold > c.children().size())) {
            return false;
        }
        if (c.op() == Condition.Op.ANY && (!buf.mods.isEmpty() || buf.points != null)) {
            return false;
        }
        buf.mode = c.op() == Condition.Op.ANY ? "any" : "all";
        buf.min = c.op() == Condition.Op.ANY ? (threshold == null ? 1 : threshold)
                : threshold == null ? 0 : threshold;
        return true;
    }

    /** AND of the two gates; one that v1 cannot express makes the whole gate unknown rather than looser. */
    private static Requires combine(Requires a, Requires b) {
        if (a == null || b == null || a.isUnknown() || b.isUnknown()) {
            // an unsupported gate combined with anything stays unsupported: dropping its point lock would open it
            return Requires.unknown();
        }
        if (a.empty()) {
            return b;
        }
        if (b.empty()) {
            return a;
        }
        if (!"all".equals(a.mode) || !"all".equals(b.mode)) {
            return Requires.unknown();
        }
        Set<String> nodes = new LinkedHashSet<>(a.nodes);
        nodes.addAll(b.nodes);
        Set<String> mods = new LinkedHashSet<>(a.mods);
        mods.addAll(b.mods);
        Integer points;
        if (a.points == null) {
            points = b.points;
        } else if (b.points == null) {
            points = a.points;
        } else {
            points = Math.max(a.points, b.points);
        }
        // an "all" side with min 0 requires every child; adding its raw zero would loosen the combined gate
        // overlapping children are counted once; the combined gate never asks for fewer than each side's own
        int min = Math.min(required(a) + required(b), nodes.size() + mods.size());
        return new Requires(nodes, "all", min, mods, points);
    }

    private static int required(Requires r) {
        if (r.min > 0) {
            return r.min;
        }
        return r.nodes.size() + r.mods.size();
    }

    private static final class Buf {
        final Chapter chapter;
        final Set<String> nodes = new LinkedHashSet<>();
        final Set<String> mods = new LinkedHashSet<>();
        String mode = "all";
        int min;
        Integer points;

        Buf(Chapter chapter) {
            this.chapter = chapter;
        }

        /** ProgressModel resolves a slash name against the node's namespace; a full key would gain it twice. */
        String resolve(String ref) {
            if (ref.contains(":")) {
                int colon = ref.indexOf(':');
                return ref.substring(0, colon).equals(chapter.namespace()) ? ref.substring(colon + 1) : null;
            }
            return ref.contains("/") ? ref : chapter.name() + "/" + ref;
        }

        Requires build() {
            return new Requires(nodes, mode, min, mods, points);
        }
    }

    private static final class Requires {
        final Set<String> nodes;
        final String mode;
        final int min;
        final Set<String> mods;
        final Integer points;

        Requires(Set<String> nodes, String mode, int min, Set<String> mods, Integer points) {
            this.nodes = Set.copyOf(nodes);
            this.mode = mode;
            this.min = min;
            this.mods = Set.copyOf(mods);
            this.points = points;
        }

        static Requires unknown() {
            return new Requires(Set.of(), "all", 0, Set.of(UNKNOWN_GATE_MOD), UNKNOWN_GATE_POINTS);
        }

        boolean empty() {
            return nodes.isEmpty() && mods.isEmpty() && points == null;
        }

        boolean isUnknown() {
            return mods.contains(UNKNOWN_GATE_MOD) || (points != null && points == UNKNOWN_GATE_POINTS);
        }

        JsonObject json() {
            JsonObject out = new JsonObject();
            JsonArray refs = new JsonArray();
            nodes.forEach(refs::add);
            out.add("nodes", refs);
            out.addProperty("mode", mode);
            out.addProperty("min", min);
            JsonArray requiredMods = new JsonArray();
            mods.forEach(requiredMods::add);
            out.add("mods", requiredMods);
            if (points != null) {
                out.addProperty("points", points);
            }
            return out;
        }
    }

    private static String chapterValueName(Chapter chapter) {
        return GuideRules.chapterValueName(chapter);
    }

    private static String file(GuideData data, Chapter chapter) {
        GuideData.Source source = data.sources().get("chapters/" + chapter.name());
        return source == null ? "chapters/" + chapter.name() + ".json" : source.file();
    }

    private static GuideDataValidator.Problem warning(String file, String path, String message) {
        return new GuideDataValidator.Problem(GuideDataValidator.Severity.WARNING, file, path, message);
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
