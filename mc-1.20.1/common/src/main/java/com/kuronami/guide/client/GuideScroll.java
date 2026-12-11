package com.kuronami.guide.client;

/** Pure geometry for the guide page's clipped viewport, so scroll and clicks can be checked without a screen. */
final class GuideScroll {

    private GuideScroll() {
    }

    /**
     * How far the body can scroll. {@code bottom} is the y just below the last line after the current scroll was
     * applied, so the unshifted bottom is {@code bottom + scroll}; otherwise scrolling shortens its own limit.
     */
    static int maxScroll(int bottom, int scroll, int contentBottom) {
        return Math.max(0, bottom + scroll - contentBottom);
    }

    /** Whether any part of a clickable row or icon sits inside the scissor's vertical range. */
    static boolean visible(int y, int h, int contentTop, int contentBottom) {
        return y + h > contentTop && y < contentBottom;
    }
}
