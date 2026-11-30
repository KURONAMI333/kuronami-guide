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

import java.util.Map;
import java.util.Set;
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

    public GuideRules(GuideData data, Set<String> loadedMods) {
        this(data, loadedMods, null);
    }

    /** The server passes an evaluation port for the condition types only the game can answer. */
    public GuideRules(GuideData data, Set<String> loadedMods, GameConditions gameConditions) {
        this.data = data;
        this.loadedMods = loadedMods == null ? Set.of() : Set.copyOf(loadedMods);
        this.gameConditions = gameConditions;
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
        return exchangeCost(decl, state, actor) > 0
                && state.exchanges(actor, decl.name(), scope(decl.owner())) < decl.points().exchange().limit();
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

    public boolean evaluate(Condition c, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        if (c == null) {
            return true;
        }
        return switch (c.op()) {
            case ALL -> {
                int met = 0;
                for (Condition child : c.children()) {
                    if (evaluate(child, state, actor, now)) {
                        met++;
                    }
                }
                int need = c.threshold() == null ? c.children().size() : c.threshold();
                yield met >= need;
            }
            case ANY -> {
                int met = 0;
                for (Condition child : c.children()) {
                    if (evaluate(child, state, actor, now)) {
                        met++;
                    }
                }
                int need = c.threshold() == null ? 1 : c.threshold();
                yield met >= need;
            }
            case NOT -> c.children().isEmpty() || !evaluate(c.children().get(0), state, actor, now);
            case LEAF -> leaf(c.leaf(), state, actor, now);
        };
    }

    private boolean leaf(Condition.Leaf leaf, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        if (leaf == null || leaf.type() == null) {
            return false;
        }
        return switch (leaf.type()) {
            case "item_stage" -> {
                Item item = leaf.item() == null ? null : data.item(leaf.item());
                if (item == null) {
                    yield false;
                }
                int done = doneStages(item, state, actor, now);
                int min = leaf.min() == null ? 1 : leaf.min();
                boolean ok = done >= min && (leaf.max() == null || done <= leaf.max());
                yield ok;
            }
            case "value" -> {
                ValueDecl decl = leaf.value() == null ? null : declaration(leaf.value());
                if (decl == null) {
                    yield false;
                }
                double v = decl.isPoints() ? availablePoints(state, actor, decl)
                        : state.value(actor, leaf.value(), scope(decl.owner()), decl.start());
                boolean ok = (leaf.min() == null || v >= leaf.min())
                        && (leaf.max() == null || v <= leaf.max());
                yield ok;
            }
            case "mod_loaded" -> leaf.mod() != null && loadedMods.contains(leaf.mod());
            default -> gameConditions != null && gameConditions.evaluate(leaf, state, actor, now);
        };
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
        return pool == null || pool.isEmpty() ? chapter.name() : pool;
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
        if (item == null) {
            return false;
        }
        if (doneOnce(item, state, actor)) {
            return true;
        }
        Chapter chapter = data.chapters().get(item.chapterId());
        if (!chapterUnlocked(state, actor, chapter)) {
            return false;
        }
        return evaluate(item.visible(), state, actor, now);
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
        Lifetime life = stage.lifetime();
        // A scheduled daily/weekly round ends at the calendar boundary when the sweep clears it, not after a cooldown.
        if (life == null || life.scheduled() || life.resetAfterSeconds() == null) {
            return false;
        }
        int repeats = state.repeats(actor, item.key(), scope);
        if (life.max() != null && repeats >= life.max()) {
            return false;
        }
        long elapsedSeconds = (now.realTimeMillis() - at.realTimeMillis()) / 1000L;
        return elapsedSeconds > life.resetAfterSeconds();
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
            return new View(Math.max(0, Math.min(done, count - 1)), State.DONE);
        }
        if (excluded(item, state, actor, now)) {
            return new View(done, State.EXCLUDED);
        }
        Stage stage = item.stages().get(done);
        if (stage.opens() != null && !evaluate(stage.opens(), state, actor, now)) {
            return new View(done, State.LOCKED);
        }
        if (tasksDone(item, stage, state, actor)) {
            return new View(done, costAffordable(stage, state, actor) ? State.CLAIM : State.OPEN);
        }
        return new View(done, fraction(item, stage, state, actor) > 0 ? State.PROGRESS : State.OPEN);
    }

    // ---------------------------------------------------------------- tasks

    /** The count a task needs: count, item.count, amount or ticks; never below one. */
    public static long target(JsonObject task) {
        if (task == null) {
            return 1;
        }
        JsonElement count = task.get("count");
        if (count != null && count.isJsonPrimitive() && count.getAsJsonPrimitive().isNumber()) {
            return Math.max(1, count.getAsLong());
        }
        JsonObject item = obj(task.get("item"));
        if (item != null) {
            JsonElement inItem = item.get("count");
            if (inItem != null && inItem.isJsonPrimitive() && inItem.getAsJsonPrimitive().isNumber()) {
                return Math.max(1, inItem.getAsLong());
            }
        }
        JsonElement amount = task.get("amount");
        if (amount != null && amount.isJsonPrimitive() && amount.getAsJsonPrimitive().isNumber()) {
            return Math.max(1, amount.getAsLong());
        }
        JsonElement ticks = task.get("ticks");
        if (ticks != null && ticks.isJsonPrimitive() && ticks.getAsJsonPrimitive().isNumber()) {
            return Math.max(1, ticks.getAsLong());
        }
        return 1;
    }

    public long task(GuideState state, GuideState.Actor actor, Item item, int stage, int task) {
        return state.task(actor, item.key(), itemScope(item), stage, task);
    }

    public boolean tasksDone(Item item, Stage stage, GuideState state, GuideState.Actor actor) {
        int done = 0;
        int required = 0;
        for (int i = 0; i < stage.tasks().size(); i++) {
            JsonObject t = stage.tasks().get(i);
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
        if (s == null || index < 0 || index >= s.tasks().size() || skip.test(index)) {
            return false;
        }
        if (!sequential(item) || index == 0) {
            return true;
        }
        for (int before = index - 1; before >= 0; before--) {
            if (skip.test(before)) {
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

    /** Only named values can be checked here; an inventory cost is the caller's to collect. */
    public boolean costAffordable(Stage stage, GuideState state, GuideState.Actor actor) {
        for (JsonObject c : stage.cost()) {
            if (!"value".equals(str(c, "type"))) {
                continue;
            }
            String name = str(c, "value");
            ValueDecl decl = declaration(name);
            if (decl == null) {
                return false;
            }
            long amount = Math.max(0, AmountView.min(c.get("amount")));
            double have = decl.isPoints() ? availablePoints(state, actor, decl)
                    : state.value(actor, name, scope(decl.owner()), decl.start());
            if (have < amount) {
                return false;
            }
        }
        return true;
    }

    /** Completed at least once, including rounds that have since reset, so a repeat neither re-locks what comes after
     *  it nor reopens the other side of an exclusive choice. */
    public boolean doneOnce(Item item, GuideState state, GuideState.Actor actor) {
        GuideState.Scope scope = itemScope(item);
        GuideState.ItemProgress p = state.progress(actor, item.key(), scope);
        return p.completions() > 0 || p.repeats() > 0;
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
        JsonObject ex = obj(item.raw().get("exclusive"));
        String group = str(ex, "group");
        if (group == null) {
            return false;
        }
        int done = 0;
        for (Item candidate : data.items().values()) {
            String other = str(obj(candidate.raw().get("exclusive")), "group");
            if (group.equals(other) && doneOnce(candidate, state, actor)) {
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
