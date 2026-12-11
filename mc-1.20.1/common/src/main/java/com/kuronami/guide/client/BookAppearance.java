package com.kuronami.guide.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.Constants;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a book's own sheet may be drawn on (the spread's safe area): the sheet and book sizes, the two pages, the
 * padding inside them, the bookmark tabs along the fore-edge and the page-turn arrows. A book names its sheet with
 * {@code book_texture}; the metrics beside it come from a {@code gui/book_spread.json} next to the picture, or from
 * its size alone when Patchouli drew it.
 */
final class BookAppearance {

    private BookAppearance() {
    }

    /** One turn arrow: normal UV ({@code u}/{@code v}), hovered UV ({@code hoverU}/{@code hoverV}), and size ({@code w}×{@code h}). */
    record Arrow(int u, int v, int hoverU, int hoverV, int w, int h) {
    }

    /** Bookmark ribbon strip on the sheet: normal/hovered U, first row V, vertical step, size, and add-tab row index. */
    record BookmarkStrip(int u, int hoverU, int v, int stepV, int w, int h, int addIndex) {
    }

    /** Decorative horizontal rule on the sheet. */
    record Separator(int u, int v, int w, int h) {
    }

    /** The safe area of one spread sheet. Page rectangles are sheet-relative; padding is inside them. */
    record Metrics(int sheetW, int sheetH, int bookW, int bookH,
                   GuidePageLayout.Rect leftPage, GuidePageLayout.Rect rightPage,
                   int padTop, int padBottom, int padOuter, int padInner,
                   int bookmarkX, int bookmarkY, int bookmarkGap,
                   Arrow arrowLeft, Arrow arrowRight,
                   BookmarkStrip bookmarks, Separator separator) {

        static final BookmarkStrip DEFAULT_BOOKMARKS = new BookmarkStrip(384, 406, 38, 18, 20, 16, 4);
        static final Separator DEFAULT_SEPARATOR = new Separator(384, 130, 116, 8);

        /** The wide guidebook sheet (512×256) the spread screens were drawn for. */
        static final Metrics DEFAULT = new Metrics(512, 256, 376, 220,
                new GuidePageLayout.Rect(16, 14, 164, 188), new GuidePageLayout.Rect(196, 14, 164, 188),
                6, 6, 8, 8, 374, 16, 4,
                new Arrow(384, 0, 404, 0, 18, 16), new Arrow(384, 18, 404, 18, 18, 16),
                DEFAULT_BOOKMARKS, DEFAULT_SEPARATOR);

        /** A Patchouli leaf (272×180 inside a 512×256 or 272×180 sheet). */
        static final Metrics PATCHOULI_COMPAT = new Metrics(512, 256, 272, 180,
                new GuidePageLayout.Rect(15, 12, 116, 156), new GuidePageLayout.Rect(141, 12, 116, 156),
                6, 6, 8, 8, 270, 16, 4,
                new Arrow(3, 194, 23, 194, 18, 10), new Arrow(3, 207, 23, 207, 18, 10),
                DEFAULT_BOOKMARKS, DEFAULT_SEPARATOR);

        /**
         * Reads metrics from a {@code book_spread.json} object. Missing fields fall back to {@link #DEFAULT}
         * field by field so a pack may restate only what it moved.
         */
        static Metrics fromJson(JsonObject json) {
            if (json == null) {
                return DEFAULT;
            }
            Metrics d = DEFAULT;
            JsonObject pad = json.has("page_padding") && json.get("page_padding").isJsonObject()
                    ? json.getAsJsonObject("page_padding") : null;
            return new Metrics(
                    intOrAny(json, "sheet_w", "sheet_width", d.sheetW),
                    intOrAny(json, "sheet_h", "sheet_height", d.sheetH),
                    intOrAny(json, "book_w", "book_width", d.bookW),
                    intOrAny(json, "book_h", "book_height", d.bookH),
                    rect(json, "left_page", d.leftPage),
                    rect(json, "right_page", d.rightPage),
                    pad != null ? intOr(pad, "top", d.padTop) : intOr(json, "pad_top", d.padTop),
                    pad != null ? intOr(pad, "bottom", d.padBottom) : intOr(json, "pad_bottom", d.padBottom),
                    pad != null ? intOr(pad, "outer", d.padOuter) : intOr(json, "pad_outer", d.padOuter),
                    pad != null ? intOr(pad, "inner", d.padInner) : intOr(json, "pad_inner", d.padInner),
                    intOr(json, "bookmark_x", d.bookmarkX),
                    intOr(json, "bookmark_y", d.bookmarkY),
                    intOr(json, "bookmark_gap", d.bookmarkGap),
                    arrow(json, "arrow_left", d.arrowLeft),
                    arrow(json, "arrow_right", d.arrowRight),
                    bookmarkStrip(json, "bookmarks", d.bookmarks),
                    separator(json, "separator", d.separator));
        }

        /**
         * The metrics a sheet of this pixel size gets without a sidecar: Patchouli's leaf, else the wide sheet.
         * A 272x180 leaf carries none of the wide sheet's drawn parts (its arrows, ribbon strip and rule sit
         * outside the picture), so those UVs are blanked to -1 and the screens draw their own marks instead.
         */
        static Metrics forSize(int w, int h) {
            if (w == 272 && h == 180) {
                Arrow left = PATCHOULI_COMPAT.arrowLeft;
                Arrow right = PATCHOULI_COMPAT.arrowRight;
                BookmarkStrip strip = PATCHOULI_COMPAT.bookmarks;
                Separator sep = PATCHOULI_COMPAT.separator;
                return new Metrics(272, 180, 272, 180,
                        PATCHOULI_COMPAT.leftPage, PATCHOULI_COMPAT.rightPage,
                        PATCHOULI_COMPAT.padTop, PATCHOULI_COMPAT.padBottom,
                        PATCHOULI_COMPAT.padOuter, PATCHOULI_COMPAT.padInner,
                        PATCHOULI_COMPAT.bookmarkX, PATCHOULI_COMPAT.bookmarkY, PATCHOULI_COMPAT.bookmarkGap,
                        new Arrow(-1, -1, -1, -1, left.w(), left.h()),
                        new Arrow(-1, -1, -1, -1, right.w(), right.h()),
                        new BookmarkStrip(-1, -1, -1, strip.stepV(), strip.w(), strip.h(), strip.addIndex()),
                        new Separator(-1, -1, sep.w(), sep.h()));
            }
            return DEFAULT;
        }

        /** The responsive size of this sheet on a screen of the given size; see {@link BookAppearance#responsive}. */
        static Metrics responsive(int screenW, int screenH, Metrics base, boolean compact) {
            return BookAppearance.responsive(screenW, screenH, base, compact);
        }

        /** Whether an arrow's normal and hovered pictures both lie inside this sheet. */
        boolean arrowInSheet(Arrow arrow) {
            return arrow != null && arrow.u() >= 0 && arrow.v() >= 0
                    && arrow.u() + arrow.w() <= sheetW && arrow.v() + arrow.h() <= sheetH
                    && arrow.hoverU() >= 0 && arrow.hoverV() >= 0
                    && arrow.hoverU() + arrow.w() <= sheetW && arrow.hoverV() + arrow.h() <= sheetH;
        }

        /** Whether every ribbon row the strip can show (the colours and the add tab) lies inside this sheet. */
        boolean bookmarksInSheet() {
            BookmarkStrip strip = bookmarks;
            if (strip == null || strip.u() < 0 || strip.v() < 0 || strip.hoverU() < 0) {
                return false;
            }
            int rows = Math.max(3, strip.addIndex()) + 1;
            return strip.u() + strip.w() <= sheetW && strip.hoverU() + strip.w() <= sheetW
                    && strip.v() + rows * Math.max(0, strip.stepV()) + strip.h() <= sheetH
                    && strip.v() + strip.h() <= sheetH;
        }

        /** Whether the decorative rule lies inside this sheet. */
        boolean separatorInSheet() {
            return separator != null && separator.u() >= 0 && separator.v() >= 0
                    && separator.u() + separator.w() <= sheetW && separator.v() + separator.h() <= sheetH;
        }

        /**
         * The gap between bookmark tabs when {@code slots} of them stand from {@code bookmarkY} down the fore-edge:
         * the configured gap tightened as far as needed (never below 0) so the last tab's bottom stays inside the book.
         */
        int bookmarkGapFor(int slots) {
            if (bookmarks == null || slots <= 1) {
                return bookmarkGap;
            }
            int avail = bookH - bookmarkY - bookmarks.h();
            if (avail <= 0) {
                return 0;
            }
            int fit = avail / (slots - 1) - bookmarks.h();
            return Math.max(0, Math.min(bookmarkGap, fit));
        }

        private static int intOrAny(JsonObject json, String first, String second, int fallback) {
            return json.has(first) ? intOr(json, first, fallback) : intOr(json, second, fallback);
        }

        private static int intOr(JsonObject json, String key, int fallback) {
            JsonElement e = json.get(key);
            return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()
                    ? e.getAsInt() : fallback;
        }

        private static GuidePageLayout.Rect rect(JsonObject json, String key, GuidePageLayout.Rect fallback) {
            JsonElement e = json.get(key);
            int[] values = quad(e, fallback);
            return values == null ? fallback
                    : new GuidePageLayout.Rect(values[0], values[1], values[2], values[3]);
        }

        private static Arrow arrow(JsonObject json, String key, Arrow fallback) {
            JsonElement e = json.get(key);
            if (e != null && e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                int u = intOrAny(o, "u", "x", fallback.u);
                int v = intOrAny(o, "v", "y", fallback.v);
                int hu = intOr(o, "hover_u", u);
                int hv = intOr(o, "hover_v", v);
                int w = intOrAny(o, "w", "draw_w", fallback.w);
                int h = intOrAny(o, "h", "draw_h", fallback.h);
                return new Arrow(u, v, hu, hv, w, h);
            }
            int[] values = numbers(e);
            if (values == null || values.length < 4) {
                return fallback;
            }
            if (values.length >= 6) {
                return new Arrow(values[0], values[1], values[2], values[3], values[4], values[5]);
            }
            return new Arrow(values[0], values[1], values[0], values[1], values[2], values[3]);
        }

        private static BookmarkStrip bookmarkStrip(JsonObject json, String key, BookmarkStrip fallback) {
            JsonElement e = json.get(key);
            if (e == null || !e.isJsonObject()) {
                return fallback;
            }
            JsonObject o = e.getAsJsonObject();
            int u = intOr(o, "u", fallback.u);
            return new BookmarkStrip(
                    u,
                    intOr(o, "hover_u", fallback.hoverU),
                    intOr(o, "v", fallback.v),
                    intOr(o, "step_v", fallback.stepV),
                    intOr(o, "w", fallback.w),
                    intOr(o, "h", fallback.h),
                    intOr(o, "add_index", fallback.addIndex));
        }

        private static Separator separator(JsonObject json, String key, Separator fallback) {
            JsonElement e = json.get(key);
            if (e == null || !e.isJsonObject()) {
                return fallback;
            }
            JsonObject o = e.getAsJsonObject();
            return new Separator(
                    intOr(o, "u", fallback.u),
                    intOr(o, "v", fallback.v),
                    intOr(o, "w", fallback.w),
                    intOr(o, "h", fallback.h));
        }

        /** Four numbers of a {@code {x,y,w,h}} object or a {@code [x,y,w,h]} array, or null when it is neither. */
        private static int[] quad(JsonElement e, GuidePageLayout.Rect fallback) {
            if (e != null && e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                // a sidecar may also write a page by its far corner: {x, y, w, h} or {x, y, right, bottom}
                int x = intOr(o, "x", fallback.x());
                int y = intOr(o, "y", fallback.y());
                int w = o.has("w") ? intOr(o, "w", fallback.w())
                        : o.has("right") ? intOr(o, "right", fallback.x() + fallback.w()) - x : fallback.w();
                int h = o.has("h") ? intOr(o, "h", fallback.h())
                        : o.has("bottom") ? intOr(o, "bottom", fallback.y() + fallback.h()) - y : fallback.h();
                return new int[]{x, y, w, h};
            }
            int[] values = numbers(e);
            return values != null && values.length >= 4 ? values : null;
        }

        private static int[] numbers(JsonElement e) {
            if (e == null || !e.isJsonArray()) {
                return null;
            }
            JsonArray array = e.getAsJsonArray();
            List<Integer> out = new ArrayList<>(array.size());
            for (JsonElement item : array) {
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isNumber()) {
                    return null;
                }
                out.add(item.getAsInt());
            }
            return out.stream().mapToInt(Integer::intValue).toArray();
        }
    }

    /** Whether the spread screens stay at their natural 1.0x size instead of fitting the screen (shared by the
     *  page and index spreads, so turning between them never changes the book's size). */
    private static boolean compactMode;

    /** Whether the book stays at 1.0x; false (the default) fits it to the screen. */
    static boolean compact() {
        return compactMode;
    }

    /** Switches between the screen-fitting size and the natural 1.0x size. */
    static void toggleCompact() {
        compactMode = !compactMode;
    }

    /** Whether a sheet is the standard wide guidebook sheet whose book can be re-cut slice by slice. */
    static boolean sliceable(Metrics metrics) {
        return metrics != null && metrics.sheetW() == 512 && metrics.sheetH() == 256
                && metrics.bookW() == 376 && metrics.bookH() == 220;
    }

    /**
     * The book size for this screen: for the standard sheet the book grows to fill the screen (24px to spare on
     * every side, the bookmark tabs included) between 360x216 and 640x416 at a fixed 1.54 aspect, its pages
     * widening while every frame part keeps its natural pixels. Compact mode and any other sheet keep
     * {@code base} as it is, so a one-picture sheet is never re-cut.
     */
    static Metrics responsive(int screenW, int screenH, Metrics base, boolean compact) {
        if (base == null || compact || !sliceable(base)) {
            return base;
        }
        int bookmarkW = base.bookmarks() == null ? 0 : base.bookmarks().w();
        int maxW = Math.min(640, Math.max(360, screenW - 48 - bookmarkW));
        int maxH = Math.min(416, Math.max(216, screenH - 48));
        int bookH = Math.min(maxH, Math.round(maxW / 1.54f));
        int bookW = Math.min(maxW, Math.round(bookH * 1.54f));
        bookW &= ~1;
        bookH &= ~1;
        int pageW = (bookW - 16 - 16 - 16) / 2;
        int pageH = bookH - 14 - 18;
        GuidePageLayout.Rect leftPage = new GuidePageLayout.Rect(16, 14, pageW, pageH);
        GuidePageLayout.Rect rightPage = new GuidePageLayout.Rect(16 + pageW + 16, 14, pageW, pageH);
        return new Metrics(base.sheetW(), base.sheetH(), bookW, bookH, leftPage, rightPage,
                base.padTop(), base.padBottom(), base.padOuter(), base.padInner(),
                bookW - 2, base.bookmarkY(), base.bookmarkGap(),
                base.arrowLeft(), base.arrowRight(), base.bookmarks(), base.separator());
    }

    /** The pose scale a spread is drawn at: 1 for the sliceable sheet (its pages grow instead, so text stays
     *  at natural size), else the screen fit capped so the letters never grow past 1.5x. */
    static float spreadScale(int screenW, int screenH, Metrics base, boolean compact) {
        if (base == null || compact || sliceable(base)) {
            return 1f;
        }
        return Math.min(1.5f, fitScale(screenW, screenH, base, false));
    }

    /** Whether this screen can show the book larger than its natural size (the size switch's condition). */
    static boolean canEnlarge(int screenW, int screenH, Metrics base) {
        if (base == null) {
            return false;
        }
        return sliceable(base)
                ? responsive(screenW, screenH, base, false).bookW() > base.bookW()
                : fitScale(screenW, screenH, base, false) > 1f;
    }

    /**
     * The scale a spread is drawn at so the whole book, bookmark tabs included, fills the screen with 20px to
     * spare on every side. Never below 1: a screen too small for the book keeps the natural size and lets the
     * frame run past the edges. Large screens snap to a whole multiple (2.0x, 2.5x) so the pixel art stays
     * crisp; between 1x and 2x the scale steps by eighths. Compact mode is always 1.
     */
    static float fitScale(int screenW, int screenH, Metrics mt, boolean compact) {
        if (compact || mt == null) {
            return 1f;
        }
        int bookmarkW = mt.bookmarks() == null ? 0 : mt.bookmarks().w();
        int fullW = Math.max(mt.bookW(), mt.bookmarkX() + bookmarkW);
        int fullH = mt.bookH();
        if (fullW <= 0 || fullH <= 0) {
            return 1f;
        }
        int availW = Math.max(1, screenW - 40);
        int availH = Math.max(1, screenH - 40);
        float raw = Math.min(availW / (float) fullW, availH / (float) fullH);
        if (raw < 1f) {
            return 1f;
        }
        if (raw >= 2.5f) {
            return 2.5f;
        }
        if (raw >= 2.0f) {
            return 2.0f;
        }
        return (float) (Math.floor(raw * 8f) / 8.0);
    }

}
