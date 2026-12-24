package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    @Test
    void shelfPacksFourColumnsFromTheLeftEdge() {
        assertEquals(4, InventoryButtonLayout.shelfX(0));
        assertEquals(26, InventoryButtonLayout.shelfX(1));
        assertEquals(70, InventoryButtonLayout.shelfX(3));
        assertEquals(4, InventoryButtonLayout.shelfX(4));
        assertEquals(4, InventoryButtonLayout.shelfY(0, false));
        assertEquals(4, InventoryButtonLayout.shelfY(3, false));
        assertEquals(26, InventoryButtonLayout.shelfY(4, false));
    }

    @Test
    void shelfMovesBelowFtbLibrarysSidebarWhenItIsInstalled() {
        assertEquals(26, InventoryButtonLayout.shelfY(0, true));
        assertEquals(26, InventoryButtonLayout.shelfY(3, true));
        assertEquals(48, InventoryButtonLayout.shelfY(4, true));
    }

    @Test
    void shelfHidesWhenThePanelNoLongerLeavesRoomAtTheLeftEdge() {
        assertTrue(InventoryButtonLayout.shelfFits(4, 26));
        assertTrue(!InventoryButtonLayout.shelfFits(4, 25));
        assertTrue(InventoryButtonLayout.shelfFits(70, 92));
        assertTrue(!InventoryButtonLayout.shelfFits(70, 91));
    }

    @Test
    void availableLeftRespectsOpenRecipeBookInSurvivalInventory() {
        // Closed at 427 wide: centered panel sits at x=125 -> full 125px left room
        assertEquals(125, InventoryButtonLayout.availableLeft(427, 125, true));
        // Open at 427 wide: panel shifts right to x=202 -> recipe book takes 151px -> left edge is 51
        assertEquals(51, InventoryButtonLayout.availableLeft(427, 202, true));
        assertTrue(InventoryButtonLayout.shelfFits(4, 51));
        assertTrue(!InventoryButtonLayout.shelfFits(48, 51));
        // Creative screen has no recipe book shift
        assertEquals(202, InventoryButtonLayout.availableLeft(427, 202, false));
    }

    @Test
    void shelfExclusionBoundsAnchorAtScreenLeftAndFollowVisibleButtons() {
        // Single book at (4,4)..(24,24) -> exclusion box (0,0,26,26)
        assertArrayEquals(new int[]{0, 0, 26, 26},
                InventoryButtonLayout.shelfExclusionBounds(1, 427, 125, true, false));
        // Six books -> 4 cols (maxRight=90), 2 rows (maxBottom=46) -> (0,0,92,48)
        assertArrayEquals(new int[]{0, 0, 92, 48},
                InventoryButtonLayout.shelfExclusionBounds(6, 427, 125, true, false));
        // Below FTB Library sidebar -> starts at y=24 (26-2), height 24 (24..48)
        assertArrayEquals(new int[]{0, 24, 26, 24},
                InventoryButtonLayout.shelfExclusionBounds(1, 427, 125, true, true));
        // Recipe book open shrinking availableLeft to 51 -> only 2 cols fit (x=4..24, x=26..46 -> maxRight=46)
        assertArrayEquals(new int[]{0, 0, 48, 26},
                InventoryButtonLayout.shelfExclusionBounds(4, 427, 202, true, false));
        // Zero buttons or too narrow -> no exclusion area
        assertNull(InventoryButtonLayout.shelfExclusionBounds(0, 427, 125, true, false));
        assertNull(InventoryButtonLayout.shelfExclusionBounds(1, 427, 20, false, false));
    }
}
