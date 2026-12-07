package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The strip's pure column arithmetic: the same numbers {@code plan} measures and the renderer draws by. */
class StripGeometryTest {

    @Test
    void taskCellsFitByTheir28pxPlusGap() {
        // one cell is 28px; a second needs its 4px gap as well (28 + 4 + 28 = 60)
        assertEquals(1, StripGeometry.taskPerRow(28));
        assertEquals(1, StripGeometry.taskPerRow(59));
        assertEquals(2, StripGeometry.taskPerRow(60));
        assertEquals(4, StripGeometry.taskPerRow(124));
        assertEquals(1, StripGeometry.taskPerRow(0));
    }

    @Test
    void rewardIconsAndChoiceSlotsFitByTheirSteps() {
        // two 16px icons with a 6px gap need 38px; two 20px choice slots with a 4px gap need 44px
        assertEquals(1, StripGeometry.fixedRewardPerRow(16));
        assertEquals(1, StripGeometry.fixedRewardPerRow(37));
        assertEquals(2, StripGeometry.fixedRewardPerRow(38));
        assertEquals(1, StripGeometry.choicePerRow(20));
        assertEquals(1, StripGeometry.choicePerRow(43));
        assertEquals(2, StripGeometry.choicePerRow(44));
    }

    @Test
    void rowsRoundUpAndEmptyNeedsNone() {
        assertEquals(0, StripGeometry.rowsFor(0, 4));
        assertEquals(1, StripGeometry.rowsFor(1, 4));
        assertEquals(1, StripGeometry.rowsFor(4, 4));
        assertEquals(2, StripGeometry.rowsFor(5, 4));
        assertEquals(3, StripGeometry.rowsFor(6, 2));
    }

    @Test
    void theSplitLeavesTheRuleItsRoom() {
        int w = 288;
        int padX = 8;
        int left = StripGeometry.splitLeftWidth(w, padX);
        int right = StripGeometry.splitRightWidth(w, padX);
        assertEquals(w / 2 - padX - 5, left);
        assertEquals(w - (w / 2 + 6) - padX, right);
        // left column ends 5px before the rule at w/2; the right column starts 6px after it
        assertTrue(padX + left + 5 == w / 2);
        assertTrue(w / 2 + 6 + right + padX == w);
        // narrow widths never cross the centre rule or the right edge
        int narrowLeft = StripGeometry.splitLeftWidth(80, 8);
        int narrowRight = StripGeometry.splitRightWidth(80, 8);
        assertEquals(27, narrowLeft);
        assertEquals(26, narrowRight);
        assertTrue(8 + narrowLeft <= 40);
        assertTrue(40 + 6 + narrowRight + 8 <= 80);
        assertEquals(0, StripGeometry.splitLeftWidth(16, 8));
        assertEquals(0, StripGeometry.splitRightWidth(16, 8));
    }

    @Test
    void taskColumnStacksGridHiddenAndAction() {
        // one task in a wide column: a single 27px cell row, nothing else
        assertEquals(StripGeometry.TASK_CELL_H, StripGeometry.taskColumnHeight(1, 0, false, 140));
        // six tasks at two to a row: three cell rows
        assertEquals(3 * StripGeometry.TASK_CELL_H, StripGeometry.taskColumnHeight(6, 0, false, 60));
        // the hidden count adds its row; the action adds its gap and button under whatever is there
        int gridAndHidden = StripGeometry.taskColumnHeight(6, 3, false, 60);
        assertEquals(3 * StripGeometry.TASK_CELL_H + 12, gridAndHidden);
        assertEquals(gridAndHidden + StripGeometry.GROUP_GAP + StripGeometry.ACTION_H,
                StripGeometry.taskColumnHeight(6, 3, true, 60));
        assertEquals(0, StripGeometry.taskColumnHeight(0, 0, false, 140));
    }

    @Test
    void rewardColumnStacksItsGroupsWithOneGapBetween() {
        assertEquals(0, StripGeometry.rewardColumnHeight(0, 0, 0, false, 140));
        // one fixed icon: one 20px row
        assertEquals(StripGeometry.REWARD_ROW_H, StripGeometry.rewardColumnHeight(1, 0, 0, false, 140));
        // fixed + choice + two text lines + claim, each group separated by the one gap
        int expected = StripGeometry.REWARD_ROW_H
                + StripGeometry.GROUP_GAP + StripGeometry.CHOICE_SLOT
                + StripGeometry.GROUP_GAP + 2 * 12
                + StripGeometry.GROUP_GAP + StripGeometry.ACTION_H;
        assertEquals(expected, StripGeometry.rewardColumnHeight(1, 1, 2, true, 140));
        // a claim on its own (the skill unlock) is just the button
        assertEquals(StripGeometry.ACTION_H, StripGeometry.rewardColumnHeight(0, 0, 0, true, 140));
        // choices wrap at two to a narrow row
        assertEquals(2 * StripGeometry.CHOICE_SLOT, StripGeometry.rewardColumnHeight(0, 3, 0, false, 44));
    }
}
