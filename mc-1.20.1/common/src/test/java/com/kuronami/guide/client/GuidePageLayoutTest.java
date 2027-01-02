package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one-column page: the sheet, the header guards and the body stay inside each other at every size. */
class GuidePageLayoutTest {

    private static final int CHAR = 6;

    /** A measurer that draws every character 6px wide and every line 10px tall at 1x. */
    private static final class Fake implements GuidePageLayout.Measurer {

        @Override
        public int lineHeight(float scale) {
            return Math.round(10 * scale);
        }

        @Override
        public int width(String text, float scale) {
            return Math.round(text.length() * CHAR * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            List<String> out = new ArrayList<>();
            if (text.isEmpty()) {
                return out;
            }
            int perChar = Math.max(1, Math.round(CHAR * scale));
            int room = Math.max(perChar, firstWidth);
            StringBuilder line = new StringBuilder();
            int used = 0;
            int i = 0;
            while (i < text.length()) {
                int start = i;
                while (i < text.length() && text.charAt(i) != ' ') {
                    i++;
                }
                while (i < text.length() && text.charAt(i) == ' ') {
                    i++;
                }
                String word = text.substring(start, i);
                int wordW = word.length() * perChar;
                if (used > 0 && used + wordW > room) {
                    out.add(line.toString());
                    line.setLength(0);
                    used = 0;
                    room = Math.max(perChar, width);
                }
                if (wordW > room) {
                    for (int c = 0; c < word.length(); c++) {
                        if (used + perChar > room && used > 0) {
                            out.add(line.toString());
                            line.setLength(0);
                            used = 0;
                            room = Math.max(perChar, width);
                        }
                        line.append(word.charAt(c));
                        used += perChar;
                    }
                } else {
                    line.append(word);
                    used += wordW;
                }
            }
            if (line.length() > 0) {
                out.add(line.toString());
            }
            return out;
        }

        @Override
        public String display(FtbText.Token token) {
            return token.text().isBlank() ? token.target() : token.text();
        }

        @Override
        public int sceneHeight(String target, int width) {
            return 120;
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredWidth, int declaredHeight, int maxWidth) {
            if (declaredWidth > 0 && declaredHeight > 0 && declaredWidth <= maxWidth) {
                return new GuidePageLayout.Size(declaredWidth, declaredHeight);
            }
            int w = Math.min(maxWidth, 200);
            return new GuidePageLayout.Size(w, 100);
        }

        @Override
        public GuidePageLayout.Size recipeSize(String target) {
            return new GuidePageLayout.Size(120, 60);
        }

        @Override
        public int partHeight(String target, Map<String, String> args, int maxWidth) {
            return "test:meter".equals(target) ? 42 : 0;
        }
    }

    private static final Fake MEASURER = new Fake();

    private static List<PageDoc.Block> sampleBlocks() {
        List<PageDoc.Block> blocks = new ArrayList<>();
        blocks.add(new PageDoc.Heading(1, List.of(FtbText.Token.text("Crafting the press"))));
        blocks.add(new PageDoc.Paragraph(List.of(FtbText.Token.text(
                "A long line of prose that should wrap several times inside a narrow column so the layout is exercised.")), false));
        blocks.add(new PageDoc.Bullet(List.of(FtbText.Token.text("A bullet item"))));
        blocks.add(new PageDoc.Callout(true, List.of(
                List.of(FtbText.Token.text("mind the gap")),
                List.of(FtbText.Token.text("and the second line")))));
        blocks.add(new PageDoc.Rule());
        blocks.add(new PageDoc.Scene("test:press"));
        blocks.add(new PageDoc.Image("test:textures/gui/pic.png", 150, 90));
        blocks.add(new PageDoc.RecipeRow("minecraft:iron_pickaxe"));
        blocks.add(new PageDoc.Paragraph(List.of(FtbText.Token.text("Closing note.")), true));
        return blocks;
    }

    private static List<GuidePageLayout.Related> related(String prefix, int count) {
        List<GuidePageLayout.Related> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(new GuidePageLayout.Related(prefix + i, "Node " + i));
        }
        return out;
    }

    private static GuidePageLayout.Page layout(int w, int h, List<GuidePageLayout.Related> next,
                                              List<GuidePageLayout.Related> requires, int strip) {
        return GuidePageLayout.layout(w, h, true, true, "Machines", "The Steam Press", "A press that steams",
                "Back (Esc)", sampleBlocks(), strip, next, requires, MEASURER);
    }

    private static GuidePageLayout.Page layoutWithFlavor(int w, int h, List<PageDoc.Block> blocks,
                                                         List<GuidePageLayout.Related> next,
                                                         String flavor, String flavorBy) {
        return GuidePageLayout.layout(w, h, true, true, "Machines", "The Steam Press", "A press that steams",
                "Back (Esc)", blocks, 0, next, List.of(), MEASURER, false, List.of(), flavor, flavorBy);
    }

    private static void assertInside(String what, GuidePageLayout.Rect rect, GuidePageLayout.Rect sheet) {
        assertTrue(rect.x() >= sheet.x(), what + " starts left of the sheet: " + rect);
        assertTrue(rect.right() <= sheet.right(), what + " ends right of the sheet: " + rect);
    }

    private static boolean overlaps(GuidePageLayout.Rect a, GuidePageLayout.Rect b) {
        return a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom();
    }

    @Test
    void aTableKeepsItsShortColumnAndSpendsTheRestOnTheLongOne() {
        PageDoc.Table table = new PageDoc.Table(
                List.of(
                        List.of(FtbText.Token.text("a".repeat(6))),
                        List.of(FtbText.Token.text("b".repeat(68)))),
                List.of(),
                List.of(PageDoc.Align.LEFT, PageDoc.Align.LEFT));
        List<Integer> widths = GuidePageLayout.tableColumnWidths(table, 140, new Fake(), 1f);

        assertEquals(List.of(44, 96), widths);
        assertEquals(140, widths.get(0) + widths.get(1));
    }

    @Test
    void sheetMetricsAtTheWidestSize() {
        GuidePageLayout.Page page = layout(960, 540, related("next", 2), related("req", 2), 0);
        assertEquals(420, page.sheet().w());
        assertEquals(504, page.sheet().h());
        assertEquals(270, page.sheet().x());
        assertEquals(18, page.sheet().y());
        assertEquals(14, page.padX());
        assertEquals(14, page.padTop());
        assertEquals(392, page.contentW());
    }

    @Test
    void aWideScreenKeepsTheColumnNarrowAndRoomAtBothSides() {
        for (int[] size : new int[][]{{960, 540}, {640, 360}}) {
            GuidePageLayout.Page page = layout(size[0], size[1], List.of(), List.of(), 0);
            assertTrue(page.sheet().w() <= 420, "the column grows past its cap at " + size[0] + "x" + size[1]);
            assertTrue(page.sheet().x() >= 36,
                    "the sheet leaves too little room on the left at " + size[0] + "x" + size[1] + ": " + page.sheet());
            assertTrue(size[0] - page.sheet().right() >= 36,
                    "the sheet leaves too little room on the right at " + size[0] + "x" + size[1] + ": " + page.sheet());
        }
    }

    @Test
    void aNarrowScreenStillGetsAReadableSheet() {
        GuidePageLayout.Page page = layout(427, 240, List.of(), List.of(), 0);
        assertTrue(page.sheet().w() >= 160, "the sheet is narrower than the minimum: " + page.sheet());
        assertTrue(page.sheet().x() >= 16, "the sheet touches the left edge: " + page.sheet());
        assertTrue(427 - page.sheet().right() >= 16, "the sheet touches the right edge: " + page.sheet());
        assertTrue(page.contentW() > 100);
        assertTrue(page.contentBottom() > page.contentTop());
    }

    @Test
    void theHeaderNeverOverlapsItself() {
        for (int[] size : new int[][]{{960, 540}, {427, 240}, {320, 240}}) {
            GuidePageLayout.Page page = layout(size[0], size[1], List.of(), List.of(), 0);
            GuidePageLayout.Header h = page.header();
            List<GuidePageLayout.Rect> util = new ArrayList<>();
            util.add(h.breadcrumb());
            if (h.recipe() != null) {
                util.add(h.recipe());
            }
            if (h.uses() != null) {
                util.add(h.uses());
            }
            util.add(h.back());
            for (int i = 0; i < util.size(); i++) {
                assertInside(size[0] + "x" + size[1] + " util " + i, util.get(i), page.sheet());
                for (int j = i + 1; j < util.size(); j++) {
                    assertFalse(overlaps(util.get(i), util.get(j)),
                            "header rects overlap at " + size[0] + "x" + size[1] + ": " + util.get(i) + " / " + util.get(j));
                }
            }
            if (h.heroIcon() != null) {
                assertInside("hero icon", h.heroIcon(), page.sheet());
            }
            assertTrue(h.dividerY() > 0, "a divider exists at " + size[0] + "x" + size[1]);
        }
    }

    @Test
    void theHeroIconClearsTheBreadcrumbRow() {
        for (int[] size : new int[][]{{960, 540}, {427, 240}, {320, 240}}) {
            GuidePageLayout.Page page = layout(size[0], size[1], List.of(), List.of(), 0);
            GuidePageLayout.Header h = page.header();
            if (h.heroIcon() == null) {
                continue;
            }
            assertTrue(h.heroIcon().y() >= h.breadcrumb().y() + h.breadcrumb().h(),
                    "the hero icon overlaps the breadcrumb row at " + size[0] + "x" + size[1] + ": "
                            + h.heroIcon() + " / " + h.breadcrumb());
        }
    }

    @Test
    void theBodyStaysInsideTheColumn() {
        GuidePageLayout.Page page = layout(960, 540, related("next", 3), related("req", 3), 0);
        int left = page.contentX();
        int right = page.contentX() + page.contentW();
        assertTrue(page.contentBottom() > page.contentTop());
        assertFalse(page.blocks().isEmpty());
        for (GuidePageLayout.Placed block : page.blocks()) {
            assertTrue(block.x() >= left, "block starts left of the column: " + block);
            assertTrue(block.x() + block.w() <= right, "block ends right of the column: " + block);
        }
    }

    @Test
    void blocksFollowEachOtherWithoutOverlap() {
        GuidePageLayout.Page page = layout(960, 540, List.of(), List.of(), 0);
        int previousBottom = page.contentTop();
        for (GuidePageLayout.Placed block : page.blocks()) {
            assertTrue(block.y() >= previousBottom, "block overlaps the one before it: " + block);
            previousBottom = block.y() + block.h();
        }
    }

    @Test
    void aSceneKeepsTheMeasurersHeight() {
        GuidePageLayout.Page page = layout(960, 540, List.of(), List.of(), 0);
        GuidePageLayout.PlacedScene scene = (GuidePageLayout.PlacedScene) page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedScene).findFirst().orElseThrow();
        assertEquals(120, scene.h());
        assertEquals("test:press", scene.target());
    }

    @Test
    void anImageFitsAndIsCentred() {
        GuidePageLayout.Page page = layout(960, 540, List.of(), List.of(), 0);
        GuidePageLayout.PlacedImage image = (GuidePageLayout.PlacedImage) page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedImage).findFirst().orElseThrow();
        assertTrue(image.imageW() <= page.contentW());
        assertEquals(page.contentX() + (page.contentW() - image.imageW()) / 2, image.imageX());
    }

    @Test
    void theQuestStripPushesTheBodyDown() {
        GuidePageLayout.Page without = layout(960, 540, List.of(), List.of(), 0);
        GuidePageLayout.Page with = layout(960, 540, List.of(), List.of(), 28);
        assertNotNull(with.questStrip());
        assertEquals(28, with.questStrip().h());
        assertEquals(without.contentTop(), with.contentTop());
        assertTrue(with.blocks().get(0).y() > without.blocks().get(0).y(),
                "the strip pushes the first body block down");
    }

    @Test
    void relatedPillsWrapInsideTheContentWidth() {
        GuidePageLayout.Page page = layout(320, 240, related("next", 8), List.of(), 0);
        assertNotNull(page.footer());
        assertFalse(page.footer().next().isEmpty());
        int left = page.contentX();
        int right = page.contentX() + page.contentW();
        int rows = 0;
        int lastY = Integer.MIN_VALUE;
        for (GuidePageLayout.Pill pill : page.footer().next()) {
            assertTrue(pill.x() >= left, "pill starts left of the column: " + pill);
            assertTrue(pill.x() + pill.w() <= right, "pill ends right of the column: " + pill);
            if (pill.y() != lastY) {
                rows++;
                lastY = pill.y();
            }
        }
        assertTrue(rows > 1, "pills wrap onto more than one row");
    }

    @Test
    void aTinyScreenStillLeavesABodyLine() {
        GuidePageLayout.Page page = layout(320, 240, List.of(), List.of(), 0);
        assertEquals(14, page.padX());
        assertEquals(10, page.padTop());
        assertTrue(page.contentW() > 100);
        assertTrue(page.contentTop() >= page.sheet().y());
        assertTrue(page.contentBottom() > page.contentTop());
        assertEquals(204, page.sheet().h());
    }

    @Test
    void theSameInputsGiveTheSamePage() {
        List<GuidePageLayout.Related> next = related("next", 2);
        List<GuidePageLayout.Related> requires = related("req", 2);
        GuidePageLayout.Page first = layout(427, 240, next, requires, 28);
        GuidePageLayout.Page second = layout(427, 240, next, requires, 28);
        assertEquals(first, second);
        assertTrue(first.maxScroll() >= 0);
        assertTrue(first.totalHeight() > 0);
    }

    @Test
    void aLongPageScrollsAndAShortOneDoesNot() {
        GuidePageLayout.Page page = layout(427, 240, List.of(), List.of(), 28);
        assertTrue(page.maxScroll() > 0, "the sample is taller than a small page");
    }

    @Test
    void noRelatedNodeLeavesTheFooterEmpty() {
        GuidePageLayout.Page page = layout(960, 540, List.of(), List.of(), 0);
        assertTrue(page.footer() == null || page.footer().next().isEmpty());
    }

    private static int plainWidth(String s) {
        int visible = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\u00a7' && i + 1 < s.length()) {
                i++;
                continue;
            }
            visible++;
        }
        return visible * 10;
    }

    @Test
    void japanesePunctuationNeverStartsAWrappedLine() {
        String text = "石炭などの燃料で動かせるため、すべての金属加工の出発点になります。";
        // 14 chars = 140px would land right before '、'; kinsoku pulls 'め' down so line 2 starts with "め、".
        List<String> lines = GuidePageLayout.wrapLines(text, 140, 140, GuidePageLayoutTest::plainWidth);
        assertTrue(lines.size() >= 2);
        for (String line : lines) {
            assertFalse(line.startsWith("、") || line.startsWith("。"),
                    "wrapped line starts with orphan punctuation: " + lines);
        }
        assertEquals("石炭などの燃料で動かせるた", lines.get(0));
        assertTrue(lines.get(1).startsWith("め、"));
    }

    @Test
    void japaneseOpeningBracketDoesNotStayAtLineEnd() {
        String text = "必要な素材は「銅の原石」です。";
        // 7 chars = 70px lands right after '「'; kinsoku moves '「' to the start of the next line.
        List<String> lines = GuidePageLayout.wrapLines(text, 70, 70, GuidePageLayoutTest::plainWidth);
        assertEquals("必要な素材は", lines.get(0));
        assertTrue(lines.get(1).startsWith("「銅"));
    }

    @Test
    void mixedJapaneseAndAsciiDoesNotBreakEarlyAtEarlierSpace() {
        String text = "JEI で銅インゴットを溶融すると出力が得られます。";
        List<String> lines = GuidePageLayout.wrapLines(text, 140, 140, GuidePageLayoutTest::plainWidth);
        assertTrue(lines.get(0).length() >= 12, "should not jump back to the space after JEI: " + lines);
    }

    @Test
    void boldFormattingCarriesAcrossWrappedLines() {
        String text = "これは\u00a7lとても長い強調テキスト\u00a7rです。";
        List<String> lines = GuidePageLayout.wrapLines(text, 80, 80, GuidePageLayoutTest::plainWidth);
        assertTrue(lines.size() >= 2);
        assertTrue(lines.get(0).contains("\u00a7l"));
        assertTrue(lines.get(1).startsWith("\u00a7l"), "second line should keep bold active: " + lines);
        assertFalse(lines.get(lines.size() - 1).endsWith("\u00a7"), "formatting pair must not split");
    }

    @Test
    void badgedRelatedPillReservesStatusIconRoom() {
        GuidePageLayout.Page plain = layout(960, 540, List.of(new GuidePageLayout.Related("a", "Press", false)),
                List.of(), 0);
        GuidePageLayout.Page badged = layout(960, 540, List.of(new GuidePageLayout.Related("a", "Press", true)),
                List.of(), 0);
        assertEquals(plain.footer().next().get(0).w() + 4 + GuidePageLayout.PILL_STATUS,
                badged.footer().next().get(0).w());
    }

    @Test
    void extremelyShortScreenWithTwoLineTitleAndSubtitleTerminatesCleanly() {
        GuidePageLayout.Page page = GuidePageLayout.layout(160, 120, true, true, "Machines",
                "A Very Long Two Line Machine Title That Wraps",
                "A Long Subtitle That Also Wraps Across Two Lines",
                "Back", sampleBlocks(), 28, List.of(), List.of(), MEASURER);
        assertTrue(page.contentBottom() > page.contentTop() + 40,
                "shrinking the header should leave at least 40px of body room");
        assertTrue(page.header().titleH() <= 2 * MEASURER.lineHeight(1.15f) + 2,
                "the title settles at no more than two lines instead of looping: " + page.header().titleH());
    }

    @Test
    void missingSceneWithZeroHeightIsSkipped() {
        GuidePageLayout.Measurer missing = new GuidePageLayout.Measurer() {
            @Override public int lineHeight(float scale) { return MEASURER.lineHeight(scale); }
            @Override public int width(String text, float scale) { return MEASURER.width(text, scale); }
            @Override public List<String> wrap(String text, int firstWidth, int width, float scale) {
                return MEASURER.wrap(text, firstWidth, width, scale);
            }
            @Override public String display(FtbText.Token token) { return MEASURER.display(token); }
            @Override public int sceneHeight(String target, int width) { return 0; }
            @Override public GuidePageLayout.Size imageSize(String target, int dw, int dh, int maxW) {
                return MEASURER.imageSize(target, dw, dh, maxW);
            }
        };
        GuidePageLayout.Page page = GuidePageLayout.layout(960, 540, true, false, "Basics", "Test", "",
                "Back", List.of(new PageDoc.Scene("missing:scene")), 0, List.of(), List.of(), missing);
        assertTrue(page.blocks().isEmpty(), "unresolved scene should not reserve an empty stage");
    }

    @Test
    void withoutPonderThePageIsUnchanged() {
        GuidePageLayout.Page plain = layout(960, 540, related("next", 1), List.of(), 0);
        GuidePageLayout.Page explicit = GuidePageLayout.layout(960, 540, true, true, "Machines",
                "The Steam Press", "A press that steams", "Back (Esc)", sampleBlocks(), 0,
                related("next", 1), List.of(), MEASURER, false);
        assertEquals(plain, explicit, "hasPonder false must not move a single rect");
        assertTrue(plain.header().ponder() == null);
    }

    @Test
    void withPonderTheButtonSitsLeftOfTheViewerButtons() {
        GuidePageLayout.Page plain = layout(960, 540, List.of(), List.of(), 0);
        GuidePageLayout.Page with = GuidePageLayout.layout(960, 540, true, true, "Machines",
                "The Steam Press", "A press that steams", "Back (Esc)", sampleBlocks(), 0,
                List.of(), List.of(), MEASURER, true);
        GuidePageLayout.Header h = with.header();
        assertNotNull(h.ponder());
        assertEquals(plain.header().recipe(), h.recipe(), "recipe stays where it was");
        assertEquals(plain.header().uses(), h.uses(), "uses stays where it was");
        assertEquals(plain.header().back(), h.back(), "back stays where it was");
        assertEquals(h.recipe().x() - 4 - GuidePageLayout.BTN, h.ponder().x());
        assertFalse(overlaps(h.ponder(), h.recipe()) || overlaps(h.ponder(), h.breadcrumb())
                || overlaps(h.ponder(), h.back()), "the ponder rect overlaps another header rect: " + h);
        assertTrue(h.breadcrumb().w() <= plain.header().breadcrumb().w(),
                "the breadcrumb gives the button its room");
    }

    @Test
    void aNarrowSheetDropsTheLowestPriorityHeaderButtonsFirst() {
        GuidePageLayout.Page page = GuidePageLayout.layout(160, 240, true, true, "Machines",
                "The Steam Press", "A press that steams", "Back (Esc)", sampleBlocks(), 0,
                List.of(), List.of(), MEASURER, true);
        GuidePageLayout.Header h = page.header();
        assertNotNull(h.back(), "back never drops");
        assertNull(h.settings(), "settings is the first button a narrow sheet gives up");
        assertNull(h.tree());
        assertNull(h.ponder());
        List<GuidePageLayout.Rect> util = new ArrayList<>();
        util.add(h.breadcrumb());
        for (GuidePageLayout.Rect rect : new GuidePageLayout.Rect[] {h.recipe(), h.uses(), h.back()}) {
            if (rect != null) {
                util.add(rect);
            }
        }
        for (GuidePageLayout.Rect rect : util) {
            assertTrue(rect.x() >= page.contentX(),
                    "a header rect starts left of the column: " + rect + " contentX " + page.contentX());
        }
        for (int i = 0; i < util.size(); i++) {
            for (int j = i + 1; j < util.size(); j++) {
                assertFalse(overlaps(util.get(i), util.get(j)),
                        "header rects overlap on a narrow sheet: " + util.get(i) + " / " + util.get(j));
            }
        }
    }

    @Test
    void frontmatterFlavorSitsBelowTheBodyAndAboveTheFooter() {
        GuidePageLayout.Page page = layoutWithFlavor(960, 540, sampleBlocks(), related("next", 1),
                "Short flavour line.", "A. Author");
        GuidePageLayout.FlavorSection flavor = page.flavor();
        assertNotNull(flavor);
        GuidePageLayout.Placed last = page.blocks().get(page.blocks().size() - 1);
        assertTrue(flavor.ruleY() > last.y() + last.h(), "the rule clears the last body block: " + flavor);
        assertEquals(56, flavor.ruleW());
        assertEquals(page.contentX() + (page.contentW() - flavor.ruleW()) / 2, flavor.ruleX());
        assertEquals(flavor.ruleY() + 10, flavor.textY());
        assertEquals(List.of("Short flavour line."), flavor.lines());
        assertTrue(flavor.centered(), "a one-line flavour is centred");
        assertEquals(List.of("— A. Author"), flavor.attributionLines());
        assertEquals(flavor.textY() + MEASURER.lineHeight(1f) + 5, flavor.attrY());
        assertNotNull(page.footer());
        int flavorBottom = flavor.attrY() + MEASURER.lineHeight(1f);
        assertTrue(page.footer().dividerY() > flavorBottom,
                "the footer divider clears the signature: " + page.footer());
    }

    @Test
    void aShortFlavorIsCenteredAndALongOneIsNot() {
        GuidePageLayout.Page shortPage = layoutWithFlavor(960, 540, sampleBlocks(), List.of(),
                "Short.", null);
        assertTrue(shortPage.flavor().centered());
        assertTrue(shortPage.flavor().lines().size() <= 2);
        assertEquals(List.of(), shortPage.flavor().attributionLines());
        assertEquals(0, shortPage.flavor().attrY());

        GuidePageLayout.Page twoLinePage = layoutWithFlavor(960, 540, sampleBlocks(), List.of(),
                "flavour ".repeat(10).strip(), null);
        assertEquals(2, twoLinePage.flavor().lines().size(), "ten short words wrap to two lines here");
        assertTrue(twoLinePage.flavor().centered(), "a two-line flavour is still centred");

        String longText = "flavour ".repeat(30).strip();
        GuidePageLayout.Page longPage = layoutWithFlavor(960, 540, sampleBlocks(), List.of(), longText, null);
        assertFalse(longPage.flavor().centered(), "three lines or more stay left-aligned: " + longPage.flavor());
        assertTrue(longPage.flavor().lines().size() >= 3);
    }

    @Test
    void aFlavorOnlyPageLaysOutWithoutABody() {
        GuidePageLayout.Page page = layoutWithFlavor(960, 540, List.of(), List.of(),
                "Only the flavour remains.", "The Book");
        assertTrue(page.blocks().isEmpty());
        assertNotNull(page.flavor());
        assertTrue(page.flavor().ruleY() >= page.contentTop(), "the rule sits inside the body");
        assertEquals(List.of("— The Book"), page.flavor().attributionLines());
        assertTrue(page.totalHeight() > page.flavor().attrY() - page.contentTop());
    }

    @Test
    void multilineFlavorAndLongAttributionWrapInsideTextWidth() {
        String longAttr = "Archivist of the Seventh High Foundry of the Eastern Rim, Third Ledger";
        GuidePageLayout.Page page = layoutWithFlavor(420, 480, sampleBlocks(), related("next", 1),
                "First line.\nSecond line.\nThird line.", longAttr);
        GuidePageLayout.FlavorSection flavor = page.flavor();
        assertNotNull(flavor);
        assertEquals(List.of("First line.", "Second line.", "Third line."), flavor.lines());
        assertFalse(flavor.centered(), "three explicit lines stay left-aligned");
        assertTrue(flavor.attributionLines().size() >= 2, "a long signature wraps inside textW: " + flavor.attributionLines());
        int lineH = MEASURER.lineHeight(1f);
        int advance = lineH + 4;
        int attrBottom = flavor.attrY() + (flavor.attributionLines().size() - 1) * advance + lineH;
        assertTrue(page.footer().dividerY() > attrBottom, "footer clears wrapped attribution");
    }

    @Test
    void withoutFlavorThePageIsUnchanged() {
        GuidePageLayout.Page plain = layout(960, 540, List.of(), List.of(), 0);
        GuidePageLayout.Page explicit = layoutWithFlavor(960, 540, sampleBlocks(), List.of(), null, null);
        assertEquals(null, plain.flavor());
        assertEquals(plain, explicit, "a null flavour must not move a single rect");
    }

    @Test
    void inlineFlavorGetsRulesACenteredQuoteAndARightSignature() {
        List<PageDoc.Block> blocks = List.of(
                new PageDoc.Paragraph(List.of(FtbText.Token.text("Body first.")), false),
                new PageDoc.Flavor(List.of(List.of(FtbText.Token.text("A short inline flavour."))),
                        List.of(FtbText.Token.text("Someone"))));
        GuidePageLayout.Page page = layoutWithFlavor(960, 540, blocks, List.of(), null, null);
        GuidePageLayout.PlacedFlavor flavor = (GuidePageLayout.PlacedFlavor) page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedFlavor).findFirst().orElseThrow();
        assertEquals(flavor.y(), flavor.topRuleY());
        assertTrue(flavor.bottomRuleY() > flavor.topRuleY(), "the closing rule sits under the quote");
        assertTrue(flavor.bottomRuleY() < flavor.y() + flavor.h(), "the closing rule closes the block");
        assertEquals(48, flavor.ruleW());
        assertEquals(flavor.x() + (flavor.w() - flavor.ruleW()) / 2, flavor.ruleX());
        assertFalse(flavor.lines().isEmpty());
        int inset = Math.min(10, page.contentW() / 12);
        for (GuidePageLayout.Line line : flavor.lines()) {
            for (GuidePageLayout.Piece piece : line.pieces()) {
                assertTrue(piece.x() >= page.contentX() + inset, "quote text stays inside its inset: " + piece);
            }
        }
        assertFalse(flavor.attributionLines().isEmpty());
        assertEquals("— Someone", flavor.attributionLines().get(0).pieces().stream()
                .map(GuidePageLayout.Piece::text).reduce("", String::concat));
        for (GuidePageLayout.Line line : flavor.attributionLines()) {
            int end = line.pieces().stream().mapToInt(p -> p.x() + p.w()).max().orElse(0);
            assertEquals(page.contentX() + page.contentW() - inset, end,
                    "the signature ends at the quote's right inset");
            assertTrue(line.y() > flavor.lines().get(flavor.lines().size() - 1).y(),
                    "the signature sits under the quote");
            assertTrue(line.y() < flavor.bottomRuleY(), "the signature sits over the closing rule");
        }
    }

    @Test
    void inlineFlavorWithoutASignatureStillGetsItsRules() {
        List<PageDoc.Block> blocks = List.of(new PageDoc.Flavor(
                List.of(List.of(FtbText.Token.text("Unsigned and short."))), null));
        GuidePageLayout.Page page = layoutWithFlavor(960, 540, blocks, List.of(), null, null);
        GuidePageLayout.PlacedFlavor flavor = (GuidePageLayout.PlacedFlavor) page.blocks().get(0);
        assertTrue(flavor.attributionLines().isEmpty());
        assertTrue(flavor.bottomRuleY() > flavor.topRuleY());
        assertEquals(flavor.y() + flavor.h() - 1, flavor.bottomRuleY());
    }

    @Test
    void calloutTextSitsBehindTheBoxPadding() {
        List<PageDoc.Block> blocks = List.of(
                new PageDoc.Callout(true, List.of(List.of(FtbText.Token.text("mind the gap")))),
                new PageDoc.Callout(false, List.of(List.of(FtbText.Token.text("a quiet note")))));
        GuidePageLayout.Page page = layoutWithFlavor(960, 540, blocks, List.of(), null, null);
        List<GuidePageLayout.PlacedCallout> callouts = page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedCallout)
                .map(b -> (GuidePageLayout.PlacedCallout) b).toList();
        assertEquals(2, callouts.size());
        // the warning's icon takes 22px on the left; a plain note starts 8px in
        assertEquals(page.contentX() + 22, callouts.get(0).textX());
        assertEquals(page.contentX() + 8, callouts.get(1).textX());
        for (GuidePageLayout.PlacedCallout callout : callouts) {
            assertFalse(callout.lines().isEmpty());
            // 8px above the text and 8px below it inside the colour box
            assertEquals(callout.y() + 8, callout.lines().get(0).y());
            assertEquals(MEASURER.lineHeight(1f) + 16, callout.h());
            assertEquals(callout.textX(), callout.lines().get(0).pieces().get(0).x());
        }
    }

    @Test
    void anEmbedWithoutARecipeViewerTakesNoHeight() {
        // the default recipeSize answers 0x0, as it does when no recipe viewer is installed
        GuidePageLayout.Measurer noViewer = new GuidePageLayout.Measurer() {
            @Override public int lineHeight(float scale) { return MEASURER.lineHeight(scale); }
            @Override public int width(String text, float scale) { return MEASURER.width(text, scale); }
            @Override public List<String> wrap(String text, int firstWidth, int width, float scale) {
                return MEASURER.wrap(text, firstWidth, width, scale);
            }
            @Override public String display(FtbText.Token token) { return MEASURER.display(token); }
            @Override public int sceneHeight(String target, int width) { return MEASURER.sceneHeight(target, width); }
            @Override public GuidePageLayout.Size imageSize(String target, int dw, int dh, int maxW) {
                return MEASURER.imageSize(target, dw, dh, maxW);
            }
        };
        GuidePageLayout.Page withRow = GuidePageLayout.layout(960, 540, true, false, "Basics", "Test", "",
                "Back", List.of(new PageDoc.RecipeRow("minecraft:iron_pickaxe")), 0, List.of(), List.of(), noViewer);
        GuidePageLayout.Page withoutRow = GuidePageLayout.layout(960, 540, true, false, "Basics", "Test", "",
                "Back", List.of(), 0, List.of(), List.of(), noViewer);
        assertTrue(withRow.blocks().isEmpty(), "an embed with nothing to draw must not reserve a row");
        assertEquals(withoutRow.totalHeight(), withRow.totalHeight());
    }

    @Test
    void aWideEmbedShrinksToTheColumnAndThePointerUnscales() {
        GuidePageLayout.Measurer wide = new GuidePageLayout.Measurer() {
            @Override public int lineHeight(float scale) { return MEASURER.lineHeight(scale); }
            @Override public int width(String text, float scale) { return MEASURER.width(text, scale); }
            @Override public List<String> wrap(String text, int firstWidth, int width, float scale) {
                return MEASURER.wrap(text, firstWidth, width, scale);
            }
            @Override public String display(FtbText.Token token) { return MEASURER.display(token); }
            @Override public int sceneHeight(String target, int width) { return MEASURER.sceneHeight(target, width); }
            @Override public GuidePageLayout.Size imageSize(String target, int dw, int dh, int maxW) {
                return MEASURER.imageSize(target, dw, dh, maxW);
            }
            @Override public GuidePageLayout.Size recipeSize(String target) {
                return new GuidePageLayout.Size(576, 100);
            }
        };
        GuidePageLayout.Page page = GuidePageLayout.layout(960, 540, true, false, "Basics", "Test", "",
                "Back", List.of(new PageDoc.RecipeRow("minecraft:iron_pickaxe")), 0, List.of(), List.of(), wide);
        assertEquals(1, page.blocks().size());
        GuidePageLayout.PlacedRecipeEmbed embed = (GuidePageLayout.PlacedRecipeEmbed) page.blocks().get(0);
        // the column caps the 576-wide recipe, and its height follows the same scale
        float scale = page.contentW() / 576f;
        assertEquals(scale, embed.scale(), 0.001f);
        assertEquals(Math.max(1, Math.round(100 * scale)), embed.h());
        assertEquals(page.contentX(), embed.embedX(), "a recipe shrunk to the column width starts at the column");
        // the inverse transform the screen applies to the pointer lands back in the recipe's own coordinates
        assertEquals(0, GuidePageLayout.embedLocal(embed.embedX(), embed.embedX(), embed.scale()));
        assertEquals(576, GuidePageLayout.embedLocal(embed.embedX() + page.contentW(), embed.embedX(),
                embed.scale()));
        assertEquals(100, GuidePageLayout.embedLocal(embed.embedX() + embed.h(), embed.embedX(), embed.scale()));
    }

    @Test
    void aCarouselEmbedReservesItsPagerRowAndASingleEmbedDoesNot() {
        GuidePageLayout.Measurer carousel = new GuidePageLayout.Measurer() {
            @Override public int lineHeight(float scale) { return MEASURER.lineHeight(scale); }
            @Override public int width(String text, float scale) { return MEASURER.width(text, scale); }
            @Override public List<String> wrap(String text, int firstWidth, int width, float scale) {
                return MEASURER.wrap(text, firstWidth, width, scale);
            }
            @Override public String display(FtbText.Token token) { return MEASURER.display(token); }
            @Override public int sceneHeight(String target, int width) { return MEASURER.sceneHeight(target, width); }
            @Override public GuidePageLayout.Size imageSize(String target, int dw, int dh, int maxW) {
                return MEASURER.imageSize(target, dw, dh, maxW);
            }
            @Override public GuidePageLayout.EmbedLayout embedLayout(String target) {
                return target.contains("many")
                        ? new GuidePageLayout.EmbedLayout(289, 60, 4)
                        : new GuidePageLayout.EmbedLayout(289, 60, 1);
            }
        };
        GuidePageLayout.Page many = GuidePageLayout.layout(960, 540, true, false, "Basics", "Test", "",
                "Back", List.of(new PageDoc.RecipeRow("many")), 0, List.of(), List.of(), carousel);
        GuidePageLayout.PlacedRecipeEmbed embedMany =
                (GuidePageLayout.PlacedRecipeEmbed) many.blocks().get(0);
        assertEquals(4, embedMany.count());
        assertEquals(60 + GuidePageLayout.EMBED_PAGER_H, embedMany.h());
        assertNotNull(embedMany.prevButton());
        assertNotNull(embedMany.nextButton());
        assertEquals(embedMany.y() + 60 + 2, embedMany.prevButton().y());
        GuidePageLayout.Page one = GuidePageLayout.layout(960, 540, true, false, "Basics", "Test", "",
                "Back", List.of(new PageDoc.RecipeRow("one")), 0, List.of(), List.of(), carousel);
        GuidePageLayout.PlacedRecipeEmbed embedOne =
                (GuidePageLayout.PlacedRecipeEmbed) one.blocks().get(0);
        assertEquals(1, embedOne.count());
        assertEquals(60, embedOne.h(), "a single candidate keeps the legacy height, pager included nowhere");
        assertNull(embedOne.prevButton());
        assertNull(embedOne.nextButton());
    }

    @Test
    void thePagerLeavesRoomForATwoDigitCounter() {
        int count = 12;
        String counter = count + "/" + count;
        GuidePageLayout.Rect[] pager = GuidePageLayout.embedPagerButtons(40, 200, 300, count, MEASURER, 1f);
        assertNotNull(pager[0]);
        assertNotNull(pager[1]);
        int gap = pager[1].x() - (pager[0].x() + pager[0].w());
        assertTrue(gap >= MEASURER.width(counter, 1f) + 8,
                "a " + counter + " counter needs its width plus 8px between the buttons, left " + gap);
        GuidePageLayout.Rect[] bare = GuidePageLayout.embedPagerButtons(40, 200, 300, count, null, 1f);
        int bareGap = bare[1].x() - (bare[0].x() + bare[0].w());
        assertTrue(bareGap >= 24 + 8, "the fallback counter width also fits two digits, left " + bareGap);
    }

    @Test
    void aPartRowKeepsTheMeasuredHeightAcrossTheColumn() {
        List<PageDoc.Block> blocks = List.of(new PageDoc.PartRow("test:meter", Map.of("machine", "press")));
        GuidePageLayout.Page page = layoutWithFlavor(960, 540, blocks, List.of(), null, null);
        assertEquals(1, page.blocks().size());
        GuidePageLayout.PlacedPart part = (GuidePageLayout.PlacedPart) page.blocks().get(0);
        assertEquals("test:meter", part.target());
        assertEquals("press", part.args().get("machine"));
        assertEquals(42, part.h());
        assertEquals(page.contentX(), part.x());
        assertEquals(page.contentW(), part.w());
    }

    @Test
    void anUnregisteredPartRowTakesNoHeight() {
        // the measurer answers 0 for an id with no piece behind it, as the screen does for an unregistered part
        GuidePageLayout.Page withRow = layoutWithFlavor(960, 540,
                List.of(new PageDoc.PartRow("test:missing", Map.of())), List.of(), null, null);
        GuidePageLayout.Page withoutRow = layoutWithFlavor(960, 540, List.of(), List.of(), null, null);
        assertTrue(withRow.blocks().isEmpty(), "a part with nothing behind it must not reserve a row");
        assertEquals(withoutRow.totalHeight(), withRow.totalHeight());
    }

    @Test
    void aSecondLevelHeadingLeavesRoomForItsRule() {
        List<PageDoc.Block> blocks = List.of(
                new PageDoc.Paragraph(List.of(FtbText.Token.text("Before.")), false),
                new PageDoc.Heading(2, List.of(FtbText.Token.text("Heading"))),
                new PageDoc.Paragraph(List.of(FtbText.Token.text("After.")), false));
        GuidePageLayout.Page page = layoutWithFlavor(960, 540, blocks, List.of(), null, null);
        GuidePageLayout.Placed before = page.blocks().get(0);
        GuidePageLayout.PlacedHeading heading = (GuidePageLayout.PlacedHeading) page.blocks().get(1);
        GuidePageLayout.Placed after = page.blocks().get(2);
        assertEquals(2, heading.level());
        // Asymmetric proximity: 14px before H2, 5px after H2 (+ paragraph's 4px gap = 9px)
        assertEquals(before.y() + before.h() + 14, heading.y());
        assertEquals(heading.y() + heading.h() + 5 + 4, after.y());
    }

    @Test
    void chromeSwitchesDropHeaderPiecesAndGiveTheirRoomBack() {
        BookShell.ChromeSpec allOff = new BookShell.ChromeSpec(null, null, null, null, null, null, null, null,
                false, false, false, false);
        GuidePageLayout.Page on = GuidePageLayout.layout(960, 540, true, true, "Machines", "The Steam Press",
                "A press that steams", "Back (Esc)", sampleBlocks(), 0, List.of(), List.of(), MEASURER,
                true, List.of(), null, null, BookShell.ChromeSpec.EMPTY);
        assertNotNull(on.header().recipe());
        assertNotNull(on.header().uses());
        assertNotNull(on.header().ponder());
        assertNotNull(on.header().tree());
        assertNotNull(on.header().settings());
        assertTrue(on.header().breadcrumb().w() > 0);

        GuidePageLayout.Page off = GuidePageLayout.layout(960, 540, true, true, "Machines", "The Steam Press",
                "A press that steams", "Back (Esc)", sampleBlocks(), 0, List.of(), List.of(), MEASURER,
                true, List.of(), null, null, allOff);
        assertNull(off.header().recipe(), "viewer_buttons off drops the recipe button");
        assertNull(off.header().uses(), "viewer_buttons off drops the uses button");
        assertNull(off.header().ponder(), "viewer_buttons off drops the ponder button");
        assertNull(off.header().tree(), "tree_button off drops the tree button");
        assertNull(off.header().settings(), "settings_button off drops the settings button");
        assertEquals(0, off.header().breadcrumb().w(), "breadcrumb off leaves no crumb width");
        assertEquals(on.header().back(), off.header().back(), "the back button never moves");

        // with the buttons gone but the breadcrumb on, the crumb reclaims their room
        BookShell.ChromeSpec buttonsOff = new BookShell.ChromeSpec(null, null, null, null, null, null, null, null,
                null, false, false, false);
        String longChapter = "A very long chapter name that keeps going and going";
        GuidePageLayout.Page cramped = GuidePageLayout.layout(960, 540, true, true, longChapter, "T", "",
                "Back (Esc)", sampleBlocks(), 0, List.of(), List.of(), MEASURER, true, List.of(), null, null,
                BookShell.ChromeSpec.EMPTY);
        GuidePageLayout.Page roomy = GuidePageLayout.layout(960, 540, true, true, longChapter, "T", "",
                "Back (Esc)", sampleBlocks(), 0, List.of(), List.of(), MEASURER, true, List.of(), null, null,
                buttonsOff);
        assertTrue(roomy.header().breadcrumb().w() >= cramped.header().breadcrumb().w(),
                "the crumb grows into the room the hidden buttons used: "
                        + cramped.header().breadcrumb().w() + " -> " + roomy.header().breadcrumb().w());
    }

    @Test
    void anIconIsNotStrandedAtTheEndOfALine() {
        // 8 chars fill 48 of 60px: the 12px icon alone would fit exactly, but icon + gap + the next run's
        // opening (" hello") cannot, so the icon moves to the next line instead of sitting alone at the edge
        List<GuidePageLayout.Line> lines = GuidePageLayout.flow(List.of(
                FtbText.Token.text("12345678"),
                FtbText.Token.item("minecraft:stone", 1),
                FtbText.Token.text(" hello world again")), 0, 60, 1f, 0, 0, MEASURER);
        assertTrue(lines.size() >= 2, "the text after the icon wraps to a second line: " + lines);
        assertFalse(lines.get(0).pieces().stream().anyMatch(GuidePageLayout.Piece::icon),
                "no icon is stranded at the end of the first line: " + lines.get(0));
        assertEquals(0, lines.get(1).pieces().stream().filter(GuidePageLayout.Piece::icon).findFirst()
                .orElseThrow().x(), "the icon opens the second line: " + lines.get(1));
    }

    @Test
    void aRunBreaksBeforeItsLeadingSpaceWouldBeStranded() {
        // 9 chars fill 54 of 60px: the next run's smallest head (a space plus one character, 12px) does not
        // fit the 6px left, so the run breaks first and its leading space is stripped on the new line
        List<GuidePageLayout.Line> lines = GuidePageLayout.flow(List.of(
                FtbText.Token.text("123456789"),
                FtbText.Token.text(" hello world again")), 0, 60, 1f, 0, 0, MEASURER);
        assertTrue(lines.size() >= 2, "the second run starts on its own line: " + lines);
        String firstOnSecond = lines.get(1).pieces().get(0).text();
        assertFalse(firstOnSecond.startsWith(" "), "no leading space is stranded at the line start: "
                + firstOnSecond);
        assertTrue(firstOnSecond.startsWith("hello"), "the run's text opens the second line: " + firstOnSecond);

        // kinsoku wins over the early break: a run opening with line-start-forbidden punctuation stays put
        List<GuidePageLayout.Line> punctuated = GuidePageLayout.flow(List.of(
                FtbText.Token.text("123456789"),
                FtbText.Token.text("。")), 0, 60, 1f, 0, 0, MEASURER);
        assertEquals(1, punctuated.size(), "the punctuation run does not break early: " + punctuated);
    }

    @Test
    void aLongLinkWrapsMidLineButMovesWholeWhenTheRemainderIsTiny() {
        // 24px used of 60: the link's first word (30px) fits the 36px left, so the label wraps from mid-line
        // into several pieces instead of moving whole to the next line
        FtbText.Token open = FtbText.Token.link(FtbText.Token.Kind.QUEST, "test:open", "alpha beta gamma delta");
        List<GuidePageLayout.Line> lines = GuidePageLayout.flow(List.of(
                FtbText.Token.text("see "), open), 0, 60, 1f, 0, 0, MEASURER);
        List<GuidePageLayout.Line> linkLines = lines.stream()
                .filter(line -> line.pieces().stream().anyMatch(p -> p.token() == open)).toList();
        assertTrue(linkLines.size() >= 2, "the long label wraps across lines: " + lines);
        assertTrue(linkLines.get(0) == lines.get(0),
                "the label starts on the line it follows, not a fresh one: " + lines);

        // 54px used of 60: the first word cannot fit the 6px left, so each link kind moves whole to the next line
        List<FtbText.Token> links = List.of(
                FtbText.Token.link(FtbText.Token.Kind.QUEST, "test:open", "alpha beta"),
                FtbText.Token.link(FtbText.Token.Kind.RECIPE, "test:recipe", "alpha beta"),
                FtbText.Token.link(FtbText.Token.Kind.OPEN_URL, "https://example.invalid", "alpha beta"),
                FtbText.Token.command("/give @s stone", "alpha beta"));
        for (FtbText.Token link : links) {
            List<GuidePageLayout.Line> moved = GuidePageLayout.flow(List.of(
                    FtbText.Token.text("123456789"), link), 0, 60, 1f, 0, 0, MEASURER);
            assertTrue(moved.size() >= 2, "the link moves to the next line: " + moved);
            assertFalse(moved.get(0).pieces().stream().anyMatch(p -> p.token() == link),
                    "no piece of the link stays on the cramped line: " + moved.get(0));
            assertEquals(0, moved.get(1).pieces().stream()
                    .filter(p -> p.token() == link).findFirst().orElseThrow().x(),
                    "the link opens the next line: " + moved.get(1));
        }
    }

    @Test
    void aSpotlightGrowsWithItsScaleAndStaysInsideTheColumn() {
        GuidePageLayout.PlacedSpotlight normal = GuidePageLayout.layoutSpotlightAt(
                new PageDoc.Spotlight(List.of("minecraft:iron_ingot"), "", "", true), 0, 0, 400, MEASURER, 1f);
        assertEquals(36, normal.boxW());
        assertEquals(36, normal.boxH());

        GuidePageLayout.PlacedSpotlight big = GuidePageLayout.layoutSpotlightAt(
                new PageDoc.Spotlight(List.of("minecraft:iron_ingot"), "", "", true, 2.0f), 0, 0, 400,
                MEASURER, 1f);
        assertEquals(68, big.boxW(), "a 64px item sits in a 68px frame");
        assertEquals(68, big.boxH());

        GuidePageLayout.PlacedSpotlight capped = GuidePageLayout.layoutSpotlightAt(
                new PageDoc.Spotlight(List.of("minecraft:iron_ingot"), "", "", true, 3.0f), 0, 0, 40,
                MEASURER, 1f);
        assertEquals(40, capped.boxW(), "the frame never grows past the column");
        assertTrue(capped.boxX() >= 0 && capped.boxX() + capped.boxW() <= 40);
    }

    @Test
    void anItemGridGrowsItsCellsWithItsScale() {
        List<PageDoc.ItemSlot> slots = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            slots.add(new PageDoc.ItemSlot("minecraft:stone", 1));
        }
        GuidePageLayout.PlacedItemGrid normal =
                GuidePageLayout.layoutItemGridAt(new PageDoc.ItemGrid(slots, 0), 0, 0, 400);
        assertEquals(18, normal.cell());
        assertEquals(20, normal.pitch());
        assertEquals(6, normal.cols());

        GuidePageLayout.PlacedItemGrid big =
                GuidePageLayout.layoutItemGridAt(new PageDoc.ItemGrid(slots, 0, 2.0f), 0, 0, 100);
        assertEquals(34, big.cell(), "a 32px item sits in a 34px cell");
        assertEquals(38, big.pitch());
        assertEquals(2, big.cols(), "two 38px columns fit 100px, not three");
        assertEquals(2 * 38 - 4, big.w());
        assertEquals(3 * 38 - 4, big.h());

        GuidePageLayout.PlacedItemGrid capped =
                GuidePageLayout.layoutItemGridAt(new PageDoc.ItemGrid(slots, 0, 3.0f), 0, 0, 20);
        assertEquals(1, capped.cols(), "one column always fits");
        assertTrue(capped.w() <= 20, "the grid width is clamped to the column: " + capped.w());
    }

    @Test
    void aLabelledItemKeepsItsNameWithTheIcon() {
        FtbText.Token item = FtbText.Token.item("minecraft:iron_ingot", 4, Map.of("label", "true"));
        List<GuidePageLayout.Line> lines = GuidePageLayout.flow(
                List.of(FtbText.Token.text("bring "), item), 0, 400, 1f, 0, 4, MEASURER);
        List<GuidePageLayout.Piece> pieces = new ArrayList<>();
        lines.forEach(l -> pieces.addAll(l.pieces()));
        GuidePageLayout.Piece icon = pieces.stream().filter(GuidePageLayout.Piece::icon).findFirst().orElseThrow();
        assertEquals(FtbText.Token.Kind.ITEM, icon.token().kind());
        String name = String.join("", pieces.stream().filter(p -> !p.icon() && p.token() == icon.token())
                .map(GuidePageLayout.Piece::text).toList());
        assertTrue(name.contains("minecraft:iron_ingot"), name);
        assertTrue(name.contains("x4"), "the count rides with the name: " + name);
        assertTrue(lines.stream().anyMatch(l -> l.pieces().stream().anyMatch(GuidePageLayout.Piece::icon)
                        && l.pieces().stream().anyMatch(p -> !p.icon() && p.token() == icon.token())),
                "the icon never ends a line without its name");
    }

    @Test
    void aLabelledItemMovesDownRatherThanStrandingItsIcon() {
        FtbText.Token item = FtbText.Token.item("minecraft:iron_ingot", 1, Map.of("label", "true"));
        List<GuidePageLayout.Line> lines = GuidePageLayout.flow(
                List.of(FtbText.Token.text("some words that take room "), item), 0, 200, 1f, 0, 4, MEASURER);
        GuidePageLayout.Piece icon = lines.stream().flatMap(l -> l.pieces().stream())
                .filter(GuidePageLayout.Piece::icon).findFirst().orElseThrow();
        assertTrue(icon.y() > lines.get(0).y(),
                "the icon moved to a fresh line instead of sitting at the old line's end");
    }

    @Test
    void anItemNameTokenFlowsAsPlainTextWithoutAnIcon() {
        List<GuidePageLayout.Line> lines = GuidePageLayout.flow(
                List.of(FtbText.Token.itemName("minecraft:iron_ingot")), 0, 400, 1f, 0, 4, MEASURER);
        assertFalse(lines.isEmpty());
        List<GuidePageLayout.Piece> pieces = new ArrayList<>();
        lines.forEach(l -> pieces.addAll(l.pieces()));
        assertTrue(pieces.stream().noneMatch(GuidePageLayout.Piece::icon), "no icon for a bare name");
        assertEquals("minecraft:iron_ingot",
                String.join("", pieces.stream().map(GuidePageLayout.Piece::text).toList()));
        assertEquals(FtbText.Token.Kind.ITEM_NAME, pieces.get(0).token().kind());
    }

    @Test
    void aLabelledItemGridMakesRoomForTwoNameLines() {
        List<PageDoc.ItemSlot> slots = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            slots.add(new PageDoc.ItemSlot("minecraft:stone", 1));
        }
        GuidePageLayout.PlacedItemGrid grid = GuidePageLayout.layoutItemGridAt(
                new PageDoc.ItemGrid(slots, 0, 1f, true), 0, 0, 200, MEASURER, 1f);
        assertTrue(grid.labels());
        assertEquals(18, grid.cell());
        // two 10px name lines at 1x: a row is 18 + 3 + 21 = 42 tall on a 47 pitch; roomy 54px+ slots with 4px gap
        assertEquals(42, grid.rowH());
        assertEquals(47, grid.rowPitch());
        assertEquals(3, grid.cols());
        assertEquals(64, grid.slotW());
        assertEquals(68, grid.colPitch());
        assertEquals(200, grid.w());
        assertEquals(89, grid.h());

        GuidePageLayout.PlacedItemGrid plain = GuidePageLayout.layoutItemGridAt(
                new PageDoc.ItemGrid(slots, 0), 0, 0, 400, MEASURER, 1f);
        assertFalse(plain.labels());
        assertEquals(plain.cell(), plain.slotW());
        assertEquals(plain.pitch(), plain.colPitch());
        assertEquals(plain.cell(), plain.rowH());
        assertEquals(plain.pitch(), plain.rowPitch());
    }

    @Test
    void aHandTurnedEntityRestsThenTurnsOnFromItsAngle() {
        GuidePageLayout.EntitySpin spin = new GuidePageLayout.EntitySpin(90f, true, 0L);
        assertEquals(90f, spin.yawAt(10_000L, true), 0.001f, "while dragging the hand angle stands still");
        spin.dragging = false;
        spin.releasedAtMs = 10_000L;
        assertEquals(90f, spin.yawAt(12_000L, true), 0.001f, "inside the pause nothing moves");
        assertEquals(90f, spin.yawAt(13_000L, true), 0.001f, "the pause ends at exactly 3 seconds");
        assertEquals(105f, spin.yawAt(13_500L, true), 0.001f, "half a second after: 15 degrees on");
        assertEquals(120f, spin.yawAt(14_000L, true), 0.001f, "one second after: 30 degrees on");
        assertEquals(90f, spin.yawAt(60_000L, false), 0.001f,
                "a view written without rotate never turns on its own");
        spin.angle = 120f;
        spin.dragging = true;
        assertEquals(120f, spin.yawAt(60_000L, true), 0.001f, "a new drag starts from the hand angle");
        assertEquals(3000L, GuidePageLayout.ENTITY_RESUME_DELAY_MS);
        assertEquals(30f, GuidePageLayout.ENTITY_SPIN_DEG_PER_SEC, 0.001f);
    }

    @Test
    void aTooltipWithAnIconReservesRoomForItAndDrawsItOnlyOnce() {
        FtbText.Token tip = FtbText.Token.tooltip("alpha beta gamma delta", "hover",
                "test:textures/gui/icon.png");
        int iconSize = GuidePageLayout.tipIconSize(1f);
        assertEquals(9, iconSize);
        assertEquals(8, GuidePageLayout.tipIconSize(0.5f));
        assertEquals(18, GuidePageLayout.tipIconSize(2f));
        List<GuidePageLayout.Line> lines = GuidePageLayout.flow(
                List.of(tip), 0, 40, 1f, 0, 0, MEASURER);
        assertTrue(lines.size() >= 2, "the label wraps at 40px: " + lines);
        GuidePageLayout.Piece first = lines.get(0).pieces().get(0);
        assertTrue(first.tipIcon(), "the leading piece carries the icon: " + first);
        assertEquals(0, first.x());
        assertEquals(iconSize + GuidePageLayout.TIP_ICON_GAP + MEASURER.width(first.text(), 1f), first.w(),
                "the leading piece's width includes the icon and its gap");
        int iconPieces = 0;
        for (GuidePageLayout.Line line : lines) {
            for (int i = 0; i < line.pieces().size(); i++) {
                GuidePageLayout.Piece piece = line.pieces().get(i);
                if (piece.tipIcon()) {
                    iconPieces++;
                    assertTrue(line == lines.get(0) && i == 0, "only the first piece draws the icon: " + line);
                }
            }
        }
        assertEquals(1, iconPieces, "the icon is never drawn twice across wrapped lines");
        assertFalse(lines.get(1).pieces().get(0).tipIcon());
        List<GuidePageLayout.Line> plain = GuidePageLayout.flow(
                List.of(FtbText.Token.tooltip("alpha beta gamma delta", "hover")), 0, 40, 1f, 0, 0, MEASURER);
        assertFalse(plain.stream().flatMap(l -> l.pieces().stream()).anyMatch(GuidePageLayout.Piece::tipIcon));
    }

    @Test
    void aTooltipWithAnIconWidensItsTableCell() {
        PageDoc.Table plainTable = new PageDoc.Table(
                List.of(
                        List.of(FtbText.Token.tooltip("alpha", "hover")),
                        List.of(FtbText.Token.text("b".repeat(68)))),
                List.of(),
                List.of(PageDoc.Align.LEFT, PageDoc.Align.LEFT));
        PageDoc.Table iconTable = new PageDoc.Table(
                List.of(
                        List.of(FtbText.Token.tooltip("alpha", "hover", "test:textures/gui/icon.png")),
                        List.of(FtbText.Token.text("b".repeat(68)))),
                List.of(),
                List.of(PageDoc.Align.LEFT, PageDoc.Align.LEFT));
        List<Integer> plain = GuidePageLayout.tableColumnWidths(plainTable, 140, MEASURER, 1f);
        List<Integer> icon = GuidePageLayout.tableColumnWidths(iconTable, 140, MEASURER, 1f);
        assertEquals(plain.get(0) + GuidePageLayout.tipIconSize(1f) + GuidePageLayout.TIP_ICON_GAP,
                icon.get(0), "the table cell reserves the icon plus its gap");
    }

    @Test
    void inlineBadgeItemBadgeMarkAndUnderlineFlowCleanly() {
        List<PageDoc.Block> parsed = PageDoc.parse(FtbText.descriptionLines(
                "{badge:基本} {badge:重要 tone=accent} {item:minecraft:iron_ingot badge tone=accent} ==ハイライト== __下線__"));
        GuidePageLayout.Page page = GuidePageLayout.layout(800, 500, false, false, "Ch", "T", "", "Back",
                parsed, 0, List.of(), List.of(), MEASURER);
        GuidePageLayout.PlacedParagraph para = (GuidePageLayout.PlacedParagraph) page.blocks().get(0);
        List<GuidePageLayout.Piece> pieces = para.lines().stream().flatMap(l -> l.pieces().stream()).toList();

        GuidePageLayout.Piece neutralBadge = pieces.stream()
                .filter(p -> p.token().kind() == FtbText.Token.Kind.BADGE && "neutral".equals(p.token().badgeTone()))
                .findFirst().orElseThrow();
        assertEquals(MEASURER.width("基本", 1f) + 8, neutralBadge.w());

        GuidePageLayout.Piece itemBadge = pieces.stream()
                .filter(p -> p.token().kind() == FtbText.Token.Kind.ITEM && p.token().hasItemBadge())
                .findFirst().orElseThrow();
        assertFalse(itemBadge.icon(), "item badge is one unified chip piece");
        assertTrue(itemBadge.w() >= 21 + MEASURER.width("minecraft:iron_ingot", 1f));
        assertTrue(itemBadge.h() >= 12);

        assertTrue(pieces.stream().anyMatch(p -> p.token().kind() == FtbText.Token.Kind.MARK
                && "ハイライト".equals(p.text())));
        assertTrue(pieces.stream().anyMatch(p -> p.token().kind() == FtbText.Token.Kind.UNDERLINE
                && "下線".equals(p.text())));
    }

    @Test
    void cardBlockResolvesIconTitleTagAndNestedBlocksInBoxAndBarStyles() {
        List<PageDoc.Block> blocks = PageDoc.parse(FtbText.descriptionLines(
                ":::card icon=minecraft:iron_ingot tag=\"素材\" tone=accent style=box\n本文行\n:::\n"
                        + ":::card title=\"簡略\" style=bar\n箇条書き\n:::"));
        GuidePageLayout.Page page = GuidePageLayout.layout(800, 500, false, false, "Ch", "T", "", "Back",
                blocks, 0, List.of(), List.of(), MEASURER);
        assertEquals(2, page.blocks().size());
        GuidePageLayout.PlacedCard box = (GuidePageLayout.PlacedCard) page.blocks().get(0);
        assertEquals("box", box.style());
        assertEquals("minecraft:iron_ingot", box.title(), "omitted title falls back to live item name");
        assertNotNull(box.iconRect());
        assertNotNull(box.tagRect());
        assertTrue(box.headerRuleY() > box.y(), "box card with header and body places a header rule");
        assertEquals(1, box.blocks().size());
        assertTrue(box.tagRect().x() >= box.iconRect().right());

        GuidePageLayout.PlacedCard bar = (GuidePageLayout.PlacedCard) page.blocks().get(1);
        assertEquals("bar", bar.style());
        assertTrue(bar.headerRuleY() > bar.y(), "section/bar card draws a quiet hairline rule under its heading");
        assertTrue(bar.y() >= box.y() + box.h(), "cards stack without overlapping");
    }

}
