package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The hold bar in the item tooltip: how many of its cells are filled at a given progress. */
class ItemTooltipHoldTest {

    @Test
    void anEmptyHoldFillsNothing() {
        assertEquals(0, HoldBar.filledSegments(0f, HoldBar.CELLS));
    }

    @Test
    void aFullHoldFillsEveryCell() {
        assertEquals(HoldBar.CELLS, HoldBar.filledSegments(1f, HoldBar.CELLS));
    }

    @Test
    void halfTheHoldFillsHalfTheCells() {
        assertEquals(HoldBar.CELLS / 2, HoldBar.filledSegments(0.5f, HoldBar.CELLS));
    }

    @Test
    void progressOutsideTheRangeIsClamped() {
        assertEquals(0, HoldBar.filledSegments(-0.4f, HoldBar.CELLS));
        assertEquals(HoldBar.CELLS, HoldBar.filledSegments(2.5f, HoldBar.CELLS));
    }

    @Test
    void aBarWithoutCellsFillsNothing() {
        assertEquals(0, HoldBar.filledSegments(0.9f, 0));
    }

    @Test
    void theBarHasTwentyFourCells() {
        assertEquals(24, HoldBar.CELLS);
    }
}
