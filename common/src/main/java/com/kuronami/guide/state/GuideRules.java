package com.kuronami.guide.state;

import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Lifetime;
import com.kuronami.guide.data.PointsDecl;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.data.ValueDecl;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;

/** Pure rule evaluation: what stage an item is at, and which of the six tile states it shows. */
public final class GuideRules {

    /** Tile states: DONE (finished), CLAIM (one click to collect), PROGRESS (filling), OPEN (can be worked on),
     *  LOCKED (requirements missing), EXCLUDED (closed by an exclusive choice). These are the screen's tiles. */
    public enum State { DONE, CLAIM, PROGRESS, OPEN, LOCKED, EXCLUDED }

    /** The stage currently being worked on and the state of its tile. */
    public record View(int stageIndex, State state) {
    }

    private final GuideData data;
    private final Set<String> loadedMods;
    private final GameConditions gameConditions;
    /** Exclusive groups are indexed once: scanning every item on each tile would make the payload O(N²). */
    private final Map<String, List<Item>> exclusiveGroups = new LinkedHashMap<>();
    /** Pufferfish's Skills exclusive_root roots (item keys per chapter), empty unless opted in with 2+ roots. */
    private final Map<String, List<Item>> exclusiveRootsByChapter = new LinkedHashMap<>();
    /** Relative item refs parsed fresh at runtime (task/reward gates), resolved by unique suffix; empty = no unique match. */
    private final Map<String, Optional<Item>> relativeItems = new ConcurrentHashMap<>();
    /** Advancement ids referenced by pages, item metadata or book shells, synced in {@code guide_advancements}. */
    private final Set<String> referencedAdvancements;
    /** Whether any item carries a {@code reached_when} condition (cached at load for O(1) advancement hooks). */
    private final boolean hasReachedWhen;

    public GuideRules(GuideData data, Set<String> loadedMods) {
        this(data, loadedMods, null);
    }

    /** The server passes an evaluation port for the condition types only the game can answer. */
    public GuideRules(GuideData data, Set<String> loadedMods, GameConditions gameConditions) {
        this.data = data;
        this.loadedMods = loadedMods == null ? Set.of() : Set.copyOf(loadedMods);
        this.gameConditions = gameConditions;
        this.referencedAdvancements = com.kuronami.guide.data.AdvancementRefs.collectAll(data);
        boolean anyReached = false;
        for (Item item : data.items().values()) {
            if (item.reachedWhen() != null) {
                anyReached = true;
            }
            String group = str(obj(item.raw().get("exclusive")), "group");
            if (group != null) {
                exclusiveGroups.computeIfAbsent(group, k -> new ArrayList<>()).add(item);
            }
        }
        this.hasReachedWhen = anyReached;
        Map<String, List<Item>> byChapter = new LinkedHashMap<>();
        for (Item item : data.items().values()) {
            byChapter.computeIfAbsent(item.chapterId(), k -> new ArrayList<>()).add(item);
        }
        for (Map.Entry<String, List<Item>> chapter : byChapter.entrySet()) {
            Chapter ch = data.chapters().get(chapter.getKey());
            JsonObject points = ch == null ? null : obj(ch.raw().get("points"));
            if (points == null || !points.has("exclusive_root") || !points.get("exclusive_root").isJsonPrimitive()
                    || !points.get("exclusive_root").getAsJsonPrimitive().isBoolean()
                    || !points.get("exclusive_root").getAsBoolean()) {
                continue;
            }
            List<Item> roots = new ArrayList<>();
            for (Item item : chapter.getValue()) {
                if (!hasSameChapterRequirement(item, chapter.getKey())) {
                    roots.add(item);
                }
            }
            if (roots.size() >= 2) {
                exclusiveRootsByChapter.put(chapter.getKey(), roots);
            }
        }
    }

    /** Every advancement id referenced by page conditions, item metadata or book shells. */
    public Set<String> referencedAdvancements() {
        return referencedAdvancements;
    }

    /** Whether any item or book reacts to live advancement changes. */
    public boolean hasAdvancementHooks() {
        return hasReachedWhen || !referencedAdvancements.isEmpty();
    }

    /** Evaluates one advancement id through the game condition port; false when no port or not satisfied. */
    public boolean advancementDone(String advancementId, GuideState state, GuideState.Actor actor,
                                   GuideState.Time now) {
        if (gameConditions == null || advancementId == null || advancementId.isBlank()) {
            return false;
        }
        JsonObject raw = new JsonObject();
        raw.addProperty("type", "advancement");
        raw.addProperty("advancement", advancementId);
        Condition.Leaf leaf = new Condition.Leaf("advancement", null, advancementId, null, null, null, raw);
        return Boolean.TRUE.equals(gameConditions.evaluate(leaf, state, actor, now));
    }

    /**
     * Whether the item depends on another item of the same chapter (a non-root in a skill tree). Both gates
     * count — the {@code visible} condition and the first stage's {@code opens} — with relative refs normalised
     * into this chapter first, and refs inside a {@code not(...)} never counting as a prerequisite. This is the
     * same definition the client builds its roots from ({@code ProgressModel}), so the two sides agree on which
     * roots an exclusive_root chapter has.
     */
    private static boolean hasSameChapterRequirement(Item item, String chapterId) {
        if (referencesChapterItem(item.visible(), item)) {
            return true;
        }
        if (item.stages() == null || item.stages().isEmpty()) {
            return false;
        }
        return referencesChapterItem(item.stages().get(0).opens(), item);
    }

    private static boolean referencesChapterItem(Condition condition, Item item) {
        if (condition == null || condition.op() == Condition.Op.NOT) {
            // a ref that only appears negated is the opposite of a prerequisite: it must not cost the item its root
            return false;
        }
        if (condition.leaf() != null && "item_stage".equals(condition.leaf().type()) && condition.leaf().item() != null) {
            String resolved = Condition.resolveItemRef(condition.leaf().item(), item.namespace(), item.chapterId());
            if (resolved != null && resolved.startsWith(item.chapterId() + "/")) {
                return true;
            }
        }
        if (condition.children() != null) {
            for (Condition child : condition.children()) {
                if (referencesChapterItem(child, item)) {
                    return true;
                }
            }
        }
        return false;
    }

    public GuideData data() {
        return data;
    }

    /** Default quests are team-wide; shared:false files the item under the player. */
    public GuideState.Scope itemScope(Item item) {
        return item.shared() ? GuideState.Scope.TEAM : GuideState.Scope.PLAYER;
    }

    /** A value's declared owner picks the bucket that every reader and writer must use. */
    public static GuideState.Scope scope(ValueDecl.Owner owner) {
        return switch (owner) {
            case TEAM -> GuideState.Scope.TEAM;
            case WORLD -> GuideState.Scope.WORLD;
            default -> GuideState.Scope.PLAYER;
        };
    }

    // ---------------------------------------------------------------- point values

    /** Points that can be spent now: start + level + extra points, capped by spent_limit and less what was spent. */
    public int availablePoints(GuideState state, GuideState.Actor actor, ValueDecl decl) {
        if (decl == null || !decl.isPoints()) {
            return 0;
        }
        PointsDecl p = decl.points();
        GuideState.Scope scope = scope(decl.owner());
        long total = (long) Math.round(decl.start())
                + state.level(actor, decl.name(), scope) + state.bonus(actor, decl.name(), scope);
        if (total > p.spentLimit()) {
            total = p.spentLimit();
        }
        long free = total - state.spent(actor, decl.name(), scope);
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, free));
    }

    public int levelLimit(ValueDecl decl) {
        return decl == null || !decl.isPoints() ? Integer.MAX_VALUE : decl.points().levelLimit();
    }

    public double experienceForLevel(ValueDecl decl, int level) {
        return decl == null || !decl.isPoints() ? 100 : decl.points().experienceForLevel(level);
    }

    public int respecCost(ValueDecl decl) {
        return decl == null || !decl.isPoints() ? 0 : decl.points().respecCost();
    }

    /** The price of the next exchange purchase, evaluated at the purchases already made on the pool. */
    public int exchangeCost(ValueDecl decl, GuideState state, GuideState.Actor actor) {
        if (decl == null || !decl.isPoints()) {
            return 0;
        }
        PointsDecl.Exchange exchange = decl.points().exchange();
        return exchange.costAt(state.exchanges(actor, decl.name(), scope(decl.owner())));
    }

    /** The guide-side half of an exchange; the game side has already checked the player's XP levels. */
    public boolean canExchange(ValueDecl decl, GuideState state, GuideState.Actor actor) {
        if (decl == null || !decl.isPoints()) {
            return false;
        }
        return pointsEnabled(decl) && exchangeCost(decl, state, actor) > 0
                && state.exchanges(actor, decl.name(), scope(decl.owner())) < decl.points().exchange().limit();
    }

    /**
     * Whether points are in force for a point value ({@code features.points}): off only when every chapter that
     * declares the value turned points off. A value no chapter declares keeps the old behaviour.
     */
    public boolean pointsEnabled(ValueDecl decl) {
        if (decl == null || !decl.isPoints()) {
            return true;
        }
        boolean declares = false;
        for (Chapter chapter : data.chapters().values()) {
            if (decl.name().equals(chapterValueName(chapter))) {
                declares = true;
                if (chapter.features() == null || chapter.features().points()) {
                    return true;
                }
            }
        }
        return !declares;
    }

    /** Whether rewards are in force for an item ({@code features.rewards}); no features means the old behaviour. */
    public static boolean rewardsOn(Item item) {
        return item == null || item.features() == null || item.features().rewards();
    }

    /** Whether points are in force for an item ({@code features.points}); no features means the old behaviour. */
    public static boolean pointsOn(Item item) {
        return item == null || item.features() == null || item.features().points();
    }

    /** The world day counter, from the game tick: no real-world timezone is involved (same rule as v1). */
    public static long worldDay(long gameTick) {
        return gameTick / 24000L;
    }

    /** The first day a scheduled round may start again: the next day, or the next 7-day boundary for weekly. */
    public static long resetBoundary(long day, String reset) {
        return "weekly".equals(reset) ? (day / 7 + 1) * 7 : day + 1;
    }

    // ---------------------------------------------------------------- conditions

    private enum Truth { TRUE, FALSE, UNKNOWN }

    public boolean evaluate(Condition c, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        return c == null || truth(c, state, actor, now) == Truth.TRUE;
    }

    /**
     * Three-valued evaluation: a child that cannot be answered is unknown, so a {@code not} over it stays unsatisfied
     * instead of opening the gate. A direct use of an unknown condition is still false (v1's fail-closed rule).
     */
    private Truth truth(Condition c, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        if (c == null) {
            return Truth.TRUE;
        }
        return switch (c.op()) {
            case ALL -> {
                int met = 0;
                int unknown = 0;
                for (Condition child : c.children()) {
                    Truth t = truth(child, state, actor, now);
                    if (t == Truth.TRUE) {
                        met++;
                    } else if (t == Truth.UNKNOWN) {
                        unknown++;
                    }
                }
                // an ALL gate with min 0 or less means every child, as in v1's requireMin check
                int need = c.threshold() == null || c.threshold() <= 0 ? c.children().size() : c.threshold();
                if (met >= need) {
                    yield Truth.TRUE;
                }
                yield met + unknown >= need ? Truth.UNKNOWN : Truth.FALSE;
            }
            case ANY -> {
                int met = 0;
                int unknown = 0;
                for (Condition child : c.children()) {
                    Truth t = truth(child, state, actor, now);
                    if (t == Truth.TRUE) {
                        met++;
                    } else if (t == Truth.UNKNOWN) {
                        unknown++;
                    }
                }
                // min <= 0 means one, as in v1: a zero threshold must not make the gate always true
                int need = Math.max(1, c.threshold() == null ? 1 : c.threshold());
                if (met >= need) {
                    yield Truth.TRUE;
                }
                yield met + unknown >= need ? Truth.UNKNOWN : Truth.FALSE;
            }
            case NOT -> {
                if (c.children().isEmpty()) {
                    yield Truth.TRUE;
                }
                yield switch (truth(c.children().get(0), state, actor, now)) {
                    case TRUE -> Truth.FALSE;
                    case FALSE -> Truth.TRUE;
                    case UNKNOWN -> Truth.UNKNOWN;
                };
            }
            case LEAF -> leafTruth(c.leaf(), state, actor, now);
        };
    }

    private Truth leafTruth(Condition.Leaf leaf, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        if (leaf == null || leaf.type() == null) {
            return Truth.UNKNOWN;
        }
        if (Condition.isInvalid(leafOf(leaf))) {
            return Truth.UNKNOWN;
        }
        return switch (leaf.type()) {
            case "item_stage" -> {
                Item item = leaf.item() == null ? null : data.item(leaf.item());
                if (item == null) {
                    // conditions parsed fresh from a holder at runtime (task/reward gates) were not resolved at
                    // load; a relative ref that names exactly one item resolves the same way, anything else stays false
                    item = resolveRelativeItem(leaf.item());
                }
                if (item == null) {
                    yield Truth.FALSE;
                }
                // A reading-only page has no quest task to complete and stays OPEN; treating it as satisfied lets
                // imported reading books (e.g. Modonomicon parent->child graphs) show arrows without locking children.
                if (isReadingOnly(item) && leaf.max() == null) {
                    yield Truth.TRUE;
                }
                int done = doneStages(item, state, actor, now);
                int min = leaf.min() == null ? 1 : leaf.min().intValue();
                // RC5: when min==1 and no max specified, use doneOnce so repeats don't re-lock dependents
                if (min == 1 && leaf.max() == null) {
                    yield doneOnce(item, state, actor) ? Truth.TRUE : Truth.FALSE;
                }
                yield done >= min && (leaf.max() == null || done <= leaf.max()) ? Truth.TRUE : Truth.FALSE;
            }
            case "value", "spent_value" -> {
                ValueDecl decl = leaf.value() == null ? null : declaration(leaf.value());
                if (decl == null) {
                    yield Truth.FALSE;
                }
                double v = "spent_value".equals(leaf.type()) ? state.spent(actor, decl.name(), scope(decl.owner()))
                        : decl.isPoints() ? availablePoints(state, actor, decl)
                        : state.value(actor, decl.name(), scope(decl.owner()), decl.start());
                yield (leaf.min() == null || v >= leaf.min()) && (leaf.max() == null || v <= leaf.max())
                        ? Truth.TRUE : Truth.FALSE;
            }
            case "mod_loaded" -> leaf.mod() != null && loadedMods.contains(leaf.mod()) ? Truth.TRUE : Truth.FALSE;
            default -> {
                if (gameConditions == null) {
                    yield Truth.UNKNOWN;
                }
                // a port that cannot answer this type in this environment (null) stays UNKNOWN on both sides, so
                // not(unknown) never reads as satisfied where a client with no port keeps the gate closed
                Boolean answered = gameConditions.evaluate(leaf, state, actor, now);
                yield answered == null ? Truth.UNKNOWN : answered ? Truth.TRUE : Truth.FALSE;
            }
        };
    }

    private Condition leafOf(Condition.Leaf leaf) {
        return new Condition(Condition.Op.LEAF, List.of(), null, leaf, leaf.raw());
    }

    /**
     * A ref with a namespace that missed is a plain miss. A relative ref (bare name or path fragment) resolves
     * only when exactly one item key ends with it; ambiguous or absent refs stay unresolved (the gate reads false).
     */
    private Item resolveRelativeItem(String ref) {
        if (ref == null || ref.contains(":")) {
            return null;
        }
        return relativeItems.computeIfAbsent(ref, r -> {
            String suffix = r.contains("/") ? ":" + r : "/" + r;
            Item found = null;
            for (Map.Entry<String, Item> e : data.items().entrySet()) {
                if (e.getKey().endsWith(suffix)) {
                    if (found != null && found != e.getValue()) {
                        return Optional.empty();
                    }
                    found = e.getValue();
                }
            }
            return Optional.ofNullable(found);
        }).orElse(null);
    }

    public boolean conditionsMet(JsonObject holder, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        if (holder == null || !holder.has("conditions")) {
            return true;
        }
        JsonElement raw = holder.get("conditions");
        if (raw == null || !raw.isJsonArray()) {
            return false;
        }
        for (JsonElement e : raw.getAsJsonArray()) {
            Condition c = Condition.of(e);
            if (c == null || !evaluate(c, state, actor, now)) {
                return false;
            }
        }
        return true;
    }

    /** Values are declared on books; the implicit default book holds chapter point pools. */
    public ValueDecl declaration(String name) {
        if (name == null) {
            return null;
        }
        for (Book book : data.books().values()) {
            ValueDecl d = book.values().get(name);
            if (d != null) {
                return d;
            }
        }
        if (!name.contains(":")) {
            // a caller holding a v1 local pool name resolves it only when it is unambiguous across namespaces
            ValueDecl found = null;
            for (Book book : data.books().values()) {
                for (Map.Entry<String, ValueDecl> e : book.values().entrySet()) {
                    if (e.getKey().endsWith(":" + name) || e.getKey().equals(name)) {
                        if (found != null && found != e.getValue()) {
                            return null;
                        }
                        found = e.getValue();
                    }
                }
            }
            return found;
        }
        return null;
    }

    // ---------------------------------------------------------------- chapters

    /** The point value a chapter declares: its pool when named, otherwise the chapter's own name (as in the reader). */
    public static String chapterValueName(Chapter chapter) {
        if (chapter == null) {
            return null;
        }
        JsonElement points = chapter.raw().get("points");
        JsonObject o = points != null && points.isJsonObject() ? points.getAsJsonObject() : null;
        String pool = o == null ? null : str(o, "pool");
        String name = pool == null || pool.isEmpty() ? chapter.name() : pool;
        return name.contains(":") ? name : chapter.namespace() + ":" + name;
    }

    public ValueDecl chapterDeclaration(Chapter chapter) {
        return declaration(chapterValueName(chapter));
    }

    /**
     * Whether the chapter itself is open (Pufferfish's Skills category lock). A pack locks a chapter with
     * {@code points.unlocked_by_default: false}; a command stores one override for the player's whole team, so every
     * member sees the same state. Locked chapters are left out of the rail and their XP sources do not count.
     */
    public boolean chapterUnlocked(GuideState state, GuideState.Actor actor, Chapter chapter) {
        if (chapter == null) {
            return false;
        }
        Boolean override = state.chapterOpen(actor, GuideState.Scope.TEAM, chapter.id());
        if (override != null) {
            return override;
        }
        ValueDecl decl = chapterDeclaration(chapter);
        return decl == null || decl.points() == null || decl.points().unlockedByDefault();
    }

    /**
     * Whether a lock/unlock command changes the chapter's state. Repeating the state it is already in must not run the
     * chapter's reward commands again; an unlock command may hand out items, and an admin may press it twice
     * (2026-10-22 review).
     */
    public boolean chapterStateChanges(GuideState state, GuideState.Actor actor, Chapter chapter, boolean open) {
        return chapterUnlocked(state, actor, chapter) != open;
    }

    /** The pack's {@code visibility.always_hidden} plus the lock, decided on the server for the client maps. */
    public boolean chapterHidden(GuideState state, GuideState.Actor actor, Chapter chapter) {
        if (chapter == null) {
            return true;
        }
        boolean always = boolOr(obj(chapter.raw().get("visibility")), "always_hidden", false);
        return always || !chapterUnlocked(state, actor, chapter);
    }

    /** Whether the item may be seen: a completed one stays visible, a locked chapter hides it, then its own gate. */
    public boolean visible(GuideState state, GuideState.Actor actor, GuideState.Time now, Item item) {
        return visible(state, actor, now, item, new LinkedHashMap<>());
    }

    /**
     * The same with one memo shared by a caller that asks about many items. A hidden branch is worked out once per
     * item; without the memo a chapter whose items sit behind each other costs a walk per item (v1's reason,
     * {@code ProgressRules.visible}).
     */
    public boolean visible(GuideState state, GuideState.Actor actor, GuideState.Time now, Item item,
                           Map<String, Boolean> memo) {
        return visible(state, actor, now, item, memo, new HashSet<>());
    }

    private boolean visible(GuideState state, GuideState.Actor actor, GuideState.Time now, Item item,
                            Map<String, Boolean> memo, Set<String> path) {
        if (item == null) {
            return false;
        }
        Boolean known = memo.get(item.key());
        if (known != null) {
            return known;
        }
        if (!path.add(item.key())) {
            // a loop of requirements shows nothing by itself
            return false;
        }
        boolean answer = visibleNow(state, actor, now, item, memo, path);
        path.remove(item.key());
        memo.put(item.key(), answer);
        return answer;
    }

    private boolean visibleNow(GuideState state, GuideState.Actor actor, GuideState.Time now, Item item,
                               Map<String, Boolean> memo, Set<String> path) {
        if (doneOnce(item, state, actor)) {
            return true;
        }
        Chapter chapter = data.chapters().get(item.chapterId());
        if (!chapterUnlocked(state, actor, chapter)) {
            return false;
        }
        if (item.visible() != null && !evaluate(item.visible(), state, actor, now)) {
            return false;
        }
        JsonObject vis = obj(item.raw().get("visibility"));
        if (vis != null && vis.has("invisible_until_tasks")) {
            int need = intOr(vis, "invisible_until_tasks", 0);
            int done = 0;
            int counted = 0;
            if (!item.stages().isEmpty()) {
                Stage first = item.stages().get(0);
                for (int i = 0; i < first.tasks().size(); i++) {
                    // a task kept for a mod that is not here never counts, so it must not hold the item invisible
                    if (com.kuronami.guide.progress.UnmappedTypes.taskSkipped(first.tasks().get(i))) {
                        continue;
                    }
                    counted++;
                    if (task(state, actor, item, 0, i) >= target(first.tasks().get(i))) {
                        done++;
                    }
                }
            }
            // the need cannot exceed the tasks that count, or an item with skipped tasks would stay hidden forever
            if (done < Math.min(need, counted)) {
                return false;
            }
        }
        if (vis != null && vis.has("requires") && vis.get("requires").isJsonObject()) {
            JsonObject requires = vis.getAsJsonObject("requires");
            for (JsonElement e : arr(requires.get("nodes"))) {
                String ref = e.isJsonPrimitive() ? e.getAsString() : null;
                Item required = ref == null ? null : data.item(resolve(ref, item));
                if (required == null || !doneOnce(required, state, actor)) {
                    return false;
                }
            }
        }
        String until = str(vis, "hidden_until");
        if (until == null) {
            JsonObject defaults = chapter == null ? null : obj(chapter.raw().get("defaults"));
            until = str(defaults, "hidden_until");
        }
        if (until == null) {
            until = "";
        }
        switch (until) {
            case "complete" -> {
                return false;
            }
            case "deps_complete" -> {
                Stage first = item.stages().isEmpty() ? null : item.stages().get(0);
                Condition opens = first == null ? null : gateForView(first.opens());
                return evaluate(opens, state, actor, now);
            }
            case "deps_visible" -> {
                for (JsonElement e : requirementRefs(item)) {
                    Item required = data.item(resolve(e.getAsString(), item));
                    if (required != null && !visible(state, actor, now, required, memo, path)) {
                        return false;
                    }
                }
                return true;
            }
            default -> {
                // "none" clears a chapter-level hidden_until default and falls through here like v1 ProgressRules:
                // an item behind requirements shows while at least one of them shows, so a hidden branch keeps what
                // grows from it hidden too (skill trees are exempt: their links run both ways).
                List<JsonElement> refs = requirementRefs(item);
                if (refs.isEmpty() || boolOr(item.raw(), "root", false)
                        || chapter != null && isSkillsChapter(chapter)) {
                    return true;
                }
                for (JsonElement e : refs) {
                    Item required = data.item(resolve(e.getAsString(), item));
                    if (required == null || visible(state, actor, now, required, memo, path)) {
                        return true;
                    }
                }
                return false;
            }
        }
    }

    /** The items named by {@code requires.nodes}; an empty list when the item has no requirements. */
    private List<JsonElement> requirementRefs(Item item) {
        JsonObject requires = obj(item.raw().get("requires"));
        List<JsonElement> refs = new ArrayList<>();
        for (JsonElement e : arr(requires == null ? null : requires.get("nodes"))) {
            if (e.isJsonPrimitive()) {
                refs.add(e);
            }
        }
        return refs;
    }

    private boolean isSkillsChapter(Chapter chapter) {
        ValueDecl decl = chapterDeclaration(chapter);
        if (decl != null && decl.isPoints()) {
            return true;
        }
        JsonElement points = chapter.raw().get("points");
        return points != null && points.isJsonObject();
    }

    /** The {@code visibility.hidden_until} the item uses, with the chapter default filled in; empty when neither set it. */
    public String hiddenUntil(Item item) {
        if (item == null) {
            return "";
        }
        String own = str(obj(item.raw().get("visibility")), "hidden_until");
        if (own != null) {
            return own;
        }
        Chapter chapter = data.chapters().get(item.chapterId());
        String fallback = str(chapter == null ? null : obj(chapter.raw().get("defaults")), "hidden_until");
        return fallback == null ? "" : fallback;
    }

    /**
     * A page that offers nothing to do: the imported reading books (Modonomicon, Patchouli, GuideME) mark their book
     * {@code features.tasks: false}, and a hand-written item with only a page is read the same way.
     */
    public static boolean isReadingOnly(Item item) {
        if (item == null || item.stages().isEmpty()) {
            return false;
        }
        if (item.features() != null && !item.features().tasks()) {
            return true;
        }
        Stage first = item.stages().get(0);
        return first.tasks().isEmpty() && first.rewards().isEmpty() && first.cost().isEmpty()
                && first.page() != null;
    }

    /**
     * Whether the login recheck must leave this item to the player or an admin. A reading page never completes on its
     * own, and a task-less item hidden until completion (FTB Quests' {@code invisible: true}, ATM10's editor-only
     * "All Rights Reserved" quest) would otherwise finish the moment the world loads and become visible.
     */
    public boolean blocksAutoComplete(Item item) {
        if (item == null) {
            return true;
        }
        if (isReadingOnly(item)) {
            return true;
        }
        if (item.stages().isEmpty() || !item.stages().get(0).tasks().isEmpty()) {
            return false;
        }
        return "complete".equals(hiddenUntil(item));
    }

    /** True when every item of the chapter is taken or excluded, so more points would be wasted (see REQUESTS.md). */
    public boolean nothingLeft(GuideState state, GuideState.Actor actor, String chapterId, GuideState.Time now) {
        Chapter chapter = data.chapters().get(chapterId);
        if (chapter == null) {
            return false;
        }
        for (Item item : chapter.items().values()) {
            State s = view(state, actor, now, item).state();
            if (s != State.DONE && s != State.EXCLUDED) {
                return false;
            }
        }
        return true;
    }

    /** Parsed like the importer: an explicit per-item flag wins over the book's {@code order}. */
    public boolean sequential(Item item) {
        if (item == null) {
            return false;
        }
        JsonElement own = item.raw().get("sequential_tasks");
        if (own != null && own.isJsonPrimitive() && own.getAsJsonPrimitive().isBoolean()) {
            return own.getAsBoolean();
        }
        com.kuronami.guide.data.Chapter chapter = data.chapters().get(item.chapterId());
        com.kuronami.guide.data.Book book = chapter == null ? null : data.books().get(chapter.bookId());
        return book != null && "sequential".equals(book.order());
    }

    // ---------------------------------------------------------------- stages

    /**
     * Number of leading stages actually done. A completed stage stops counting once its lifetime has run out, until
     * the repeat limit is reached; at that point it stays done for good.
     */
    public int doneStages(Item item, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        GuideState.Scope scope = itemScope(item);
        int done = 0;
        for (Stage stage : item.stages()) {
            GuideState.StepTime at = state.stageTime(actor, item.key(), scope, stage.index());
            if (at == null || expired(item, stage, at, state, actor, scope, now)) {
                break;
            }
            done++;
        }
        return done;
    }

    private boolean expired(Item item, Stage stage, GuideState.StepTime at, GuideState state,
                            GuideState.Actor actor, GuideState.Scope scope, GuideState.Time now) {
        // a stage with rewards waits for its claim click; a scheduled round waits for the sweep; the clock alone
        // never opens another round
        Lifetime life = stage.lifetime();
        if (!stage.rewards().isEmpty() || life == null || life.scheduled() || life.resetAfterSeconds() == null
                || !nextRoundAllowed(item, stage, state, actor, scope, now)) {
            return false;
        }
        long cooldown = Math.max(0, stage.lifetime().resetAfterSeconds());
        long elapsedSeconds = (now.realTimeMillis() - at.realTimeMillis()) / 1000L;
        return elapsedSeconds > cooldown;
    }

    /**
     * The one decision behind both the same-tick guard and lifetime expiry. A round starts over only when the stage
     * still has rounds left and either has a cooldown or work the player must do again (v1
     * {@code repeatAfterClaim}, 2026-11-30 review). A stage with rewards applies this at its claim, not on a clock.
     */
    public boolean nextRoundAllowed(Item item, Stage stage, GuideState state, GuideState.Actor actor,
                                    GuideState.Scope scope, GuideState.Time now) {
        Lifetime life = stage.lifetime();
        if (life == null) {
            return false;
        }
        if (life.max() != null && state.repeats(actor, item.key(), scope) + 1 >= life.max()) {
            return false;
        }
        Long resetAfter = life.resetAfterSeconds();
        long cooldown = resetAfter == null ? 0 : Math.max(0, resetAfter);
        return cooldown > 0 || hasRepeatableWork(stage);
    }

    /** An admin can stop pay-outs; a reward that asks to ignore the block still pays (v1's two keys). */
    public boolean rewardBlocked(GuideState state, GuideState.Actor actor, JsonObject reward) {
        return state.rewardsBlocked(actor, GuideState.Scope.PLAYER)
                && !boolOr(reward, "ignore_reward_blocking", false)
                && !boolOr(reward, "ignore_blocking", false);
    }

    public View view(GuideState state, GuideState.Actor actor, GuideState.Time now, String itemKey) {
        Item item = itemKey == null ? null : data.item(itemKey);
        if (item == null) {
            return new View(0, State.LOCKED);
        }
        return view(state, actor, now, item);
    }

    public View view(GuideState state, GuideState.Actor actor, GuideState.Time now, Item item) {
        int done = doneStages(item, state, actor, now);
        int count = item.stages().size();
        if (count == 0 || done >= count) {
            // v1's sixth state: a finished item with an unclaimed reward still shows the collect tile (2026-11-30).
            return new View(Math.max(0, Math.min(done, count - 1)),
                    rewardsWaiting(state, actor, item) ? State.CLAIM : State.DONE);
        }
        if (excluded(item, state, actor, now)) {
            return new View(done, State.EXCLUDED);
        }
        Stage stage = item.stages().get(done);
        // v1's reachable rule: a skill short on points is shown as available; only take() refuses it
        // (ProgressRules.reachable, 2026-10-22 review). v2's own opens conditions still lock the tile.
        if (!evaluate(gateForView(stage.opens()), state, actor, now)) {
            return new View(done, State.LOCKED);
        }
        if (state.cooldownActive(actor, item.key(), itemScope(item), done, now.realTimeMillis())) {
            return new View(done, State.LOCKED);
        }
        // a page with nothing to do is read, not collected: it stays OPEN so no "collect" button appears
        if (isReadingOnly(item)) {
            return new View(done, State.OPEN);
        }
        if (tasksDone(item, stage, state, actor)) {
            return new View(done, costAffordable(item, stage, state, actor) ? State.CLAIM : State.OPEN);
        }
        return new View(done, fraction(item, stage, state, actor) > 0 ? State.PROGRESS : State.OPEN);
    }

    /** Removes only the v1 {@code requires.points} leaves from a gate shown on the tile. */
    public Condition gateForView(Condition c) {
        if (c == null) {
            return null;
        }
        if (Condition.isReachablePoints(c)) {
            return null;
        }
        if (c.op() == Condition.Op.LEAF) {
            return c;
        }
        List<Condition> children = new ArrayList<>();
        for (Condition child : c.children()) {
            Condition kept = gateForView(child);
            if (kept != null) {
                children.add(kept);
            }
        }
        if (children.isEmpty()) {
            return null;
        }
        if (c.op() == Condition.Op.ALL && c.threshold() != null && c.threshold() > children.size()) {
            return Condition.all(children, children.size());
        }
        if (c.op() == Condition.Op.ANY && c.threshold() != null && c.threshold() > children.size()) {
            return Condition.any(children, children.size());
        }
        return c.op() == Condition.Op.ALL ? Condition.all(children, c.threshold())
                : c.op() == Condition.Op.ANY ? Condition.any(children, c.threshold())
                : new Condition(Condition.Op.NOT, children, null, null, c.raw());
    }

    /** The point gates hidden from the tile are still enforced when the player actually takes a skill. */
    public boolean reachablePointsMet(Condition c, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        if (c == null) {
            return true;
        }
        if (Condition.isReachablePoints(c)) {
            return evaluate(c, state, actor, now);
        }
        if (c.op() == Condition.Op.LEAF) {
            return true;
        }
        for (Condition child : c.children()) {
            if (!reachablePointsMet(child, state, actor, now)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a reward has a claim click. Value and points rewards are applied at completion, not claimed. */
    public static boolean hasClaim(JsonObject reward) {
        String type = reward == null ? null : str(reward, "type");
        return !("value".equals(type) || (type != null && type.substring(type.indexOf(':') + 1).equals("points")));
    }

    /** A finished item whose collect button still has a reward to take is CLAIM, not DONE (v1's six states). */
    private boolean rewardsWaiting(GuideState state, GuideState.Actor actor, Item item) {
        // rewards off ({@code features.rewards}): nothing is ever waiting to be claimed
        if (!rewardsOn(item)) {
            return false;
        }
        GuideState.Scope scope = itemScope(item);
        if (state.hasMark(actor, item.key(), scope, item.key())) {
            return false;
        }
        for (Stage stage : item.stages()) {
            for (int i = 0; i < stage.rewards().size(); i++) {
                JsonObject reward = stage.rewards().get(i);
                if (!hasClaim(reward)) {
                    // value and points are applied at completion or owed as pending; they have no claim click
                    continue;
                }
                String mark = item.key() + "#" + stage.index() + "#" + i;
                if (!state.rewardClaimed(actor, item.key(), rewardScope(item, reward), mark)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** v1's reward-level team flag: team:false is owed to each member, team:true settles once for the team. */
    public GuideState.Scope rewardScope(Item item, JsonObject reward) {
        return item != null && boolOr(reward, "team", false)
                ? GuideState.Scope.TEAM : GuideState.Scope.PLAYER;
    }

    // ---------------------------------------------------------------- tasks

    /**
     * The count a task needs: count, item.count, amount or ticks; never below one. A count written as a string
     * ("16") reads as that number, as v1 read it, so the two engines agree on the target.
     */
    public static long target(JsonObject task) {
        if (task == null) {
            return 1;
        }
        Long count = countOf(task.get("count"));
        if (count != null) {
            return Math.max(1, count);
        }
        JsonObject item = obj(task.get("item"));
        if (item != null) {
            Long inItem = countOf(item.get("count"));
            if (inItem != null) {
                return Math.max(1, inItem);
            }
        }
        Long amount = countOf(task.get("amount"));
        if (amount != null) {
            return Math.max(1, amount);
        }
        Long ticks = countOf(task.get("ticks"));
        if (ticks != null) {
            return Math.max(1, ticks);
        }
        return 1;
    }

    /** A JSON number or a numeric string as a long; anything else (or an unparseable string) is no count. */
    private static Long countOf(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber() && !e.getAsJsonPrimitive().isString()) {
            return null;
        }
        com.google.gson.JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isNumber()) {
            try {
                return p.getAsLong();
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        String text = p.getAsString().trim();
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ex) {
            try {
                double d = Double.parseDouble(text);
                return Double.isFinite(d) ? (long) d : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
    }

    public long task(GuideState state, GuideState.Actor actor, Item item, int stage, int task) {
        return state.task(actor, item.key(), itemScope(item), stage, task);
    }

    public boolean tasksDone(Item item, Stage stage, GuideState state, GuideState.Actor actor) {
        int done = 0;
        int required = 0;
        for (int i = 0; i < stage.tasks().size(); i++) {
            JsonObject t = stage.tasks().get(i);
            if (com.kuronami.guide.progress.UnmappedTypes.taskSkipped(t)) {
                continue;
            }
            boolean optional = t.has("optional") && t.get("optional").isJsonPrimitive()
                    && t.get("optional").getAsJsonPrimitive().isBoolean() && t.get("optional").getAsBoolean();
            boolean ok = task(state, actor, item, stage.index(), i) >= target(t);
            if (!optional) {
                required++;
                if (ok) {
                    done++;
                }
            }
        }
        int need = tasksRequired(item) > 0 ? Math.min(tasksRequired(item), required) : required;
        return done >= need;
    }

    /**
     * Whether a task may move now (FTB Quests' {@code require_sequential_tasks}, 2026-10-20): tasks run in the order
     * they are written, and each waits until the one before it reached its target. The last task still has to be done;
     * the rule only stops a later task from being counted or submitted early. A task the caller marks skipped (an
     * import kept it without a handler) never opens, and it does not hold the task after it back either (2026-11-01).
     */
    public boolean taskOpen(GuideState state, GuideState.Actor actor, Item item, int stage, int index) {
        return taskOpen(state, actor, item, stage, index, i -> false);
    }

    public boolean taskOpen(GuideState state, GuideState.Actor actor, Item item, int stage, int index,
                            IntPredicate skip) {
        Stage s = item == null || stage < 0 || stage >= item.stages().size() ? null : item.stages().get(stage);
        if (s == null || index < 0 || index >= s.tasks().size() || skip.test(index)
                || com.kuronami.guide.progress.UnmappedTypes.taskSkipped(s.tasks().get(index))) {
            return false;
        }
        if (!sequential(item) || index == 0) {
            return true;
        }
        for (int before = index - 1; before >= 0; before--) {
            if (skip.test(before) || com.kuronami.guide.progress.UnmappedTypes.taskSkipped(s.tasks().get(before))) {
                continue;
            }
            return task(state, actor, item, stage, before) >= target(s.tasks().get(before));
        }
        return true;
    }

    /**
     * An item task from FTB Quests' {@code only_from_crafting}: the inventory scan must leave it alone and only a
     * crafting result moves it (2026-10-22 release review).
     */
    public static boolean craftedOnly(JsonObject task) {
        return boolOr(task, "only_from_crafting", false);
    }

    /**
     * Tasks a player must do again after a repeat: kills, checkmarks and hand-ins. Item tasks of repeatable items are
     * hand-ins (see {@link #consumes}); position, advancement, stat and stage tasks are met again immediately.
     */
    public static boolean hasRepeatableWork(Stage stage) {
        if (stage == null) {
            return false;
        }
        for (JsonObject t : stage.tasks()) {
            boolean optional = boolOr(t, "optional", false);
            String type = str(t, "type");
            if (!optional && (type != null && (type.equals("kill") || type.equals("checkmark")
                    || type.equals("item") || type.equals("xp")))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether an item task takes the items (a Submit button) instead of checking the inventory. Repeatable items
     * always consume: otherwise the items still held would complete the item again right after each repeat.
     */
    public boolean consumes(Item item, Stage stage, JsonObject task) {
        String type = str(task, "type");
        if ("xp".equals(type)) {
            return true;
        }
        boolean consume = boolOr(task, "consume", defaultConsume(item));
        return "item".equals(type) && (stage != null && stage.lifetime() != null || consume);
    }

    private boolean defaultConsume(Item item) {
        if (item == null) {
            return false;
        }
        Chapter chapter = data.chapters().get(item.chapterId());
        JsonObject defaults = chapter == null ? null : obj(chapter.raw().get("defaults"));
        return boolOr(defaults, "consume_items", boolOr(item.raw(), "default_consume_items", false));
    }

    /** Whether this stage's lifetime has run out at this time; a completed round with no lifetime stays done. */
    public boolean stageExpired(Item item, Stage stage, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        GuideState.StepTime at = state.stageTime(actor, item.key(), itemScope(item), stage.index());
        return at != null && expired(item, stage, at, state, actor, itemScope(item), now);
    }

    /** A stage finished on both clocks and not yet past its lifetime; same-tick repeats must not reopen it. */
    public boolean stageDoneNow(Item item, Stage stage, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        GuideState.StepTime at = state.stageTime(actor, item.key(), itemScope(item), stage.index());
        return at != null && !expired(item, stage, at, state, actor, itemScope(item), now);
    }

    /** Share of the stage's tasks done, 0..1, weighted by each task's target. */
    public double fraction(Item item, Stage stage, GuideState state, GuideState.Actor actor) {
        if (stage.tasks().isEmpty()) {
            return 0;
        }
        double got = 0;
        double need = 0;
        for (int i = 0; i < stage.tasks().size(); i++) {
            if (com.kuronami.guide.progress.UnmappedTypes.taskSkipped(stage.tasks().get(i))) {
                continue;
            }
            long target = target(stage.tasks().get(i));
            got += Math.min(task(state, actor, item, stage.index(), i), target);
            need += target;
        }
        return need == 0 ? 0 : got / need;
    }

    /** tasks_required is kept on the raw item json, like v1 (the reader does not lift it into the record). */
    public static int tasksRequired(Item item) {
        JsonElement e = item.raw().get("tasks_required");
        if (e == null) {
            e = item.raw().get("tasksRequired");
        }
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? Math.max(0, e.getAsInt()) : 0;
    }

    // ---------------------------------------------------------------- cost, exclusivity, repeats

    /** Only named values can be paid here; another kind closes the stage and is reported as an error by the validator. */
    public boolean costAffordable(Stage stage, GuideState state, GuideState.Actor actor) {
        return costAffordable(stage, state, actor, true);
    }

    /**
     * The same check for one item: a book with points off ({@code features.points}) charges no point costs, so a
     * points cost never closes its stages. Other value costs still count.
     */
    public boolean costAffordable(Item item, Stage stage, GuideState state, GuideState.Actor actor) {
        return costAffordable(stage, state, actor, pointsOn(item));
    }

    private boolean costAffordable(Stage stage, GuideState state, GuideState.Actor actor, boolean pointsCount) {
        for (Map.Entry<String, Long> entry : costAmounts(stage).entrySet()) {
            String name = entry.getKey();
            ValueDecl decl = declaration(name);
            if (decl == null) {
                return false;
            }
            if (!pointsCount && decl.isPoints()) {
                continue;
            }
            double have = decl.isPoints() ? availablePoints(state, actor, decl)
                    : state.value(actor, decl.name(), scope(decl.owner()), decl.start());
            if (have < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    /** Same value costs are added together, so two entries of 1 cannot be paid with a single point. */
    public Map<String, Long> costAmounts(Stage stage) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (stage == null) {
            return out;
        }
        for (JsonObject c : stage.cost()) {
            if (!"value".equals(str(c, "type"))) {
                // a cost kind this layer cannot pay must not be silently ignored
                out.put("\u0000unpayable", Long.MAX_VALUE);
                continue;
            }
            String name = str(c, "value");
            if (name != null) {
                out.merge(name, Math.max(0, AmountView.min(c.get("amount"))), Long::sum);
            }
        }
        return out;
    }

    /** Completed at least once, including rounds that have since reset, so a repeat neither re-locks what comes after
     *  it nor reopens the other side of an exclusive choice. A read: an item never touched leaves no record behind. */
    public boolean doneOnce(Item item, GuideState state, GuideState.Actor actor) {
        GuideState.Scope scope = itemScope(item);
        GuideState.ItemProgress p = state.peekProgress(actor, item.key(), scope);
        return p != null && (p.completions() > 0 || p.repeats() > 0);
    }

    public boolean excluded(Item item, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        if (doneOnce(item, state, actor)) {
            return false;
        }
        int closed = 0;
        for (JsonElement e : arr(item.raw().get("exclusive_with"))) {
            if (e != null && e.isJsonPrimitive()) {
                Item other = data.item(resolve(e.getAsString(), item));
                if (other != null && doneOnce(other, state, actor)) {
                    closed++;
                }
            }
        }
        JsonObject req = obj(item.raw().get("requires"));
        int need = Math.max(1, intOr(req, "exclusions", 1));
        if (closed >= need) {
            return true;
        }
        List<Item> roots = exclusiveRootsByChapter.get(item.chapterId());
        if (roots != null) {
            boolean isRoot = false;
            for (Item root : roots) {
                if (root.key().equals(item.key())) {
                    isRoot = true;
                    break;
                }
            }
            if (isRoot) {
                for (Item root : roots) {
                    if (!root.key().equals(item.key()) && doneOnce(root, state, actor)) {
                        return true;
                    }
                }
            }
        }
        JsonObject ex = obj(item.raw().get("exclusive"));
        String group = str(ex, "group");
        if (group == null) {
            return false;
        }
        int done = 0;
        for (Item candidate : exclusiveGroups.getOrDefault(group, List.of())) {
            if (doneOnce(candidate, state, actor)) {
                done++;
            }
        }
        return done >= Math.max(1, intOr(ex, "max", 1));
    }

    /** A bare ref is in this item's chapter; a path with a slash is namespace-relative. */
    public static String resolve(String ref, Item item) {
        if (ref.contains(":")) {
            return ref;
        }
        return ref.contains("/") ? item.namespace() + ":" + ref : item.chapterId() + "/" + ref;
    }

    private static final class AmountView {
        static long min(JsonElement e) {
            if (e == null || !e.isJsonPrimitive()) {
                return 0;
            }
            try {
                return e.getAsJsonPrimitive().isNumber() ? e.getAsLong() : 0;
            } catch (RuntimeException ex) {
                return 0;
            }
        }
    }

    private static JsonObject obj(JsonElement e) {
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static JsonArray arr(JsonElement e) {
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static String str(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static boolean boolOr(JsonObject o, String key, boolean fallback) {
        if (o == null) {
            return fallback;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()
                ? e.getAsBoolean() : fallback;
    }

    private static int intOr(JsonObject o, String key, int fallback) {
        if (o == null) {
            return fallback;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : fallback;
    }
}
