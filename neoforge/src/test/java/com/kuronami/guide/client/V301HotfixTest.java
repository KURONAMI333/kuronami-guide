package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class V301HotfixTest {

    @Test
    void tooltipBackgroundForcesFullOpacityWhilePreservingThemeRgb() {
        assertEquals(0xFFF7F0DE, Ui.opaqueTooltipColor(0xF2F7F0DE));
        assertEquals(0xFF231E1B, Ui.opaqueTooltipColor(0xF5231E1B));
        assertEquals(0xFF123456, Ui.opaqueTooltipColor(0x00123456));
        assertEquals(0xFFFFFFFF, Ui.opaqueTooltipColor(0xFFFFFFFF));
    }

    @Test
    void boardBackReturnsToSpreadIndexOnlyWhenParentIndexExists() {
        assertTrue(BookSpreadIndexScreen.canReturnToSpreadIndex(true, true, 2, false));
        assertTrue(BookSpreadIndexScreen.canReturnToSpreadIndex(true, true, 1, true));
        assertTrue(BookSpreadIndexScreen.canReturnToSpreadIndex(true, true, 4, true));
        assertFalse(BookSpreadIndexScreen.canReturnToSpreadIndex(true, true, 1, false));
        assertFalse(BookSpreadIndexScreen.canReturnToSpreadIndex(true, false, 3, true));
        assertFalse(BookSpreadIndexScreen.canReturnToSpreadIndex(false, true, 3, true));
    }
}
