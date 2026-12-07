package com.kuronami.questtree.client;

/**
 * The quest strip's pure column arithmetic (Wave 9B): how many cells fit a column, how the split halves are cut
 * and how tall each column stacks. Kept free of Minecraft types so the numbers can be unit-tested without the
 * game; {@link QuestBand} reads them when it measures and draws.
 */
final class StripGeometry {

    /** The height of the strip's one-line actions (the claim and the task hand-in). */
    static final int ACTION_H = 18;
    /** One task cell: a 16px icon over its compact progress, 28px wide, neighbours 4px apart. */
    static final int TASK_CELL_W = 28;
    static final int TASK_CELL_GAP = 4;
    static final int TASK_CELL_H = 27;
    /** Fixed rewards step 22px (a 16px icon and 6px between), in rows 20px tall. */
    static final int REWARD_STEP = 22;
    static final int REWARD_ROW_H = 20;
    /** Choice rewards are 20px slots stepping 24px, in rows 20px tall. */
    static final int CHOICE_SLOT = 20;
    static final int CHOICE_STEP = 24;
    /** The gap between two stacked groups in a reward column. */
    static final int GROUP_GAP = 4;

    private StripGeometry() {
    }

    /** Task cells that fit one row of {@code colW}: each cell is 28px with a 4px gap after it but the last. */
    static int taskPerRow(int colW) {
        return Math.max(1, (Math.max(0, colW) + TASK_CELL_GAP) / (TASK_CELL_W + TASK_CELL_GAP));
    }

    /** Fixed reward icons (16px, 6px apart) that fit one row of {@code colW}. */
    static int fixedRewardPerRow(int colW) {
        return Math.max(1, (Math.max(0, colW) + 6) / REWARD_STEP);
    }

    /** Choice slots (20px, 4px apart) that fit one row of {@code colW}. */
    static int choicePerRow(int colW) {
        return Math.max(1, (Math.max(0, colW) + 4) / CHOICE_STEP);
    }

    /** Rows needed for {@code count} cells at {@code perRow} to a row; no cells need no rows. */
    static int rowsFor(int count, int perRow) {
        if (count <= 0) {
            return 0;
        }
        int per = Math.max(1, perRow);
        return (count + per - 1) / per;
    }

    /** The left half's width in the split body: the strip's middle less the rule's breathing room. */
    static int splitLeftWidth(int w, int padX) {
        return Math.max(0, w / 2 - padX - 5);
    }

    /** The right half's width in the split body, measured from just right of the central rule. */
    static int splitRightWidth(int w, int padX) {
        return Math.max(0, w - (w / 2 + 6) - padX);
    }

    /** The task column under its heading: the icon grid, the hidden count and the one action button. */
    static int taskColumnHeight(int shown, int hidden, boolean hasAction, int colW) {
        int h = rowsFor(shown, taskPerRow(colW)) * TASK_CELL_H + (hidden > 0 ? 12 : 0);
        return hasAction ? h + (h > 0 ? GROUP_GAP : 0) + ACTION_H : h;
    }

    /** The reward column under its heading: fixed icons, choice slots, text lines and the claim, stacked. */
    static int rewardColumnHeight(int fixed, int choice, int textLines, boolean claim, int colW) {
        int h = rowsFor(fixed, fixedRewardPerRow(colW)) * REWARD_ROW_H;
        int choiceH = rowsFor(choice, choicePerRow(colW)) * CHOICE_SLOT;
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
