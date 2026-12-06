package com.kuronami.questtree.client;

/**
 * Times the sound that says an import finished. The server announces the start just before {@code /reload}; the
 * finished bundle arrives with the reload's datapack sync. The sound plays once the client has had two ticks to draw
 * the new data, so it is heard after the screen settles rather than under the reload's own noise. While the import is
 * pending the guide's toasts stay silent: the reload re-reads progress and would otherwise announce old changes again.
 */
final class ImportSoundGate {

    /** How long to wait for the reload's bundle before giving up; a failed reload must not mute the guide forever. */
    static final long TIMEOUT_MS = 45_000;
    /** Quiet tail after the finished sound fires so trailing reload-triggered toasts do not talk over it. */
    static final long QUIET_AFTER_MS = 2_500;

    private boolean pending;
    /** -1 while the bundle is still on its way; the number of ticks to wait once it has arrived. */
    private int readyTicks = -1;
    private long startedAtMs;
    private long quietUntilMs;

    /** The server said an import is about to reload the data. */
    void begin(long nowMs) {
        pending = true;
        readyTicks = -1;
        startedAtMs = nowMs;
        quietUntilMs = 0;
    }

    /** The reloaded bundle reached the client; wait two ticks before the sound. */
    void onSyncComplete() {
        if (pending) {
            readyTicks = 2;
        }
    }

    /** Whether the guide's own toasts and completion sounds are held back for this import. */
    boolean suppressing(long nowMs) {
        return pending || nowMs < quietUntilMs;
    }

    /** One client tick. True on the tick the finished sound is due; false otherwise. */
    boolean tick(long nowMs) {
        if (!pending) {
            return false;
        }
        if (readyTicks < 0) {
            if (nowMs - startedAtMs >= TIMEOUT_MS) {
                // the reload never arrived: stop holding the toasts back, and say nothing
                pending = false;
            }
            return false;
        }
        readyTicks--;
        if (readyTicks > 0) {
            return false;
        }
        pending = false;
        readyTicks = -1;
        quietUntilMs = nowMs + QUIET_AFTER_MS;
        return true;
    }

    void clear() {
        pending = false;
        readyTicks = -1;
        startedAtMs = 0;
        quietUntilMs = 0;
    }
}
