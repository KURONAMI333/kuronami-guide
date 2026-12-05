package com.kuronami.questtree.client;

/**
 * A key held down until it opens a page, kept apart from the screen so a plain press can be told from a hold. The ring
 * the player sees reads {@link #progress(long)}; nothing opens before {@link #HOLD_MS}, and letting go first cancels.
 */
final class GuideHold {

    /** How long the key stays down before the page opens. */
    static final long HOLD_MS = 450;

    private long startedAt = -1;
    private String target;

    /** Starts a hold at {@code now} for a page that was already resolved; a second call replaces the first. */
    void begin(long now, String target) {
        this.startedAt = now;
        this.target = target;
    }

    /** Whether a key is being held towards a page. */
    boolean active() {
        return startedAt >= 0;
    }

    /** The page a completed hold opens, or null when nothing is held. */
    String target() {
        return active() ? target : null;
    }

    /** How far the hold has run, 0 to 1; a completed, cancelled, or clock-rewound hold never drops below 0. */
    float progress(long now) {
        if (startedAt < 0) {
            return 0;
        }
        return Math.max(0f, Math.min(1f, (now - startedAt) / (float) HOLD_MS));
    }

    /** Whether the key has been down long enough to open the page. */
    boolean due(long now) {
        return startedAt >= 0 && now - startedAt >= HOLD_MS;
    }

    /** The page was opened: the hold is spent even if the key is still down. */
    void finished() {
        startedAt = -1;
    }

    /** The key was let go early, or the target is gone. */
    void cancel() {
        startedAt = -1;
    }
}
