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
        gate.begin(1000);
        assertTrue(gate.suppressing(1000));
        assertFalse(gate.tick(1001));
        assertFalse(gate.tick(1002));
        assertTrue(gate.suppressing(1002));
    }

    @Test
    void firesOnceTwoTicksAfterTheBundleArrivesAndKeepsQuietTail() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(1000);
        gate.onSyncComplete();
        assertFalse(gate.tick(1001));
        assertTrue(gate.tick(1002));
        assertTrue(gate.suppressing(1002));
        assertTrue(gate.suppressing(1002 + ImportSoundGate.QUIET_AFTER_MS - 1));
        assertFalse(gate.suppressing(1002 + ImportSoundGate.QUIET_AFTER_MS));
        assertFalse(gate.tick(1003));
    }

    @Test
    void aMissingReloadStopsSuppressingWithoutFiring() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(0);
        assertFalse(gate.tick(ImportSoundGate.TIMEOUT_MS - 1));
        assertTrue(gate.suppressing(ImportSoundGate.TIMEOUT_MS - 1));
        assertFalse(gate.tick(ImportSoundGate.TIMEOUT_MS));
        assertFalse(gate.suppressing(ImportSoundGate.TIMEOUT_MS));
        // a bundle that turns up after the timeout is an ordinary sync, not this import's
        gate.onSyncComplete();
        assertFalse(gate.tick(ImportSoundGate.TIMEOUT_MS + 1));
    }

    @Test
    void clearForgetsAPendingImport() {
        ImportSoundGate gate = new ImportSoundGate();
        gate.begin(1000);
        gate.clear();
        assertFalse(gate.suppressing(1000));
        assertFalse(gate.tick(1001));
    }
}
