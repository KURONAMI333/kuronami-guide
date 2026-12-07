package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Timing checks for {@link ImportSoundGate}. */
class ImportSoundGateTest {

    @Test
    void idleNeitherSuppressesNorFires() {
        ImportSoundGate gate = new ImportSoundGate();
        assertFalse(gate.suppressing(0));
        assertFalse(gate.tick(0));
    }

    @Test
    void waitingForTheReloadDoesNotFire() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(1000, false);
        assertTrue(gate.suppressing(1000));
        assertFalse(gate.tick(1050));
        assertFalse(gate.tick(1100));
        assertTrue(gate.suppressing(1100));
    }

    @Test
    void withoutViewerFiresAfterConsecutiveSmoothTicksAndWallClockSettle() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(1000, false);
        gate.onSyncComplete(1500);
        // 50ms steps: 5 ticks span 200ms (< SETTLE_MS 250ms), so 6th tick at +250ms fires
        long t = 1550;
        for (int i = 0; i < 5; i++) {
            assertFalse(gate.tick(t), "tick " + i + " should still settle");
            t += 50;
        }
        assertTrue(gate.tick(t), "tick at +250ms wall-clock settle should fire");
        assertTrue(gate.suppressing(t));
        assertTrue(gate.suppressing(t + ImportSoundGate.QUIET_AFTER_MS - 1));
        assertFalse(gate.suppressing(t + ImportSoundGate.QUIET_AFTER_MS));
        assertFalse(gate.tick(t + 50));
    }

    @Test
    void withJeiWaitsThroughLongReloadFreezeBeforeFiringOnce() {
        ImportSoundGate gate = new ImportSoundGate();
        // Mirrors ATM10: 43s server+sync, 3.5s gap before JEI stops, 53s JEI freeze, catch-up burst, then smooth ticks
        gate.begin(0, true);
        gate.onSyncComplete(43_600);
        // During the 3.5s gap before JEI starts reloading, must stay completely silent
        for (long t = 43_650; t <= 47_000; t += 50) {
            assertFalse(gate.tick(t), "must not fire before JEI starts reloading at " + t);
            assertTrue(gate.suppressing(t));
        }
        gate.onViewerReloadStart(47_100);
        // 53.5s JEI freeze ends
        assertFalse(gate.tick(100_600));
        gate.onViewerReloadEnd();
        // Post-freeze catch-up burst: 10 back-to-back ticks at the same millisecond must NOT fire immediately
        assertFalse(gate.tick(101_000));
        for (int i = 0; i < 10; i++) {
            assertFalse(gate.tick(101_000), "catch-up tick " + i + " inside freeze-exit frame must not fire");
        }
        // Real smooth ticking over wall-clock SETTLE_MS then fires once
        long t = 101_050;
        for (int i = 0; i < 4; i++) {
            assertFalse(gate.tick(t));
            t += 50;
        }
        assertTrue(gate.tick(t), "fires once smoothly after wall-clock settle");
        assertFalse(gate.tick(t + 50));
    }

    @Test
    void withViewerGraceWindowFallsThroughIfViewerDoesNotReload() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(0, true);
        gate.onSyncComplete(1_000);
        assertFalse(gate.tick(1_000 + ImportSoundGate.VIEWER_WAIT_MS - 100));
        long t = 1_000 + ImportSoundGate.VIEWER_WAIT_MS;
        for (int i = 0; i < 5; i++) {
            assertFalse(gate.tick(t));
            t += 50;
        }
        assertTrue(gate.tick(t));
    }

    @Test
    void aFrameStallResetsTheSmoothTickCounter() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(0, false);
        gate.onSyncComplete(100);
        assertFalse(gate.tick(150));
        assertFalse(gate.tick(200));
        // 500ms freeze resets counter and wall-clock settle start
        assertFalse(gate.tick(700));
        long t = 750;
        for (int i = 0; i < 5; i++) {
            assertFalse(gate.tick(t));
            t += 50;
        }
        assertTrue(gate.tick(t));
    }

    @Test
    void aMissingReloadStopsSuppressingWithoutFiring() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(0, false);
        assertFalse(gate.tick(ImportSoundGate.TIMEOUT_MS - 1));
        assertTrue(gate.suppressing(ImportSoundGate.TIMEOUT_MS - 1));
        assertFalse(gate.tick(ImportSoundGate.TIMEOUT_MS));
        assertFalse(gate.suppressing(ImportSoundGate.TIMEOUT_MS));
        // a bundle that turns up after the timeout is an ordinary sync, not this import's
        gate.onSyncComplete(ImportSoundGate.TIMEOUT_MS + 10);
        assertFalse(gate.tick(ImportSoundGate.TIMEOUT_MS + 60));
    }

    @Test
    void clearForgetsAPendingImport() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(1000, true);
        gate.clear();
        assertFalse(gate.suppressing(1000));
        assertFalse(gate.tick(1050));
    }
}
