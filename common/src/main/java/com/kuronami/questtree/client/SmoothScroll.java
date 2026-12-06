package com.kuronami.questtree.client;

/**
 * Wheel scrolling that glides instead of jumping (2026-12-06, the player: a notched wheel moved the page in hard
 * steps). The wheel only moves a target; every frame the drawn position closes the rest of the gap with an
 * exponential decay, so the speed is the same at 30 and at 240 frames and a fresh frame rate needs no tuning.
 * <p>
 * Pure arithmetic: the page and the short card own one each and the tests can run it without a screen.
 */
final class SmoothScroll {

    /** How fast the drawn position catches the target: 1 - e^-18t reaches 99% in about a quarter second. */
    private static final double DECAY = 18.0;
    /** Longest frame the decay is taken over, so a stall does not snap the page across the whole body. */
    private static final double MAX_FRAME_S = 0.1;
    /** Below this the rest of the gap is invisible; the position snaps so it settles exactly on the target. */
    private static final double SNAP = 0.4;
    /** One wheel notch moves this many pixels of the target. */
    private static final double WHEEL_STEP = 28.0;

    private double pos;
    private double target;
    private long lastNanos = Long.MIN_VALUE;

    /** A wheel turned by {@code deltaY} notches: only the target moves, the frame draws the glide. */
    void wheel(double deltaY, double max) {
        target = clamp(target - deltaY * WHEEL_STEP, 0, max);
    }

    /** Moves the target without a jump (PageUp/PageDown and the arrow keys). */
    void moveTo(double value, double max) {
        target = clamp(value, 0, max);
    }

    /** Puts the drawn position and the target together at once: a drag, a reopened page or a node switch. */
    void jumpTo(double value) {
        pos = Math.max(0, value);
        target = pos;
    }

    /** Keeps both inside a new limit; a layout change must not leave the page scrolled past its end. */
    void setMax(double max) {
        double bounded = Math.max(0, max);
        target = clamp(target, 0, bounded);
        pos = clamp(pos, 0, bounded);
    }

    /** One frame: advances the glide and returns the pixel offset to draw at. */
    int tick(long nowNanos) {
        double dt = lastNanos == Long.MIN_VALUE ? 0
                : clamp((nowNanos - lastNanos) / 1_000_000_000.0, 0, MAX_FRAME_S);
        lastNanos = nowNanos;
        pos += (target - pos) * (1.0 - Math.exp(-DECAY * dt));
        if (Math.abs(target - pos) < SNAP) {
            pos = target;
        }
        return (int) Math.round(pos);
    }

    double position() {
        return pos;
    }

    double target() {
        return target;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(Math.max(min, max), value));
    }
}
