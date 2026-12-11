package com.kuronami.guide.state;

import com.google.gson.JsonParser;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.ValueDecl;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuidePointsTest {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Actor BOB = new GuideState.Actor("bob", "team1", "world1");
    private static final GuideState.Time T0 = new GuideState.Time(0, 0);
    private static final GuideState.Scope TEAM = GuideState.Scope.TEAM;
    private static final Random LOW = new Random() {
        @Override
        public long nextLong(long bound) {
            return 0;
        }
    };

    private static GuideData data(String values, Map<String, String> chapters) {
        return GuideDataReader.read("test",
                Map.of("books/main.json", "{\"values\":" + values + "}"), chapters);
    }

    private static GuideData data(String values) {
        return data(values, Map.of("chapters/p1.json", "{\"book\":\"test:main\",\"items\":{}}"));
    }

    private static String key(String chapter, String item) {
        return "test:" + chapter + "/" + item;
    }

    /** per_level is a Pufferfish expression, a number or a values list; each requirement is a rounded whole number. */
    @Test
    void levelExpressionNumberAndValuesList() {
        GuideData data = data("""
                {"test:skill": {"owner": "team", "per_level": "level^1.5 * 100"},
                 "flat": {"owner": "team", "per_level": 150},
                 "list": {"owner": "team", "per_level": {"data": {"values": [10, 20, 30]}}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        ValueDecl skill = rules.declaration("test:skill");

        assertEquals(1, rules.experienceForLevel(skill, 0));
        assertEquals(100, rules.experienceForLevel(skill, 1));
        assertEquals(283, rules.experienceForLevel(skill, 2));
        assertEquals(520, rules.experienceForLevel(skill, 3));
        assertEquals(150, rules.experienceForLevel(rules.declaration("flat"), 7));
        assertEquals(10, rules.experienceForLevel(rules.declaration("list"), 0));
        assertEquals(20, rules.experienceForLevel(rules.declaration("list"), 1));
        assertEquals(30, rules.experienceForLevel(rules.declaration("list"), 9));

        GuideState state = new GuideState();
        assertEquals(1, ops.addExperience(state, ALICE, "test:skill", 1));
        assertEquals(1, state.level(ALICE, "test:skill", TEAM));
        assertEquals(0, ops.addExperience(state, ALICE, "test:skill", 99));
        assertEquals(1, ops.addExperience(state, ALICE, "test:skill", 1));
        assertEquals(0, ops.addExperience(state, ALICE, "test:skill", 282));
        assertEquals(1, ops.addExperience(state, ALICE, "test:skill", 1));
        assertEquals(3, state.level(ALICE, "test:skill", TEAM));
    }

    /** Unreadable point settings fall back to the same defaults v1 uses, and plain values stay plain. */
    @Test
    void unreadablePointShapesUseV1Defaults() {
        ValueDecl broken = ValueDecl.of("test:skill", JsonParser.parseString("""
                {"level_limit": "many", "spent_limit": {}, "respec": {"cost": "x"},
                 "per_level": {"data": "bad"}, "stop_when_maxed": "yes",
                 "exchange": {"xp_levels": "x", "cost_per_level": {"data": "bad"}}}
                """).getAsJsonObject());
        assertTrue(broken.isPoints());
        assertEquals(Integer.MAX_VALUE, broken.points().levelLimit());
        assertEquals(Integer.MAX_VALUE, broken.points().spentLimit());
        assertEquals(0, broken.points().respecCost());
        assertEquals(100, broken.points().experienceForLevel(0));
        assertEquals(0, broken.points().exchange().cost());
        assertFalse(broken.points().stopWhenMaxed());
        assertTrue(broken.points().unlockedByDefault());
        assertNull(broken.points().pool());

        ValueDecl plain = ValueDecl.of("insight", JsonParser.parseString(
                "{\"owner\":\"team\",\"start\":0}").getAsJsonObject());
        assertFalse(plain.isPoints());
    }

    /** stop_when_maxed refuses any further experience at the cap and zeroes the remainder. */
    @Test
    void levelLimitAndStopWhenMaxed() {
        GuideData data = data("""
                {"test:capped": {"owner": "team", "per_level": 100, "level_limit": 2, "stop_when_maxed": true},
                 "test:open": {"owner": "team", "per_level": 100, "level_limit": 2}}
                """);
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();

        assertEquals(2, ops.addExperience(state, ALICE, "test:capped", 1000));
        assertEquals(2, state.level(ALICE, "test:capped", TEAM));
        assertEquals(0, state.experience(ALICE, "test:capped", TEAM));
        assertEquals(0, ops.addExperience(state, ALICE, "test:capped", 1000));
        assertEquals(0, state.experience(ALICE, "test:capped", TEAM));

        assertEquals(2, ops.addExperience(state, ALICE, "test:open", 1000));
        assertEquals(800, state.experience(ALICE, "test:open", TEAM));
        assertEquals(0, ops.addExperience(state, ALICE, "test:open", 1000));
        assertEquals(1800, state.experience(ALICE, "test:open", TEAM));
    }

    /**
     * A huge grant is spent by bulk division over each constant run of the curve, and lands exactly where the
     * sequential level-by-level walk would: number, values list (with its clamped tail) and constant expression
     * curves agree with the reference walk, and a level-referencing expression is walked level by level.
     */
    @Test
    void hugeGrantMatchesTheSequentialWalkForEveryCurveShape() {
        GuideData data = data("""
                {"test:flat": {"owner": "team", "per_level": 100},
                 "test:list": {"owner": "team", "per_level": {"data": {"values": [100, 100, 50]}}},
                 "test:const": {"owner": "team", "per_level": "100"},
                 "test:curve": {"owner": "team", "per_level": "level^1.5 * 100"}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);

        // number and values-list and constant-expression curves against the naive reference walk
        for (String name : new String[]{"test:flat", "test:list", "test:const", "test:curve"}) {
            com.kuronami.guide.data.PointsDecl points = rules.declaration(name).points();
            var expected = sequential(points, 0, 1_000_000.0, Integer.MAX_VALUE);
            var spent = points.spendExperience(0, 1_000_000.0, Integer.MAX_VALUE);
            assertEquals(expected.level(), spent.level(), name + " level");
            assertEquals(expected.xp(), spent.xp(), 1e-9, name + " xp");
            assertEquals(expected.gained(), spent.gained(), name + " gained");
        }

        // a billion experience on the flat curve: one division, not ten million iterations
        GuideState state = new GuideState();
        int gained = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10),
                () -> ops.addExperience(state, ALICE, "test:flat", 1_000_000_000.0));
        assertEquals(10_000_000, gained);
        assertEquals(10_000_000, state.level(ALICE, "test:flat", TEAM));
        assertEquals(0.0, state.experience(ALICE, "test:flat", TEAM), 1e-9);

        // the values list tail clamps to its last entry: levels cost 100, 100, then 50 each
        assertEquals(3, ops.addExperience(state, ALICE, "test:list", 250));
        assertEquals(3, state.level(ALICE, "test:list", TEAM));
        assertEquals(0.0, state.experience(ALICE, "test:list", TEAM), 1e-9);
        assertEquals(1, ops.addExperience(state, ALICE, "test:list", 50));
        assertEquals(4, state.level(ALICE, "test:list", TEAM));
    }

    /** The level-by-level walk a bulk spend must agree with, written the plain way. */
    private static com.kuronami.guide.data.PointsDecl.LevelSpend sequential(
            com.kuronami.guide.data.PointsDecl points, int level, double xp, int limit) {
        int gained = 0;
        while (level < limit) {
            double need = points.experienceForLevel(level);
            if (!Double.isFinite(need) || need <= 0 || xp < need) {
                break;
            }
            xp -= need;
            level++;
            gained++;
        }
        return new com.kuronami.guide.data.PointsDecl.LevelSpend(level, xp, gained);
    }

    /** Two chapters naming one pool share the experience, level and spendable points of one value. */
    @Test
    void twoChaptersShareOnePool() {
        GuideData data = GuideDataReader.read("test", Map.of(), Map.of(
                "chapters/a.json", """
                        {"points": {"pool": "test:shared", "per_level": 100},
                         "items": {"qa": {"requires": {"points": 2}}}}
                        """,
                "chapters/b.json", """
                        {"points": {"pool": "test:shared", "per_level": 100},
                         "items": {"qb": {"requires": {"points": 2}}}}
                        """));
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();

        assertEquals(2, ops.addExperience(state, ALICE, "test:shared", 200));
        assertEquals(2, rules.availablePoints(state, ALICE, rules.declaration("test:shared")));
        assertTrue(rules.evaluate(Condition.value("test:shared", 2.0, null), state, BOB, T0));
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, T0, key("a", "qa")).state());
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, T0, key("b", "qb")).state());

        ops.addValue(state, ALICE, "test:shared", -2);
        assertFalse(rules.evaluate(Condition.value("test:shared", 2.0, null), state, BOB, T0));
        // v1's requires.points is a reachable gate: still shown as CLAIM, but take() refuses it
        assertEquals(GuideRules.State.CLAIM, rules.view(state, ALICE, T0, key("b", "qb")).state());
        assertFalse(ops.take(state, ALICE, T0, key("b", "qb"), new java.util.Random()));
    }

    /** spent_limit caps the total pool; a value condition reads the points left after spending. */
    @Test
    void spentLimitCapsAvailablePoints() {
        GuideData data = data("""
                {"test:limited": {"owner": "team", "per_level": 100, "spent_limit": 3}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();

        ops.addExperience(state, ALICE, "test:limited", 500);
        assertEquals(3, rules.availablePoints(state, ALICE, rules.declaration("test:limited")));
        assertTrue(rules.evaluate(Condition.value("test:limited", 3.0, null), state, ALICE, T0));
        ops.addValue(state, ALICE, "test:limited", -2);
        assertEquals(1, rules.availablePoints(state, ALICE, rules.declaration("test:limited")));
        assertFalse(rules.evaluate(Condition.value("test:limited", 2.0, null), state, ALICE, T0));
        ops.addExperience(state, ALICE, "test:limited", 500);
        assertEquals(1, rules.availablePoints(state, ALICE, rules.declaration("test:limited")));
    }

    /** Exchange costs step through values or an expression and stop at the exchange level_limit. */
    @Test
    void exchangeUsesCurveAndRespectsItsLimit() {
        GuideData data = data("""
                {"test:skill": {"owner": "team", "exchange": {"xp_levels": 30, "level_limit": 2,
                   "cost_per_level": {"type": "values", "data": {"values": [5, 10]}}}},
                 "test:expr": {"owner": "team", "exchange": {"xp_levels": 30,
                   "cost_per_level": {"type": "expression", "data": {"expression": "5 + level * 10"}}}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        ValueDecl skill = rules.declaration("test:skill");
        ValueDecl expr = rules.declaration("test:expr");

        assertEquals(5, rules.exchangeCost(skill, state, ALICE));
        assertTrue(ops.exchange(state, ALICE, "test:skill", 5));
        assertEquals(1, state.bonus(ALICE, "test:skill", TEAM));
        assertEquals(1, state.exchanges(ALICE, "test:skill", TEAM));
        assertEquals(10, rules.exchangeCost(skill, state, ALICE));
        assertTrue(ops.exchange(state, ALICE, "test:skill", 10));
        assertFalse(rules.canExchange(skill, state, ALICE));
        assertFalse(ops.exchange(state, ALICE, "test:skill", 10));
        assertEquals(2, state.bonus(ALICE, "test:skill", TEAM));

        assertEquals(5, rules.exchangeCost(expr, state, ALICE));
        assertTrue(ops.exchange(state, ALICE, "test:expr", 5));
        assertEquals(15, rules.exchangeCost(expr, state, ALICE));
        assertTrue(ops.exchange(state, ALICE, "test:expr", 15));
        assertEquals(25, rules.exchangeCost(expr, state, ALICE));
    }

    /** A respec is refused when another pool that received a reward cannot pay it back; the fee stays spent. */
    @Test
    void respecRefusesShortPayoutPoolThenChargesFee() {
        GuideData data = data("""
                {"test:skill": {"owner": "team", "per_level": 100, "respec": {"cost": 1}},
                 "test:other": {"owner": "team", "per_level": 100}}
                """, Map.of("chapters/p1.json", """
                {"book": "test:main", "items": {"respec": {"stages": [
                  {"tasks": [{"type": "checkmark"}],
                   "cost": [{"type": "value", "value": "test:skill", "amount": 3}],
                   "rewards": [{"type": "value", "value": "test:other", "amount": 2}]}]}}}
                """));
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String item = key("p1", "respec");

        assertEquals(GuideOps.RespecRefusal.NOTHING_TAKEN,
                ops.respecPlan(state, ALICE, item, "test:skill").refusal());
        ops.addExperience(state, ALICE, "test:skill", 300);
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, T0, item, LOW);
        assertEquals(3, state.spent(ALICE, "test:skill", TEAM));
        assertEquals(2, state.bonus(ALICE, "test:other", TEAM));

        ops.addValue(state, ALICE, "test:other", -2);
        GuideOps.RespecPlan refused = ops.respecPlan(state, ALICE, item, "test:skill");
        assertEquals(GuideOps.RespecRefusal.NOT_ENOUGH_POINTS, refused.refusal());
        assertEquals("test:other", refused.pool());
        assertFalse(ops.respec(state, ALICE, item, "test:skill", true));

        ops.addValue(state, ALICE, "test:other", 2);
        GuideOps.RespecPlan allowed = ops.respecPlan(state, ALICE, item, "test:skill");
        assertTrue(allowed.allowed());
        assertTrue(ops.respec(state, ALICE, item, "test:skill", true));
        assertEquals(1, state.spent(ALICE, "test:skill", TEAM));
        assertEquals(2, state.bonus(ALICE, "test:other", TEAM));
        assertEquals(0, rules.doneStages(data.item(item), state, ALICE, T0));
    }

    /** A daily or weekly round waits for the next world-day boundary, and max still caps total completions. */
    @Test
    void dailyAndWeeklyRoundsWaitForTheCalendarBoundary() {
        assertEquals(0, GuideRules.worldDay(0));
        assertEquals(1, GuideRules.worldDay(24000));
        assertEquals(1, GuideRules.resetBoundary(0, "daily"));
        assertEquals(7, GuideRules.resetBoundary(3, "weekly"));
        assertEquals(14, GuideRules.resetBoundary(7, "weekly"));

        GuideData data = data("{}", Map.of("chapters/p1.json", """
                {"book": "test:main", "items": {
                  "daily": {"stages": [{"tasks": [{"type": "checkmark"}],
                    "lifetime": {"reset": "daily", "max": 2}}]},
                  "weekly": {"stages": [{"tasks": [{"type": "checkmark"}],
                    "lifetime": {"reset": "weekly", "max": 2}}]}
                }}
                """));
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String daily = key("p1", "daily");
        String weekly = key("p1", "weekly");

        ops.advanceTask(state, ALICE, daily, 0, 0, 1);
        ops.completeStage(state, ALICE, T0, daily, LOW);
        assertEquals(1, state.resetAt(ALICE, daily, TEAM, 0));
        assertFalse(ops.sweepResets(state, 0));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, new GuideState.Time(24000, 0), daily).state());
        assertTrue(ops.sweepResets(state, 1));
        assertEquals(1, state.repeats(ALICE, daily, TEAM));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, new GuideState.Time(24000, 0), daily).state());
        ops.advanceTask(state, ALICE, daily, 0, 0, 1);
        ops.completeStage(state, ALICE, new GuideState.Time(24000, 0), daily, LOW);
        // the last allowed round does not schedule another: repeats + 1 has reached max (v1's count)
        assertNull(state.resetAt(ALICE, daily, TEAM, 0));
        assertFalse(ops.sweepResets(state, 2));
        assertEquals(1, state.repeats(ALICE, daily, TEAM));
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, new GuideState.Time(48000, 0), daily).state());

        GuideState.Time day3 = new GuideState.Time(3 * 24000L, 0);
        ops.advanceTask(state, ALICE, weekly, 0, 0, 1);
        ops.completeStage(state, ALICE, day3, weekly, LOW);
        assertEquals(7, state.resetAt(ALICE, weekly, TEAM, 0));
        ops.sweepResets(state, 6);
        assertEquals(GuideRules.State.DONE, rules.view(state, ALICE, day3, weekly).state());
        assertTrue(ops.sweepResets(state, 7));
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, day3, weekly).state());
    }

    /** Experience, level, spent, bonus, exchange and a pending reset all survive a save round trip. */
    @Test
    void jsonRoundTripKeepsPointsAndPendingResets() {
        GuideData data = data("""
                {"test:skill": {"owner": "team", "per_level": 100, "reset_on_death": true,
                  "exchange": {"xp_levels": 10}}}
                """, Map.of("chapters/p1.json", """
                {"book": "test:main", "items": {"daily": {"stages": [
                  {"tasks": [{"type": "checkmark"}], "lifetime": {"reset": "daily"}}]}}}
                """));
        GuideOps ops = new GuideOps(data);
        GuideState state = new GuideState();
        String item = key("p1", "daily");

        ops.addExperience(state, ALICE, "test:skill", 250);
        ops.addValue(state, ALICE, "test:skill", -1);
        ops.addValue(state, ALICE, "test:skill", 4);
        assertTrue(ops.exchange(state, ALICE, "test:skill", 10));
        ops.advanceTask(state, ALICE, item, 0, 0, 1);
        ops.completeStage(state, ALICE, T0, item, LOW);

        GuideState restored = GuideState.fromJson(state.toJson());
        assertEquals(50, restored.experience(ALICE, "test:skill", TEAM));
        assertEquals(2, restored.level(ALICE, "test:skill", TEAM));
        assertEquals(1, restored.spent(ALICE, "test:skill", TEAM));
        assertEquals(5, restored.bonus(ALICE, "test:skill", TEAM));
        assertEquals(1, restored.exchanges(ALICE, "test:skill", TEAM));
        assertEquals(1, restored.resetAt(ALICE, item, TEAM, 0));

        assertTrue(ops.resetOnDeath(restored, ALICE, "test:skill"));
        assertEquals(0, restored.level(ALICE, "test:skill", TEAM));
        assertEquals(0, restored.experience(ALICE, "test:skill", TEAM));
    }
}
