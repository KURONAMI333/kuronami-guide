package com.kuronami.guide.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * The mod's own toasts while the book is open. The tree and the guide page already animate the same quest and
 * experience events, so the vanilla toasts would double them and cover the card; they are queued and released only
 * when the book is closed for good.
 * <p>
 * Moving between the tree, a guide page and a vanilla confirm screen is not closing the book: those transitions
 * call {@link #suspendOnce()} first, so the {@code removed()} that runs as the old screen leaves does not flush,
 * and the next screen keeps suppressing normally.
 */
public final class PendingToasts {

    /** Set while the queue is released, so releasing does not just queue the toasts again (a book screen is still current). */
    private static boolean flushing;
    /** The next book screen to leave must not flush: a transition to another book screen is coming, not a close. */
    private static boolean suspendedOnce;

    private PendingToasts() {
    }

    static boolean suppressed() {
        if (flushing) {
            return false;
        }
        Screen screen = GuiCompat.screen(Minecraft.getInstance());
        return screen instanceof ProgressScreen || screen instanceof GuidePageScreen
                || screen instanceof BookSpreadIndexScreen || screen instanceof GuideSceneScreen;
    }

    /** The next {@code removed()} skips its flush (once). Call immediately before leaving for another book screen. */
    public static void suspendOnce() {
        suspendedOnce = true;
    }

    /**
     * Drops a suspension nobody spent (a refused hop never left the screen). Called when a book screen opens, so a
     * stale suspension cannot swallow the flush of a later, real close.
     */
    static void clearSuspend() {
        suspendedOnce = false;
    }

    /** Runs {@code flush} unless a transition suspended it; the suspension is spent either way. */
    static void flushIfNotSuspended(Runnable flush) {
        if (suspendedOnce) {
            suspendedOnce = false;
            return;
        }
        beginFlush();
        try {
            flush.run();
        } finally {
            endFlush();
        }
    }

    static void beginFlush() {
        flushing = true;
    }

    static void endFlush() {
        flushing = false;
    }
}
