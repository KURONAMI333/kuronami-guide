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
    void partsBudgetCapsEvaluationsAcrossRequests() {
        assertTrue(PartRateLimiter.allowRequest(PLAYER, 42, PartRateLimiter.PARTS_PER_TICK),
                "one full page of 16 parts fits the budget");
        assertFalse(PartRateLimiter.allowRequest(PLAYER, 42, 1),
                "a second request in the same tick is dropped on the part budget alone");
        assertTrue(PartRateLimiter.allowRequest(PLAYER, 43, 1), "the next tick restores the part budget");
    }

    @Test
    void anOverBudgetRequestSpendsNothing() {
        assertFalse(PartRateLimiter.allowRequest(PLAYER, 50, PartRateLimiter.PARTS_PER_TICK + 1),
                "17 parts never fit one tick");
        assertTrue(PartRateLimiter.allowRequest(PLAYER, 50, PartRateLimiter.PARTS_PER_TICK),
                "the dropped request spent neither its slot nor any part budget");
    }

    @Test
    void allowPartsSharesTheRequestBudget() {
        assertFalse(PartRateLimiter.allowParts(PLAYER, 60, 17), "17 parts alone never fit");
        assertTrue(PartRateLimiter.allowParts(PLAYER, 60, 10));
        assertFalse(PartRateLimiter.allowRequest(PLAYER, 60, 7), "10 + 7 would pass the 16-part budget");
        assertTrue(PartRateLimiter.allowRequest(PLAYER, 60, 6), "10 + 6 exactly fills the budget");
        assertTrue(PartRateLimiter.allowParts(PLAYER, 60, 0), "zero parts always pass");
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
