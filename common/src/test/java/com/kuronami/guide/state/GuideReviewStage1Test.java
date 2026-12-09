package com.kuronami.guide.state;

import com.google.gson.JsonObject;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regressions from the stage-1 independent review (REVIEW_STAGE1.md). */
class GuideReviewStage1Test {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world");
    private static final GuideState.Actor BOB = new GuideState.Actor("bob", "team1", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000, 100);
    private static final Random LOW = new Random() {
        @Override public long nextLong(long bound) { return 0; }
    };

    private static GuideData data(String values, String chapters) {
        return GuideDataReader.read("test", Map.of("books/main.json", "{\"values\":" + values + "}"),
                Map.of("chapters/p1.json", "{\"book\":\"test:main\"," + chapters + "}"));
    }

    private static String key(String id) {
        return "test:p1/" + id;
    }

    @Test
    void respecDropsTakenStagesAndReturnsThePoints() {
        GuideData data = data("""
                {"test:skill": {"owner": "team", "start": 3, "per_level": 100, "spent_limit": 10,
                           "respec": {"cost": 1}},
                 "test:other": {"owner": "team", "per_level": 100}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "cost": [{"type": "value", "value": "test:skill", "amount": 3}],
                  "rewards": [{"type": "value", "value": "test:other", "amount": 2}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(3, state.spent(ALICE, "test:skill", GuideState.Scope.TEAM));
        assertEquals(2, state.bonus(ALICE, "test:other", GuideState.Scope.TEAM));
        assertEquals(1, rules.doneStages(data.item(item), state, ALICE, NOW));

        assertTrue(ops.respec(state, ALICE, item, "test:skill", true));
        assertEquals(0, rules.doneStages(data.item(item), state, ALICE, NOW));
        assertEquals(0, state.bonus(ALICE, "test:other", GuideState.Scope.TEAM));
        assertEquals(1, state.spent(ALICE, "test:skill", GuideState.Scope.TEAM), "the fee stays spent");
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, NOW, item).state());
    }

    @Test
    void resetItemClearsTheStageAndItsRewardMarks() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "toast", "message": "x"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        state.claimReward(ALICE, item, rules.itemScope(data.item(item)), item + "#0");
        assertTrue(ops.resetItem(state, ALICE, item));
        assertNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));
        assertTrue(state.rewardMarks(ALICE, item, GuideState.Scope.PLAYER).isEmpty());
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, NOW, item).state());
    }

    @Test
    void resetOnDeathOnlyErasesValuesThatAskForIt() {
        GuideData data = data("""
                {"test:mortal": {"owner": "team", "per_level": 100, "reset_on_death": true},
                 "test:lasting": {"owner": "team", "per_level": 100}}
                """, "\"items\": {}");
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();

        ops.addExperience(state, ALICE, "test:mortal", 100);
        ops.addExperience(state, ALICE, "test:lasting", 100);
        assertTrue(ops.resetOnDeath(state, ALICE, "test:mortal"));
        assertFalse(ops.resetOnDeath(state, ALICE, "test:lasting"));
        assertEquals(0, state.level(ALICE, "test:mortal", GuideState.Scope.TEAM));
        assertEquals(1, state.level(ALICE, "test:lasting", GuideState.Scope.TEAM));
    }

    @Test
    void scheduledRoundUsesTheWorldDayNotTheServerTick() {
        GuideData data = data("{}", """
                "items": {"daily": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset": "daily"}}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("daily");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, new GuideState.Time(0, 1000, 25 * 24000L), item, LOW);
        assertEquals(26L, state.resetAt(ALICE, item, GuideState.Scope.TEAM, 0));
        assertFalse(ops.sweepResets(state, 25));
        assertTrue(ops.sweepResets(state, 26));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, NOW, item).state());
    }

    @Test
    void aFinishedItemWithAnUnclaimedRewardShowsClaimThenDone() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "toast", "message": "x"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, NOW, item).state());
        ops.claimReward(state, ALICE, item, 0, 0);
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, NOW, item).state());
    }

    @Test
    void aRepeatedStagePaysTheSecondRoundAndStopsAtMax() {
        GuideData data = data("{\"v\": {\"owner\": \"team\", \"start\": 0}}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset_after": 0, "max": 2},
                  "rewards": [{"type": "value", "value": "test:v", "amount": 1}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        GuideState.Time next = new GuideState.Time(NOW.gameTick() + 1, NOW.realTimeMillis(), NOW.dayTime());
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(1.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 0));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, NOW, item).state(),
                "a value-only stage has no claim click, so its completion starts the next round");
        assertEquals(1, state.repeats(ALICE, item, GuideState.Scope.TEAM));
        assertFalse(ops.repeatAfterClaim(state, ALICE, item, 0, next, 5),
                "the claim click must not start a second round for the same completion");
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        GuideState.Time third = new GuideState.Time(next.gameTick() + 1, next.realTimeMillis(), next.dayTime());
        ops.completeStage(state, ALICE, third, item, LOW);
        assertEquals(2.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 0));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, third, item).state());
        assertNotNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0), "the last round stays done");
        assertFalse(ops.repeatAfterClaim(state, ALICE, item, 0, third, 5), "max stops further rounds");
    }

    @Test
    void aStageWithNoRepeatableWorkAndNoCooldownStaysDone() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [{"lifetime": {"reset_after": 0}}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(0, state.repeats(ALICE, item, GuideState.Scope.TEAM));
        assertNotNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, NOW, item).state());
    }

    @Test
    void aBlockedValueRewardWaitsAndPaysAfterTheBlockLifts() {
        GuideData data = data("{\"v\": {\"owner\": \"team\", \"start\": 0}}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "value", "value": "test:v", "amount": 2}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");
        JsonObject reward = data.item(item).stages().get(0).rewards().get(0);
        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, true);

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(0.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 0));
        assertEquals(1, state.pendingReward(ALICE, item, GuideState.Scope.PLAYER, item + "#0#0"));
        assertFalse(state.rewardClaimed(ALICE, item, GuideState.Scope.PLAYER, item + "#0#0"),
                "an unpaid reward keeps its claim button");

        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, false);
        assertTrue(ops.payPendingReward(state, ALICE, item, reward, LOW, NOW, 0, 0));
        assertEquals(0, state.pendingReward(ALICE, item, GuideState.Scope.PLAYER, item + "#0#0"));
        assertEquals(2.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 0));
    }

    @Test
    void aValueRewardNeedsItsOwnConditionToPass() {
        GuideData data = data("""
                {"test:v": {"owner": "team", "start": 0}, "test:gate": {"owner": "team", "start": 0}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "value", "value": "test:v", "amount": 1,
                    "conditions": [{"type": "value", "value": "test:gate", "min": 1}]}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");
        JsonObject reward = data.item(item).stages().get(0).rewards().get(0);

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(0.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 0));
        assertEquals(1, state.pendingReward(ALICE, item, GuideState.Scope.PLAYER, item + "#0#0"));
        ops.addValue(state, ALICE, "test:gate", 1);
        assertTrue(ops.payPendingReward(state, ALICE, item, reward, LOW, NOW, 0, 0));
        assertEquals(1.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 0));
    }

    @Test
    void personalRewardsArePerMemberWhileTeamRewardsAreOnce() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "item", "team": false}, {"type": "item", "team": true}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        Item item = data.item(key("node"));
        JsonObject personal = item.stages().get(0).rewards().get(0);
        JsonObject teamWide = item.stages().get(0).rewards().get(1);

        assertEquals(GuideState.Scope.PLAYER, rules.rewardScope(item, personal));
        assertEquals(GuideState.Scope.TEAM, rules.rewardScope(item, teamWide));
        state.claimReward(ALICE, item.key(), GuideState.Scope.PLAYER, item.key() + "#0");
        assertFalse(state.rewardClaimed(BOB, item.key(), GuideState.Scope.PLAYER, item.key() + "#0"));
        state.claimReward(ALICE, item.key(), GuideState.Scope.TEAM, item.key() + "#1");
        assertTrue(state.rewardClaimed(BOB, item.key(), GuideState.Scope.TEAM, item.key() + "#1"));
    }

    @Test
    void spentPointsGateReadsPointsAlreadySpent() {
        GuideData data = data("{}", """
                "points": {"pool": "test:skill", "per_level": 100},
                "items": {"node": {"requires": {"spent_points": 2}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        String item = key("node");

        assertFalse(rules.evaluate(data.item(item).stages().get(0).opens(), state, ALICE, NOW));
        state.setLevelAndExperience(ALICE, "test:skill", GuideState.Scope.TEAM, 2, 0);
        state.addSpent(ALICE, "test:skill", GuideState.Scope.TEAM, 2);
        assertTrue(rules.evaluate(data.item(item).stages().get(0).opens(), state, ALICE, NOW));
    }

    @Test
    void unknownAndBrokenChildrenCannotOpenANotGate() {
        GuideRules rules = new GuideRules(data("{}", "\"items\": {}"), Set.of());
        GuideState state = new GuideState();
        Condition unknown = Condition.of(JsonParser.parseString("{\"type\":\"else:thing\"}"));
        assertFalse(rules.evaluate(Condition.all(List.of(unknown), null), state, ALICE, NOW));
        assertFalse(rules.evaluate(new Condition(Condition.Op.NOT, List.of(unknown), null, null, unknown.raw()),
                state, ALICE, NOW));

        Condition broken = Condition.of(JsonParser.parseString("{\"all\":[3]}"));
        assertTrue(Condition.isInvalid(broken.children().get(0)));
        assertFalse(rules.evaluate(broken, state, ALICE, NOW));
        assertFalse(rules.evaluate(new Condition(Condition.Op.NOT, broken.children(), null, null, broken.raw()),
                state, ALICE, NOW));

        Condition badMin = Condition.of(JsonParser.parseString(
                "{\"type\":\"item_stage\",\"item\":\"test:p1/a\",\"min\":\"x\"}"));
        assertFalse(rules.evaluate(badMin, state, ALICE, NOW));
    }

    @Test
    void anyWithMinZeroStillNeedsOneChild() {
        GuideRules rules = new GuideRules(data("{}", "\"items\": {}"), Set.of());
        GuideState state = new GuideState();
        Condition no = Condition.value("missing", 1.0, null);
        assertFalse(rules.evaluate(Condition.any(List.of(no), 0), state, ALICE, NOW));
    }

    @Test
    void duplicateValueCostsAreAddedBeforePayment() {
        GuideData data = data("{\"v\": {\"owner\": \"team\", \"start\": 2}}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "cost": [{"type": "value", "value": "test:v", "amount": 1},
                           {"type": "value", "value": "test:v", "amount": 1}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        assertEquals(2L, rules.costAmounts(data.item(item).stages().get(0)).get("test:v"));
        assertTrue(rules.costAffordable(data.item(item).stages().get(0), state, ALICE));
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(0.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 2));
    }

    @Test
    void skippedTasksNeitherCountNorHoldTheNextTask() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [{"tasks": [
                  {"type": "some_mod:unknown", "imported_unmapped": true},
                  {"type": "checkmark"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        Item item = data.item(key("node"));
        state.setTask(ALICE, item.key(), GuideState.Scope.TEAM, 0, 1, 1);

        assertTrue(rules.tasksDone(item, item.stages().get(0), state, ALICE));
        assertFalse(rules.taskOpen(state, ALICE, item, 0, 0));
        assertTrue(rules.taskOpen(state, ALICE, item, 0, 1));
    }

    @Test
    void aDetectorCannotCompleteAnItemWhoseGateIsClosed() {
        GuideData data = data("{\"gate\": {\"owner\": \"team\", \"start\": 0}}", """
                "items": {"locked": {"stages": [{"opens": {"type": "value",
                  "value": "test:gate", "min": 1}, "tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("locked");

        assertFalse(ops.detectAllowed(state, ALICE, item, NOW));
        ops.addValue(state, ALICE, "test:gate", 1);
        assertTrue(ops.detectAllowed(state, ALICE, item, NOW));
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        assertTrue(ops.detectAllowed(state, ALICE, item, NOW));
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertFalse(ops.detectAllowed(state, ALICE, item, NOW));
    }

    @Test
    void sameNamedValuesInDifferentNamespacesDoNotShareAPool() {
        String chapter = "{\"book\":\"main\",\"points\":{\"pool\":\"shared\",\"per_level\":100},\"items\":{}}";
        com.kuronami.guide.data.GuideData left = GuideDataReader.read("left",
                Map.of("books/main.json", "{}"), Map.of("chapters/p1.json", chapter));
        com.kuronami.guide.data.GuideData right = GuideDataReader.read("right",
                Map.of("books/main.json", "{}"), Map.of("chapters/p1.json", chapter));

        assertTrue(left.books().get("left:main").values().containsKey("left:shared"));
        assertTrue(right.books().get("right:main").values().containsKey("right:shared"));
        assertFalse(left.books().get("left:main").values().containsKey("right:shared"));
        assertEquals("left:shared", left.books().get("left:main").values().get("left:shared").name());
    }

    @Test
    void thePayloadSendsTheSkillXpAndTheRespecAnswer() {
        GuideData data = data("{\"skill\": {\"owner\": \"team\", \"per_level\": 100}}", """
                "points": {"pool": "test:skill", "per_level": 100},
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        state.setLevelAndExperience(ALICE, "test:skill", GuideState.Scope.TEAM, 2, 35);

        JsonObject payload = GuideViewPayload.build(state, rules, ALICE, NOW, null);
        assertEquals(35.0, payload.getAsJsonObject("xp").get("@pool:test:skill").getAsDouble());
        assertNotNull(payload.getAsJsonObject("can_respec").get("test:p1"));
        assertFalse(payload.getAsJsonObject("can_respec").get("test:p1").getAsBoolean());
    }
}
