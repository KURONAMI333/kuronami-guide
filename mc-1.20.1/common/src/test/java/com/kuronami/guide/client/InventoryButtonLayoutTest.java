package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryButtonLayoutTest {

    @Test
    void sitsCentredOverThePlayerPreview() {
        assertEquals(40, InventoryButtonLayout.x(0));
        assertEquals(240, InventoryButtonLayout.x(200));
    }

    @Test
    void sitsAtTheTopLeavingRoomForTabs() {
        assertEquals(2, InventoryButtonLayout.y(100));
        assertTrue(InventoryButtonLayout.fits(48));
        assertTrue(!InventoryButtonLayout.fits(47));
    }

    @Test
    void creativeSitsAtThePanelsTopLeftWhenTheTabRoomIsFree() {
        assertEquals(204, InventoryButtonLayout.creativeX(200, 100));
        assertEquals(2, InventoryButtonLayout.creativeY(200, 100));
        assertTrue(InventoryButtonLayout.creativeFits(200, 100));
        assertEquals(204, InventoryButtonLayout.creativeX(200, 70));
    }

    @Test
    void creativeStepsRightOfNeoForgesArrowsWhenTheTopIsTight() {
        // NeoForge's creative arrows take leftPos..leftPos+20 at the top: below 70 the button goes right of them
        assertEquals(224, InventoryButtonLayout.creativeX(200, 67));
        assertEquals(224, InventoryButtonLayout.creativeX(200, 48));
        assertEquals(2, InventoryButtonLayout.creativeY(200, 67));
        assertTrue(InventoryButtonLayout.creativeFits(200, 48));
    }

    @Test
    void creativeHidesWhenTheTopHasNoRoomAtAll() {
        assertTrue(!InventoryButtonLayout.creativeFits(200, 47));
        assertTrue(!InventoryButtonLayout.creativeFits(200, 40));
    }
}
