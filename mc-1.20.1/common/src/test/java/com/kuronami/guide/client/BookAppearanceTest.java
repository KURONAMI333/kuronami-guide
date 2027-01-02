package com.kuronami.guide.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sheet metrics: a full sidecar, one that restates a little, and Patchouli's leaf by its size alone. */
class BookAppearanceTest {

    @Test
    void aFullSidecarReadsEveryField() {
        var json = JsonParser.parseString("""
                {"sheet_w": 600, "sheet_h": 300, "book_w": 400, "book_h": 240,
                 "left_page": {"x": 20, "y": 16, "w": 170, "h": 190},
                 "right_page": [210, 16, 170, 190],
                 "pad_top": 7, "pad_bottom": 5, "pad_outer": 9, "pad_inner": 11,
                 "bookmark_x": 390, "bookmark_y": 18, "bookmark_gap": 5,
                 "arrow_left": {"u": 400, "v": 2, "hover_u": 420, "hover_v": 2, "w": 19, "h": 17},
                 "arrow_right": [400, 21, 420, 21, 19, 17],
                 "bookmarks": {"u": 390, "hover_u": 412, "v": 40, "step_v": 18, "w": 20, "h": 16, "add_index": 4},
                 "separator": {"u": 390, "v": 132, "w": 110, "h": 8}}
                """).getAsJsonObject();

        BookAppearance.Metrics m = BookAppearance.Metrics.fromJson(json);
        assertEquals(600, m.sheetW());
        assertEquals(300, m.sheetH());
        assertEquals(400, m.bookW());
        assertEquals(240, m.bookH());
        assertEquals(new GuidePageLayout.Rect(20, 16, 170, 190), m.leftPage());
        assertEquals(new GuidePageLayout.Rect(210, 16, 170, 190), m.rightPage());
        assertEquals(7, m.padTop());
        assertEquals(5, m.padBottom());
        assertEquals(9, m.padOuter());
        assertEquals(11, m.padInner());
        assertEquals(390, m.bookmarkX());
        assertEquals(18, m.bookmarkY());
        assertEquals(5, m.bookmarkGap());
        assertEquals(new BookAppearance.Arrow(400, 2, 420, 2, 19, 17), m.arrowLeft());
        assertEquals(new BookAppearance.Arrow(400, 21, 420, 21, 19, 17), m.arrowRight());
        assertEquals(new BookAppearance.BookmarkStrip(390, 412, 40, 18, 20, 16, 4), m.bookmarks());
        assertEquals(new BookAppearance.Separator(390, 132, 110, 8), m.separator());
    }

    @Test
    void aPartSidecarFallsBackFieldByField() {
        var json = JsonParser.parseString("{\"book_w\": 300}").getAsJsonObject();

        BookAppearance.Metrics m = BookAppearance.Metrics.fromJson(json);
        BookAppearance.Metrics d = BookAppearance.Metrics.DEFAULT;
        assertEquals(300, m.bookW());
        assertEquals(d.sheetW(), m.sheetW());
        assertEquals(d.bookH(), m.bookH());
        assertEquals(d.leftPage(), m.leftPage());
        assertEquals(d.rightPage(), m.rightPage());
        assertEquals(d.padTop(), m.padTop());
        assertEquals(d.arrowLeft(), m.arrowLeft());
        assertEquals(d.arrowRight(), m.arrowRight());
    }

    @Test
    void patchouliSizeGetsThePatchouliMetrics() {
        BookAppearance.Metrics m = BookAppearance.Metrics.forSize(272, 180);

        assertEquals(272, m.bookW());
        assertEquals(180, m.bookH());
        assertEquals(new GuidePageLayout.Rect(15, 12, 116, 156), m.leftPage());
        assertEquals(new GuidePageLayout.Rect(141, 12, 116, 156), m.rightPage());
        assertEquals(BookAppearance.Metrics.DEFAULT, BookAppearance.Metrics.forSize(512, 256));
        assertSame(BookAppearance.Metrics.DEFAULT, BookAppearance.Metrics.fromJson(null));
    }

    @Test
    void the272LeafCarriesNoWideSheetPictures() {
        BookAppearance.Metrics m = BookAppearance.Metrics.forSize(272, 180);

        assertFalse(m.arrowInSheet(m.arrowLeft()));
        assertFalse(m.arrowInSheet(m.arrowRight()));
        assertFalse(m.bookmarksInSheet());
        assertFalse(m.separatorInSheet());
        // the 512x256 sheets the same numbers were read from do carry them
        assertTrue(BookAppearance.Metrics.DEFAULT.arrowInSheet(BookAppearance.Metrics.DEFAULT.arrowLeft()));
        assertTrue(BookAppearance.Metrics.DEFAULT.arrowInSheet(BookAppearance.Metrics.DEFAULT.arrowRight()));
        assertTrue(BookAppearance.Metrics.DEFAULT.bookmarksInSheet());
        assertTrue(BookAppearance.Metrics.DEFAULT.separatorInSheet());
        assertTrue(BookAppearance.Metrics.PATCHOULI_COMPAT.arrowInSheet(
                BookAppearance.Metrics.PATCHOULI_COMPAT.arrowLeft()));
        assertTrue(BookAppearance.Metrics.PATCHOULI_COMPAT.bookmarksInSheet());
        assertTrue(BookAppearance.Metrics.PATCHOULI_COMPAT.separatorInSheet());
    }

    @Test
    void tenBookmarkTabsStayInsideTheBook() {
        for (BookAppearance.Metrics m : List.of(BookAppearance.Metrics.forSize(272, 180),
                BookAppearance.Metrics.DEFAULT)) {
            int gap = m.bookmarkGapFor(10);
            assertTrue(gap <= m.bookmarkGap());
            for (int slot = 0; slot < 10; slot++) {
                int bottom = m.bookmarkY() + slot * (m.bookmarks().h() + gap) + m.bookmarks().h();
                assertTrue(bottom <= m.bookH(), "tab " + slot + " ends at " + bottom + " of " + m.bookH());
            }
        }
        // the wide sheet keeps its configured gap; the short leaf tightens to stack
        assertEquals(4, BookAppearance.Metrics.DEFAULT.bookmarkGapFor(10));
        assertEquals(0, BookAppearance.Metrics.forSize(272, 180).bookmarkGapFor(10));
    }

    @Test
    void fitScaleFillsCommonScreens() {
        BookAppearance.Metrics m = BookAppearance.Metrics.DEFAULT;

        // 1920x1080 at GUI scale 2: a whole 2.0x so the pixels stay square
        assertEquals(2.0f, BookAppearance.fitScale(960, 540, m, false), 0f);
        // 1280x720 at GUI scale 2
        assertEquals(1.375f, BookAppearance.fitScale(640, 360, m, false), 0f);
        // smaller windows stay at the natural size rather than shrinking the book
        assertEquals(1.0f, BookAppearance.fitScale(480, 270, m, false), 0f);
        assertEquals(1.0f, BookAppearance.fitScale(427, 240, m, false), 0f);
        // very large screens stop at 2.5x
        assertEquals(2.5f, BookAppearance.fitScale(1280, 720, m, false), 0f);
        // compact mode is always the natural size
        assertEquals(1.0f, BookAppearance.fitScale(960, 540, m, true), 0f);
    }

    @Test
    void responsiveGrowsTheStandardBookToTheScreen() {
        BookAppearance.Metrics base = BookAppearance.Metrics.DEFAULT;

        BookAppearance.Metrics big = BookAppearance.responsive(960, 540, base, false);
        assertEquals(680, big.bookW());
        assertEquals(436, big.bookH());
        // 854x480 reaches the roomy cap while keeping comfortable vertical margin
        BookAppearance.Metrics wide = BookAppearance.responsive(854, 480, base, false);
        assertEquals(680, wide.bookW());
        assertEquals(436, wide.bookH());

        // 480x270 (1080p at guiScale=4): expanded geometry guarantees >= 145px per-page content width
        BookAppearance.Metrics scale4 = BookAppearance.responsive(480, 270, base, false);
        int scale4ContentW = scale4.leftPage().w() - scale4.padOuter() - scale4.padInner();
        assertTrue(scale4ContentW >= 145, "480x270 contentW should be >= 145, got " + scale4ContentW);
        assertTrue(scale4.bookW() + 2 * 24 + base.bookmarks().w() <= 480 + 24);

        // 427x240 narrow fallback stays inside screen bounds with zero overflow
        BookAppearance.Metrics small = BookAppearance.responsive(427, 240, base, false);
        assertTrue(small.bookW() + 24 + base.bookmarks().w() <= 427,
                "small book + bookmarks must fit inside 427: " + small.bookW());
        assertTrue(small.bookH() <= 240 - 12);
    }

    @Test
    void responsivePagesKeepTheFrameAtNaturalPixels() {
        BookAppearance.Metrics base = BookAppearance.Metrics.DEFAULT;
        for (int[] screen : new int[][] {{960, 540}, {854, 480}, {640, 360}, {480, 270}, {427, 240}}) {
            BookAppearance.Metrics m = BookAppearance.responsive(screen[0], screen[1], base, false);
            String where = screen[0] + "x" + screen[1];
            assertEquals(m.leftPage().w(), m.rightPage().w(), where);
            assertEquals(16, m.rightPage().x() - (m.leftPage().x() + m.leftPage().w()), where);
            assertEquals(16, m.leftPage().x(), where);
            assertEquals(14, m.leftPage().y(), where);
            assertEquals(m.bookH() - 14 - 18, m.leftPage().h(), where);
            assertEquals(m.bookW() - 2, m.bookmarkX(), where);
            assertEquals(512, m.sheetW(), where);
            assertEquals(256, m.sheetH(), where);
            assertTrue(m.bookW() <= 680 && m.bookH() <= 436, where);
            float aspect = m.bookW() / (float) m.bookH();
            assertTrue(aspect >= 1.50f && aspect <= 1.76f, where + " aspect=" + aspect);
        }
    }

    @Test
    void responsiveLeavesCompactAndOtherSheetsAlone() {
        BookAppearance.Metrics base = BookAppearance.Metrics.DEFAULT;
        assertSame(base, BookAppearance.responsive(960, 540, base, true));

        BookAppearance.Metrics patchouli = BookAppearance.Metrics.PATCHOULI_COMPAT;
        assertSame(patchouli, BookAppearance.responsive(960, 540, patchouli, false));
        assertFalse(BookAppearance.sliceable(patchouli));
        assertTrue(BookAppearance.sliceable(base));

        BookAppearance.Metrics custom = BookAppearance.Metrics.fromJson(
                JsonParser.parseString("{\"book_w\": 300}").getAsJsonObject());
        assertSame(custom, BookAppearance.responsive(960, 540, custom, false));
    }

    @Test
    void spreadScaleStaysAtOneForTheSliceableSheet() {
        assertEquals(1f, BookAppearance.spreadScale(960, 540, BookAppearance.Metrics.DEFAULT, false), 0f);
        assertEquals(1f, BookAppearance.spreadScale(960, 540, BookAppearance.Metrics.DEFAULT, true), 0f);
        // a one-picture sheet keeps the old fit, capped so its letters stay readable
        assertEquals(1.5f, BookAppearance.spreadScale(960, 540,
                BookAppearance.Metrics.PATCHOULI_COMPAT, false), 0f);
        assertTrue(BookAppearance.canEnlarge(960, 540, BookAppearance.Metrics.DEFAULT));
        assertFalse(BookAppearance.canEnlarge(427, 240, BookAppearance.Metrics.DEFAULT));
        assertTrue(BookAppearance.canEnlarge(960, 540, BookAppearance.Metrics.PATCHOULI_COMPAT));
    }

    @Test
    void compactDefaultsOffAndTogglesPerBook() {
        assertFalse(BookAppearance.compact("test:main"));
        BookAppearance.toggleCompact("test:main");
        try {
            assertTrue(BookAppearance.compact("test:main"));
            // another MOD's book keeps its own size
            assertFalse(BookAppearance.compact("other:guide"));
        } finally {
            BookAppearance.toggleCompact("test:main");
        }
        assertFalse(BookAppearance.compact("test:main"));
    }
}
