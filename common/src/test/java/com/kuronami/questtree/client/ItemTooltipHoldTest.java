package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void theHintLineIsOneLineWhetherHeldOrNot() {
        assertEquals(1, (int) HoldBar.hintLine("G", 0f, false).lines().count());
        assertEquals(1, (int) HoldBar.hintLine("G", 0.5f, true).lines().count());
        assertEquals(1, (int) HoldBar.hintLine("G", 1f, true).lines().count());
    }

    @Test
    void whileHoldingTheLineIsTheKeyAndTheBar() {
        String held = HoldBar.hintLine("G", 0.5f, true);
        // while held the key and the bar take the hint's place on the same line
        assertTrue(held.startsWith("G "));
        assertEquals(HoldBar.CELLS, held.chars().filter(c -> c == '|').count());
    }
}
