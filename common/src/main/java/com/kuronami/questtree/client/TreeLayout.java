package com.kuronami.questtree.client;

/**
 * Where the tree screen's short detail card goes (Wave 2A). Pure arithmetic on the screen size, the closed chapter
 * rail and the card's own header/body/footer heights: no Minecraft classes, so the rules are unit-testable and the
 * screen, the card and the tests all read the same numbers.
 * <p>
 * The card floats at the right edge instead of walling off the whole side: it starts below the vanilla toast strip
 * on tall screens, is only as tall as its content (the body scrolls inside it when the screen runs out), and slides
 * in from the right edge as {@code slideT} runs 0 to 1.
 */
final class TreeLayout {

    private TreeLayout() {
    }

    /** An axis-aligned rectangle in GUI pixels. */
    record Rect(int x, int y, int w, int h) {
        int right() {
            return x + w;
        }

        int bottom() {
            return y + h;
        }

        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /**
     * The card's place: its bounds, the padding inside them, where the scrolled body may run
     * ({@code contentTop}..{@code contentBottom}), where the footer starts, and whether the body is taller than
     * that run (so it scrolls and earns a scrollbar).
     */
    record Card(Rect bounds, int padX, int contentX, int contentW, int contentTop, int contentBottom, int footerTop,
                boolean scrollable) {
    }

    /** Closed width of the chapter rail: one column of icons. */
    static int railClosedWidth() {
        return 24;
    }

    /**
     * Open width of the chapter rail: wide enough for the widest chapter name (plus its count) but never more than
     * half the screen, and never below 120 even on a narrow one. {@code contentWidest} is the widest name plus its
     * right-side count, {@code railTextX} where the labels start, {@code pad} the room the row needs around them.
     */
    static int railOpenWidth(int screenW, int contentWidest, int railTextX, int pad) {
        int cap = Math.max(120, Math.min(220, screenW / 2));
        return clamp(contentWidest + railTextX + pad, 120, cap);
    }

    /**
     * The card's width: about three tenths of the screen, clamped to a readable range, then trimmed so the card
     * plus the closed rail and the screen edges always fit. Shared with the caller, which measures the card's
     * contents at this width before it knows the heights.
     */
    static int cardWidth(int screenW, int railClosedW) {
        int cardW = clamp(Math.round(screenW * 0.30f), 196, 256);
        return Math.min(cardW, Math.max(150, screenW - railClosedW - 16));
    }

    /**
     * Works out the short card for one frame. {@code headerH} is the room above the body's scissor (title block,
     * divider and their gaps), {@code bodyH} the body's full height, {@code footerH} the action rows under it
     * (0 for a plain quest with no page and no guide). The height is the natural sum clamped to the screen, so a
     * long body scrolls inside the card instead of growing it down the whole side.
     */
    static Card quickCard(int screenW, int screenH, int railClosedW, int headerH, int bodyH, int footerH,
                          float slideT) {
        int cardW = cardWidth(screenW, railClosedW);
        // 38 clears the vanilla toast strip (32px) at the top right; a short screen gives the room to the card,
        // but 30 still clears the chapter header band (y=8, h=18, bottom 26) so the card never covers its buttons.
        // 40 at the bottom leaves room for the stationary bottom-right zoom bar (24px + 8px edge + 8px gap).
        int cardTop = screenH >= 320 ? 38 : 30;
        int naturalH = Math.max(0, headerH) + Math.max(0, bodyH) + Math.max(0, footerH);
        int maxH = Math.max(60, screenH - cardTop - 40);
        int cardH = Math.min(naturalH, maxH);
        int targetX = Math.max(railClosedW + 8, screenW - 8 - cardW);
        int x = Math.round(screenW + (targetX - screenW) * clamp01(slideT));
        int padX = 12;
        int contentTop = cardTop + Math.max(0, headerH);
        int footerTop = cardTop + cardH - Math.max(0, footerH);
        int contentBottom = Math.max(contentTop, footerTop);
        boolean scrollable = bodyH > contentBottom - contentTop;
        return new Card(new Rect(x, cardTop, cardW, cardH), padX, x + padX, Math.max(80, cardW - 2 * padX),
                contentTop, contentBottom, footerTop, scrollable);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp01(float t) {
        return Math.max(0f, Math.min(1f, t));
    }
}
