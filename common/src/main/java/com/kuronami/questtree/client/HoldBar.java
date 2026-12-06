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
}
