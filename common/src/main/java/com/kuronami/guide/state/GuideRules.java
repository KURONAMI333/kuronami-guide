package com.kuronami.guide.state;

import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Lifetime;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.data.ValueDecl;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Set;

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

    public GuideRules(GuideData data, Set<String> loadedMods) {
        this.data = data;
        this.loadedMods = loadedMods == null ? Set.of() : Set.copyOf(loadedMods);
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
                double v = state.value(actor, leaf.value(), scope(decl.owner()), decl.start());
                boolean ok = (leaf.min() == null || v >= leaf.min())
                        && (leaf.max() == null || v <= leaf.max());
                yield ok;
            }
            case "mod_loaded" -> leaf.mod() != null && loadedMods.contains(leaf.mod());
            default -> false;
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
        if (life == null || life.resetAfterSeconds() == null) {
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
            if (state.value(actor, name, scope(decl.owner()), decl.start()) < amount) {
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

    private static int intOr(JsonObject o, String key, int fallback) {
        if (o == null) {
            return fallback;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : fallback;
    }
}
