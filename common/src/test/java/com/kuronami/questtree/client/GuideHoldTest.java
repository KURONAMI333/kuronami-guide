package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure timing and cancellation checks for {@link GuideHold}. */
class GuideHoldTest {

    @Test
    void idleStartsEmpty() {
        GuideHold hold = new GuideHold();
        assertFalse(hold.active());
        assertNull(hold.target());
        assertEquals(0f, hold.progress(1000L));
        assertFalse(hold.due(1000L));
    }

    @Test
    void dueOnlyAtFullHoldDuration() {
        GuideHold hold = new GuideHold();
        hold.begin(1000L, "machines/melter");
        assertTrue(hold.active());
        assertEquals("machines/melter", hold.target());
        assertFalse(hold.due(1000L + GuideHold.HOLD_MS - 1));
        assertTrue(hold.due(1000L + GuideHold.HOLD_MS));
        assertEquals(1f, hold.progress(1000L + GuideHold.HOLD_MS + 200));
    }

    @Test
    void progressScalesLinearlyBetweenZeroAndOne() {
        GuideHold hold = new GuideHold();
        hold.begin(2000L, "basics/ores");
        assertEquals(0f, hold.progress(2000L), 1e-4f);
        assertEquals(0.5f, hold.progress(2000L + GuideHold.HOLD_MS / 2), 0.01f);
        assertEquals(1f, hold.progress(2000L + GuideHold.HOLD_MS), 1e-4f);
    }

    @Test
    void finishedClearsActiveHoldAndPreventsSecondFire() {
        GuideHold hold = new GuideHold();
        hold.begin(500L, "machines/press");
        assertTrue(hold.due(500L + GuideHold.HOLD_MS));
        hold.finished();
        assertFalse(hold.active());
        assertNull(hold.target());
        assertFalse(hold.due(500L + GuideHold.HOLD_MS + 500));
        assertEquals(0f, hold.progress(500L + GuideHold.HOLD_MS + 500));
    }

    @Test
    void cancelDiscardsEarlyReleaseAndAllowsFreshHold() {
        GuideHold hold = new GuideHold();
        hold.begin(100L, "machines/melter");
        assertFalse(hold.due(300L));
        hold.cancel();
        assertFalse(hold.active());
        assertNull(hold.target());

        hold.begin(400L, "machines/pipe");
        assertTrue(hold.active());
        assertEquals("machines/pipe", hold.target());
        assertFalse(hold.due(400L + GuideHold.HOLD_MS - 1));
        assertTrue(hold.due(400L + GuideHold.HOLD_MS));
    }

    @Test
    void progressClampsToZeroIfClockStepsBackward() {
        GuideHold hold = new GuideHold();
        hold.begin(5000L, "machines/melter");
        assertEquals(0f, hold.progress(4500L), 1e-4f);
        assertFalse(hold.due(4500L));
    }
}
