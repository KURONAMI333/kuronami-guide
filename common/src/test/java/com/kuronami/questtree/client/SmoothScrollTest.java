package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The gliding scroll: the wheel only moves the target, the frames close the gap, and settles exactly. */
class SmoothScrollTest {

    private static final long MS = 1_000_000L;

    @Test
    void oneWheelNotchMovesTheTargetNotTheDrawnPosition() {
        SmoothScroll scroll = new SmoothScroll();
        scroll.tick(0L);
        scroll.wheel(-3, 500);
        assertEquals(84.0, scroll.target(), 1e-9);
        assertEquals(0.0, scroll.position(), 1e-9);
    }

    @Test
    void framesConvergeOnTheTargetAndSnap() {
        SmoothScroll scroll = new SmoothScroll();
        scroll.tick(0L);
        scroll.wheel(-3, 500);
        // 100ms frames: 1 - e^-1.8 closes about 84% of the gap each frame
        assertEquals(70, scroll.tick(100 * MS));
        assertTrue(scroll.position() < scroll.target());
        for (int i = 2; i <= 20; i++) {
            scroll.tick(i * 100 * MS);
        }
        assertEquals(84.0, scroll.position(), 1e-9, "the page settles on the target");
        assertEquals(84, scroll.tick(21 * 100 * MS), "a settled scroll does not creep");
    }

    @Test
    void aLongStallDoesNotJumpMoreThanADecayStep() {
        SmoothScroll scroll = new SmoothScroll();
        scroll.tick(0L);
        scroll.wheel(-10, 500);
        int afterOne = scroll.tick(100 * MS);
        SmoothScroll again = new SmoothScroll();
        again.tick(0L);
        again.wheel(-10, 500);
        int afterStall = again.tick(10_000 * MS);
        assertEquals(afterOne, afterStall, "ten seconds at once is still one clamped frame");
    }

    @Test
    void wheelAndLayoutClampToTheEnds() {
        SmoothScroll scroll = new SmoothScroll();
        scroll.tick(0L);
        scroll.wheel(10, 120);
        assertEquals(0.0, scroll.target(), 1e-9);
        scroll.wheel(-10, 120);
        assertEquals(120.0, scroll.target(), 1e-9);
        scroll.setMax(40);
        assertEquals(40.0, scroll.target(), 1e-9);
        scroll.tick(50 * MS);
        scroll.setMax(10);
        assertEquals(10.0, scroll.target(), 1e-9);
        assertTrue(scroll.position() <= 10.0);
    }

    @Test
    void jumpToIsImmediate() {
        SmoothScroll scroll = new SmoothScroll();
        scroll.tick(0L);
        scroll.wheel(-5, 300);
        scroll.tick(16 * MS);
        scroll.jumpTo(120);
        assertEquals(120, scroll.tick(17 * MS), "a drag or a node switch follows at once");
        assertEquals(120.0, scroll.target(), 1e-9);
    }
}
