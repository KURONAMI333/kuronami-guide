package com.kuronami.guide.state;

import com.kuronami.guide.data.Condition;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** §7-5: the pure layer answers v2 conditions itself and hands every other type to the game-side port. */
class GuideConditionPortTest {

    private static final GuideData DATA = GuideDataReader.read("test", Map.of("books/main.json", """
            {"values": {"test:insight": {"owner": "team", "start": 0}}}
            """), Map.of("chapters/p1.json", "{\"book\":\"test:main\",\"items\":{}}"));
    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Time NOW = new GuideState.Time(0, 0);

    private static final Condition ITEM = Condition.of(com.google.gson.JsonParser.parseString(
            "{\"type\":\"item\",\"item\":\"minecraft:stone\"}"));
    private static final Condition ADVANCEMENT = Condition.of(com.google.gson.JsonParser.parseString(
            "{\"type\":\"advancement\",\"advancement\":\"test:done\"}"));

    private static GuideState stateWithInsight() {
        GuideState state = new GuideState();
        state.setValue(ALICE, "test:insight", GuideState.Scope.TEAM, 3);
        return state;
    }

    /** Without a port an unknown kind is unsatisfied, exactly as v1 treated a condition it could not read. */
    @Test
    void unknownKindFailsWithoutAPort() {
        GuideRules rules = new GuideRules(DATA, Set.of());
        GuideState state = stateWithInsight();
        assertFalse(rules.evaluate(ITEM, state, ALICE, NOW));
        assertFalse(rules.evaluate(Condition.all(java.util.List.of(ITEM), null), state, ALICE, NOW));
        assertTrue(rules.evaluate(Condition.any(java.util.List.of(Condition.value("test:insight", 3.0, null), ITEM), 1),
                state, ALICE, NOW));
    }

    /** With a port the unknown leaf goes to the game, including inside all/any/not. */
    @Test
    void unknownKindIsDelegatedToThePort() {
        GuideState state = stateWithInsight();
        AtomicInteger calls = new AtomicInteger();
        GameConditions port = (leaf, s, actor, now) -> {
            calls.incrementAndGet();
            assertEquals("item", leaf.type());
            assertEquals("minecraft:stone", leaf.raw().get("item").getAsString());
            assertEquals(ALICE, actor);
            assertEquals(NOW, now);
            return true;
        };
        GuideRules rules = new GuideRules(DATA, Set.of(), port);
        assertTrue(rules.evaluate(ITEM, state, ALICE, NOW));
        assertTrue(rules.evaluate(Condition.all(java.util.List.of(ITEM), null), state, ALICE, NOW));
        assertTrue(rules.evaluate(Condition.any(java.util.List.of(ITEM), 1), state, ALICE, NOW));
        assertFalse(rules.evaluate(Condition.of(com.google.gson.JsonParser.parseString(
                "{\"not\":{\"type\":\"item\",\"item\":\"minecraft:stone\"}}")), state, ALICE, NOW));
        assertEquals(4, calls.get());
    }

    /** v2's three kinds and the combinators are evaluated here even when the port would answer differently. */
    @Test
    void v2KindsNeverReachThePort() {
        AtomicInteger calls = new AtomicInteger();
        GuideRules rules = new GuideRules(DATA, Set.of("create"), (leaf, s, actor, now) -> {
            calls.incrementAndGet();
            return false;
        });
        GuideState state = stateWithInsight();
        assertTrue(rules.evaluate(Condition.value("test:insight", 3.0, null), state, ALICE, NOW));
        assertTrue(rules.evaluate(Condition.modLoaded("create"), state, ALICE, NOW));
        assertFalse(rules.evaluate(Condition.modLoaded("missing"), state, ALICE, NOW));
        assertEquals(0, calls.get(), "value and mod_loaded are pure");

        GuideData withItem = GuideDataReader.read("test", Map.of("books/main.json", "{}"),
                Map.of("chapters/p1.json", """
                        {"book":"test:main","items":{"q":{"stages":[{"tasks":[{"type":"checkmark"}]}]}}}
                        """));
        GuideRules itemRules = new GuideRules(withItem, Set.of(), (leaf, s, actor, now) -> {
            calls.incrementAndGet();
            return false;
        });
        assertFalse(itemRules.evaluate(Condition.itemStage("test:p1/q", 1.0, null), state, ALICE, NOW));
        new GuideOps(withItem, itemRules).completeStage(state, ALICE, NOW, "test:p1/q", new java.util.Random());
        assertTrue(itemRules.evaluate(Condition.itemStage("test:p1/q", 1.0, null), state, ALICE, NOW));
        assertEquals(0, calls.get(), "item_stage is pure");
    }

    /** A leaf with no readable type is not sent to the port; it stays unsatisfied. */
    @Test
    void emptyLeafIsNotDelegated() {
        Condition empty = new Condition(Condition.Op.LEAF, java.util.List.of(), null,
                new Condition.Leaf(null, null, null, null, null, null, new com.google.gson.JsonObject()),
                new com.google.gson.JsonObject());
        GuideRules rules = new GuideRules(DATA, Set.of(), (leaf, s, actor, now) -> true);
        assertFalse(rules.evaluate(empty, stateWithInsight(), ALICE, NOW));
        assertNull(empty.leaf().type());
    }
}
