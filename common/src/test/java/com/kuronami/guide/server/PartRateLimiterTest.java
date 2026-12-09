package com.kuronami.guide.server;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The per-tick caps on the two client-to-server part wires. */
class PartRateLimiterTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    @AfterEach
    void clear() {
        PartRateLimiter.clear();
    }

    @Test
    void eventsStopAtThePerTickCapAndResumeNextTick() {
        for (int i = 0; i < PartRateLimiter.EVENTS_PER_TICK; i++) {
            assertTrue(PartRateLimiter.allowEvent(PLAYER, 100), "event " + i + " should pass");
        }
        assertFalse(PartRateLimiter.allowEvent(PLAYER, 100), "the next event in the same tick is dropped");
        assertTrue(PartRateLimiter.allowEvent(PLAYER, 101), "the next tick opens the cap again");
    }

    @Test
    void dataRequestsHaveTheirOwnCap() {
        for (int i = 0; i < PartRateLimiter.REQUESTS_PER_TICK; i++) {
            assertTrue(PartRateLimiter.allowRequest(PLAYER, 7), "request " + i + " should pass");
        }
        assertFalse(PartRateLimiter.allowRequest(PLAYER, 7), "the next request in the same tick is dropped");
        assertTrue(PartRateLimiter.allowEvent(PLAYER, 7), "spending the request cap leaves events untouched");
    }

    @Test
    void forgettingAPlayerOpensTheirCapsAgain() {
        for (int i = 0; i < PartRateLimiter.EVENTS_PER_TICK; i++) {
            PartRateLimiter.allowEvent(PLAYER, 3);
        }
        assertFalse(PartRateLimiter.allowEvent(PLAYER, 3));
        PartRateLimiter.forget(PLAYER);
        assertTrue(PartRateLimiter.allowEvent(PLAYER, 3));
    }
}
