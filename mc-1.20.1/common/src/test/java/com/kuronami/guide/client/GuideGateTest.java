package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every route in shares one gate, and a disabled book must not also play the locked toast. */
class GuideGateTest {

    @Test
    void eitherReasonRefuses() {
        assertTrue(GuideGate.refuse(() -> true, () -> false));
        assertTrue(GuideGate.refuse(() -> false, () -> true));
        assertFalse(GuideGate.refuse(() -> false, () -> false));
    }

    @Test
    void disabledShortCircuitsTheLockedToast() {
        AtomicBoolean lockedAsked = new AtomicBoolean();
        assertTrue(GuideGate.refuse(() -> true, () -> {
            lockedAsked.set(true);
            return true;
        }));
        assertFalse(lockedAsked.get());
    }
}
