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
        // two 22px slots with a 4px gap need 48px, for fixed rewards and choices alike
        assertEquals(1, StripGeometry.fixedRewardPerRow(22));
        assertEquals(1, StripGeometry.fixedRewardPerRow(37));
        assertEquals(1, StripGeometry.fixedRewardPerRow(47));
        assertEquals(2, StripGeometry.fixedRewardPerRow(48));
        assertEquals(1, StripGeometry.choicePerRow(22));
        assertEquals(1, StripGeometry.choicePerRow(43));
        assertEquals(1, StripGeometry.choicePerRow(47));
        assertEquals(2, StripGeometry.choicePerRow(48));
    }

    @Test
    void everyKindSharesThe22pxSlot() {
        assertEquals(22, StripGeometry.SLOT);
        assertEquals(4, StripGeometry.SLOT_GAP);
        assertEquals(26, StripGeometry.SLOT_STEP);
        assertEquals(35, StripGeometry.TASK_CELL_H);
        assertEquals(22, StripGeometry.REWARD_SLOT);
        assertEquals(26, StripGeometry.REWARD_STEP);
        assertEquals(22, StripGeometry.REWARD_ROW_H);
        assertEquals(22, StripGeometry.CHOICE_SLOT);
        assertEquals(26, StripGeometry.CHOICE_STEP);
        assertEquals(104, StripGeometry.SPLIT_HALF_MAX);
        // slot rows: one row is one slot, each later row adds its 4px gap, no rows need nothing
        assertEquals(0, StripGeometry.slotRowsHeight(0, StripGeometry.SLOT, StripGeometry.SLOT_GAP));
        assertEquals(22, StripGeometry.slotRowsHeight(1, StripGeometry.SLOT, StripGeometry.SLOT_GAP));
        assertEquals(48, StripGeometry.slotRowsHeight(2, StripGeometry.SLOT, StripGeometry.SLOT_GAP));
        assertEquals(74, StripGeometry.slotRowsHeight(3, StripGeometry.SLOT, StripGeometry.SLOT_GAP));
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
        // a wide page caps each half at 104px from the central rule instead of spreading to the sheet's edges
        assertEquals(StripGeometry.SPLIT_HALF_MAX, StripGeometry.splitLeftWidth(290, 8));
        assertEquals(StripGeometry.SPLIT_HALF_MAX, StripGeometry.splitRightWidth(290, 8));
        assertEquals(StripGeometry.SPLIT_HALF_MAX, StripGeometry.splitLeftWidth(288, 8));
        assertEquals(StripGeometry.SPLIT_HALF_MAX, StripGeometry.splitRightWidth(288, 8));
        // a narrow card still gets the whole available half: left ends 5px before the rule at w/2,
        // the right column starts 6px after it
        int w = 176;
        int padX = 8;
        int left = StripGeometry.splitLeftWidth(w, padX);
        int right = StripGeometry.splitRightWidth(w, padX);
        assertEquals(w / 2 - padX - 5, left);
        assertEquals(w - (w / 2 + 6) - padX, right);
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
        // one fixed icon: one 22px slot row
        assertEquals(StripGeometry.REWARD_ROW_H, StripGeometry.rewardColumnHeight(1, 0, 0, false, 140));
        // fixed + choice + two text lines + claim, each group separated by the one gap
        int expected = StripGeometry.REWARD_ROW_H
                + StripGeometry.GROUP_GAP + StripGeometry.CHOICE_SLOT
                + StripGeometry.GROUP_GAP + 2 * 12
                + StripGeometry.GROUP_GAP + StripGeometry.ACTION_H;
        assertEquals(expected, StripGeometry.rewardColumnHeight(1, 1, 2, true, 140));
        // a claim on its own (the skill unlock) is just the button
        assertEquals(StripGeometry.ACTION_H, StripGeometry.rewardColumnHeight(0, 0, 0, true, 140));
        // choices wrap at two to a narrow row: two slot rows plus the gap between them
        assertEquals(StripGeometry.slotRowsHeight(2, StripGeometry.CHOICE_SLOT, StripGeometry.SLOT_GAP),
                StripGeometry.rewardColumnHeight(0, 3, 0, false, 48));
        // at 44px only one 22px slot fits a row, so three choices stack three rows
        assertEquals(74, StripGeometry.rewardColumnHeight(0, 3, 0, false, 44));
    }
}
