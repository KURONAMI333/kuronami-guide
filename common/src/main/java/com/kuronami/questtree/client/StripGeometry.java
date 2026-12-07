package com.kuronami.questtree.client;

/**
 * The quest strip's pure column arithmetic: how many cells fit a column, how the split halves are cut
 * and how tall each column stacks. Kept free of Minecraft types so the numbers can be unit-tested without the
 * game; {@link QuestBand} reads them when it measures and draws.
 */
final class StripGeometry {

    /** The height of the strip's one-line actions (the claim and the task hand-in). */
    static final int ACTION_H = 18;
    /** One shared Minecraft-like slot: tasks, fixed rewards and choices all draw a 22px slot with a 16px icon inside. */
    static final int SLOT = 22;
    static final int SLOT_GAP = 4;
    static final int SLOT_STEP = SLOT + SLOT_GAP;
    /** One task cell: the 22px slot over its compact progress, 28px wide, neighbours 4px apart. */
    static final int TASK_CELL_W = 28;
    static final int TASK_CELL_GAP = 4;
    static final int TASK_CELL_H = SLOT + 2 + 11;
    /** Fixed rewards use the shared slot, in rows one slot tall. */
    static final int REWARD_SLOT = SLOT;
    static final int REWARD_STEP = SLOT_STEP;
    static final int REWARD_ROW_H = SLOT;
    /** Choice rewards use the shared slot too, so fixed and choice rows read the same. */
    static final int CHOICE_SLOT = SLOT;
    static final int CHOICE_STEP = SLOT_STEP;
    /** The gap between two stacked groups in a reward column. */
    static final int GROUP_GAP = 4;
    /** On a wide page each split half stays within this of the central rule, instead of spreading to the edges. */
    static final int SPLIT_HALF_MAX = 104;

    private StripGeometry() {
    }

    /** Task cells that fit one row of {@code colW}: each cell is 28px with a 4px gap after it but the last. */
    static int taskPerRow(int colW) {
        return Math.max(1, (Math.max(0, colW) + TASK_CELL_GAP) / (TASK_CELL_W + TASK_CELL_GAP));
    }

    /** Fixed reward slots (22px, 4px apart) that fit one row of {@code colW}. */
    static int fixedRewardPerRow(int colW) {
        return Math.max(1, (Math.max(0, colW) + SLOT_GAP) / REWARD_STEP);
    }

    /** Choice slots (22px, 4px apart) that fit one row of {@code colW}. */
    static int choicePerRow(int colW) {
        return Math.max(1, (Math.max(0, colW) + SLOT_GAP) / CHOICE_STEP);
    }

    /** Rows needed for {@code count} cells at {@code perRow} to a row; no cells need no rows. */
    static int rowsFor(int count, int perRow) {
        if (count <= 0) {
            return 0;
        }
        int per = Math.max(1, perRow);
        return (count + per - 1) / per;
    }

    /** The height of {@code rows} slot rows: the slots plus the gaps between them, and nothing for no rows. */
    static int slotRowsHeight(int rows, int slotH, int gap) {
        return rows <= 0 ? 0 : rows * slotH + (rows - 1) * gap;
    }

    /** The left half's width in the split body: the strip's middle less the rule's breathing room, capped near it. */
    static int splitLeftWidth(int w, int padX) {
        return Math.min(SPLIT_HALF_MAX, Math.max(0, w / 2 - padX - 5));
    }

    /** The right half's width in the split body, measured from just right of the central rule, capped near it. */
    static int splitRightWidth(int w, int padX) {
        return Math.min(SPLIT_HALF_MAX, Math.max(0, w - (w / 2 + 6) - padX));
    }

    /** The task column under its heading: the icon grid, the hidden count and the one action button. */
    static int taskColumnHeight(int shown, int hidden, boolean hasAction, int colW) {
        int h = rowsFor(shown, taskPerRow(colW)) * TASK_CELL_H + (hidden > 0 ? 12 : 0);
        return hasAction ? h + (h > 0 ? GROUP_GAP : 0) + ACTION_H : h;
    }

    /** The reward column under its heading: fixed slots, choice slots, text lines and the claim, stacked. */
    static int rewardColumnHeight(int fixed, int choice, int textLines, boolean claim, int colW) {
        int h = slotRowsHeight(rowsFor(fixed, fixedRewardPerRow(colW)), REWARD_SLOT, SLOT_GAP);
        int choiceH = slotRowsHeight(rowsFor(choice, choicePerRow(colW)), CHOICE_SLOT, SLOT_GAP);
        if (choiceH > 0) {
            h += (h > 0 ? GROUP_GAP : 0) + choiceH;
        }
        if (textLines > 0) {
            h += (h > 0 ? GROUP_GAP : 0) + textLines * 12;
        }
        if (claim) {
            h += (h > 0 ? GROUP_GAP : 0) + ACTION_H;
        }
        return h;
    }
}
