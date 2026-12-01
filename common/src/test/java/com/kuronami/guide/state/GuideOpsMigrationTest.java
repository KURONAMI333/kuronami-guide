package com.kuronami.guide.state;

import com.google.gson.JsonParser;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** §4 rules whose new home is GuideOps: same-tick guard, repeats, take, respec lock and reward marks. */
class GuideOpsMigrationTest {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Time NOW = new GuideState.Time(0, 1000);
    private static final Random LOW = new Random() {
        @Override
        public long nextLong(long bound) {
            return 0;
        }
    };

    private static GuideData data(String items) {
        return GuideDataReader.read("test", Map.of("books/main.json", "{}"),
                Map.of("chapters/p1.json", "{\"book\":\"test:main\",\"items\":" + items + "}"));
    }

    private static GuideData pointData(String items) {
        return GuideDataReader.read("test", Map.of("books/main.json", "{}"),
                Map.of("chapters/p1.json",
                        "{\"book\":\"test:main\",\"points\":{\"start\":1,\"per_level\":1},\"items\":" + items + "}"));
    }

    /** Quests without a cooldown or work to redo would otherwise complete again in the same tick forever. */
    @Test
    void sameTickRepeatIsRefusedWithoutWork() {
        GuideData data = data("""
                {"idle":{"stages":[{"lifetime":{"reset_after":0}}]}}
                """);
        GuideState state = new GuideState();
        GuideOps ops = new GuideOps(data);
        String key = "test:p1/idle";
        assertTrue(ops.completeStage(state, ALICE, NOW, key, LOW).isEmpty());
        assertEquals(1, state.completions(ALICE, key, GuideState.Scope.TEAM));
        assertTrue(ops.completeStage(state, ALICE, NOW, key, LOW).isEmpty());
        assertEquals(1, state.completions(ALICE, key, GuideState.Scope.TEAM), "the second click in the same tick pays nothing");
    }

    /** With work to redo, reset_after 0 starts the next round at once and counts one repeat. */
    @Test
    void resetAfterZeroWithWorkReopensImmediately() {
        GuideData data = data("""
                {"busy":{"stages":[{"lifetime":{"reset_after":0},"tasks":[{"type":"kill"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideOps ops = new GuideOps(data);
        GuideRules rules = new GuideRules(data, Set.of());
        String key = "test:p1/busy";
        ops.completeStage(state, ALICE, NOW, key, LOW);
        assertEquals(1, state.repeats(ALICE, key, GuideState.Scope.TEAM));
        assertNull(state.stageTime(ALICE, key, GuideState.Scope.TEAM, 0));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, NOW, key).state());
        GuideState.Time later = new GuideState.Time(NOW.gameTick() + 1, NOW.realTimeMillis(), NOW.dayTime());
        ops.completeStage(state, ALICE, later, key, LOW);
        assertEquals(2, state.completions(ALICE, key, GuideState.Scope.TEAM));
    }

    /** The absolute cooldown belongs to the claim; a scheduled round instead waits for its calendar boundary. */
    @Test
    void repeatAfterClaimRecordsAnAbsoluteCooldown() {
        GuideData data = data("""
                {"kill":{"stages":[{"lifetime":{"reset_after":30},"tasks":[{"type":"kill"}]}]},
                 "idle":{"stages":[{"lifetime":{"reset_after":30}}]},
                 "idle0":{"stages":[{"lifetime":{"reset_after":0}}]},
                 "daily":{"stages":[{"lifetime":{"reset":"daily"},"tasks":[{"type":"kill"}]}]},
                 "capped":{"stages":[{"lifetime":{"reset_after":30,"max":1},"tasks":[{"type":"kill"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideOps ops = new GuideOps(data);

        assertTrue(ops.repeatAfterClaim(state, ALICE, "test:p1/kill", 0, NOW, 5));
        assertEquals(31_000L, state.cooldown(ALICE, "test:p1/kill", GuideState.Scope.TEAM, 0));
        assertEquals(1, state.repeats(ALICE, "test:p1/kill", GuideState.Scope.TEAM));
        assertNull(state.stageTime(ALICE, "test:p1/kill", GuideState.Scope.TEAM, 0));

        assertTrue(ops.repeatAfterClaim(state, ALICE, "test:p1/idle", 0, NOW, 5), "a cooldown alone holds a taskless round");
        assertFalse(ops.repeatAfterClaim(state, ALICE, "test:p1/idle0", 0, NOW, 5),
                "no work and no cooldown would complete again in the same tick");
        assertFalse(ops.repeatAfterClaim(state, ALICE, "test:p1/capped", 0, NOW, 5), "max caps the total");

        assertFalse(ops.repeatAfterClaim(state, ALICE, "test:p1/daily", 0, NOW, 5));
        assertEquals(6L, state.resetAt(ALICE, "test:p1/daily", GuideState.Scope.TEAM, 0));
        assertEquals(0, state.cooldown(ALICE, "test:p1/daily", GuideState.Scope.TEAM, 0));
    }

    /** Respec is refused while a chapter is locked, however the request reached the server (2026-10-22 review). */
    @Test
    void respecIsRefusedWhileTheChapterIsLocked() {
        GuideData locked = GuideDataReader.read("test", Map.of("books/main.json", "{}"), Map.of("chapters/p1.json", """
                {"book":"test:main","points":{"start":1,"per_level":1,"unlocked_by_default":false},
                 "items":{"n":{"stages":[{"cost":[{"type":"value","value":"p1","amount":1}]}]}}}
                """));
        GuideOps ops = new GuideOps(locked);
        GuideState state = new GuideState();
        assertEquals(GuideOps.RespecRefusal.CHAPTER_LOCKED,
                ops.respecPlan(state, ALICE, "test:p1/n", "p1").refusal());
        assertTrue(ops.setChapterOpen(state, ALICE, "test:p1", true));
        assertEquals(GuideOps.RespecRefusal.NOTHING_TAKEN,
                ops.respecPlan(state, ALICE, "test:p1/n", "p1").refusal());
    }

    /** A skill node without tasks is taken; a node with tasks is a quest and must be claimed (2026-10-22). */
    @Test
    void takeSpendsTheCostOnlyOnTasklessSkillStages() {
        GuideData data = pointData("""
                {"skill":{"stages":[{"cost":[{"type":"value","value":"p1","amount":1}]}]},
                 "quest":{"stages":[{"tasks":[{"type":"checkmark"}],
                   "cost":[{"type":"value","value":"p1","amount":1}]}]}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        assertTrue(ops.take(state, ALICE, NOW, "test:p1/skill", LOW));
        assertEquals(0, ops.addValue(state, ALICE, "p1", 0));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, NOW, "test:p1/skill").state());
        assertFalse(ops.take(state, ALICE, NOW, "test:p1/quest", LOW));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, NOW, "test:p1/skill").state());
    }

    /** Blocked claims are owed, a refused choice table is not paid, and paid ranks get only one mark. */
    @Test
    void rewardMarksKeepTheirV1Meaning() {
        GuideData data = data("{\"q\":{\"stages\":[{}]}}");
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String key = "test:p1/q";
        String pending = key + "#0#0";
        assertTrue(ops.blockedChoice(JsonParser.parseString("{\"type\":\"table\",\"mode\":\"choice\"}").getAsJsonObject(), true));
        assertFalse(ops.blockedChoice(JsonParser.parseString("{\"type\":\"table\",\"mode\":\"choice\"}").getAsJsonObject(), false));
        ops.addPendingReward(state, ALICE, key, GuideState.Scope.PLAYER, pending, 1);
        assertEquals(1, ops.pendingReward(state, ALICE, key, GuideState.Scope.PLAYER, pending));
        ops.markPaidReward(state, ALICE, key, 1, 0);
        assertTrue(ops.rewardPaid(state, ALICE, key, 1, 0));
        assertFalse(ops.rewardPaid(state, ALICE, key, 0, 0), "the rank is part of the key");
        ops.claimNode(state, ALICE, key, key);
        assertTrue(ops.nodeClaimed(state, ALICE, key, key));
    }
}
