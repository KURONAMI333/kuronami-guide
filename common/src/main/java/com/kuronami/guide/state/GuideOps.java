package com.kuronami.guide.state;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.Amount;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Lifetime;
import com.kuronami.guide.data.PointsDecl;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.data.ValueDecl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Mutations on GuideState. Game-side rewards that this pure layer cannot run are returned to the caller. */
public final class GuideOps {

    public enum RespecRefusal { ALLOWED, NOT_A_POINT_VALUE, NOTHING_TAKEN, NOT_ENOUGH_POINTS }

    /** {@code pool} names the pool that cannot pay when a respec is refused; it is empty when one is allowed. */
    public record RespecPlan(RespecRefusal refusal, String pool, int refund, int cost, Map<String, Integer> revoke) {
        public boolean allowed() {
            return refusal == RespecRefusal.ALLOWED;
        }
    }

    private final GuideData data;
    private final GuideRules rules;

    public GuideOps(GuideData data) {
        this(data, new GuideRules(data, Set.of()));
    }

    public GuideOps(GuideData data, GuideRules rules) {
        this.data = data;
        this.rules = rules;
    }

    public GuideRules rules() {
        return rules;
    }

    public void advanceTask(GuideState state, GuideState.Actor actor, String itemKey,
                            int stage, int task, long delta) {
        Item item = data.item(itemKey);
        if (item == null) {
            return;
        }
        state.advanceTask(actor, itemKey, rules.itemScope(item), stage, task, delta);
    }

    /** Adds to a declared value, filed under the owner named by its ValueDecl. */
    public double addValue(GuideState state, GuideState.Actor actor, String name, double delta) {
        return applyValueDelta(state, actor, name, delta);
    }

    /** A point value keeps its triple: a gain is an extra point, a loss is a point spent. */
    private double applyValueDelta(GuideState state, GuideState.Actor actor, String name, double delta) {
        ValueDecl decl = rules.declaration(name);
        if (decl == null) {
            return 0;
        }
        GuideState.Scope scope = GuideRules.scope(decl.owner());
        if (decl.isPoints()) {
            int amount = (int) Math.round(Math.abs(delta));
            if (delta < 0) {
                state.addSpent(actor, name, scope, amount);
            } else {
                state.addBonus(actor, name, scope, amount);
            }
            return rules.availablePoints(state, actor, decl);
        }
        return state.addValue(actor, name, scope, decl.start(), delta, decl.max());
    }

    /** A ranged amount is decided by the caller's random; a fixed one is taken as written. */
    public long roll(JsonElement amount, Random random) {
        Amount a = Amount.of(amount);
        if (!a.ranged() || a.max() <= a.min() || a.max() == Long.MAX_VALUE) {
            return a.min();
        }
        return a.min() + random.nextLong(a.max() - a.min() + 1);
    }

    // ---------------------------------------------------------------- experience and exchange

    /** Adds experience to a point value and levels up; evaluating the game-side sources is the caller's job. */
    public int addExperience(GuideState state, GuideState.Actor actor, String name, double amount) {
        ValueDecl decl = rules.declaration(name);
        if (decl == null || !decl.isPoints() || amount <= 0) {
            return 0;
        }
        PointsDecl points = decl.points();
        GuideState.Scope scope = GuideRules.scope(decl.owner());
        int limit = points.levelLimit();
        int level = state.level(actor, name, scope);
        // Pufferfish's points.stop_when_maxed: at the cap no more experience is taken at all
        if (level >= limit && points.stopWhenMaxed()) {
            return 0;
        }
        double xp = state.experience(actor, name, scope) + amount;
        int gained = 0;
        while (level < limit) {
            double need = points.experienceForLevel(level);
            // a non-finite curve must stop levelling instead of looping forever (the reader falls back)
            if (!Double.isFinite(need) || xp < need) {
                break;
            }
            xp -= need;
            level++;
            gained++;
        }
        if (level >= limit && points.stopWhenMaxed()) {
            xp = 0;
        }
        state.setLevelAndExperience(actor, name, scope, level, xp);
        return gained;
    }

    /**
     * Records one exchange purchase. {@code paidXpLevels} is the price the game side already verified and took from
     * the player; this layer only counts purchases against the exchange's own level_limit.
     */
    public boolean exchange(GuideState state, GuideState.Actor actor, String name, int paidXpLevels) {
        ValueDecl decl = rules.declaration(name);
        if (!rules.canExchange(decl, state, actor) || paidXpLevels <= 0) {
            return false;
        }
        GuideState.Scope scope = GuideRules.scope(decl.owner());
        state.incrementExchange(actor, decl.name(), scope);
        state.addBonus(actor, decl.name(), scope, 1);
        return true;
    }

    // ---------------------------------------------------------------- respec and resets

    /** The cost stays spent after a respec; only the taken stages are refunded. */
    public RespecPlan respecPlan(GuideState state, GuideState.Actor actor, String itemKey, String name) {
        ValueDecl decl = rules.declaration(name);
        Item item = data.item(itemKey);
        if (decl == null || !decl.isPoints() || item == null) {
            return new RespecPlan(RespecRefusal.NOT_A_POINT_VALUE, "", 0, 0, Map.of());
        }
        Map<String, Integer> refunds = pointsOnDoneStages(state, actor, item, true, name);
        int refund = refunds.getOrDefault(name, 0);
        if (refund <= 0) {
            return new RespecPlan(RespecRefusal.NOTHING_TAKEN, "", 0, 0, Map.of());
        }
        Map<String, Integer> revoke = pointsOnDoneStages(state, actor, item, false, null);
        int ownPaid = revoke.getOrDefault(name, 0);
        int cost = rules.respecCost(decl);
        if (rules.availablePoints(state, actor, decl) + refund - ownPaid - cost < 0) {
            return new RespecPlan(RespecRefusal.NOT_ENOUGH_POINTS, name, refund, cost, revoke);
        }
        for (Map.Entry<String, Integer> e : revoke.entrySet()) {
            if (e.getKey().equals(name)) {
                continue;
            }
            ValueDecl target = rules.declaration(e.getKey());
            if (target != null && target.isPoints()
                    && rules.availablePoints(state, actor, target) - e.getValue() < 0) {
                return new RespecPlan(RespecRefusal.NOT_ENOUGH_POINTS, e.getKey(), refund, cost, revoke);
            }
        }
        return new RespecPlan(RespecRefusal.ALLOWED, "", refund, cost, revoke);
    }

    /** Applies an allowed respec: refund node costs, take back paid point rewards, charge the fee, reset the item. */
    public boolean respec(GuideState state, GuideState.Actor actor, String itemKey, String name, boolean charge) {
        RespecPlan plan = respecPlan(state, actor, itemKey, name);
        if (!plan.allowed()) {
            return false;
        }
        ValueDecl decl = rules.declaration(name);
        GuideState.Scope scope = GuideRules.scope(decl.owner());
        state.addSpent(actor, name, scope, -plan.refund());
        for (Map.Entry<String, Integer> e : plan.revoke().entrySet()) {
            ValueDecl target = rules.declaration(e.getKey());
            if (target != null && target.isPoints()) {
                state.addBonus(actor, e.getKey(), GuideRules.scope(target.owner()), -e.getValue());
            }
        }
        if (charge && plan.cost() > 0) {
            state.addSpent(actor, name, scope, plan.cost());
        }
        state.clearTaken(actor, itemKey, rules.itemScope(data.item(itemKey)));
        return true;
    }

    /** Pufferfish's reset_on_death: only values that ask for it lose their experience, level and points. */
    public boolean resetOnDeath(GuideState state, GuideState.Actor actor, String name) {
        ValueDecl decl = rules.declaration(name);
        if (decl == null || !decl.isPoints() || !decl.points().resetOnDeath()) {
            return false;
        }
        state.clearPoints(actor, name, GuideRules.scope(decl.owner()));
        return true;
    }

    /** An admin or one-chapter reset wipes the point triple of one value. */
    public boolean resetPoints(GuideState state, GuideState.Actor actor, String name) {
        ValueDecl decl = rules.declaration(name);
        if (decl == null || !decl.isPoints()) {
            return false;
        }
        state.clearPoints(actor, name, GuideRules.scope(decl.owner()));
        return true;
    }

    /**
     * Clears the scheduled rounds whose day has come. A round ends only while repeats + 1 is under the lifetime max,
     * so the total number of completions still ends at max. A pack that dropped the reset keeps the completed round.
     */
    public boolean sweepResets(GuideState state, long day) {
        boolean changed = false;
        for (GuideState.PendingReset r : state.pendingResets()) {
            if (day < r.day()) {
                continue;
            }
            state.clearResetAt(r.actor(), r.itemKey(), r.scope(), r.stage());
            changed = true;
            Item item = data.item(r.itemKey());
            if (item == null || r.stage() < 0 || r.stage() >= item.stages().size()) {
                continue;
            }
            Lifetime life = item.stages().get(r.stage()).lifetime();
            if (life == null || !life.scheduled()) {
                continue;
            }
            int max = life.max() == null ? Integer.MAX_VALUE : life.max();
            if (state.repeats(r.actor(), r.itemKey(), r.scope()) + 1 < max) {
                state.clearStage(r.actor(), r.itemKey(), r.scope(), r.stage());
            }
        }
        return changed;
    }

    /** Point costs or rewards of the stages already done, grouped by the value each one pays. */
    private Map<String, Integer> pointsOnDoneStages(GuideState state, GuideState.Actor actor, Item item,
                                                    boolean cost, String only) {
        Map<String, Integer> out = new LinkedHashMap<>();
        GuideState.Scope scope = rules.itemScope(item);
        for (Stage stage : item.stages()) {
            if (state.stageTime(actor, item.key(), scope, stage.index()) == null) {
                continue;
            }
            List<JsonObject> entries = cost ? stage.cost() : stage.rewards();
            for (JsonObject entry : entries) {
                if (!"value".equals(str(entry, "type"))) {
                    continue;
                }
                String name = str(entry, "value");
                if (name == null || (only != null && !only.equals(name))) {
                    continue;
                }
                ValueDecl decl = rules.declaration(name);
                if (decl == null || !decl.isPoints()) {
                    continue;
                }
                long amount = Math.max(0, Amount.of(entry.get("amount")).min());
                out.merge(name, (int) Math.min(Integer.MAX_VALUE, amount), Integer::sum);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- stages

    /** Completes the item's current stage. Returns rewards that need a game-side handler. */
    public List<JsonObject> completeStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                          String itemKey, Random random) {
        Item item = data.item(itemKey);
        if (item == null) {
            return List.of();
        }
        int done = rules.doneStages(item, state, actor, now);
        if (done >= item.stages().size()) {
            return List.of();
        }
        return completeStage(state, actor, now, item, done, random);
    }

    /** Completes a named stage, so a caller that has already checked the gate can act on it directly. */
    public List<JsonObject> completeStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                          String itemKey, int index, Random random) {
        Item item = data.item(itemKey);
        if (item == null || index < 0 || index >= item.stages().size()) {
            return List.of();
        }
        return completeStage(state, actor, now, item, index, random);
    }

    private List<JsonObject> completeStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                           Item item, int index, Random random) {
        Stage stage = item.stages().get(index);
        GuideState.Scope scope = rules.itemScope(item);
        GuideState.StepTime previous = state.stageTime(actor, item.key(), scope, index);

        for (JsonObject cost : stage.cost()) {
            if ("value".equals(str(cost, "type"))) {
                String name = str(cost, "value");
                if (name != null) {
                    long amount = Math.max(0, Amount.of(cost.get("amount")).min());
                    applyValueDelta(state, actor, name, -amount);
                }
            }
        }

        List<JsonObject> external = new ArrayList<>();
        for (JsonObject reward : stage.rewards()) {
            String type = str(reward, "type");
            if ("value".equals(type)) {
                String name = str(reward, "value");
                if (name != null) {
                    applyValueDelta(state, actor, name, roll(reward.get("amount"), random));
                }
            } else if (isPoints(type)) {
                int amount = pointsAmount(reward);
                if (amount > 0) {
                    applyValueDelta(state, actor, pointsTarget(reward, item), amount);
                }
            } else {
                external.add(reward);
            }
        }

        state.markStageDone(actor, item.key(), scope, index, now);
        Lifetime life = stage.lifetime();
        if (life != null && life.scheduled()) {
            // the round is not cleared now: only its next eligible day is recorded, like v1's daily/weekly reset
            long day = GuideRules.worldDay(now.gameTick());
            long boundary = GuideRules.resetBoundary(day, life.reset());
            state.setResetAt(actor, item.key(), scope, index, boundary);
        } else if (previous != null) {
            state.incrementRepeats(actor, item.key(), scope);
            state.clearTasks(actor, item.key(), scope);
        }
        return List.copyOf(external);
    }

    /**
     * The v1-named {@code points} reward keeps v1's meaning (2026-11-30 decision): an omitted amount is 1, and a
     * non-number or a non-positive one pays nothing. DATA_SPEC keeps v1's reward types, so only v2's {@code value}
     * reward goes through the common {@link Amount}.
     */
    public static int pointsAmount(JsonObject reward) {
        JsonElement amount = reward.get("amount");
        if (amount == null) {
            return 1;
        }
        if (!amount.isJsonPrimitive() || !amount.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        return Math.max(0, amount.getAsInt());
    }

    private static boolean isPoints(String type) {
        return type != null && type.substring(type.indexOf(':') + 1).equals("points");
    }

    /** A points reward pays into its chapter's point value, or the item's own chapter when none is named. */
    private String pointsTarget(JsonObject reward, Item item) {
        String chapter = str(reward, "chapter");
        if (chapter != null && !chapter.isEmpty()) {
            Chapter target = data.chapters().get(chapter);
            if (target != null) {
                return chapterValueName(target);
            }
            return chapter.substring(chapter.lastIndexOf(':') + 1);
        }
        Chapter own = data.chapters().get(item.chapterId());
        return own == null ? item.id() : chapterValueName(own);
    }

    private static String chapterValueName(Chapter chapter) {
        JsonElement points = chapter.raw().get("points");
        if (points != null && points.isJsonObject()) {
            JsonElement pool = points.getAsJsonObject().get("pool");
            if (pool != null && pool.isJsonPrimitive() && !pool.getAsString().isBlank()) {
                return pool.getAsString();
            }
        }
        return chapter.name();
    }

    public void claimReward(GuideState state, GuideState.Actor actor, String itemKey, int stage, int reward) {
        Item item = data.item(itemKey);
        if (item == null) {
            return;
        }
        state.claimReward(actor, itemKey, rules.itemScope(item), itemKey + "#" + stage + "#" + reward);
    }

    public boolean rewardClaimed(GuideState state, GuideState.Actor actor, String itemKey, int stage, int reward) {
        Item item = data.item(itemKey);
        if (item == null) {
            return false;
        }
        return state.rewardClaimed(actor, itemKey, rules.itemScope(item), itemKey + "#" + stage + "#" + reward);
    }

    private static String str(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
