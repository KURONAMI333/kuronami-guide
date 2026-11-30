package com.kuronami.guide.state;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.Amount;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.data.ValueDecl;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Mutations on GuideState. Game-side rewards that this pure layer cannot run are returned to the caller. */
public final class GuideOps {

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
        ValueDecl decl = rules.declaration(name);
        if (decl == null) {
            return 0;
        }
        return state.addValue(actor, name, GuideRules.scope(decl.owner()), decl.start(), delta, decl.max());
    }

    /** A ranged amount is decided by the caller's random; a fixed one is taken as written. */
    public long roll(JsonElement amount, Random random) {
        Amount a = Amount.of(amount);
        if (!a.ranged() || a.max() <= a.min() || a.max() == Long.MAX_VALUE) {
            return a.min();
        }
        return a.min() + random.nextLong(a.max() - a.min() + 1);
    }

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
                    addValue(state, actor, name, -amount);
                }
            }
        }

        List<JsonObject> external = new ArrayList<>();
        for (JsonObject reward : stage.rewards()) {
            if ("value".equals(str(reward, "type"))) {
                String name = str(reward, "value");
                if (name != null) {
                    addValue(state, actor, name, roll(reward.get("amount"), random));
                }
            } else {
                external.add(reward);
            }
        }

        state.markStageDone(actor, item.key(), scope, index, now);
        if (previous != null) {
            state.incrementRepeats(actor, item.key(), scope);
            state.clearTasks(actor, item.key(), scope);
        }
        return List.copyOf(external);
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
