package com.kuronami.guide.state;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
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

/** The second pass of REVIEW_STAGE1.md: v2 must give v1's answers for claims, repeats, resets and debts. */
class GuideReviewStage1R2Test {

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

    private static GuideState.Time tick(long n) {
        return new GuideState.Time(n, 1000 + n, n);
    }

    @Test
    void aManualRewardStageRepeatsOnlyAfterItsClaim() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset_after": 0, "max": 2},
                  "rewards": [{"type": "toast", "message": "x"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        assertEquals(1, ops.completeStage(state, ALICE, NOW, item, LOW).size());
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, NOW, item).state());
        assertEquals(0, state.repeats(ALICE, item, GuideState.Scope.TEAM),
                "completion alone does not start the next round");
        assertNotNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));

        // the claim click comes before the round can start over
        ops.claimReward(state, ALICE, item, 0, 0);
        assertTrue(ops.finishClaim(state, ALICE, item, 0, tick(101), 5));
        assertEquals(1, state.repeats(ALICE, item, GuideState.Scope.TEAM));
        assertNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, tick(101), item).state());
    }

    @Test
    void theSecondDailyRoundCanBeClaimedAgain() {
        GuideData data = data("{}", """
                "items": {"daily": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset": "daily", "max": 3},
                  "rewards": [{"type": "toast", "message": "x"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("daily");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        // the first round must really be taken, or the test never exercises the second round's claim
        ops.claimReward(state, ALICE, item, 0, 0);
        assertTrue(ops.rewardClaimed(state, ALICE, item, 0, 0), "the first round's mark was written");
        assertTrue(ops.finishClaim(state, ALICE, item, 0, NOW, 0));
        assertEquals(1L, state.resetAt(ALICE, item, GuideState.Scope.TEAM, 0));
        assertTrue(ops.sweepResets(state, 1));
        assertFalse(ops.rewardClaimed(state, ALICE, item, 0, 0), "the sweep drops the old round's marks");
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, tick(24000), item).state());

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, tick(24000), item, LOW);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, tick(24000), item).state(),
                "the second round has its own claim mark");
        assertFalse(ops.rewardClaimed(state, ALICE, item, 0, 0),
                "the second round's receipt is only written by its own claim");
        ops.claimReward(state, ALICE, item, 0, 0);
        assertTrue(ops.finishClaim(state, ALICE, item, 0, tick(24001), 1));
        assertEquals(2, state.completions(ALICE, item, GuideState.Scope.TEAM));
        assertEquals(2L, state.resetAt(ALICE, item, GuideState.Scope.TEAM, 0));
    }

    @Test
    void aResetAfterZeroStageWithoutWorkNeverCompletesTwice() {
        GuideData data = data("{}", """
                "items": {"idle": {"stages": [{"lifetime": {"reset_after": 0}}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("idle");

        for (int i = 0; i < 12; i++) {
            assertTrue(ops.completeStage(state, ALICE, tick(100 + i), item, LOW).isEmpty());
        }
        assertEquals(1, state.completions(ALICE, item, GuideState.Scope.TEAM));
        assertNotNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));
        assertFalse(rules.stageExpired(data.item(item), data.item(item).stages().get(0), state, ALICE, tick(200)));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, tick(200), item).state());
    }

    @Test
    void respecKeepsOneOffRecordsAndAnAdminRespecIgnoresTheFee() {
        GuideData data = data("""
                {"test:skill": {"owner": "team", "start": 3, "per_level": 100, "spent_limit": 10,
                  "respec": {"cost": 2}}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "cost": [{"type": "value", "value": "test:skill", "amount": 3}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        ops.markPaidReward(state, ALICE, item, 0, 0);
        assertEquals(3, state.spent(ALICE, "test:skill", GuideState.Scope.TEAM));

        assertTrue(ops.respec(state, ALICE, item, "test:skill", true));
        assertEquals(2, state.spent(ALICE, "test:skill", GuideState.Scope.TEAM), "only the fee stays spent");
        assertTrue(ops.rewardPaid(state, ALICE, item, 0, 0), "a one-off record survives a respec");

        GuideData free = data("""
                {"test:skill": {"owner": "team", "per_level": 100, "respec": {"cost": 5}}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideOps noFee = new GuideOps(free);
        GuideState other = new GuideState();
        noFee.advanceTask(other, ALICE, key("node"), 0, 0, 1);
        noFee.completeStage(other, ALICE, NOW, key("node"), LOW);
        assertEquals(GuideOps.RespecRefusal.ALLOWED,
                noFee.respecPlan(other, ALICE, key("node"), "test:skill", false).refusal());
        assertEquals(GuideOps.RespecRefusal.NOT_ENOUGH_POINTS,
                noFee.respecPlan(other, ALICE, key("node"), "test:skill", true).refusal());
    }

    @Test
    void aRequirementOfPointsRefusesCompletionUntilPointsAreThere() {
        GuideData data = data("{\"test:skill\": {\"owner\": \"team\", \"per_level\": 100}}", """
                "points": {"pool": "test:skill", "per_level": 100},
                "items": {"node": {"requires": {"points": 3},
                  "stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        assertTrue(ops.completePlayerStage(state, ALICE, NOW, item, LOW).isEmpty());
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, NOW, item).state());
        assertFalse(rules.reachablePointsMet(data.item(item).stages().get(0).opens(), state, ALICE, NOW));

        ops.addValue(state, ALICE, "test:skill", 3);
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completePlayerStage(state, ALICE, tick(101), item, LOW);
        assertEquals(1, state.completions(ALICE, item, GuideState.Scope.TEAM));
    }

    @Test
    void resettingAnItemReturnsItsSpentCost() {
        GuideData data = data("{\"v\": {\"owner\": \"team\", \"start\": 5, \"per_level\": 100, \"spent_limit\": 10}}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "cost": [{"type": "value", "value": "test:v", "amount": 3}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(3, state.spent(ALICE, "test:v", GuideState.Scope.TEAM));
        assertTrue(ops.resetItem(state, ALICE, item));
        assertEquals(0, state.spent(ALICE, "test:v", GuideState.Scope.TEAM));
        assertNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));
        assertEquals(0, state.completions(ALICE, item, GuideState.Scope.TEAM));
    }

    @Test
    void aPersonalValueRewardIsPaidToEachMember() {
        GuideData data = data("{\"v\": {\"owner\": \"player\", \"start\": 0}}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "value", "value": "test:v", "amount": 1}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("node");
        JsonObject reward = data.item(item).stages().get(0).rewards().get(0);

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(1.0, state.value(ALICE, "test:v", GuideState.Scope.PLAYER, 0));
        assertTrue(ops.payRewardToMembers(state, List.of(BOB), item, reward, LOW, NOW, 0, 0));
        assertEquals(1.0, state.value(BOB, "test:v", GuideState.Scope.PLAYER, 0),
                "the other member gets their own copy");
    }

    @Test
    void aBlockedClaimIsOwedOnceAndPaidAfterTheBlockLifts() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "item", "team": false}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");
        String debt = GuideOps.rewardKey(item, 0, 0);

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, NOW, item).state());
        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, true);

        // the claim button is pressed twice while the reward is blocked: one debt, not two
        assertTrue(ops.claimables(state, ALICE, NOW, item, 0, null, r -> true).isEmpty());
        assertTrue(ops.claimables(state, ALICE, NOW, item, 0, null, r -> true).isEmpty());
        assertEquals(1, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));
        assertEquals(1, ops.claimableLeft(state, ALICE, item, 0));
        assertFalse(ops.finishClaim(state, ALICE, item, 0, NOW, 1), "an unpaid claim keeps the button");
        assertEquals(0, state.repeats(ALICE, item, GuideState.Scope.TEAM));

        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, false);
        List<GuideOps.PayOut> payouts = ops.claimables(state, ALICE, NOW, item, 0, null, r -> true);
        assertEquals(1, payouts.size());
        ops.settle(state, ALICE, payouts.get(0), true);
        assertEquals(0, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));
        assertTrue(ops.rewardClaimed(state, ALICE, item, 0, 0));
        assertTrue(ops.finishClaim(state, ALICE, item, 0, NOW, 1));
        assertTrue(ops.nodeClaimed(state, ALICE, item, item));
    }

    @Test
    void aMaxOnlyLifetimeRepeatsOnceAndStopsWithoutAReset() {
        GuideData data = data("{\"v\": {\"owner\": \"team\", \"start\": 0}}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"max": 2},
                  "rewards": [{"type": "value", "value": "test:v", "amount": 1}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(1.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 0));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, NOW, item).state(),
                "a missing reset_after repeats at once instead of crashing");
        assertEquals(1, state.repeats(ALICE, item, GuideState.Scope.TEAM));

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, tick(101), item, LOW);
        assertEquals(2.0, state.value(ALICE, "test:v", GuideState.Scope.TEAM, 0));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, tick(101), item).state());
        assertEquals(1, state.repeats(ALICE, item, GuideState.Scope.TEAM), "max stops at two rounds");
        assertFalse(ops.repeatAfterClaim(state, ALICE, item, 0, tick(102), 5));
    }

    @Test
    void aSecondStagesExternalRewardIsOwedWhenItCannotBePaid() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [
                  {"tasks": [{"type": "checkmark"}]},
                  {"tasks": [{"type": "checkmark"}], "rewards": [{"type": "item", "team": false}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");
        String debt = GuideOps.rewardKey(item, 1, 0);

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        assertTrue(ops.completeStage(state, ALICE, NOW, item, LOW).isEmpty());
        ops.advanceTask(state, ALICE, item, 1, 0, 1);
        assertEquals(1, ops.completeStage(state, ALICE, tick(101), item, LOW).size());
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, tick(101), item).state());
        assertEquals(1, ops.claimedStage(state, ALICE, item, tick(101)));

        // the game side cannot hand the reward out: the click leaves one debt and the button stays
        assertTrue(ops.claimables(state, ALICE, tick(101), item, 1, null, r -> false).isEmpty());
        assertEquals(1, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));
        assertFalse(ops.rewardClaimed(state, ALICE, item, 1, 0));
        assertFalse(ops.finishClaim(state, ALICE, item, 1, tick(101), 1));

        List<GuideOps.PayOut> ready = ops.claimables(state, ALICE, tick(102), item, 1, null, r -> true);
        assertEquals(1, ready.size());
        ops.settle(state, ALICE, ready.get(0), true);
        assertEquals(0, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));
        assertTrue(ops.finishClaim(state, ALICE, item, 1, tick(102), 1));
        assertTrue(ops.nodeClaimed(state, ALICE, item, item));
    }

    @Test
    void anUnpaidPersonalValueRewardStaysOwedToItsMember() {
        GuideData data = data("{\"v\": {\"owner\": \"player\", \"start\": 0}}", """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "value", "value": "test:v", "amount": 1}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("node");
        JsonObject reward = data.item(item).stages().get(0).rewards().get(0);
        String debt = GuideOps.rewardKey(item, 0, 0);

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, LOW);
        assertEquals(1.0, state.value(ALICE, "test:v", GuideState.Scope.PLAYER, 0),
                "the completing member is paid by the completion itself");

        // the other member's own gate refuses its share twice: the debt is recorded once
        assertFalse(ops.payRewardToMembers(state, List.of(BOB), item, reward, LOW, NOW, 0, 0, m -> r -> false));
        assertFalse(ops.payRewardToMembers(state, List.of(BOB), item, reward, LOW, NOW, 0, 0, m -> r -> false));
        assertEquals(0.0, state.value(BOB, "test:v", GuideState.Scope.PLAYER, 0));
        assertEquals(1, ops.pendingReward(state, BOB, item, GuideState.Scope.PLAYER, debt));

        assertTrue(ops.payRewardToMembers(state, List.of(BOB), item, reward, LOW, NOW, 0, 0));
        assertEquals(1.0, state.value(BOB, "test:v", GuideState.Scope.PLAYER, 0),
                "the lifted gate pays the held share once");
        assertEquals(0, ops.pendingReward(state, BOB, item, GuideState.Scope.PLAYER, debt));
    }

    @Test
    void readingAnUnknownItemNeverWritesAnEmptyRecord() {
        GuideState state = new GuideState();
        assertNull(state.peekProgress(ALICE, key("missing"), GuideState.Scope.TEAM));
        assertTrue(state.itemProgresses(ALICE, GuideState.Scope.TEAM).isEmpty());
        assertTrue(state.toJson().getAsJsonObject("buckets").entrySet().isEmpty());

        state.task(ALICE, key("missing"), GuideState.Scope.TEAM, 0, 0);
        state.stageTime(ALICE, key("missing"), GuideState.Scope.TEAM, 0);
        state.level(ALICE, "test:v", GuideState.Scope.TEAM);
        assertTrue(state.toJson().getAsJsonObject("buckets").entrySet().isEmpty(),
                "a read must not create a record the save then writes");
    }

    @Test
    void claimMarksBelongToTheirStage() {
        GuideData data = data("{}", """
                "items": {"node": {"stages": [
                  {"tasks": [{"type": "checkmark"}], "rewards": [{"type": "toast", "message": "a"}]},
                  {"tasks": [{"type": "checkmark"}], "rewards": [{"type": "toast", "message": "b"}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("node");

        ops.claimReward(state, ALICE, item, 0, 0);
        assertFalse(ops.rewardClaimed(state, ALICE, item, 1, 0), "stage 1 has not been claimed");
        assertTrue(ops.rewardClaimed(state, ALICE, item, 0, 0));
        // this is the mark claimReward actually writes, so the assert can fail when the shape changes
        assertTrue(state.rewardClaimed(ALICE, item, GuideState.Scope.PLAYER, item + "#0#0"));
    }
}
