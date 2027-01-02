package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-Java unit tests for {@link BookNavLayout} (v4.0.0 Pillar 1): adaptive outer-top tabs, inline chapter switcher,
 * full-chapter drawer, wide-screen pinning, and zero-overlap guarantees across 427x240 / 569x320 / 640x360.
 */
final class BookNavLayoutTest {

    private static final ToIntFunction<String> MEASURE = s -> {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            w += c > 0x7F ? 9 : 6;
        }
        return w;
    };

    private static List<BookNavLayout.ChapterItem> shortChapters(int count) {
        String[] names = {"Basics", "Tools", "Cooking", "Serving"};
        List<BookNavLayout.ChapterItem> out = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(new BookNavLayout.ChapterItem("ch_" + i, names[i % names.length], null, false));
        }
        return out;
    }

    private static List<BookNavLayout.ChapterItem> fiveJapaneseChapters() {
        return List.of(
                new BookNavLayout.ChapterItem("ch_1", "はじめの一歩", "基本", false),
                new BookNavLayout.ChapterItem("ch_2", "調理器具と店先", "基本", false),
                new BookNavLayout.ChapterItem("ch_3", "出汁と調味料", "料理", false),
                new BookNavLayout.ChapterItem("ch_4", "お品書きと甘味", "料理", false),
                new BookNavLayout.ChapterItem("ch_5", "効能と小事典", "資料", false));
    }

    private static List<BookNavLayout.ChapterItem> eightChapters() {
        List<BookNavLayout.ChapterItem> out = new java.util.ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            out.add(new BookNavLayout.ChapterItem("tier_" + i, "Tier " + i + " Metallurgy",
                    i <= 4 ? "Early" : "Late", false));
        }
        return out;
    }

    @Test
    void topTabsActivateFor1To4ShortChaptersOnSliceableBookWithTopRoom() {
        // Real 569x320 (1708x960@auto3) and 640x360 both yield bookY = 14 -> outer top tabs sit at y = 1..16 cleanly
        BookAppearance.Metrics mt = BookAppearance.responsive(569, 320, BookAppearance.Metrics.DEFAULT, false);
        int bookX = (569 - mt.bookW()) / 2;
        int bookY = (320 - mt.bookH()) / 2;
        assertTrue(bookY >= BookNavLayout.TOP_TAB_MIN_BOOK_Y, "bookY=" + bookY);

        BookNavLayout.Mode mode = BookNavLayout.resolveMode("auto", shortChapters(4), mt.bookW(), bookY,
                BookAppearance.sliceable(BookAppearance.Metrics.DEFAULT), MEASURE);
        assertEquals(BookNavLayout.Mode.TOP_TABS, mode);

        BookNavLayout.HeaderPlan plan = BookNavLayout.layoutHeader("auto", shortChapters(4), 1,
                bookX, bookY, mt.bookW(),
                bookX + 22, bookX + mt.bookW() - 22,
                bookY + 14, true, true, true, true, true, true, "Index", MEASURE);
        assertEquals(BookNavLayout.Mode.TOP_TABS, plan.mode());
        assertEquals(4, plan.topTabs().size());
        assertEquals(bookY - BookNavLayout.TOP_TAB_PROTRUDE, plan.topTabs().get(0).y());
        assertTrue(plan.topTabs().get(0).y() >= 1, "top tab must remain strictly inside viewport");
        assertTrue(plan.topTabs().get(1).selected());
        assertNull(plan.switcher());
        assertFalse(BookNavLayout.hasOverlap(plan));

        // At narrow 427x240 (bookY = 12 < 14), even short 4-chapter books fall back to DRAWER_SWITCHER safely
        BookAppearance.Metrics narrow = BookAppearance.responsive(427, 240, BookAppearance.Metrics.DEFAULT, false);
        int narrowBookY = (240 - narrow.bookH()) / 2;
        assertEquals(BookNavLayout.Mode.DRAWER_SWITCHER,
                BookNavLayout.resolveMode("auto", shortChapters(4), narrow.bookW(), narrowBookY,
                        BookAppearance.sliceable(BookAppearance.Metrics.DEFAULT), MEASURE));
    }

    @Test
    void fiveOrMoreChaptersAndNarrowViewportsFallBackToDrawerSwitcherWithZeroOverlap() {
        int[][] viewports = {{427, 240}, {480, 270}, {569, 320}, {640, 360}, {853, 480}};
        List<List<BookNavLayout.ChapterItem>> sets = List.of(fiveJapaneseChapters(), eightChapters());

        for (int[] vp : viewports) {
            BookAppearance.Metrics mt = BookAppearance.responsive(vp[0], vp[1], BookAppearance.Metrics.DEFAULT, false);
            int bookX = (vp[0] - mt.bookW()) / 2;
            int bookY = (vp[1] - mt.bookH()) / 2;
            int leftX = bookX + mt.leftPage().x() + mt.padOuter();
            int rightX = bookX + mt.rightPage().x() + mt.rightPage().w() - mt.padOuter();
            int headerY = bookY + mt.leftPage().y() + mt.padTop() + 1;

            for (List<BookNavLayout.ChapterItem> chapters : sets) {
                BookNavLayout.HeaderPlan plan = BookNavLayout.layoutHeader("auto", chapters, 1,
                        bookX, bookY, mt.bookW(), leftX, rightX, headerY,
                        BookAppearance.sliceable(mt), true, true, true, true, true, "目次", MEASURE);
                assertEquals(BookNavLayout.Mode.DRAWER_SWITCHER, plan.mode(),
                        "expected DRAWER_SWITCHER at " + vp[0] + "x" + vp[1]);
                assertNotNull(plan.switcher());
                assertFalse(BookNavLayout.hasOverlap(plan),
                        "header overlap at " + vp[0] + "x" + vp[1] + " chapters=" + chapters.size());
                assertTrue(plan.switcher().right() <= rightX);
                if (plan.indexToggle() != null) {
                    int boardInnerW = rightX - leftX;
                    if (boardInnerW < BookNavLayout.INDEX_LABEL_MIN_INNER_W) {
                        assertFalse(plan.indexToggleLabel(), "narrow board should use icon-only index toggle");
                    }
                }
            }
        }
    }

    @Test
    void explicitRibbonOptInPreservesLegacyModeAndDrawerPinningGuardsWidth() {
        assertEquals(BookNavLayout.Mode.RIBBON,
                BookNavLayout.resolveMode("ribbon", fiveJapaneseChapters(), 502, 20, true, MEASURE));
        assertEquals(BookNavLayout.Mode.DRAWER_SWITCHER,
                BookNavLayout.resolveMode("drawer", shortChapters(3), 502, 20, true, MEASURE));

        assertFalse(BookNavLayout.canPinDrawer(570, 8));
        assertFalse(BookNavLayout.canPinDrawer(640, 6));
        assertTrue(BookNavLayout.canPinDrawer(600, 7));

        BookNavLayout.DrawerPlan wide = BookNavLayout.layoutDrawer(eightChapters(), 40, 40, 560, 260, 640);
        assertTrue(wide.canPin());
        assertNotNull(wide.pinButton());
        assertTrue(wide.w() >= BookNavLayout.DRAWER_MIN_W && wide.w() <= BookNavLayout.DRAWER_MAX_W);
        assertTrue(wide.rows().size() >= 10, "8 chapters + 2 section headers");

        BookNavLayout.DrawerPlan narrow = BookNavLayout.layoutDrawer(fiveJapaneseChapters(), 10, 30, 328, 160, 372);
        assertFalse(narrow.canPin());
        assertNull(narrow.pinButton());
        assertTrue(narrow.w() >= BookNavLayout.DRAWER_MIN_W && narrow.w() <= BookNavLayout.DRAWER_MAX_W);
    }

    @Test
    void bookShellParsesChapterNavAndPreservesLegacyConstructor() {
        BookShell.StyleSpec legacy = new BookShell.StyleSpec("scroll", "none", "washi", "fade", "260", false, null);
        assertEquals("auto", legacy.chapterNav());

        com.google.gson.JsonObject obj = com.google.gson.JsonParser.parseString(
                "{\"shell\":{\"style\":\"book\",\"chapter_nav\":\"ribbon\"}}").getAsJsonObject();
        com.google.gson.JsonObject objAuto = com.google.gson.JsonParser.parseString(
                "{\"shell\":{\"style\":\"book\",\"chapter_nav\":\"auto\"}}").getAsJsonObject();
        BookShell parsed = BookShell.fromJson(obj);
        BookShell parsedAuto = BookShell.fromJson(objAuto);
        assertEquals("ribbon", parsed.chapterNav());
        assertNotEquals(parsedAuto.styleSpec().signature(), parsed.styleSpec().signature());
    }
}
