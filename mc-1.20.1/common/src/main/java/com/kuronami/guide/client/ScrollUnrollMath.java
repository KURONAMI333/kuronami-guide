package com.kuronami.guide.client;

/**
 * Pure opening/unroll easing math and responsive frame geometry for {@link ScrollBookScreen} ({@code shell.style: "scroll"}).
 * Game-independent so unroll duration, {@code reduceMotion} instant-open, and narrow-viewport clamping (including
 * {@code 427x240}) are verified directly in JUnit without Minecraft.
 */
final class ScrollUnrollMath {

    /** Opening unroll duration in seconds (310ms — smooth, crisp, within the 280-340ms design window). */
    static final double UNROLL_DURATION_SEC = 0.31;

    private ScrollUnrollMath() {
    }

    /** Complete layout geometry for the horizontal scroll in logical GUI coordinates. */
    record ScrollFrame(int outerX, int outerY, int outerW, int outerH,
                       int rodW, int bandH,
                       int paperX, int paperY, int paperW, int paperH,
                       int innerX, int innerY, int innerW, int innerH) {
    }

    /** Dynamic horizontal reveal bounds and left/right roller positions at a given unroll progress (0..1). */
    record UnrollState(float progress, boolean finished,
                       int revealX, int revealW, int leftRodX, int rightRodX) {
    }

    /** Evaluates smooth cubic ease-out unroll progress in {@code [0, 1]}; instant {@code 1.0f} when {@code reduceMotion}. */
    static float progress(double elapsedSec, boolean reduceMotion) {
        if (reduceMotion || elapsedSec >= UNROLL_DURATION_SEC) {
            return 1.0f;
        }
        if (elapsedSec <= 0.0) {
            return 0.0f;
        }
        double t = elapsedSec / UNROLL_DURATION_SEC;
        return (float) (1.0 - Math.pow(1.0 - t, 3.0));
    }

    /** Computes responsive scroll dimensions guaranteed to fit inside {@code (screenW, screenH)} with zero overflow. */
    static ScrollFrame computeFrame(int screenW, int screenH) {
        int sw = Math.max(240, screenW);
        int sh = Math.max(180, screenH);
        int marginX = Math.max(8, Math.min(26, sw / 18));
        int marginY = Math.max(8, Math.min(22, sh / 16));
        int outerW = Math.min(Math.max(220, sw - marginX * 2), 680);
        int outerH = Math.min(Math.max(164, sh - marginY * 2), 390);
        int outerX = (sw - outerW) / 2;
        int outerY = (sh - outerH) / 2;

        int rodW = Math.max(12, Math.min(18, outerW / 28));
        int bandH = Math.max(7, Math.min(11, outerH / 26));
        int paperX = outerX + rodW - 2;
        int paperW = Math.max(160, outerW - (rodW - 2) * 2);
        int paperY = outerY + 5;
        int paperH = Math.max(140, outerH - 10);

        int padX = Math.max(10, Math.min(18, paperW / 32));
        int innerX = paperX + padX;
        int innerW = Math.max(120, paperW - padX * 2);
        int innerY = paperY + bandH + 6;
        int innerH = Math.max(100, paperH - (bandH + 6) * 2);

        return new ScrollFrame(outerX, outerY, outerW, outerH, rodW, bandH,
                paperX, paperY, paperW, paperH, innerX, innerY, innerW, innerH);
    }

    /** Computes the horizontal reveal clip and roller X positions as the scroll unrolls outward from its center. */
    static UnrollState unrollState(ScrollFrame frame, float progress) {
        float p = Math.max(0.0f, Math.min(1.0f, progress));
        int cx = frame.paperX() + frame.paperW() / 2;
        int revealW = Math.max(0, Math.round(frame.paperW() * p));
        int revealX = cx - revealW / 2;
        int leftRodX = revealX - frame.rodW() + 2;
        int rightRodX = revealX + revealW - 2;
        return new UnrollState(p, p >= 0.999f, revealX, revealW, leftRodX, rightRodX);
    }
}
