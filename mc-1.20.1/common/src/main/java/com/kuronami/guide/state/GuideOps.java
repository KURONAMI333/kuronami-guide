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
import java.util.function.Predicate;

/** Mutations on GuideState. Game-side rewards that this pure layer cannot run are returned to the caller. */
public final class GuideOps {

    public enum RespecRefusal { ALLOWED, CHAPTER_LOCKED, NOT_A_POINT_VALUE, NOTHING_TAKEN, NOT_ENOUGH_POINTS, POINTS_OFF }

    /** {@code pool} names the pool that cannot pay when a respec is refused; it is empty when one is allowed. */
    public record RespecPlan(RespecRefusal refusal, String pool, int refund, int cost, Map<String, Integer> revoke) {
        public boolean allowed() {
            return refusal == RespecRefusal.ALLOWED;
        }
    }

    /**
     * One v2 reward the game side must hand out. The pure layer keeps the mark, the debt and the scope; the caller
     * only runs the game effect and reports whether it worked.
     */
    public record PayOut(String itemKey, int stage, int index, JsonObject reward, GuideState.Scope scope) {
        public String key() {
            return rewardKey(itemKey, stage, index);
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

    // ---------------------------------------------------------------- v2 claims and debts

    /** The one key shape of a reward mark and of its pending debt: {@code item#stage#index}. */
    public static String rewardKey(String itemKey, int stage, int index) {
        return itemKey + "#" + stage + "#" + index;
    }

    /** The single scope decision shared by every v2 reward mark, debt and re-payment. */
    public GuideState.Scope rewardScope(String itemKey, JsonObject reward) {
        Item item = data.item(itemKey);
        return item == null ? GuideState.Scope.PLAYER : rules.rewardScope(item, reward);
    }

    /**
     * The v2 claim decision for one stage. Rewards already taken, blocked, ungated or (for an auto pass) manual are
     * not handed to the game side; an unpaid one is owed under its own key and is never marked, so it stays claimable.
     * Value and points rewards are settled by completion, never here.
     */
    public List<PayOut> claimables(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                   String itemKey, int stage, Predicate<JsonObject> autoClaim,
                                   Predicate<JsonObject> gameConditions) {
        Item item = data.item(itemKey);
        if (item == null || stage < 0 || stage >= item.stages().size() || !GuideRules.rewardsOn(item)) {
            return List.of();
        }
        List<PayOut> out = new ArrayList<>();
        List<JsonObject> rewards = item.stages().get(stage).rewards();
        for (int i = 0; i < rewards.size(); i++) {
            JsonObject reward = rewards.get(i);
            if (!GuideRules.hasClaim(reward) || (autoClaim != null && !autoClaim.test(reward))) {
                continue;
            }
            PayOut payout = new PayOut(itemKey, stage, i, reward, rewardScope(itemKey, reward));
            if (rewardClaimed(state, actor, itemKey, stage, i)) {
                continue;
            }
            if (!gameConditions.test(reward) || rules.rewardBlocked(state, actor, reward)
                    || !rules.conditionsMet(reward, state, actor, now)) {
                defer(state, actor, payout);
                continue;
            }
            out.add(payout);
        }
        return List.copyOf(out);
    }

    /** A game-side pay-out succeeded: mark it taken and drop any debt from an earlier blocked claim. */
    public void settle(GuideState state, GuideState.Actor actor, PayOut payout, boolean paid) {
        if (paid) {
            claimReward(state, actor, payout.itemKey(), payout.stage(), payout.index());
            clearPending(state, actor, payout);
            // an attribute stays on after a new round clears the claim marks; the game side puts back only what was
            // paid, kept in the bucket the reward was paid to (a team:false reward of a shared item: the player's own)
            JsonObject reward = payout.reward();
            if (reward.has("type") && "attribute".equals(reward.get("type").getAsString())) {
                state.markPaidV2RepeatableReward(actor, payout.itemKey(), payout.scope(), payout.key());
            }
        } else {
            defer(state, actor, payout);
        }
    }

    /**
     * Records one unpaid reward per round: clicking a blocked claim again in the same round never stacks the debt, and
     * a debt kept across a restart does not swallow the new round's reward.
     */
    public void defer(GuideState state, GuideState.Actor actor, PayOut payout) {
        state.deferPendingReward(actor, payout.itemKey(), payout.scope(), payout.key());
    }

    /** Drops the debt once its reward was paid. */
    public void clearPending(GuideState state, GuideState.Actor actor, PayOut payout) {
        int owed = state.pendingReward(actor, payout.itemKey(), payout.scope(), payout.key());
        if (owed > 0) {
            state.addPendingReward(actor, payout.itemKey(), payout.scope(), payout.key(), -owed);
        }
    }

    /**
     * V2 debts of this actor's buckets that a block lift or a login may now pay. Value and points debts are settled by
     * {@link #payPendingReward}; the rest are returned for the game side to hand out.
     */
    public List<PayOut> pendingPayables(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                        boolean blocked, Predicate<JsonObject> gameConditions) {
        List<PayOut> out = new ArrayList<>();
        for (Item item : data.items().values()) {
            // rewards off ({@code features.rewards}): no debt is ever owed for this item
            if (!GuideRules.rewardsOn(item)) {
                continue;
            }
            for (Stage stage : item.stages()) {
                for (int i = 0; i < stage.rewards().size(); i++) {
                    JsonObject reward = stage.rewards().get(i);
                    PayOut payout = new PayOut(item.key(), stage.index(), i, reward, rewardScope(item.key(), reward));
                    int owed = state.pendingReward(actor, item.key(), payout.scope(), payout.key());
                    if (owed <= 0) {
                        continue;
                    }
                    if (blocked || !gameConditions.test(reward) || rules.rewardBlocked(state, actor, reward)
                            || !rules.conditionsMet(reward, state, actor, now)) {
                        continue;
                    }
                    // one pay-out per round the reward was held back in, so a debt of two rounds pays twice
                    for (int unit = 0; unit < owed; unit++) {
                        out.add(payout);
                    }
                }
            }
        }
        return List.copyOf(out);
    }

    /** The reward's own auto flag; a book may still default a reward to auto through the v1 settings bridge. */
    public static boolean autoReward(JsonObject reward) {
        return bool(reward, "auto");
    }

    private static boolean bool(JsonObject reward, String key) {
        if (reward == null || !reward.has(key) || !reward.get(key).isJsonPrimitive()) {
            return false;
        }
        return reward.get(key).getAsJsonPrimitive().isBoolean() && reward.get(key).getAsBoolean();
    }

    public void advanceTask(GuideState state, GuideState.Actor actor, String itemKey,
                            int stage, int task, long delta) {
        Item item = data.item(itemKey);
        if (item == null) {
            return;
        }
        state.advanceTask(actor, itemKey, rules.itemScope(item), stage, task, delta);
    }

    /** Absolute writes are for observations, world scans and hand-ins, where the new count is already known. */
    public void setTask(GuideState state, GuideState.Actor actor, String itemKey,
                        int stage, int task, long value) {
        Item item = data.item(itemKey);
        if (item == null) {
            return;
        }
        state.setTask(actor, itemKey, rules.itemScope(item), stage, task, value);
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
        // points off ({@code features.points}) in every chapter declaring this value: the delta does not land
        if (decl.isPoints() && !rules.pointsEnabled(decl)) {
            return rules.availablePoints(state, actor, decl);
        }
        GuideState.Scope scope = GuideRules.scope(decl.owner());
        String pool = decl.name();
        if (decl.isPoints()) {
            int amount = (int) Math.round(Math.abs(delta));
            if (delta < 0) {
                state.addSpent(actor, pool, scope, amount);
            } else {
                state.addBonus(actor, pool, scope, amount);
            }
            return rules.availablePoints(state, actor, decl);
        }
        return state.addValue(actor, pool, scope, decl.start(), delta, decl.max());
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
        return addExperience(state, actor, name, amount, new GuideState.Time(0, 0));
    }

    /**
     * Adds experience, but stops once nothing in the chapter can be taken any more (players asked for this, see
     * REQUESTS.md). A value shared by several chapters only stops when all of them are finished.
     */
    public int addExperience(GuideState state, GuideState.Actor actor, String name, double amount, GuideState.Time now) {
        ValueDecl decl = rules.declaration(name);
        if (decl == null || !decl.isPoints() || amount <= 0) {
            return 0;
        }
        boolean declares = false;
        boolean chapterLeft = false;
        boolean pointsOn = false;
        for (Chapter chapter : data.chapters().values()) {
            if (decl.name().equals(GuideRules.chapterValueName(chapter))) {
                declares = true;
                if (chapter.features() == null || chapter.features().points()) {
                    pointsOn = true;
                }
                if (!rules.nothingLeft(state, actor, chapter.id(), now)) {
                    chapterLeft = true;
                }
            }
        }
        // points off ({@code features.points}) in every declaring chapter: no experience is taken
        if (declares && !pointsOn) {
            return 0;
        }
        if (declares && !chapterLeft) {
            return 0;
        }
        PointsDecl points = decl.points();
        GuideState.Scope scope = GuideRules.scope(decl.owner());
        String pool = decl.name();
        int limit = points.levelLimit();
        int level = state.level(actor, pool, scope);
        // Pufferfish's points.stop_when_maxed: at the cap no more experience is taken at all
        if (level >= limit && points.stopWhenMaxed()) {
            return 0;
        }
        double xp = state.experience(actor, pool, scope) + amount;
        // one division per constant run instead of one iteration per level: a huge grant must not loop per level
        PointsDecl.LevelSpend spent = points.spendExperience(level, xp, limit);
        level = spent.level();
        xp = spent.xp();
        int gained = spent.gained();
        if (level >= limit && points.stopWhenMaxed()) {
            xp = 0;
        }
        state.setLevelAndExperience(actor, pool, scope, level, xp);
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

    /**
     * The cost stays spent after a respec; only the taken stages are refunded. Respec works only inside an unlocked
     * chapter, however the request reached the server (2026-10-22 review).
     */
    public RespecPlan respecPlan(GuideState state, GuideState.Actor actor, String itemKey, String name) {
        return respecPlan(state, actor, itemKey, name, true);
    }

    /** An admin respec does not pay the screen fee, so it must not be refused for being short of one (2026-11-30). */
    public RespecPlan respecPlan(GuideState state, GuideState.Actor actor, String itemKey, String name,
                                 boolean charge) {
        ValueDecl decl = rules.declaration(name);
        Item item = data.item(itemKey);
        if (decl == null || !decl.isPoints() || item == null) {
            return new RespecPlan(RespecRefusal.NOT_A_POINT_VALUE, "", 0, 0, Map.of());
        }
        // points off ({@code features.points}): there is nothing to respec
        if (!GuideRules.pointsOn(item) || !rules.pointsEnabled(decl)) {
            return new RespecPlan(RespecRefusal.POINTS_OFF, name, 0, 0, Map.of());
        }
        Chapter chapter = data.chapters().get(item.chapterId());
        if (chapter != null && !rules.chapterUnlocked(state, actor, chapter)) {
            return new RespecPlan(RespecRefusal.CHAPTER_LOCKED, "", 0, 0, Map.of());
        }
        if (takenStages(state, actor, item) == 0) {
            return new RespecPlan(RespecRefusal.NOTHING_TAKEN, "", 0, 0, Map.of());
        }
        Map<String, Integer> refunds = pointsOnDoneStages(state, actor, item, true, name);
        int refund = refunds.getOrDefault(name, 0);
        Map<String, Integer> revoke = pointsOnDoneStages(state, actor, item, false, null);
        int ownPaid = revoke.getOrDefault(name, 0);
        int cost = charge ? rules.respecCost(decl) : 0;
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

    /** Number of stages the actor holds on this item, including a free first stage. */
    public int takenStages(GuideState state, GuideState.Actor actor, Item item) {
        GuideState.Scope scope = rules.itemScope(item);
        int taken = 0;
        for (Stage stage : item.stages()) {
            if (state.stageTime(actor, item.key(), scope, stage.index()) != null) {
                taken++;
            }
        }
        return taken;
    }

    /** Applies an allowed respec: refund node costs, take back paid point rewards, charge the fee, reset the item. */
    public boolean respec(GuideState state, GuideState.Actor actor, String itemKey, String name, boolean charge) {
        RespecPlan plan = respecPlan(state, actor, itemKey, name, charge);
        if (!plan.allowed()) {
            return false;
        }
        ValueDecl decl = rules.declaration(name);
        GuideState.Scope scope = GuideRules.scope(decl.owner());
        refundItem(state, actor, data.item(itemKey), true);
        if (charge && plan.cost() > 0) {
            state.addSpent(actor, decl.name(), scope, plan.cost());
        }
        return true;
    }

    /** An admin reset of one item: give back its cost and paid point rewards, then start it over. */
    public boolean resetItem(GuideState state, GuideState.Actor actor, String itemKey) {
        Item item = data.item(itemKey);
        if (item == null) {
            return false;
        }
        refundItem(state, actor, item, false);
        return true;
    }

    /** Gives back the stages' costs and point rewards. A respec and a death erase keep their one-off records. */
    public boolean refundItem(GuideState state, GuideState.Actor actor, Item item, boolean keepPaid) {
        if (item == null) {
            return false;
        }
        for (Map.Entry<String, Integer> e : pointsOnDoneStages(state, actor, item, true, null).entrySet()) {
            ValueDecl target = rules.declaration(e.getKey());
            if (target != null && target.isPoints()) {
                state.addSpent(actor, target.name(), GuideRules.scope(target.owner()), -e.getValue());
            }
        }
        for (Map.Entry<String, Integer> e : pointsOnDoneStages(state, actor, item, false, null).entrySet()) {
            ValueDecl target = rules.declaration(e.getKey());
            if (target != null && target.isPoints()) {
                state.addBonus(actor, target.name(), GuideRules.scope(target.owner()), -e.getValue());
            }
        }
        if (keepPaid) {
            state.clearTaken(actor, item.key(), rules.itemScope(item));
        } else {
            state.clearNode(actor, item.key(), rules.itemScope(item));
        }
        return true;
    }

    /** A detector may fill tasks only on an item the player can already work on; an admin's force ignores this. */
    public boolean detectAllowed(GuideState state, GuideState.Actor actor, String itemKey, GuideState.Time now) {
        Item item = data.item(itemKey);
        if (item == null) {
            return false;
        }
        GuideRules.State s = rules.view(state, actor, now, item).state();
        return s == GuideRules.State.OPEN || s == GuideRules.State.PROGRESS || s == GuideRules.State.CLAIM;
    }

    /** Pufferfish's reset_on_death: only values that ask for it lose their experience, level and points. */
    public boolean resetOnDeath(GuideState state, GuideState.Actor actor, String name) {
        ValueDecl decl = rules.declaration(name);
        if (decl == null || !decl.isPoints() || !decl.points().resetOnDeath()) {
            return false;
        }
        state.clearPoints(actor, decl.name(), GuideRules.scope(decl.owner()));
        return true;
    }

    /** An admin or one-chapter reset wipes the point triple of one value. */
    public boolean resetPoints(GuideState state, GuideState.Actor actor, String name) {
        ValueDecl decl = rules.declaration(name);
        if (decl == null || !decl.isPoints()) {
            return false;
        }
        state.clearPoints(actor, decl.name(), GuideRules.scope(decl.owner()));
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
            for (int i = 0; i < entries.size(); i++) {
                JsonObject entry = entries.get(i);
                if (!"value".equals(str(entry, "type"))) {
                    continue;
                }
                if (!cost && state.pendingReward(actor, item.key(),
                        rewardScope(item.key(), entry), pendingKey(item.key(), stage.index(), i)) > 0) {
                    // a reward that was never paid is not taken back on a respec or a reset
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

    /**
     * A player's completion: a v1 {@code requires.points} gate is drawn OPEN but still refuses the take. Kept here so
     * the server and the rules test judge the same path.
     */
    public List<PayOut> completePlayerStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                            String itemKey, Random random) {
        Item item = data.item(itemKey);
        if (item == null) {
            return List.of();
        }
        int done = rules.doneStages(item, state, actor, now);
        if (done >= item.stages().size()
                || !rules.reachablePointsMet(item.stages().get(done).opens(), state, actor, now)) {
            return List.of();
        }
        return completeStage(state, actor, now, itemKey, done, random);
    }

    /**
     * The stage whose click is being finished: the last completed stage still holding an unclaimed reward. A later
     * stage being open must not make the claim repeat the earlier stage's lifetime.
     */
    public int claimedStage(GuideState state, GuideState.Actor actor, String itemKey, GuideState.Time now) {
        Item item = data.item(itemKey);
        if (item == null) {
            return -1;
        }
        GuideState.Scope scope = rules.itemScope(item);
        for (int s = item.stages().size() - 1; s >= 0; s--) {
            if (state.stageTime(actor, item.key(), scope, s) == null) {
                continue;
            }
            List<JsonObject> rewards = item.stages().get(s).rewards();
            for (int i = 0; i < rewards.size(); i++) {
                JsonObject reward = rewards.get(i);
                if (GuideRules.hasClaim(reward) && !rewardClaimed(state, actor, itemKey, s, i)) {
                    return s;
                }
            }
        }
        return Math.max(0, Math.min(rules.doneStages(item, state, actor, now) - 1, item.stages().size() - 1));
    }

    /** Claim-click rewards of one stage that are still unclaimed. A debt keeps its claim click open. */
    public int claimableLeft(GuideState state, GuideState.Actor actor, String itemKey, int stage) {
        Item item = data.item(itemKey);
        if (item == null || stage < 0 || stage >= item.stages().size() || !GuideRules.rewardsOn(item)) {
            return 0;
        }
        int left = 0;
        List<JsonObject> rewards = item.stages().get(stage).rewards();
        for (int i = 0; i < rewards.size(); i++) {
            if (GuideRules.hasClaim(rewards.get(i)) && !rewardClaimed(state, actor, itemKey, stage, i)) {
                left++;
            }
        }
        return left;
    }

    /**
     * The v2 half of the claim button. A stage still owing a claim reward does not finish: v1's
     * {@code allRewardsClaimed} kept the button until every reward was taken, and a blocked one is retried later.
     * The claimed stage starts its next round as soon as its own receipt is done, even when later stages are still
     * ahead; only a finished item records the node claim.
     */
    public boolean finishClaim(GuideState state, GuideState.Actor actor, String itemKey, int stage,
                               GuideState.Time now, long day) {
        Item item = data.item(itemKey);
        if (item == null || item.stages().isEmpty() || stage < 0 || stage >= item.stages().size()) {
            return false;
        }
        if (state.stageTime(actor, itemKey, rules.itemScope(item), stage) == null) {
            return false;
        }
        if (claimableLeft(state, actor, itemKey, stage) > 0) {
            return false;
        }
        if (rules.doneStages(item, state, actor, now) >= item.stages().size()) {
            state.markItemClaimed(actor, itemKey);
        }
        repeatAfterClaim(state, actor, itemKey, stage, now, day);
        return true;
    }

    /** Completes the item's current stage. Returns the rewards that need a game-side handler, each with its index. */
    public List<PayOut> completeStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                      String itemKey, Random random) {
        return completeStage(state, actor, now, itemKey, random, false);
    }

    /**
     * {@code force} is the admin's explicit override (forceProgress and friends): it completes again even when the
     * same-tick repeat guard would stop a player's ordinary completion.
     */
    public List<PayOut> completeStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                      String itemKey, Random random, boolean force) {
        Item item = data.item(itemKey);
        if (item == null) {
            return List.of();
        }
        int done = rules.doneStages(item, state, actor, now);
        if (done >= item.stages().size()) {
            if (!force || item.stages().isEmpty()) {
                return List.of();
            }
            // an admin forcing a finished item repeats its last stage, not a newly opened one
            done = item.stages().size() - 1;
        }
        return completeStage(state, actor, now, item, done, random, force);
    }

    /** Completes a named stage, so a caller that has already checked the gate can act on it directly. */
    public List<PayOut> completeStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                      String itemKey, int index, Random random) {
        return completeStage(state, actor, now, itemKey, index, random, false);
    }

    public List<PayOut> completeStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                      String itemKey, int index, Random random, boolean force) {
        Item item = data.item(itemKey);
        if (item == null || index < 0 || index >= item.stages().size()) {
            return List.of();
        }
        return completeStage(state, actor, now, item, index, random, force);
    }

    private List<PayOut> completeStage(GuideState state, GuideState.Actor actor, GuideState.Time now,
                                       Item item, int index, Random random, boolean force) {
        Stage stage = item.stages().get(index);
        GuideState.Scope scope = rules.itemScope(item);
        GuideState.StepTime previous = state.stageTime(actor, item.key(), scope, index);
        // no round may finish twice on one tick: a reset can clear the stage time but not the completion tick
        if (!force && ((previous != null && !rules.stageExpired(item, stage, state, actor, now))
                || now.gameTick() <= state.lastCompletionTick(actor, item.key(), scope, index))) {
            return List.of();
        }

        Map<String, Long> costs = rules.costAmounts(stage);
        if (costs.containsKey("\u0000unpayable")) {
            return List.of();
        }
        boolean rewardsOn = GuideRules.rewardsOn(item);
        boolean pointsOn = GuideRules.pointsOn(item);
        for (Map.Entry<String, Long> cost : costs.entrySet()) {
            // points off ({@code features.points}): a points cost is not charged
            ValueDecl costDecl = rules.declaration(cost.getKey());
            if (!pointsOn && costDecl != null && costDecl.isPoints()) {
                continue;
            }
            applyValueDelta(state, actor, cost.getKey(), -cost.getValue());
        }

        List<PayOut> external = new ArrayList<>();
        // the new round owes its own rewards, so the debts of the finished one no longer mark it as owed
        state.clearOwedRewards(actor, item.key(), index);
        for (int i = 0; rewardsOn && i < stage.rewards().size(); i++) {
            JsonObject reward = stage.rewards().get(i);
            String type = str(reward, "type");
            if ("value".equals(type) || isPoints(type)) {
                // value and points rewards are subject to the same gate and reward block as every other reward
                if (!rules.conditionsMet(reward, state, actor, now) || rules.rewardBlocked(state, actor, reward)) {
                    // no claim mark: the reward is still owed, so the claim button must stay available
                    defer(state, actor, new PayOut(item.key(), index, i, reward, rewardScope(item.key(), reward)));
                    continue;
                }
                payReward(state, actor, item, reward, random);
            } else {
                external.add(new PayOut(item.key(), index, i, reward, rewardScope(item.key(), reward)));
            }
        }

        state.markStageDone(actor, item.key(), scope, index, now);
        // only a stage with a claim click waits for that click to repeat. A stage whose rewards are all value/points
        // has no click, so its completion starts the next round here (v1's repeatAfterCompletion). With rewards
        // off there is no claim click to wait for either.
        if (!rewardsOn || !hasClaimable(stage)) {
            startNextRound(state, actor, item, stage, index, now);
        }
        return List.copyOf(external);
    }

    private static boolean hasClaimable(Stage stage) {
        for (JsonObject reward : stage.rewards()) {
            if (GuideRules.hasClaim(reward)) {
                return true;
            }
        }
        return false;
    }

    /** Pending debts use the same {@code item#stage#index} key as their reward mark. */
    public static String pendingKey(String itemKey, int stage, int index) {
        return rewardKey(itemKey, stage, index);
    }

    /** The repeat decision shared by completion without rewards and by {@link #repeatAfterClaim}. */
    private boolean startNextRound(GuideState state, GuideState.Actor actor, Item item, Stage stage, int index,
                                   GuideState.Time now) {
        Lifetime life = stage.lifetime();
        if (life == null) {
            return false;
        }
        GuideState.Scope scope = rules.itemScope(item);
        if (life.scheduled()) {
            // v1 records the calendar boundary before its cooldown/work guard, even for a taskless daily
            if (life.max() != null && state.repeats(actor, item.key(), scope) + 1 >= life.max()) {
                return false;
            }
            long day = GuideRules.worldDay(now.dayTime());
            state.setResetAt(actor, item.key(), scope, index, GuideRules.resetBoundary(day, life.reset()));
            return false;
        }
        if (!rules.nextRoundAllowed(item, stage, state, actor, scope, now)) {
            return false;
        }
        Long resetAfter = life.resetAfterSeconds();
        long cooldown = resetAfter == null ? 0 : Math.max(0, resetAfter);
        state.clearStage(actor, item.key(), scope, index);
        if (cooldown > 0) {
            state.setCooldown(actor, item.key(), scope, index, now.realTimeMillis() + cooldown * 1000L);
        }
        return true;
    }

    /** Pays a held-back value/points reward once, after its gate and the reward block have been lifted. */
    public boolean payReward(GuideState state, GuideState.Actor actor, String itemKey,
                             JsonObject reward, Random random) {
        return payReward(state, actor, itemKey, reward, random, new GuideState.Time(0, 0));
    }

    /** The single entry for a pending payment: a blocked or ungated reward is refused, never quietly settled. */
    public boolean payReward(GuideState state, GuideState.Actor actor, String itemKey,
                             JsonObject reward, Random random, GuideState.Time now) {
        Item item = data.item(itemKey);
        // rewards off ({@code features.rewards}) pays nothing; points rewards also stop when points are off
        if (item == null || !GuideRules.rewardsOn(item)
                || (isPoints(str(reward, "type")) && !GuideRules.pointsOn(item))
                || !rules.conditionsMet(reward, state, actor, now)
                || rules.rewardBlocked(state, actor, reward)) {
            return false;
        }
        return payReward(state, actor, item, reward, random);
    }

    /** Pays one owed value/points reward and drops its single pending record, in one place. */
    public boolean payPendingReward(GuideState state, GuideState.Actor actor, String itemKey, JsonObject reward,
                                    Random random, GuideState.Time now, int stage, int index) {
        Item item = data.item(itemKey);
        if (item == null || !payReward(state, actor, itemKey, reward, random, now)) {
            return false;
        }
        PayOut payout = new PayOut(itemKey, stage, index, reward, rewardScope(itemKey, reward));
        clearPending(state, actor, payout);
        return true;
    }

    /**
     * Pays a value/points reward to every given member, so an owner=player value is per member (v1's team flag). A
     * member whose payment failed keeps its own debt instead of losing it, and a later success drops that debt.
     */
    public boolean payRewardToMembers(GuideState state, java.util.List<GuideState.Actor> members,
                                      String itemKey, JsonObject reward, Random random, GuideState.Time now,
                                      int stage, int index) {
        return payRewardToMembers(state, members, itemKey, reward, random, now, stage, index, null);
    }

    /**
     * As above, with the game-side gate a member's payment still has to pass ({@code null} pays every member).
     * The pure layer only knows the book's own conditions and block; the caller's predicate adds the game's.
     */
    public boolean payRewardToMembers(GuideState state, java.util.List<GuideState.Actor> members,
                                      String itemKey, JsonObject reward, Random random, GuideState.Time now,
                                      int stage, int index,
                                      java.util.function.Function<GuideState.Actor, Predicate<JsonObject>> conditions) {
        boolean paid = false;
        for (GuideState.Actor member : members) {
            PayOut payout = new PayOut(itemKey, stage, index, reward, rewardScope(itemKey, reward));
            Predicate<JsonObject> extra = conditions == null ? null : conditions.apply(member);
            boolean one = (extra == null || extra.test(reward))
                    && payReward(state, member, itemKey, reward, random, now);
            if (one) {
                clearPending(state, member, payout);
            } else {
                defer(state, member, payout);
            }
            paid |= one;
        }
        return paid;
    }

    private boolean payReward(GuideState state, GuideState.Actor actor, Item item,
                              JsonObject reward, Random random) {
        if (!GuideRules.rewardsOn(item)) {
            return false;
        }
        String type = str(reward, "type");
        if ("value".equals(type)) {
            String name = str(reward, "value");
            if (name == null) {
                return false;
            }
            applyValueDelta(state, actor, name, roll(reward.get("amount"), random));
            return true;
        }
        if (isPoints(type)) {
            if (!GuideRules.pointsOn(item)) {
                return false;
            }
            int amount = pointsAmount(reward);
            if (amount <= 0) {
                return false;
            }
            applyValueDelta(state, actor, pointsTarget(reward, item), amount);
            return true;
        }
        return false;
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
        String name = GuideRules.chapterValueName(chapter);
        return name == null ? null : name;
    }

    /** One mark shape for the whole state: {@code item#stage#reward}, so later stages cannot reuse an earlier mark. */
    public void claimReward(GuideState state, GuideState.Actor actor, String itemKey, int stage, int reward) {
        Item item = data.item(itemKey);
        if (item == null) {
            return;
        }
        state.claimReward(actor, itemKey, rules.rewardScope(item, rewardMark(item, stage, reward)),
                rewardMark(itemKey, stage, reward));
    }

    public boolean rewardClaimed(GuideState state, GuideState.Actor actor, String itemKey, int stage, int reward) {
        Item item = data.item(itemKey);
        return item != null && state.rewardClaimed(actor, itemKey,
                rules.rewardScope(item, rewardMark(item, stage, reward)), rewardMark(itemKey, stage, reward));
    }

    private static String rewardMark(String itemKey, int stage, int reward) {
        return itemKey + "#" + stage + "#" + reward;
    }

    private static JsonObject rewardMark(Item item, int stage, int reward) {
        List<JsonObject> rewards = stage >= 0 && stage < item.stages().size()
                ? item.stages().get(stage).rewards() : List.of();
        return reward >= 0 && reward < rewards.size() ? rewards.get(reward) : null;
    }

    // ---------------------------------------------------------------- flags and reward records

    /**
     * Changes a chapter's lock only when it really changes. Repeating the state it is already in must not run the
     * chapter's reward commands again; an unlock command may hand out items, and an admin may press it twice
     * (2026-10-22 review).
     */
    public boolean setChapterOpen(GuideState state, GuideState.Actor actor, String chapterId, boolean open) {
        Chapter chapter = data.chapters().get(chapterId);
        if (chapter != null && !rules.chapterStateChanges(state, actor, chapter, open)) {
            return false;
        }
        Boolean current = state.chapterOpen(actor, GuideState.Scope.TEAM, chapterId);
        if (current != null && current == open) {
            return false;
        }
        state.setChapterOpen(actor, GuideState.Scope.TEAM, chapterId, open);
        return true;
    }

    public boolean chapterUnlocked(GuideState state, GuideState.Actor actor, String chapterId) {
        Chapter chapter = data.chapters().get(chapterId);
        return chapter != null && rules.chapterUnlocked(state, actor, chapter);
    }

    /** A skill node with tasks is a quest inside a skill chapter: it is claimed, not taken (2026-10-22). */
    public boolean take(GuideState state, GuideState.Actor actor, GuideState.Time now,
                        String itemKey, Random random) {
        Item item = data.item(itemKey);
        if (item == null) {
            return false;
        }
        Chapter chapter = data.chapters().get(item.chapterId());
        ValueDecl decl = chapter == null ? null : rules.chapterDeclaration(chapter);
        if (decl == null || !decl.isPoints()) {
            return false;
        }
        GuideRules.View view = rules.view(state, actor, now, item);
        if (view.state() != GuideRules.State.CLAIM || !item.stages().get(view.stageIndex()).tasks().isEmpty()
                || !rules.reachablePointsMet(item.stages().get(view.stageIndex()).opens(), state, actor, now)) {
            return false;
        }
        int before = state.completions(actor, itemKey, rules.itemScope(item));
        completeStage(state, actor, now, itemKey, view.stageIndex(), random);
        return state.completions(actor, itemKey, rules.itemScope(item)) > before;
    }

    /**
     * After a claim: whether the stage starts over. Stages without tasks only repeat with a cooldown, or they would
     * complete again in the same tick forever. A scheduled round instead waits for its calendar boundary; the cooldown
     * is recorded as an absolute time so the sweep can compare it without a game clock. A stage still holding one of
     * its claim rewards as a debt does not start over: the receipt is not finished, and starting the round would drop
     * the claim the debt belongs to (the debt itself is paid later and then finishes the claim).
     */
    public boolean repeatAfterClaim(GuideState state, GuideState.Actor actor, String itemKey, int stage,
                                    GuideState.Time now, long day) {
        Item item = data.item(itemKey);
        if (item == null || stage < 0 || stage >= item.stages().size()) {
            return false;
        }
        if (stageOwes(state, actor, item, stage)) {
            return false;
        }
        GuideState.Time atDay = new GuideState.Time(now.gameTick(), now.realTimeMillis(),
                day * 24000L);
        return startNextRound(state, actor, item, item.stages().get(stage), stage, atDay);
    }

    /** Whether one of the stage's claim rewards is still held as a debt in its own bucket. */
    private boolean stageOwes(GuideState state, GuideState.Actor actor, Item item, int stage) {
        List<JsonObject> rewards = item.stages().get(stage).rewards();
        for (int i = 0; i < rewards.size(); i++) {
            JsonObject reward = rewards.get(i);
            if (!GuideRules.hasClaim(reward)) {
                continue;
            }
            if (state.pendingReward(actor, item.key(), rewardScope(item.key(), reward),
                    pendingKey(item.key(), stage, i)) > 0) {
                return true;
            }
        }
        return false;
    }

    /** The item's own "collected" mark is per member, so taking it finishes the item for that member only. */
    public void claimNode(GuideState state, GuideState.Actor actor, String itemKey, String id) {
        Item item = data.item(itemKey);
        if (item != null) {
            state.markClaimed(actor, itemKey, GuideState.Scope.PLAYER, id);
        }
    }

    public boolean nodeClaimed(GuideState state, GuideState.Actor actor, String itemKey, String id) {
        Item item = data.item(itemKey);
        return item != null && state.hasMark(actor, itemKey, rules.itemScope(item), id);
    }

    /** An explicit-scope debt write; callers use {@link #rewardScope} so a debt and its mark share one bucket. */
    public void addPendingReward(GuideState state, GuideState.Actor actor, String itemKey,
                                 GuideState.Scope scope, String key, int delta) {
        state.addPendingReward(actor, itemKey, scope, key, delta);
    }

    public int pendingReward(GuideState state, GuideState.Actor actor, String itemKey,
                             GuideState.Scope scope, String key) {
        return state.pendingReward(actor, itemKey, scope, key);
    }

    /** A choice table needs its pick to pay, and a pick is not stored; refuse instead of paying nothing later. */
    public boolean blockedChoice(JsonObject reward, boolean blocked) {
        return blocked && "table".equals(str(reward, "type")) && "choice".equals(str(reward, "mode"));
    }

    public String rewardRoll(GuideState state, GuideState.Actor actor, String itemKey, String key) {
        Item item = data.item(itemKey);
        return item == null ? null : state.rewardRoll(actor, itemKey, rules.itemScope(item), key);
    }

    public void setRewardRoll(GuideState state, GuideState.Actor actor, String itemKey, String key, String roll) {
        Item item = data.item(itemKey);
        if (item != null) {
            state.setRewardRoll(actor, itemKey, rules.itemScope(item), key, roll);
        }
    }

    public void addPity(GuideState state, GuideState.Actor actor, String itemKey, String table, int delta) {
        Item item = data.item(itemKey);
        if (item != null) {
            state.addPity(actor, itemKey, rules.itemScope(item), table, delta);
        }
    }

    public int pity(GuideState state, GuideState.Actor actor, String itemKey, String table) {
        Item item = data.item(itemKey);
        return item == null ? 0 : state.pity(actor, itemKey, rules.itemScope(item), table);
    }

    /** Ranked paid marks: a command or one-off skill reward pays once per rank (2026-10-22). */
    public void markPaidReward(GuideState state, GuideState.Actor actor, String itemKey, int rank, int reward) {
        Item item = data.item(itemKey);
        if (item != null) {
            state.markPaidSkillReward(actor, itemKey, rules.itemScope(item),
                    itemKey + "#" + rank + "#" + reward);
        }
    }

    public boolean rewardPaid(GuideState state, GuideState.Actor actor, String itemKey, int rank, int reward) {
        Item item = data.item(itemKey);
        return item != null && state.paidSkillReward(actor, itemKey, rules.itemScope(item),
                itemKey + "#" + rank + "#" + reward);
    }

    private static String str(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
