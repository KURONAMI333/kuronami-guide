package com.kuronami.questtree.client;

/**
 * The hold bar the item tooltip draws while the guide key is down: a row of short cells that fill as the hold runs
 * (2026-12-06, ATM10). Pure arithmetic, so the test can pin how many cells are filled without a screen.
 */
final class HoldBar {

    /** How many cells the bar has. */
    static final int CELLS = 24;

    private HoldBar() {
    }

    /** How many of {@code total} cells are filled at {@code progress}; a progress outside 0..1 is clamped. */
    static int filledSegments(float progress, int total) {
        if (total <= 0) {
            return 0;
        }
        float p = Math.max(0f, Math.min(1f, progress));
        return Math.max(0, Math.min(total, Math.round(p * total)));
    }

    /** The whole bar as one run of cells, filled then empty, so the tooltip and the test read the same text. */
    static String bar(float progress) {
        int filled = filledSegments(progress, CELLS);
        return "|".repeat(filled) + "|".repeat(CELLS - filled);
    }

    /**
     * The text the tooltip's hint line carries: the key's hint alone while the key is up, and the key, a space and the
     * bar while it is held. The held line takes the hint's place, so the tooltip never grows a second line under the
     * pointer. Kept with the bar's arithmetic so the test can pin that one line without a client.
     */
    static String hintLine(String keyText, float progress, boolean holding) {
        return holding ? keyText + " " + bar(progress) : keyText;
    }
}
