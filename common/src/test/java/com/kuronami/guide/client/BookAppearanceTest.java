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
    void compactDefaultsOffAndToggles() {
        assertFalse(BookAppearance.compact());
        BookAppearance.toggleCompact();
        try {
            assertTrue(BookAppearance.compact());
        } finally {
            BookAppearance.toggleCompact();
        }
        assertFalse(BookAppearance.compact());
    }
}
