package com.kuronami.guide.state;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuideStateTest {

    private static final String BOOK = """
            {"values": {"insight": {"owner": "team", "start": 0},
                        "warp": {"owner": "player", "start": 0},
                        "weather": {"owner": "world", "start": 1}}}
            """;

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Actor BOB = new GuideState.Actor("bob", "team1", "world1");
    private static final GuideState.Time START = new GuideState.Time(120, 5000);

    private static final Random FIXED = new Random() {
        @Override
        public long nextLong(long bound) {
            return 0;
        }
    };

    private static GuideData data(String items) {
        return GuideDataReader.read("test", Map.of("books/main.json", BOOK),
                Map.of("chapters/p1.json", "{\"book\":\"test:main\",\"items\":" + items + "}"));
    }

    /** team values are one bucket, so two players on the same team see each other's gains. */
    @Test
    void teamValueIsSharedBetweenPlayers() {
        GuideData data = data("{}");
        GuideState state = new GuideState();
        GuideOps ops = new GuideOps(data);
        GuideRules rules = new GuideRules(data, Set.of());

        ops.addValue(state, ALICE, "insight", 4);
        assertEquals(4, ops.addValue(state, BOB, "insight", 0));
        assertTrue(rules.evaluate(Condition.value("insight", 4.0, null), state, BOB, START));
    }

    /** player values are filed per uuid; a teammate starts over at the declared start value. */
    @Test
    void playerValueIsNotShared() {
        GuideData data = data("{}");
        GuideState state = new GuideState();
        GuideOps ops = new GuideOps(data);
        GuideRules rules = new GuideRules(data, Set.of());

        ops.addValue(state, ALICE, "warp", 3);
        assertEquals(0, ops.addValue(state, BOB, "warp", 0));
        assertTrue(rules.evaluate(Condition.value("warp", 3.0, null), state, ALICE, START));
        assertFalse(rules.evaluate(Condition.value("warp", 3.0, null), state, BOB, START));
    }

    @Test
    void worldValueIsSharedAcrossTeams() {
        GuideData data = data("{}");
        GuideState state = new GuideState();
        GuideOps ops = new GuideOps(data);
        GuideState.Actor otherTeam = new GuideState.Actor("carol", "team2", "world1");

        assertEquals(1, ops.addValue(state, ALICE, "weather", 0));
        assertEquals(3, ops.addValue(state, otherTeam, "weather", 2));
        assertEquals(3, ops.addValue(state, ALICE, "weather", 0));
    }

    /** shared:false files the item under the player; the default item is team-wide. */
    @Test
    void sharedFalseItemIsPersonalButDefaultItemIsTeamWide() {
        GuideData data = data("""
                {"teamQuest": {"stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "solo": {"shared": false, "stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);

        ops.advanceTask(state, ALICE, "test:p1/teamQuest", 0, 0, 1);
        ops.completeStage(state, ALICE, START, "test:p1/teamQuest", FIXED);
        assertEquals(GuideRules.State.DONE,
                rules.view(state, BOB, START, "test:p1/teamQuest").state());

        ops.advanceTask(state, ALICE, "test:p1/solo", 0, 0, 1);
        ops.completeStage(state, ALICE, START, "test:p1/solo", FIXED);
        assertEquals(GuideRules.State.DONE,
                rules.view(state, ALICE, START, "test:p1/solo").state());
        assertEquals(GuideRules.State.OPEN,
                rules.view(state, BOB, START, "test:p1/solo").state());
    }

    @Test
    void jsonRoundTripKeepsValuesStagesTasksRewardsAndRepeats() {
        GuideData data = data("""
                {"press": {"stages": [{"tasks": [{"type": "checkmark"}],
                  "rewards": [{"type": "toast", "message": "x"}]}]}}
                """);
        GuideState state = new GuideState();
        GuideOps ops = new GuideOps(data);
        ops.addValue(state, ALICE, "insight", 2);
        ops.advanceTask(state, ALICE, "test:p1/press", 0, 0, 5);
        ops.completeStage(state, ALICE, START, "test:p1/press", FIXED);
        state.incrementRepeats(ALICE, "test:p1/press", GuideState.Scope.TEAM);
        ops.claimReward(state, ALICE, "test:p1/press", 0, 0);

        GuideState restored = GuideState.fromJson(state.toJson());
        assertEquals(2, restored.value(ALICE, "test:insight", GuideState.Scope.TEAM, 0));
        assertEquals(5, restored.task(ALICE, "test:p1/press", GuideState.Scope.TEAM, 0, 0));
        assertEquals(new GuideState.StepTime(START.gameTick(), START.realTimeMillis()),
                restored.stageTime(ALICE, "test:p1/press", GuideState.Scope.TEAM, 0));
        assertEquals(1, restored.repeats(ALICE, "test:p1/press", GuideState.Scope.TEAM));
        assertEquals(1, restored.completions(ALICE, "test:p1/press", GuideState.Scope.TEAM));
        assertTrue(restored.rewardClaimed(ALICE, "test:p1/press", GuideState.Scope.PLAYER,
                "test:p1/press#0#0"));
    }

    /** A broken save is skipped field by field instead of throwing or trapping the player. */
    @Test
    void brokenJsonDoesNotThrowAndKeepsWhatItCan() {
        JsonObject broken = JsonParser.parseString("""
                {"buckets": {
                  "TEAM:team1": {
                    "values": {"insight": "not-a-number", "warp": 7},
                    "items": {"test:p1/press": {
                      "stages": {"oops": {}, "0": {"tick": "bad", "real": 99}},
                      "tasks": {"bad": 1, "1:0": "oops", "0:0": 4},
                      "rewards": [3, "ok"],
                      "repeats": "x", "completions": 2
                    }}
                  },
                  "NOPE:someone": {"values": {"a": 1}},
                  "PLAYER": "not an object"
                }}
                """).getAsJsonObject();

        GuideState state = GuideState.fromJson(broken);
        assertEquals(0, state.value(ALICE, "insight", GuideState.Scope.TEAM, 0));
        assertEquals(7, state.value(ALICE, "warp", GuideState.Scope.TEAM, 0));
        assertEquals(0, state.repeats(ALICE, "test:p1/press", GuideState.Scope.TEAM));
        assertEquals(2, state.completions(ALICE, "test:p1/press", GuideState.Scope.TEAM));
        assertEquals(4, state.task(ALICE, "test:p1/press", GuideState.Scope.TEAM, 0, 0));
        assertEquals(0, state.task(ALICE, "test:p1/press", GuideState.Scope.TEAM, 1, 0));
        assertNotNull(state.stageTime(ALICE, "test:p1/press", GuideState.Scope.TEAM, 0));
        assertEquals(99, state.stageTime(ALICE, "test:p1/press", GuideState.Scope.TEAM, 0).realTimeMillis());
        assertFalse(state.rewardClaimed(ALICE, "test:p1/press", GuideState.Scope.TEAM, "3"));
        assertTrue(state.rewardClaimed(ALICE, "test:p1/press", GuideState.Scope.TEAM, "ok"));
    }

    @Test
    void emptyAndWrongShapedJsonAreSafe() {
        assertNotNull(GuideState.fromJson(JsonParser.parseString("{}").getAsJsonObject()));
        assertNotNull(GuideState.fromJson(JsonParser.parseString(
                "{\"buckets\":\"wrong\"}").getAsJsonObject()));
        assertNotNull(GuideState.fromJson(null));
    }
}
