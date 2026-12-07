package com.kuronami.questtree.client;

/**
 * Times the sound that says an import finished. The server announces the start just before {@code /reload}; the
 * finished bundle arrives with the reload's datapack sync, and on large packs a recipe viewer (JEI) reloads right after
 * and may freeze the render thread for tens of seconds. The sound plays only after the bundle has synced, any active
 * recipe viewer has finished reloading, and the client has ticked smoothly for {@link #SETTLE_TICKS} consecutive
 * non-frozen ticks. While the import is pending (and for {@link #QUIET_AFTER_MS} afterwards), the guide's own toasts
 * and progress sounds stay silent so reload re-reads never talk before or over the finished chime.
 */
final class ImportSoundGate {

    /** How long to wait for the reload before giving up; a failed reload must not mute the guide forever. */
    static final long TIMEOUT_MS = 180_000;
    /** Grace period after bundle sync to wait for JEI reload to begin before assuming it will not. */
    static final long VIEWER_WAIT_MS = 6_000;
    /** Cap on how long a stuck JEI reload can hold the gate if {@code onRuntimeAvailable} never fires. */
    static final long VIEWER_RELOAD_MAX_MS = 120_000;
    /** Quiet tail after the finished sound fires so trailing post-reload advancement/progress bursts stay silent. */
    static final long QUIET_AFTER_MS = 4_000;
    /** Consecutive smooth client ticks required after reload finishes before firing the chime. */
    static final int SETTLE_TICKS = 5;
    /** Minimum wall-clock duration of smooth ticking so back-to-back post-freeze catch-up ticks do not fire early. */
    static final long SETTLE_MS = 250;
    /** Maximum gap between ticks that counts as smooth (not frozen). */
    static final long MAX_HEALTHY_TICK_MS = 150;

    private boolean pending;
    private boolean expectViewerReload;
    private boolean syncComplete;
    private boolean viewerReloading;
    private boolean viewerReloaded;
    private int healthyTicks;
    private long startedAtMs;
    private long syncCompleteAtMs;
    private long viewerReloadStartedAtMs;
    private long settleStartedMs;
    private long lastTickMs;
    private long quietUntilMs;

    /** The server said an import is about to reload the data. */
    void begin(long nowMs, boolean hasViewer) {
        pending = true;
        expectViewerReload = hasViewer;
        syncComplete = false;
        viewerReloading = false;
        viewerReloaded = false;
        healthyTicks = 0;
        startedAtMs = nowMs;
        syncCompleteAtMs = 0;
        viewerReloadStartedAtMs = 0;
        settleStartedMs = -1;
        lastTickMs = 0;
        quietUntilMs = 0;
    }

    /** The reloaded bundle reached the client. */
    void onSyncComplete(long nowMs) {
        if (pending) {
            syncComplete = true;
            syncCompleteAtMs = nowMs;
            healthyTicks = 0;
            settleStartedMs = -1;
        }
    }

    /** The recipe viewer (e.g. JEI) tore down its runtime to rebuild after the reload. */
    void onViewerReloadStart(long nowMs) {
        if (pending) {
            viewerReloading = true;
            viewerReloaded = false;
            viewerReloadStartedAtMs = nowMs;
            healthyTicks = 0;
            settleStartedMs = -1;
        }
    }

    /** The recipe viewer finished rebuilding its runtime and is ready again. */
    void onViewerReloadEnd() {
        if (pending) {
            viewerReloading = false;
            viewerReloaded = true;
            healthyTicks = 0;
            settleStartedMs = -1;
        }
    }

    /** Whether the guide's own toasts and progress sounds are held back for this import. */
    boolean suppressing(long nowMs) {
        return pending || nowMs < quietUntilMs;
    }

    /** One client tick. True on the single tick the finished sound is due; false otherwise. */
    boolean tick(long nowMs) {
        if (!pending) {
            return false;
        }
        if (nowMs - startedAtMs >= TIMEOUT_MS) {
            // the reload never arrived: stop holding the toasts back, and say nothing
            pending = false;
            return false;
        }
        long dt = lastTickMs == 0 ? 0 : Math.max(0L, nowMs - lastTickMs);
        lastTickMs = nowMs;
        if (viewerReloading && nowMs - viewerReloadStartedAtMs >= VIEWER_RELOAD_MAX_MS) {
            // a failed JEI reload must not hold the gate shut indefinitely
            viewerReloading = false;
            viewerReloaded = true;
        }
        if (!syncComplete || viewerReloading) {
            healthyTicks = 0;
            settleStartedMs = -1;
            return false;
        }
        if (expectViewerReload && !viewerReloaded && (nowMs - syncCompleteAtMs) < VIEWER_WAIT_MS) {
            // JEI typically starts reloading a few seconds after datapack sync; wait for it to start before chiming
            healthyTicks = 0;
            settleStartedMs = -1;
            return false;
        }
        if (dt <= MAX_HEALTHY_TICK_MS) {
            if (settleStartedMs < 0) {
                settleStartedMs = nowMs;
            }
            healthyTicks++;
        } else {
            // a long stall just happened: wait for smooth ticks again before playing
            healthyTicks = 0;
            settleStartedMs = -1;
            return false;
        }
        if (healthyTicks < SETTLE_TICKS || (nowMs - settleStartedMs) < SETTLE_MS) {
            return false;
        }
        pending = false;
        healthyTicks = 0;
        settleStartedMs = -1;
        quietUntilMs = nowMs + QUIET_AFTER_MS;
        return true;
    }

    void clear() {
        pending = false;
        expectViewerReload = false;
        syncComplete = false;
        viewerReloading = false;
        viewerReloaded = false;
        healthyTicks = 0;
        startedAtMs = 0;
        syncCompleteAtMs = 0;
        viewerReloadStartedAtMs = 0;
        settleStartedMs = -1;
        lastTickMs = 0;
        quietUntilMs = 0;
    }
}
