package com.kuronami.guide.state;

import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.ValueDecl;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code features.rewards} and {@code features.points} switches on the server rules: with rewards off a
 * stage completes without paying and never waits in CLAIM; with points off no points cost is charged and no
 * points reward is paid.
 */
class FeaturesSwitchesServerTest {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Time T0 = new GuideState.Time(0, 0);
    private static final Random LOW = new Random() {
        @Override
        public long nextLong(long bound) {
            return 0;
        }
    };

    private static GuideData data(String bookFeatures, String chapterFeatures, String items) {
        return GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"values": {"skill": {"owner": "team", "per_level": 100}},
                         "features": %s}
                        """.formatted(bookFeatures.isEmpty() ? "{}" : bookFeatures)),
                Map.of("chapters/p1.json", """
                        {"book": "test:main", "points": {"pool": "skill"}, "features": %s, "items": %s}
                        """.formatted(chapterFeatures.isEmpty() ? "{}" : chapterFeatures, items)));
    }

    private static int available(GuideRules rules, GuideState state, String name) {
        ValueDecl decl = rules.declaration(name);
        return rules.availablePoints(state, ALICE, decl);
    }

    @Test
    void rewardsOffCompletesWithoutPayingOrWaiting() {
        String items = """
                {"a": {"stages": [{"tasks": [{"type": "checkmark"}],
                                    "rewards": [{"type": "item", "item": {"id": "minecraft:apple"}},
                                                {"type": "value", "value": "skill", "amount": 2}]}]}}
                """;
        // control: rewards on pays out externally and the finished item waits in CLAIM
        GuideData on = data("", "", items);
        GuideRules onRules = new GuideRules(on, Set.of());
        GuideOps onOps = new GuideOps(on, onRules);
        GuideState onState = new GuideState();
        onOps.advanceTask(onState, ALICE, "test:p1/a", 0, 0, 1);
        assertEquals(1, onOps.completeStage(onState, ALICE, T0, "test:p1/a", LOW).size());
        assertEquals(2, available(onRules, onState, "skill"));
        assertEquals(GuideRules.State.CLAIM, onRules.view(onState, ALICE, T0, "test:p1/a").state());

        // rewards off: nothing is paid, nothing is owed, the item is simply done
        GuideData off = data("{\"rewards\": false}", "", items);
        GuideRules offRules = new GuideRules(off, Set.of());
        GuideOps offOps = new GuideOps(off, offRules);
        GuideState offState = new GuideState();
        assertFalse(GuideRules.rewardsOn(off.item("test:p1/a")));
        assertTrue(offOps.claimables(offState, ALICE, T0, "test:p1/a", 0, r -> true, r -> true).isEmpty());
        offOps.advanceTask(offState, ALICE, "test:p1/a", 0, 0, 1);
        assertTrue(offOps.completeStage(offState, ALICE, T0, "test:p1/a", LOW).isEmpty(),
                "no external payout with rewards off");
        assertEquals(0, available(offRules, offState, "skill"), "the value reward is not paid either");
        assertEquals(1, offRules.doneStages(off.item("test:p1/a"), offState, ALICE, T0));
        assertEquals(GuideRules.State.DONE, offRules.view(offState, ALICE, T0, "test:p1/a").state(),
                "no CLAIM waiting state with rewards off");
    }

    @Test
    void pointsOffSkipsCostsPaysNoPointsAndDisablesTheValue() {
        String items = """
                {"a": {"stages": [{"tasks": [{"type": "checkmark"}],
                                    "cost": [{"type": "value", "value": "skill", "amount": 2}],
                                    "rewards": [{"type": "points", "amount": 3}]}]}}
                """;
        GuideData on = data("", "", items);
        GuideRules onRules = new GuideRules(on, Set.of());
        assertTrue(GuideRules.pointsOn(on.item("test:p1/a")));
        assertTrue(onRules.pointsEnabled(onRules.declaration("skill")));
        GuideState onState = new GuideState();
        assertFalse(onRules.costAffordable(on.item("test:p1/a"), on.item("test:p1/a").stages().get(0),
                onState, ALICE), "control: two points are owed at zero balance");

        GuideData off = data("{\"points\": false}", "", items);
        GuideRules offRules = new GuideRules(off, Set.of());
        GuideOps offOps = new GuideOps(off, offRules);
        assertFalse(GuideRules.pointsOn(off.item("test:p1/a")));
        assertFalse(offRules.pointsEnabled(offRules.declaration("skill")),
                "the declaring chapter turned points off");
        GuideState offState = new GuideState();
        assertTrue(offRules.costAffordable(off.item("test:p1/a"), off.item("test:p1/a").stages().get(0),
                offState, ALICE), "a points cost is skipped when points are off");
        offOps.advanceTask(offState, ALICE, "test:p1/a", 0, 0, 1);
        offOps.completeStage(offState, ALICE, T0, "test:p1/a", LOW);
        assertEquals(0, available(offRules, offState, "skill"), "no points reward is paid");
        assertEquals(1, offRules.doneStages(off.item("test:p1/a"), offState, ALICE, T0),
                "the stage still completes");
    }
}
