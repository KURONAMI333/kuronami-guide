package com.kuronami.guide.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The one comparison every registered condition goes through (STAGE4_API_DESIGN section 2): a reading that
 * cannot be made ({@link Double#NaN}) never satisfies a condition, and with no bounds written a reading
 * satisfies when it is not zero — the boolean shape.
 */
class ConditionGaugeWithinTest {

    @Test
    void nanNeverSatisfies() {
        assertFalse(ConditionGauge.within(Double.NaN, null, null));
        assertFalse(ConditionGauge.within(Double.NaN, 0.0, null));
        assertFalse(ConditionGauge.within(Double.NaN, null, 10.0));
        assertFalse(ConditionGauge.within(Double.NaN, 0.0, 10.0));
    }

    @Test
    void noBoundsReadsTheBooleanShape() {
        assertFalse(ConditionGauge.within(0, null, null));
        assertTrue(ConditionGauge.within(1, null, null));
        assertTrue(ConditionGauge.within(-3, null, null));
        assertTrue(ConditionGauge.within(0.5, null, null));
    }

    @Test
    void boundsAreInclusiveOnBothEnds() {
        assertTrue(ConditionGauge.within(5, 5.0, null));
        assertTrue(ConditionGauge.within(5, null, 5.0));
        assertTrue(ConditionGauge.within(5, 5.0, 5.0));
        assertTrue(ConditionGauge.within(5, 1.0, 10.0));
        assertFalse(ConditionGauge.within(4.999, 5.0, null));
        assertFalse(ConditionGauge.within(5.001, null, 5.0));
        assertFalse(ConditionGauge.within(5, 6.0, 10.0));
        assertFalse(ConditionGauge.within(5, 1.0, 4.0));
    }
}
