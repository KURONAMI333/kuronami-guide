package com.kuronami.guide.data;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STAGE4_API_DESIGN section 2: every leaf keeps its min/max as a double, and a bound that cannot be read as a
 * finite number invalidates the whole condition instead of silently dropping the bound (the old {@code value}
 * leaf dropped a broken bound and opened its gate).
 */
class ConditionBoundsTest {

    private static Condition leaf(String json) {
        return Condition.of(JsonParser.parseString(json));
    }

    @Test
    void everyKindKeepsItsBounds() {
        Condition itemStage = leaf("""
                {"type": "item_stage", "item": "test:p1/q", "min": 1, "max": 3}""");
        assertEquals(1.0, itemStage.leaf().min());
        assertEquals(3.0, itemStage.leaf().max());

        Condition value = leaf("""
                {"type": "value", "value": "test:insight", "min": 2}""");
        assertEquals(2.0, value.leaf().min());
        assertNull(value.leaf().max());

        Condition spent = leaf("""
                {"type": "spent_value", "value": "test:insight", "min": 4}""");
        assertEquals("test:insight", spent.leaf().value());
        assertEquals(4.0, spent.leaf().min());

        Condition addon = leaf("""
                {"type": "example:tank_level", "args": {"machine": "example:press"}, "min": 1000, "max": 2000}""");
        assertEquals(1000.0, addon.leaf().min());
        assertEquals(2000.0, addon.leaf().max());

        Condition mods = leaf("""
                {"type": "mod_loaded", "mod": "example", "min": 1}""");
        assertEquals(1.0, mods.leaf().min());
    }

    @Test
    void anAdvancementLeafKeepsItsTarget() {
        Condition c = leaf("""
                {"type": "advancement", "advancement": "minecraft:story/root"}""");
        assertEquals("advancement", c.leaf().type());
        assertEquals("minecraft:story/root", c.leaf().value());
        Condition built = Condition.advancement("minecraft:story/root");
        assertEquals("advancement", built.leaf().type());
        assertEquals("minecraft:story/root", built.raw().get("advancement").getAsString());
    }

    @Test
    void fractionalBoundsAreKeptAsDoubles() {
        Condition c = leaf("""
                {"type": "value", "value": "test:insight", "min": 2.5, "max": 3.75}""");
        assertEquals(2.5, c.leaf().min());
        assertEquals(3.75, c.leaf().max());
    }

    @Test
    void unreadableBoundsInvalidateTheWholeCondition() {
        assertTrue(Condition.isInvalid(leaf("""
                {"type": "value", "value": "test:insight", "min": "5"}""")), "a string bound is not a number");
        assertTrue(Condition.isInvalid(leaf("""
                {"type": "value", "value": "test:insight", "max": true}""")), "a boolean bound is not a number");
        assertTrue(Condition.isInvalid(leaf("""
                {"type": "item_stage", "item": "test:p1/q", "min": {"deep": 1}}""")));
        assertTrue(Condition.isInvalid(leaf("""
                {"type": "example:tank_level", "min": 1e999}""")), "a number beyond double range is unreadable");
        assertTrue(Condition.isInvalid(leaf("""
                {"type": "example:tank_level", "min": null}""")), "a written null bound is not a number");
    }

    @Test
    void absentBoundsStayAbsent() {
        Condition c = leaf("""
                {"type": "example:enabled"}""");
        assertNull(c.leaf().min());
        assertNull(c.leaf().max());
        assertTrue(!Condition.isInvalid(c));
    }
}
