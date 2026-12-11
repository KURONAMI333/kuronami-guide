package com.kuronami.guide.state;

import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.ValueDecl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuidePointsRewardTest {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Time T0 = new GuideState.Time(0, 0);
    private static final Random LOW = new Random() {
        @Override
        public long nextLong(long bound) {
            return 0;
        }
    };

    private static GuideData data(String rewards) {
        return GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"values": {"skill": {"owner": "team", "per_level": 100},
                                    "other": {"owner": "team", "per_level": 100}}}
                        """),
                Map.of(
                        "chapters/p1.json", """
                                {"book": "test:main", "points": {"pool": "skill"},
                                 "items": {"a": {"stages": [{"tasks": [{"type": "checkmark"}],
                                                             "rewards": %s}]}}}
                                """.formatted(rewards),
                        "chapters/p2.json", """
                                {"book": "test:main", "points": {"pool": "other"}, "items": {}}
                                """));
    }

    private static GuideState state(String rewards) {
        GuideState state = new GuideState();
        GuideOps ops = new GuideOps(data(rewards));
        ops.completeStage(state, ALICE, T0, "test:p1/a", LOW);
        return state;
    }

    private static int available(GuideState state, String name) {
        GuideData data = data("[]");
        GuideRules rules = new GuideRules(data, java.util.Set.of());
        ValueDecl decl = rules.declaration(name);
        return rules.availablePoints(state, ALICE, decl);
    }

    @Test
    void omittedPointsAmountPaysOneLikeV1() {
        assertEquals(1, GuideOps.pointsAmount(new com.google.gson.JsonObject()));
        assertEquals(1, available(state("[{\"type\": \"points\"}]"), "skill"));
    }

    @Test
    void nonNumericAndNonPositivePointsAmountsPayNothing() {
        for (String amount : List.of("\"x\"", "{}", "0", "-2")) {
            String rewards = "[{\"type\": \"points\", \"amount\": " + amount + "}]";
            assertEquals(0, GuideOps.pointsAmount(
                    com.google.gson.JsonParser.parseString(rewards).getAsJsonArray().get(0).getAsJsonObject()), amount);
            assertEquals(0, available(state(rewards), "skill"), amount);
        }
    }

    @Test
    void pointsRewardPaysItsChapterAndV2ValueRewardIsUnchanged() {
        assertEquals(4, available(state("[{\"type\": \"points\", \"amount\": 4}]"), "skill"));
        assertEquals(0, available(state("[{\"type\": \"points\", \"amount\": 4}]"), "other"));
        assertEquals(5, available(state("[{\"type\": \"points\", \"amount\": 5, \"chapter\": \"test:p2\"}]"), "other"));
        assertEquals(2, available(state("[{\"type\": \"value\", \"value\": \"skill\", \"amount\": 2}]"), "skill"));
    }
}
