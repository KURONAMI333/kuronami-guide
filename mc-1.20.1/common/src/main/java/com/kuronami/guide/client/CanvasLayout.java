package com.kuronami.guide.client;

/**
 * The canvas frame's pure arithmetic: where one slot lands on the screen, the padded content inside it, and the
 * placeholders a text slot expands. No game class is touched, so every rule here is checked without a client.
 * <p>
 * A slot is written in the book's own units ({@link BookShell.Coord}: a ratio of its parent, or GUI pixels) against
 * either the whole screen or the frame's rectangle; {@link #resolveSlot} turns that into one screen rectangle that
 * never leaves the screen. {@link #innerRect} is the part left for the slot's content after its padding.
 */
final class CanvasLayout {

    private CanvasLayout() {
    }

    /**
     * The slot's rectangle on screen: its x/y/w/h resolved against the frame (the default) or the whole screen
     * ({@code "anchor": "screen"}), then clamped into {@code [0, screenW] x [0, screenH]} so a slot written past an
     * edge is cut there instead of drawing or clicking outside the screen. The width and height are never negative.
     */
    static GuidePageLayout.Rect resolveSlot(BookShell.SlotSpec slot, GuidePageLayout.Rect frameRect,
                                            int screenW, int screenH) {
        int sw = Math.max(0, screenW);
        int sh = Math.max(0, screenH);
        GuidePageLayout.Rect frame = frameRect == null ? new GuidePageLayout.Rect(0, 0, sw, sh) : frameRect;
        boolean onScreen = slot != null && "screen".equals(slot.anchor());
        GuidePageLayout.Rect base = onScreen ? new GuidePageLayout.Rect(0, 0, sw, sh) : frame;
        BookShell.Coord x = slot == null ? BookShell.Coord.ZERO : slot.x();
        BookShell.Coord y = slot == null ? BookShell.Coord.ZERO : slot.y();
        BookShell.Coord w = slot == null ? BookShell.Coord.ZERO : slot.w();
        BookShell.Coord h = slot == null ? BookShell.Coord.ZERO : slot.h();
        int px = base.x() + Math.round(x.resolve(base.w()));
        int py = base.y() + Math.round(y.resolve(base.h()));
        int pw = Math.max(0, Math.round(w.resolve(base.w())));
        int ph = Math.max(0, Math.round(h.resolve(base.h())));
        // a slot that starts off the screen is cut at the edge: the size gives way, the visible part stays
        if (px < 0) {
            pw += px;
            px = 0;
        }
        if (py < 0) {
            ph += py;
            py = 0;
        }
        px = Math.min(sw, px);
        py = Math.min(sh, py);
        pw = Math.max(0, Math.min(pw, sw - px));
        ph = Math.max(0, Math.min(ph, sh - py));
        return new GuidePageLayout.Rect(px, py, pw, ph);
    }

    /**
     * The slot's content rectangle: {@code outer} shrunk by its padding on every side, never smaller than 1x1 (a
     * slot padded past its own size still gets one pixel of content, kept inside the outer rectangle when there is
     * room, so a scissor over it stays valid).
     */
    static GuidePageLayout.Rect innerRect(GuidePageLayout.Rect outer, BookShell.PaddingSpec padding) {
        GuidePageLayout.Rect r = outer == null ? new GuidePageLayout.Rect(0, 0, 0, 0) : outer;
        BookShell.PaddingSpec p = padding == null ? BookShell.PaddingSpec.EMPTY : padding;
        int left = p.left() == null ? 0 : p.left();
        int right = p.right() == null ? 0 : p.right();
        int top = p.top() == null ? 0 : p.top();
        int bottom = p.bottom() == null ? 0 : p.bottom();
        int w = Math.max(1, r.w() - left - right);
        int h = Math.max(1, r.h() - top - bottom);
        int x = r.x() + left;
        int y = r.y() + top;
        if (x + w > r.right()) {
            x = Math.max(r.x(), r.right() - w);
        }
        if (y + h > r.bottom()) {
            y = Math.max(r.y(), r.bottom() - h);
        }
        return new GuidePageLayout.Rect(x, y, w, h);
    }

    /**
     * A text slot's string with its placeholders filled: {@code {book}}, {@code {chapter}}, {@code {title}} (the
     * entry) and {@code {time}} (the world clock, {@code HH:MM}). A null part reads as empty, an unknown
     * placeholder stays as written.
     */
    static String expandTemplate(String text, String bookTitle, String chapterTitle, String entryTitle,
                                 long dayTime) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text
                .replace("{book}", bookTitle == null ? "" : bookTitle)
                .replace("{chapter}", chapterTitle == null ? "" : chapterTitle)
                .replace("{title}", entryTitle == null ? "" : entryTitle)
                .replace("{time}", clock(dayTime));
    }

    /**
     * The world time as a clock: Minecraft's {@code dayTime} in ticks, 0 at sunrise (06:00), 6000 at noon, 18000 at
     * midnight. Any value wraps into one day, so a saved world time past 24000 reads the same as its remainder.
     */
    static String clock(long dayTime) {
        long ticks = Math.floorMod(dayTime, 24000L);
        long minutes = Math.floorMod(ticks + 6000L, 24000L) * 24L * 60L / 24000L;
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60L, minutes % 60L);
    }
}
