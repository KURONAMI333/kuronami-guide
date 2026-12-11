package com.kuronami.guide.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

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
                 "arrow_left": {"x": 400, "y": 2, "w": 22, "h": 19, "draw_w": 19, "draw_h": 17},
                 "arrow_right": [400, 21, 22, 19, 19, 17]}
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
        assertEquals(new BookAppearance.Arrow(400, 2, 22, 19, 19, 17), m.arrowLeft());
        assertEquals(new BookAppearance.Arrow(400, 21, 22, 19, 19, 17), m.arrowRight());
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
}
