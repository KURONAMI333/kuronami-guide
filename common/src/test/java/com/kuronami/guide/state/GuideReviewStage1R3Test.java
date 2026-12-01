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

/** The third pass of REVIEW_STAGE1.md: a stage's receipt is finished before its next round starts. */
class GuideReviewStage1R3Test {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000, 100);
    private static final Random RANDOM = new Random(1);

    private static GuideData data(String chapters) {
        return GuideDataReader.read("test", Map.of("books/main.json", "{\"values\":{}}"),
                Map.of("chapters/p1.json", "{\"book\":\"test:main\"," + chapters + "}"));
    }

    private static String key(String id) {
        return "test:p1/" + id;
    }

    private static GuideState.Time tick(long n) {
        return new GuideState.Time(n, 1000 + n, n);
    }

    @Test
    void aBlockedTeamRewardIsOwedOnceInTheTeamBucketAndPaidAfterTheBlockLifts() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "item", "team": true}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");
        String debt = GuideOps.rewardKey(item, 0, 0);

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, NOW, item).state());
        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, true);

        // the claim button is pressed twice while the shared reward is blocked: one debt, in the team's bucket
        assertTrue(ops.claimables(state, ALICE, NOW, item, 0, null, r -> true).isEmpty());
        assertTrue(ops.claimables(state, ALICE, NOW, item, 0, null, r -> true).isEmpty());
        assertEquals(1, ops.pendingReward(state, ALICE, item, GuideState.Scope.TEAM, debt));
        assertEquals(0, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));
        assertFalse(ops.finishClaim(state, ALICE, item, 0, NOW, 1), "an unpaid shared reward keeps the claim");

        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, false);
        List<GuideOps.PayOut> ready = ops.claimables(state, ALICE, tick(101), item, 0, null, r -> true);
        assertEquals(1, ready.size());
        assertEquals(GuideState.Scope.TEAM, ready.get(0).scope());
        ops.settle(state, ALICE, ready.get(0), true);
        assertEquals(0, ops.pendingReward(state, ALICE, item, GuideState.Scope.TEAM, debt));
        assertTrue(ops.rewardClaimed(state, ALICE, item, 0, 0));
        assertTrue(ops.claimables(state, ALICE, tick(102), item, 0, null, r -> true).isEmpty(),
                "the lifted block pays the shared reward once");
    }

    @Test
    void aLaterStagesUnpaidRewardHoldsItsRoundUntilTheDebtIsPaid() {
        GuideData data = data("""
                "items": {"node": {"stages": [
                  {"tasks": [{"type": "checkmark"}]},
                  {"tasks": [{"type": "checkmark"}], "lifetime": {"reset_after": 0, "max": 3},
                   "rewards": [{"type": "item", "team": false}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");
        String debt = GuideOps.rewardKey(item, 1, 0);

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        assertTrue(ops.completeStage(state, ALICE, NOW, item, RANDOM).isEmpty());
        ops.advanceTask(state, ALICE, item, 1, 0, 1);

        // the same order ProgressService.completeGuide uses for a later stage: complete, hand out, then decide
        List<JsonObject> external = ops.completePlayerStage(state, ALICE, tick(101), item, RANDOM);
        assertEquals(1, external.size());
        int index = data.item(item).stages().get(1).rewards().indexOf(external.get(0));
        GuideOps.PayOut payout = new GuideOps.PayOut(item, 1, index, external.get(0),
                ops.rewardScope(item, external.get(0)));
        ops.settle(state, ALICE, payout, false);

        assertFalse(ops.repeatAfterClaim(state, ALICE, item, 1, tick(101), 1),
                "a stage still owing its reward does not start over");
        assertNotNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 1), "the claim is kept");
        assertEquals(0, state.repeats(ALICE, item, GuideState.Scope.TEAM));
        assertFalse(ops.nodeClaimed(state, ALICE, item, item));
        assertEquals(1, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));

        // the debt is paid on a later pass, and the finish that follows starts the round once
        List<GuideOps.PayOut> ready = ops.claimables(state, ALICE, tick(102), item, 1, null, r -> true);
        assertEquals(1, ready.size());
        ops.settle(state, ALICE, ready.get(0), true);
        int stage = ops.claimedStage(state, ALICE, item, tick(102));
        assertEquals(1, stage);
        assertTrue(ops.finishClaim(state, ALICE, item, stage, tick(102), 1));
        assertEquals(1, state.repeats(ALICE, item, GuideState.Scope.TEAM));
        assertNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 1));
        assertFalse(ops.nodeClaimed(state, ALICE, item, item), "the repeated stage is open again");
    }

    @Test
    void anEarlyStagesLifetimeStartsItsRoundWhenItsClaimFinishes() {
        GuideData data = data("""
                "items": {"node": {"stages": [
                  {"tasks": [{"type": "checkmark"}], "lifetime": {"reset_after": 0, "max": 3},
                   "rewards": [{"type": "toast", "message": "a"}]},
                  {"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        List<JsonObject> external = ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertEquals(1, external.size(), "the toast is handed to the game at completion");
        assertEquals(1, ops.claimableLeft(state, ALICE, item, 0), "the stage's reward waits for its click");
        assertEquals(0, state.repeats(ALICE, item, GuideState.Scope.TEAM),
                "the completion alone does not start the round");

        ops.claimReward(state, ALICE, item, 0, 0);
        assertTrue(ops.rewardClaimed(state, ALICE, item, 0, 0));
        assertTrue(ops.finishClaim(state, ALICE, item, 0, tick(101), 1));
        assertEquals(1, state.repeats(ALICE, item, GuideState.Scope.TEAM),
                "the claimed stage repeats although the second stage is still ahead");
        assertNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));
        assertFalse(ops.nodeClaimed(state, ALICE, item, item), "the item is not finished");
    }

    @Test
    void doneOnceLeavesNoRecordBehind() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("node");

        assertFalse(rules.doneOnce(data.item(item), state, ALICE));
        assertNull(state.peekProgress(ALICE, item, GuideState.Scope.TEAM), "a read creates no item record");
        assertTrue(state.toJson().getAsJsonObject("buckets").entrySet().isEmpty(),
                "a read creates no bucket either");

        // the same read must see a real completion, so the assertion above is not vacuous
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertTrue(rules.doneOnce(data.item(item), state, ALICE));
        assertNotNull(state.peekProgress(ALICE, item, GuideState.Scope.TEAM));
    }
}
