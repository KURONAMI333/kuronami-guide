package com.kuronami.guide.state;

import com.google.gson.JsonParser;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.Item;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuideRulesTest {

    private static final String BOOK = """
            {"values": {"insight": {"owner": "team", "start": 0},
                        "warp": {"owner": "player", "start": 0}}}
            """;

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Actor BOB = new GuideState.Actor("bob", "team1", "world1");
    private static final GuideState.Time START = new GuideState.Time(0, 0);

    private static final Random LOW = new Random() {
        @Override
        public long nextLong(long bound) {
            return 0;
        }
    };

    private static final Random HIGH = new Random() {
        @Override
        public long nextLong(long bound) {
            return bound - 1;
        }
    };

    private static GuideData data(String items) {
        return GuideDataReader.read("test", Map.of("books/main.json", BOOK),
                Map.of("chapters/p1.json", "{\"book\":\"test:main\",\"items\":" + items + "}"));
    }

    private static GuideRules rules(GuideData data) {
        return new GuideRules(data, Set.of());
    }

    private static String key(String id) {
        return "test:p1/" + id;
    }

    /** DATA_SPEC section "項目": finishing stage 0 raises insight and at 5 stage 1 opens. */
    @Test
    void twoStageItemOpensAtFiveInsight() {
        GuideData data = data("""
                {"melter": {"stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "press": {"stages": [
                   {"opens": {"type": "item_stage", "item": "test:p1/melter", "min": 1},
                    "tasks": [{"type": "checkmark"}],
                    "rewards": [{"type": "value", "value": "insight", "amount": {"min": 1, "max": 3}}]},
                   {"opens": {"type": "value", "value": "insight", "min": 5},
                    "tasks": [{"type": "checkmark"}]}
                 ]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);

        assertEquals(GuideRules.State.LOCKED, rules.view(state, ALICE, START, key("press")).state());
        ops.advanceTask(state, ALICE, key("melter"), 0, 0, 1);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, START, key("melter")).state());
        assertTrue(ops.completeStage(state, ALICE, START, key("melter"), LOW).isEmpty());
        assertEquals(1, rules.doneStages(data.item(key("melter")), state, ALICE, START));

        assertEquals(0, rules.view(state, ALICE, START, key("press")).stageIndex());
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("press")).state());
        ops.advanceTask(state, ALICE, key("press"), 0, 0, 1);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, START, key("press")).state());

        assertTrue(ops.completeStage(state, ALICE, START, key("press"), HIGH).isEmpty());
        assertEquals(3, ops.addValue(state, ALICE, "insight", 0));
        assertEquals(1, rules.view(state, ALICE, START, key("press")).stageIndex());
        assertEquals(GuideRules.State.LOCKED, rules.view(state, ALICE, START, key("press")).state());

        ops.addValue(state, ALICE, "insight", 2);
        assertEquals(5, ops.addValue(state, ALICE, "insight", 0));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("press")).state());
        ops.advanceTask(state, ALICE, key("press"), 1, 0, 1);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, START, key("press")).state());
        ops.completeStage(state, ALICE, START, key("press"), LOW);
        // stage 0's value reward was applied at completion, so nothing is left to claim
        assertEquals(new GuideRules.View(1, GuideRules.State.DONE),
                rules.view(state, ALICE, START, key("press")));
    }

    /** The caller's random picks a ranged reward amount; the low and high ends are both reachable. */
    @Test
    void rangedRewardUsesTheCallersRandom() {
        GuideData data = data("""
                {"press": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "value", "value": "insight", "amount": {"min": 1, "max": 3}}]}]}}
                """);
        GuideState low = new GuideState();
        GuideState high = new GuideState();
        GuideOps ops = new GuideOps(data);
        ops.completeStage(low, ALICE, START, key("press"), LOW);
        ops.completeStage(high, ALICE, START, key("press"), HIGH);
        assertEquals(1, ops.addValue(low, ALICE, "insight", 0));
        assertEquals(3, ops.addValue(high, ALICE, "insight", 0));
    }

    /** Non-value rewards are handed back instead of being silently dropped. */
    @Test
    void completeStageReturnsOnlyGameSideRewards() {
        GuideData data = data("""
                {"press": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "value", "value": "insight", "amount": 5},
                              {"type": "toast", "message": "done"}]}]}}
                """);
        GuideState state = new GuideState();
        List<GuideOps.PayOut> external = new GuideOps(data)
                .completeStage(state, ALICE, START, key("press"), LOW);
        assertEquals(1, external.size());
        assertEquals("toast", external.get(0).reward().get("type").getAsString());
        assertEquals(5, new GuideOps(data).addValue(state, ALICE, "insight", 0));
    }

    @Test
    void costIsPaidAndBlocksClaimUntilAffordable() {
        GuideData data = data("""
                {"press": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "cost": [{"type": "value", "value": "insight", "amount": 3}]}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);
        ops.advanceTask(state, ALICE, key("press"), 0, 0, 1);
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("press")).state());
        ops.addValue(state, ALICE, "insight", 3);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, START, key("press")).state());
        ops.completeStage(state, ALICE, START, key("press"), LOW);
        assertEquals(0, ops.addValue(state, ALICE, "insight", 0));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, START, key("press")).state());
    }

    /** A reset round reopens the stage only until max completions; then it stays done. */
    @Test
    void lifetimeReopensUntilMaxThenStops() {
        GuideData data = data("""
                {"daily": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset_after": 10, "max": 1}}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);
        String k = key("daily");

        ops.completeStage(state, ALICE, START, k, LOW);
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, START, k).state(),
                "max 1 means the one allowed round is kept, not reopened");
        GuideState.Time later = new GuideState.Time(0, 20_000);
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, later, k).state());
        assertEquals(0, state.repeats(ALICE, k, GuideState.Scope.TEAM));
        GuideState.Time muchLater = new GuideState.Time(0, 40_000);
        ops.completeStage(state, ALICE, muchLater, k, LOW);
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, muchLater, k).state());
    }

    @Test
    void exclusiveChoiceClosesTheOtherSide() {
        GuideData data = data("""
                {"a": {"exclusive_with": ["b"], "stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "b": {"exclusive_with": ["a"], "stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("b")).state());
        ops.completeStage(state, ALICE, START, key("a"), LOW);
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, START, key("a")).state());
        assertEquals(GuideRules.State.EXCLUDED, rules.view(state, ALICE, START, key("b")).state());
    }

    @Test
    void modLoadedGateAndUnknownType() {
        GuideData data = data("""
                {"gated": {"stages": [{"opens": {"type": "mod_loaded", "mod": "create"},
                                       "tasks": [{"type": "checkmark"}]}]},
                 "unknown": {"stages": [{"opens": {"type": "not_a_kind"},
                                         "tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideState state = new GuideState();
        assertEquals(GuideRules.State.LOCKED, rules(data).view(state, ALICE, START, key("gated")).state());
        GuideRules withCreate = new GuideRules(data, Set.of("create"));
        assertEquals(GuideRules.State.OPEN, withCreate.view(state, ALICE, START, key("gated")).state());
        assertEquals(GuideRules.State.LOCKED, withCreate.view(state, ALICE, START, key("unknown")).state());
    }

    @Test
    void tasksRequiredLetsOneOfSeveralTasksFinish() {
        GuideData data = data("""
                {"one": {"tasks_required": 1, "stages": [
                    {"tasks": [{"type": "checkmark"}, {"type": "checkmark"}]}]},
                 "all": {"stages": [
                    {"tasks": [{"type": "checkmark"}, {"type": "checkmark"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);
        ops.advanceTask(state, ALICE, key("one"), 0, 0, 1);
        ops.advanceTask(state, ALICE, key("all"), 0, 0, 1);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, START, key("one")).state());
        assertEquals(GuideRules.State.PROGRESS, rules.view(state, ALICE, START, key("all")).state());
        assertEquals(1, GuideRules.tasksRequired(data.item(key("one"))));
    }

    @Test
    void conditionCombinatorsHonorThresholdAndNot() {
        GuideData data = data("{}");
        GuideRules rules = rules(data);
        GuideState state = new GuideState();
        Condition a = Condition.value("insight", 3.0, null);
        Condition b = Condition.modLoaded("create");
        new GuideOps(data).addValue(state, ALICE, "insight", 3);

        assertTrue(rules.evaluate(a, state, ALICE, START));
        assertFalse(rules.evaluate(b, state, ALICE, START));
        assertTrue(rules.evaluate(Condition.any(List.of(a, b), 1), state, ALICE, START));
        assertFalse(rules.evaluate(Condition.any(List.of(a, b), 2), state, ALICE, START));
        Condition notLoaded = Condition.of(JsonParser.parseString(
                "{\"not\":{\"type\":\"mod_loaded\",\"mod\":\"create\"}}"));
        assertTrue(rules.evaluate(notLoaded, state, ALICE, START));
        Condition notInsight = Condition.of(JsonParser.parseString(
                "{\"not\":{\"type\":\"value\",\"value\":\"insight\",\"min\":3}}"));
        assertFalse(rules.evaluate(notInsight, state, ALICE, START));
        assertTrue(rules.evaluate(null, state, ALICE, START));
        assertFalse(rules.evaluate(Condition.of(JsonParser.parseString("{\"type\":\"bogus\"}")),
                state, ALICE, START));
    }

    @Test
    void valueRangeMinMaxAndObjBounds() {
        GuideData data = data("{}");
        GuideRules rules = rules(data);
        GuideState state = new GuideState();
        new GuideOps(data).addValue(state, ALICE, "insight", 2);
        assertTrue(rules.evaluate(Condition.value("insight", 2.0, 3.0), state, ALICE, START));
        assertFalse(rules.evaluate(Condition.value("insight", 3.0, null), state, ALICE, START));
        assertFalse(rules.evaluate(Condition.value("insight", null, 1.0), state, ALICE, START));
    }

    /** min=0 with no max: item_stage is TRUE when unstarted (done=0). */
    @Test
    void itemStageMinZeroNoMaxIsTrueWhenUnstarted() {
        GuideData data = data("""
                {"press": {"stages": [{"opens": {"type": "item_stage", "item": "test:p1/melter", "min": 0},
                                      "tasks": [{"type": "checkmark"}]}]},
                 "melter": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        // melter not started -> done=0, min=0 -> condition should be TRUE (no max)
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("press")).state());
    }

    /** min=1 with no max: item_stage uses doneOnce branch (TRUE only if stage completed once). */
    @Test
    void itemStageMinOneNoMaxUsesDoneOnce() {
        GuideData data = data("""
                {"press": {"stages": [{"opens": {"type": "item_stage", "item": "test:p1/melter", "min": 1},
                                      "tasks": [{"type": "checkmark"}]}]},
                 "melter": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);

        // melter not started -> doneOnce=FALSE -> press should be LOCKED
        assertEquals(GuideRules.State.LOCKED, rules.view(state, ALICE, START, key("press")).state());

        // start melter stage 0
        ops.advanceTask(state, ALICE, key("melter"), 0, 0, 1);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, START, key("melter")).state());

        // complete melter stage 0 -> doneOnce=TRUE -> press should be OPEN
        ops.completeStage(state, ALICE, START, key("melter"), LOW);
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("press")).state());
    }

    /**
     * A relative item ref in a pack resolves against the chapter it was written in: the bare form ({@code "a"})
     * and the slash form ({@code "p1/a"}) both name {@code test:p1/a} at load, and the same refs parsed fresh
     * from a holder at runtime resolve by unique suffix.
     */
    @Test
    void relativeItemRefsResolveInOpensAndInRuntimeConditions() {
        GuideData data = data("""
                {"a": {"tasks": [{"type": "checkmark"}]},
                 "bare": {"opens": {"type": "item_stage", "item": "a"},
                          "tasks": [{"type": "checkmark"}]},
                 "slash": {"opens": {"type": "item_stage", "item": "p1/a"},
                           "tasks": [{"type": "checkmark"}]},
                 "full": {"opens": {"type": "item_stage", "item": "test:p1/a"},
                          "tasks": [{"type": "checkmark"}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);

        assertEquals(GuideRules.State.LOCKED, rules.view(state, ALICE, START, key("bare")).state());
        assertEquals(GuideRules.State.LOCKED, rules.view(state, ALICE, START, key("slash")).state());
        assertEquals(GuideRules.State.LOCKED, rules.view(state, ALICE, START, key("full")).state());

        ops.setTask(state, ALICE, key("a"), 0, 0, 1);
        ops.completeStage(state, ALICE, START, key("a"), LOW);

        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("bare")).state(),
                "the bare ref opens once its target is done");
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("slash")).state(),
                "the slash ref opens once its target is done");
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, key("full")).state());

        // conditions parsed fresh from a holder at runtime were not resolved at load; the suffix fallback applies
        com.google.gson.JsonObject holder = JsonParser.parseString("""
                {"conditions": [{"type": "item_stage", "item": "a"}]}
                """).getAsJsonObject();
        assertTrue(rules.conditionsMet(holder, state, ALICE, START));
        com.google.gson.JsonObject slashHolder = JsonParser.parseString("""
                {"conditions": [{"type": "item_stage", "item": "p1/a"}]}
                """).getAsJsonObject();
        assertTrue(rules.conditionsMet(slashHolder, state, ALICE, START));
        com.google.gson.JsonObject missingHolder = JsonParser.parseString("""
                {"conditions": [{"type": "item_stage", "item": "nope"}]}
                """).getAsJsonObject();
        assertFalse(rules.conditionsMet(missingHolder, state, ALICE, START),
                "a ref that names no item stays unsatisfied");
    }

    private static GuideData dataWithExclusiveRoot(String items) {
        return GuideDataReader.read("test", Map.of("books/main.json", BOOK),
                Map.of("chapters/p1.json",
                        "{\"book\":\"test:main\",\"points\":{\"exclusive_root\":true},\"items\":" + items + "}"));
    }

    /**
     * exclusive_root roots (same definition as the client's ProgressModel): relative refs ("p1/a", "a") and a
     * visible condition both make an item a non-root, a ref inside not(...) does not, and taking one root
     * closes the other roots only.
     */
    @Test
    void exclusiveRootRootsFollowVisibleOpensRelativeRefsAndNot() {
        GuideData data = dataWithExclusiveRoot("""
                {"a": {"stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "b": {"stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "c": {"stages": [{"opens": {"type": "item_stage", "item": "p1/a"},
                                   "tasks": [{"type": "checkmark"}]}]},
                 "d": {"stages": [{"opens": {"type": "item_stage", "item": "a"},
                                   "tasks": [{"type": "checkmark"}]}]},
                 "e": {"visible": {"type": "item_stage", "item": "test:p1/a"},
                       "stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "f": {"stages": [{"opens": {"not": {"type": "item_stage", "item": "a"}},
                                   "tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);
        ops.completeStage(state, ALICE, START, key("a"), LOW);

        assertFalse(rules.excluded(data.item(key("a")), state, ALICE, START));
        assertTrue(rules.excluded(data.item(key("b")), state, ALICE, START),
                "taking one root closes the other root");
        assertTrue(rules.excluded(data.item(key("f")), state, ALICE, START),
                "a not(...) ref does not cost f its root, so the root choice closes it too");
        assertFalse(rules.excluded(data.item(key("c")), state, ALICE, START),
                "a relative p1/a ref makes c a non-root");
        assertFalse(rules.excluded(data.item(key("d")), state, ALICE, START),
                "a bare relative ref makes d a non-root");
        assertFalse(rules.excluded(data.item(key("e")), state, ALICE, START),
                "a visible condition makes e a non-root");
    }

    @Test
    void exclusiveRootWithOneRootExcludesNothing() {
        GuideData data = dataWithExclusiveRoot("""
                {"a": {"stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "c": {"stages": [{"opens": {"type": "item_stage", "item": "test:p1/a"},
                                   "tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = rules(data);
        GuideOps ops = new GuideOps(data, rules);
        ops.completeStage(state, ALICE, START, key("a"), LOW);

        assertFalse(rules.excluded(data.item(key("c")), state, ALICE, START),
                "a chapter with a single root has no root choice to enforce");
    }

    /** A count written as a string ("16") reads as that number wherever the target is read from. */
    @Test
    void stringCountsReadAsNumbers() {
        assertEquals(16, GuideRules.target(JsonParser.parseString("{\"count\":\"16\"}").getAsJsonObject()));
        assertEquals(4, GuideRules.target(JsonParser.parseString(
                "{\"item\":{\"id\":\"minecraft:stone\",\"count\":\"4\"}}").getAsJsonObject()));
        assertEquals(7, GuideRules.target(JsonParser.parseString("{\"count\":\"lots\",\"amount\":\"7\"}").getAsJsonObject()),
                "an unparseable string is no count, so the next key is read");
        assertEquals(1, GuideRules.target(JsonParser.parseString("{\"count\":\"lots\"}").getAsJsonObject()));
        assertEquals(16, GuideRules.target(JsonParser.parseString("{\"count\":16}").getAsJsonObject()));
    }
}
