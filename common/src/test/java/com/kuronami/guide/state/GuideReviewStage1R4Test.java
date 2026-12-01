package com.kuronami.guide.state;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.questtree.client.GuideClientView;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The fourth pass of REVIEW_STAGE1.md: a shared item's reward marked {@code team:false} is taken by each member, so
 * one member's claim does not finish the item for the team.
 */
class GuideReviewStage1R4Test {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world");
    private static final GuideState.Actor BOB = new GuideState.Actor("bob", "team1", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000, 100);
    private static final Random RANDOM = new Random(1);

    private static GuideData data(String chapters) {
        return data("{}", chapters);
    }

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

    private static GuideState team() {
        GuideState state = new GuideState();
        state.setOwner("alice", "team1");
        state.setOwner("bob", "team1");
        return state;
    }

    @Test
    void aPerMemberRewardStaysClaimableForTheOtherMember() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "item", "team": false}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = team();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, BOB, NOW, item).state());

        // Alice takes her own reward, then the item's collected mark for herself only
        List<GuideOps.PayOut> alice = ops.claimables(state, ALICE, NOW, item, 0, null, r -> true);
        assertEquals(1, alice.size());
        ops.settle(state, ALICE, alice.get(0), true);
        assertTrue(ops.finishClaim(state, ALICE, item, 0, NOW, 0));
        assertTrue(ops.nodeClaimed(state, ALICE, item, item));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, NOW, item).state());

        assertFalse(ops.rewardClaimed(state, BOB, item, 0, 0), "Bob's receipt is his own");
        assertFalse(ops.nodeClaimed(state, BOB, item, item));
        assertEquals(GuideRules.State.CLAIM, rules.view(state, BOB, NOW, item).state(),
                "Alice's claim does not finish the item for Bob");
        List<GuideOps.PayOut> bob = ops.claimables(state, BOB, NOW, item, 0, null, r -> true);
        assertEquals(1, bob.size(), "Bob can take the same reward");
        assertEquals(GuideState.Scope.PLAYER, bob.get(0).scope());

        ops.settle(state, BOB, bob.get(0), true);
        assertTrue(ops.finishClaim(state, BOB, item, 0, NOW, 0));
        assertTrue(ops.nodeClaimed(state, BOB, item, item));
        assertEquals(GuideRules.State.DONE, rules.view(state, BOB, NOW, item).state());
    }

    @Test
    void aTeamRewardIsPaidOnceForTheTeam() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "item", "team": true}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = team();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        List<GuideOps.PayOut> ready = ops.claimables(state, ALICE, NOW, item, 0, null, r -> true);
        assertEquals(1, ready.size());
        assertEquals(GuideState.Scope.TEAM, ready.get(0).scope());
        ops.settle(state, ALICE, ready.get(0), true);

        assertTrue(ops.rewardClaimed(state, BOB, item, 0, 0), "the team's one receipt is seen by every member");
        assertTrue(ops.claimables(state, BOB, NOW, item, 0, null, r -> true).isEmpty(),
                "a team reward is not offered a second time");
    }

    @Test
    void theNextRoundIsClaimableByBothMembers() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset": "daily", "max": 5},
                  "rewards": [{"type": "item", "team": false}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = team();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        ops.claimReward(state, ALICE, item, 0, 0);
        ops.claimReward(state, BOB, item, 0, 0);
        assertTrue(ops.finishClaim(state, ALICE, item, 0, NOW, 0));
        assertTrue(ops.rewardClaimed(state, BOB, item, 0, 0), "the first round was really taken by both");

        // the day boundary starts the next round; Bob's receipt from the last round goes with it
        assertTrue(ops.sweepResets(state, 1));
        assertFalse(ops.rewardClaimed(state, ALICE, item, 0, 0));
        assertFalse(ops.rewardClaimed(state, BOB, item, 0, 0), "the other member's mark is cleared too");
        assertEquals(GuideRules.State.OPEN, rules.view(state, BOB, tick(24000), item).state());

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, tick(24000), item, RANDOM);
        assertEquals(1, ops.claimables(state, ALICE, tick(24000), item, 0, null, r -> true).size());
        assertEquals(1, ops.claimables(state, BOB, tick(24000), item, 0, null, r -> true).size(),
                "the second round is not blocked by a mark from the first");

        // a reset without a repeat clears both members' marks the same way
        ops.claimReward(state, ALICE, item, 0, 0);
        ops.claimReward(state, BOB, item, 0, 0);
        state.resetStage(ALICE, item, GuideState.Scope.TEAM, 0);
        assertFalse(ops.rewardClaimed(state, BOB, item, 0, 0));
        assertNull(state.stageTime(BOB, item, GuideState.Scope.TEAM, 0));
    }

    @Test
    void anAdminResetStartsTheItemOver() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "item", "team": false}, {"type": "item", "team": false}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = team();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, NOW, item).state());
        state.setRepeats(ALICE, item, GuideState.Scope.TEAM, 2);
        ops.claimReward(state, ALICE, item, 0, 0);
        assertTrue(ops.rewardClaimed(state, ALICE, item, 0, 0));

        // the second reward cannot be handed out, so it waits as a debt
        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, true);
        assertTrue(ops.claimables(state, ALICE, NOW, item, 0, null, r -> true).isEmpty());
        String debt = GuideOps.rewardKey(item, 0, 1);
        assertEquals(1, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));

        assertTrue(ops.resetItem(state, ALICE, item));

        assertFalse(ops.rewardClaimed(state, ALICE, item, 0, 0), "the receipt is gone");
        assertEquals(0, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt), "the debt is gone");
        assertEquals(0, state.repeats(ALICE, item, GuideState.Scope.TEAM), "an admin reset starts the count over");
        assertNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, NOW, item).state());

        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, false);
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, tick(101), item, RANDOM);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, tick(101), item).state(),
                "the item can be started over");
    }

    @Test
    void anAdminResetLeavesAMemberItDidNotSelectAlone() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "toast", "message": "x"}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = team();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        ops.claimReward(state, ALICE, item, 0, 0);
        ops.claimReward(state, BOB, item, 0, 0);
        assertTrue(ops.rewardClaimed(state, BOB, item, 0, 0), "both members held a receipt");

        // the command resets one selected member at a time, like v1's each: the others keep their own marks
        assertTrue(ops.resetItem(state, ALICE, item));
        assertFalse(ops.rewardClaimed(state, ALICE, item, 0, 0));
        assertTrue(ops.rewardClaimed(state, BOB, item, 0, 0), "Bob was not selected, so his receipt stays");
        assertNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0), "the shared stage time goes with the first call");

        assertTrue(ops.resetItem(state, BOB, item));
        assertFalse(ops.rewardClaimed(state, BOB, item, 0, 0));
    }

    @Test
    void aRespecKeepsTheRoundCount() {
        GuideData data = data("""
                {"test:skill": {"owner": "team", "start": 3, "per_level": 100, "spent_limit": 10,
                  "respec": {"cost": 2}}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "cost": [{"type": "value", "value": "test:skill", "amount": 3}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = team();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        state.setRepeats(ALICE, item, GuideState.Scope.TEAM, 2);

        assertTrue(ops.respec(state, ALICE, item, "test:skill", false));
        assertEquals(2, state.repeats(ALICE, item, GuideState.Scope.TEAM),
                "a respec gives the stages back but keeps the round count");
        assertNull(state.stageTime(ALICE, item, GuideState.Scope.TEAM, 0));
    }

    @Test
    void aClaimMarkCarriesItsStageOnlyForAV2Item() {
        GuideClaimMark.Parsed v1 = GuideClaimMark.parse(GuideClaimMark.v1("test:p1/node", 2));
        assertEquals("test:p1/node", v1.itemKey());
        assertEquals(0, v1.stage(), "a v1 node has no stage");
        assertEquals(2, v1.index());
        assertFalse(v1.v2());

        GuideClaimMark.Parsed v2 = GuideClaimMark.parse(GuideClaimMark.v2("test:p1/node", 1, 0));
        assertEquals("test:p1/node", v2.itemKey());
        assertEquals(1, v2.stage());
        assertEquals(0, v2.index());
        assertTrue(v2.v2());
    }

    @Test
    void aMarkThatIsNeitherShapeIsIgnored() {
        for (String mark : new String[] {null, "", "test:p1/node", "#2", "test:p1/node#x",
                "test:p1/node#1#y", "test:p1/node##2", "test:p1/node#1#"}) {
            assertNull(GuideClaimMark.parse(mark), "mark: " + mark);
        }
    }

    @Test
    void eachScreenReadsOnlyItsOwnShape() {
        String item = "test:p1/node";
        Set<String> marks = Set.of(GuideClaimMark.v2(item, 0, 1), GuideClaimMark.v1(item, 3));
        assertTrue(GuideClaimMark.claimed(marks, item, 1, true), "a v2 item reads item#stage#index");
        assertFalse(GuideClaimMark.claimed(marks, item, 0, true), "index 0 was not taken");
        assertTrue(GuideClaimMark.claimed(marks, item, 3, false), "a v1 node still reads node#index");
        assertFalse(GuideClaimMark.claimed(marks, item, 1, false), "a v1 node does not read a v2 mark's index");
    }

    @Test
    void theClientKnowsWhichKeysAreV2Items() {
        JsonObject packet = JsonParser.parseString("""
                {"views": {"test:p1/node": {"stage": 1, "state": "OPEN"}}}
                """).getAsJsonObject();
        GuideClientView view = GuideClientView.read(packet);
        assertEquals(1, view.guideStage("test:p1/node"), "the views map names every v2 item and its current stage");
        assertEquals(-1, view.guideStage("test:p1/other"), "a v1 node is not in the views map");
    }

    /** 中5: two rewards of one stage with the same content keep their own position, so their receipt cannot collide. */
    @Test
    void identicalRewardsOfOneStageKeepTheirOwnPosition() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "toast", "message": "same"},
                              {"type": "toast", "message": "same"}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("node");

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        List<GuideOps.PayOut> external = ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertEquals(2, external.size());
        assertEquals(0, external.get(0).index(), "the first reward is paid at its own position");
        assertEquals(1, external.get(1).index(), "the second keeps position 1 although its content is the same");
        assertNotEquals(external.get(0).key(), external.get(1).key());

        ops.settle(state, ALICE, external.get(0), true);
        ops.settle(state, ALICE, external.get(1), false);
        assertTrue(ops.rewardClaimed(state, ALICE, item, 0, 0));
        assertFalse(ops.rewardClaimed(state, ALICE, item, 0, 1), "the paid reward's receipt is not the other's");
        assertEquals(0, ops.pendingReward(state, ALICE, item, external.get(0).scope(), external.get(0).key()));
        assertEquals(1, ops.pendingReward(state, ALICE, item, external.get(1).scope(), external.get(1).key()),
                "the reward that could not be handed out keeps its own debt");
    }

    /** 中6: a held-back reward is owed once per round, and a debt of two rounds pays twice. */
    @Test
    void aHeldBackRewardIsOwedOncePerRound() {
        GuideData data = data("""
                {"insight": {"owner": "team", "start": 0}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset_after": 0},
                  "rewards": [{"type": "value", "value": "insight", "amount": 1}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("node");
        String debt = GuideOps.pendingKey(item, 0, 0);

        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, true);
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertEquals(1, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));
        assertEquals(1, state.repeats(ALICE, item, GuideState.Scope.TEAM), "the stage started its next round");

        // the same round pressed again is the same debt
        GuideOps.PayOut blocked = new GuideOps.PayOut(item, 0, 0,
                data.item(item).stages().get(0).rewards().get(0), GuideState.Scope.PLAYER);
        ops.defer(state, ALICE, blocked);
        assertEquals(1, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt),
                "a second block in one round never stacks the debt");

        // the next round is held back while the first debt is still unpaid
        ops.completeStage(state, ALICE, tick(101), item, RANDOM);
        assertEquals(2, state.repeats(ALICE, item, GuideState.Scope.TEAM));
        assertEquals(2, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt),
                "the second round's reward is kept although the first is still owed");

        // a save from before the round record reads the same key and the same debt
        String saved = state.toJson().toString();
        String older = saved.replaceAll(",\"pending_rounds\":\\[[^\\]]*\\]", "");
        assertFalse(older.contains("pending_rounds"), "the older save has no round record");
        GuideState loaded = GuideState.fromJson(JsonParser.parseString(older).getAsJsonObject());
        assertEquals(2, loaded.pendingReward(ALICE, item, GuideState.Scope.PLAYER, debt));
        assertEquals(debt, GuideOps.pendingKey(item, 0, 0), "the debt key carries no round, so an older save keeps it");
        loaded.deferPendingReward(ALICE, item, GuideState.Scope.PLAYER, debt);
        assertEquals(2, loaded.pendingReward(ALICE, item, GuideState.Scope.PLAYER, debt),
                "an older save's debt counts as owed in its round, so it is not owed twice");

        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, false);
        List<GuideOps.PayOut> ready = ops.pendingPayables(state, ALICE, tick(102), false, rw -> true);
        assertEquals(2, ready.size(), "one pay-out for each round that was held back");
        for (GuideOps.PayOut one : ready) {
            assertTrue(ops.payPendingReward(state, ALICE, one.itemKey(), one.reward(), RANDOM, tick(102),
                    one.stage(), one.index()));
        }
        assertEquals(2, ops.addValue(state, ALICE, "insight", 0), "both rounds are paid");
        assertEquals(0, ops.pendingReward(state, ALICE, item, GuideState.Scope.PLAYER, debt));
    }

    /** A: the reset clears the paid record, so the revoke has to read it before that. */
    @Test
    void anAdminResetClearsThePaidSkillRecord() {
        GuideData data = data("""
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "tag", "tag": "test:marked"}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = team();
        String item = key("node");

        ops.markPaidReward(state, ALICE, item, 0, 0);
        assertTrue(state.paidSkillRewards(ALICE, item, GuideState.Scope.TEAM).contains(item + "#0#0"),
                "the revoke reads this record, so it is there before the reset");
        assertTrue(ops.resetItem(state, ALICE, item));
        assertTrue(state.paidSkillRewards(ALICE, item, GuideState.Scope.TEAM).isEmpty(),
                "the reset clears the record the revoke needed");
    }

    /** B: a stage that starts its next round at completion still counts, although its stage time is gone. */
    @Test
    void aCompletedStageIsCountedAfterItsRoundStartsAgain() {
        GuideData data = data("""
                {"insight": {"owner": "team", "start": 0}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset_after": 0},
                  "rewards": [{"type": "value", "value": "insight", "amount": 1}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("node");
        GuideState.Scope scope = GuideState.Scope.TEAM;

        assertEquals(0, state.completions(ALICE, item, scope));
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertEquals(1, state.completions(ALICE, item, scope), "the completion is counted");
        assertNull(state.stageTime(ALICE, item, scope, 0), "the next round already started, so the stage time is gone");
        assertEquals(1, state.repeats(ALICE, item, scope));

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, tick(101), item, RANDOM);
        assertEquals(2, state.completions(ALICE, item, scope), "a repeat counts again");
    }

    /** B: the other member's personal value reward is paid, or kept as that member's own debt. */
    @Test
    void aPersonalValueRewardIsPaidToTheOtherMember() {
        GuideData data = data("""
                {"insight": {"owner": "player", "start": 0}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "value", "value": "insight", "amount": 2}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = team();
        String item = key("node");
        JsonObject reward = data.item(item).stages().get(0).rewards().get(0);
        String debt = GuideOps.pendingKey(item, 0, 1);

        assertTrue(ops.payRewardToMembers(state, List.of(BOB), item, reward, RANDOM, NOW, 0, 0));
        assertEquals(2.0, state.value(BOB, "test:insight", GuideState.Scope.PLAYER, 0), 1e-9);
        assertEquals(0.0, state.value(ALICE, "test:insight", GuideState.Scope.PLAYER, 0), 1e-9,
                "the other member's share lands in that member's own bucket");

        state.setRewardsBlocked(BOB, GuideState.Scope.PLAYER, true);
        assertFalse(ops.payRewardToMembers(state, List.of(BOB), item, reward, RANDOM, NOW, 0, 1));
        assertEquals(1, ops.pendingReward(state, BOB, item, GuideState.Scope.PLAYER, debt),
                "a share that could not be paid is that member's debt");
    }

    /** C: a round start forgets the other members' "counted this round" marks, so their debt stacks per round. */
    @Test
    void aRoundStartForgetsTheOtherMembersMarks() {
        GuideData data = data("""
                {"insight": {"owner": "player", "start": 0}}
                """, """
                "items": {"node": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset_after": 0},
                  "rewards": [{"type": "value", "value": "insight", "amount": 1}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = team();
        String item = key("node");
        JsonObject reward = data.item(item).stages().get(0).rewards().get(0);
        String debt = GuideOps.pendingKey(item, 0, 0);

        state.setRewardsBlocked(BOB, GuideState.Scope.PLAYER, true);
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, NOW, item, RANDOM);
        assertFalse(ops.payRewardToMembers(state, List.of(BOB), item, reward, RANDOM, NOW, 0, 0));
        assertEquals(1, ops.pendingReward(state, BOB, item, GuideState.Scope.PLAYER, debt));

        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, tick(101), item, RANDOM);
        assertEquals(2, state.repeats(ALICE, item, GuideState.Scope.TEAM), "a second round started");
        ops.payRewardToMembers(state, List.of(BOB), item, reward, RANDOM, tick(101), 0, 0);
        assertEquals(2, ops.pendingReward(state, BOB, item, GuideState.Scope.PLAYER, debt),
                "the second round's share is kept although the first is still owed");
    }
}
