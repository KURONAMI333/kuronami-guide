package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The page viewport must not shorten its own scroll limit or let hidden rows be pressed. */
class GuideScrollTest {

    @Test
    void scrollLimitUsesTheUnshiftedBottom() {
        assertEquals(100, GuideScroll.maxScroll(600, 0, 500));
        assertEquals(100, GuideScroll.maxScroll(500, 100, 500));
        assertEquals(0, GuideScroll.maxScroll(400, 100, 500));
    }

    @Test
    void rowsOutsideTheScissorAreNotClickable() {
        assertFalse(GuideScroll.visible(484, 16, 500, 700));
        assertTrue(GuideScroll.visible(490, 16, 500, 700));
        assertTrue(GuideScroll.visible(695, 16, 500, 700));
        assertFalse(GuideScroll.visible(704, 16, 500, 700));
    }
}
