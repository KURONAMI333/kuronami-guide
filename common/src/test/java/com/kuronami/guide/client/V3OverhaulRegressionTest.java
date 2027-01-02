package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Regression tests covering all 6 pillars of the v3.0.0 Phase 1 overhaul. */
final class V3OverhaulRegressionTest {

    private static final GuidePageLayout.Measurer MEASURER = new GuidePageLayout.Measurer() {
        @Override
        public int lineHeight(float scale) {
            return Math.round(10 * scale);
        }

        @Override
        public int width(String text, float scale) {
            if (text == null || text.isEmpty()) {
                return 0;
            }
            int chars = 0;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '§' && i + 1 < text.length()) {
                    i++;
                    continue;
                }
                chars++;
            }
            return Math.round(chars * 6 * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            return GuidePageLayout.wrapLines(text, firstWidth, width, s -> width(s, scale));
        }

        @Override
        public String display(FtbText.Token token) {
            return token.text() == null || token.text().isBlank() ? token.target() : token.text();
        }

        @Override
        public int sceneHeight(String target, int width) {
            return 100;
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredWidth, int declaredHeight, int maxWidth) {
            return new GuidePageLayout.Size(Math.min(maxWidth, 120), 60);
        }

        @Override
        public GuidePageLayout.Size recipeSize(String target) {
            return new GuidePageLayout.Size(120, 60);
        }
    };

    // --- 1-1: Independent UI Scale ---

    @Test
    void guideUiScaleProtectsGuiScale4AndHonorsExplicitModes() {
        // Auto mode steps down guiScale=4 on 1080p to 3x, keeps guiScale=3 untouched
        assertEquals(3, GuideUiScale.effectiveScale(GuideUiScale.Mode.AUTO, 1920, 1080, 4));
        assertEquals(0.75f, GuideUiScale.ratio(GuideUiScale.Mode.AUTO, 1920, 1080, 4), 0.001f);
        assertEquals(3, GuideUiScale.effectiveScale(GuideUiScale.Mode.AUTO, 1920, 1080, 3));
        assertEquals(1.0f, GuideUiScale.ratio(GuideUiScale.Mode.AUTO, 1920, 1080, 3), 0.001f);
        // Logical extent expands 480 -> 640 under ratio 0.75
        assertEquals(640, GuideUiScale.logicalExtent(480, 0.75f));
        assertEquals(360, GuideUiScale.logicalExtent(270, 0.75f));
        // Explicit 3x clamps safely on 854x480 so logical viewport never drops under 427x240
        assertEquals(2, GuideUiScale.effectiveScale(GuideUiScale.Mode.X3, 854, 480, 2));
        // Mouse & scissor round-trip cleanly
        assertEquals(400.0, GuideUiScale.toLogicalMouse(300.0, 0.75f), 0.01);
        int[] sc = GuideUiScale.toMcScissor(100, 50, 300, 250, 0.75f);
        assertArrayEquals(new int[]{75, 37, 225, 188}, sc);
    }

    // --- 1-2: Catalog full brightness & node_labels default auto ---

    @Test
    void catalogNodesWithoutProgressConditionsStayFullBrightnessAndNodeLabelsDefaultAuto() {
        assertFalse(BookIndexLogic.hasProgressCondition(false, List.of("a/b"), k -> false));
        assertTrue(BookIndexLogic.hasProgressCondition(true, List.of(), k -> false));
        assertTrue(BookIndexLogic.hasProgressCondition(false, List.of("a/b"), Set.of("a/b")::contains));

        assertEquals(0, BookIndexLogic.softNodeMark(false, false, false),
                "catalog node with no progress gate gets full-brightness plain mark 0");
        assertEquals(-1, BookIndexLogic.softNodeMark(false, false, true),
                "unreached node with progress gate gets soft future mark -1");
        assertEquals(1, BookIndexLogic.softNodeMark(false, true, true));
        assertEquals(2, BookIndexLogic.softNodeMark(true, false, true));

        ClientModel.BookMeta defaultMeta = new ClientModel.BookMeta("test:b", "Book", null, null,
                "spread", "book_tree", null, null, null, null, null, null);
        assertEquals("auto", defaultMeta.nodeLabels());
        assertEquals("current", ClientModel.BookMeta.normalizeNodeLabels("current", "auto"));
        assertEquals("milestones", ClientModel.BookMeta.normalizeNodeLabels("milestones", "auto"));
        assertEquals("all", ClientModel.BookMeta.normalizeNodeLabels("all", "auto"));
    }

    // --- 1-3: Persistent RunningHeader on Page 3+ & Chapter section dividers ---

    @Test
    void spreadLayoutProvidesRunningHeaderOnPage3EvenWithoutQuests() {
        List<PageDoc.Block> blocks = List.of(
                new PageDoc.Paragraph(List.of(FtbText.Token.text("word ".repeat(180).trim())), false)
        );
        SpreadPageLayout.Input in = new SpreadPageLayout.Input("Foundations", "Smelting", null,
                true, false, false, true, false, false, 0, 0, blocks, null, null,
                List.of(), List.of(), 1f);
        SpreadPageLayout.Document doc = SpreadPageLayout.layout(BookAppearance.Metrics.DEFAULT, MEASURER, 800, 600, in);
        assertTrue(doc.spreads().size() >= 2, "must span at least 2 spreads");
        assertNull(doc.spreads().get(0).left().runningHeader(), "page 1 uses full header, not running header");
        SpreadPageLayout.RunningHeader rh = doc.spreads().get(1).left().runningHeader();
        assertNotNull(rh, "page 3+ left page always carries a persistent running header");
        assertNotNull(rh.back());
        assertNotNull(rh.crumb());
        assertNotNull(rh.search());
        assertTrue(rh.dividerY() > rh.back().y());
    }

    @Test
    void leftChapterRibbonsInsertSectionBreakGapsAndDividers() {
        boolean[] breaks = {false, false, true, false};
        BookTreeLayout.RibbonBar bar = BookTreeLayout.leftChapterRibbons(100, 20, 260, 4, 0, 0, breaks);
        assertEquals(4, bar.ribbons().size());
        assertEquals(1, bar.dividerYs().size());
        int normalStep = bar.ribbons().get(1).y() - bar.ribbons().get(0).y();
        int sectionStep = bar.ribbons().get(2).y() - bar.ribbons().get(1).y();
        assertEquals(normalStep + BookTreeLayout.RIBBON_SECTION_EXTRA, sectionStep);
    }

    // --- 1-4: CJK Kinsoku & ItemGrid auto / non-orphan labels ---

    @Test
    void cjkKinsokuForbidsSmallKanaPunctuationAndIsolatedSymbols() {
        // 5 chars * 6px = 30px line width; 6th char is small kana 'っ' -> must pull previous char down
        List<String> smallKana = GuidePageLayout.wrapLines("あいうえおっかき", 30, 30, s -> s.length() * 6);
        assertFalse(smallKana.get(1).startsWith("っ"), "small kana must not start a line: " + smallKana);

        // Opening bracket '「' must not end a line
        List<String> openBracket = GuidePageLayout.wrapLines("あいうえ「かきく", 30, 30, s -> s.length() * 6);
        assertFalse(openBracket.get(0).endsWith("「"), "opening bracket must not end a line: " + openBracket);

        // Isolated '+' must not sit at start of next line or end of first line
        List<String> plusLine = GuidePageLayout.wrapLines("あいうえお+鉄", 30, 30, s -> s.length() * 6);
        assertFalse(plusLine.get(1).startsWith("+"), "isolated '+' must not start line 2: " + plusLine);
        assertFalse(plusLine.get(0).endsWith("+"), "isolated '+' must not end line 1: " + plusLine);

        // Inline badge followed by Japanese particle 'を' stays together when near right edge
        List<FtbText.Token> tokens = List.of(
                FtbText.Token.text("あいうえおかき"),
                FtbText.Token.badge("重要", "accent"),
                FtbText.Token.text("を確認")
        );
        // width = 66px: "あいうえおかき"(42) + badge("重要": 12+8=20) = 62 <= 66, but + "を"(6) = 68 > 66 -> badge moves to line 2
        List<GuidePageLayout.Line> flowed = GuidePageLayout.flow(tokens, 0, 66, 1f, 0, 4, MEASURER);
        assertTrue(flowed.size() >= 2);
        String line2First = flowed.get(1).pieces().get(0).text();
        assertEquals("重要", line2First, "badge moves to line 2 with its following particle instead of stranding 'を'");
    }

    @Test
    void itemGridAutoLabelsAndNonOrphanTwoLineWrap() {
        List<PageDoc.Block> parsed = PageDoc.parse(FtbText.descriptionLines(
                "{item_grid:minecraft:iron_ingot,minecraft:gold_ingot labels=auto}"));
        PageDoc.ItemGrid grid = (PageDoc.ItemGrid) parsed.get(0);
        assertTrue(grid.isAutoLabels());

        GuidePageLayout.PlacedItemGrid wide = GuidePageLayout.layoutItemGridAt(grid, 0, 0, 160, MEASURER, 1f);
        assertTrue(wide.labels(), "roomy column keeps auto labels enabled");
        assertTrue(wide.slotW() >= 54);

        GuidePageLayout.PlacedItemGrid cramped = GuidePageLayout.layoutItemGridAt(grid, 0, 0, 96, MEASURER, 1f);
        assertFalse(cramped.labels(), "cramped column automatically switches auto labels to icon+tooltip");

        // 5-char Japanese word at 24px width (4 chars/line) would leave 1-char 'ト' on line 2 -> balanced to 3 + 2
        List<String> balanced = GuidePageLayout.itemGridLabelLines("鉄インゴト", 24, s -> s.length() * 6);
        assertEquals(2, balanced.size());
        assertTrue(balanced.get(1).codePointCount(0, balanced.get(1).length()) >= 2,
                "line 2 must not be a single orphan char: " + balanced);
    }

    // --- 1-5: Book typography cards & explicit spread layout controls ---

    @Test
    void cardTypographyAvoidsLeftStripeOnNormalCardsAndPreventsEnglishTitleShatter() {
        assertEquals("section", PageDoc.normalizeCardStyle(null), "default :::card style is clean book section");
        assertEquals("section", PageDoc.normalizeCardStyle(""), "blank :::card style defaults to section");
        assertEquals("box", PageDoc.normalizeCardStyle("box"), "explicit box style remains supported");
        assertEquals("frame", PageDoc.normalizeCardStyle("frame"));
        assertFalse(PageDoc.isCardFramed(null), "default section style draws no heavy box frame");
        assertFalse(PageDoc.hasCardLeftStripe("box", "default"));
        assertFalse(PageDoc.hasCardLeftStripe("frame", "accent"));
        assertFalse(PageDoc.hasCardLeftStripe("section", "default"));
        assertTrue(PageDoc.hasCardLeftStripe("box", "warn"));
        assertTrue(PageDoc.hasCardLeftStripe("callout", "default"));

        // Quiet typographic tag colour maintains WCAG readability without a pill box
        int paperTag = GuideDecorStyle.cardTagColor("default", 0xFFF3EAD8, 0xFF6B5D4D, 0xFF28558F, 0xFFB83E26);
        assertTrue(TextContrast.contrast(paperTag, 0xFFF3EAD8) >= 4.5, "paper tag ink must be >= 4.5:1");
        int darkTag = GuideDecorStyle.cardTagColor("default", 0xFF292320, 0xFFC0B4A8, 0xFFFFBA73, 0xFFFFA440);
        assertTrue(TextContrast.contrast(darkTag, 0xFF292320) >= 4.5, "dark tag ink must be >= 4.5:1");

        // Narrow 150px page with long English title + tag: tag moves cleanly below title so title uses full width
        PageDoc.Card card = new PageDoc.Card("minecraft:iron_ingot",
                "High-Temperature Blast Furnace", "Tier 2", "default", "frame",
                List.of(new PageDoc.Paragraph(List.of(FtbText.Token.text("Body copy.")), false)));
        GuidePageLayout.PlacedCard placed = GuidePageLayout.layoutCard(card, 0, 0, 150, MEASURER, 1f);
        assertNotNull(placed.tagRect());
        assertEquals(MEASURER.width("Tier 2", 1f), placed.tagRect().w(),
                "typographic tag has no SaaS pill box padding");
        int titleBottom = placed.titleLines().get(placed.titleLines().size() - 1).y()
                + placed.titleLines().get(placed.titleLines().size() - 1).h();
        assertTrue(placed.tagRect().y() >= titleBottom,
                "tag must drop beneath long English title on narrow page instead of crushing title width");
        assertTrue(placed.titleLines().size() <= 2,
                "title must not shatter into 3+ vertical lines: " + placed.titleLines().size());
    }

    @Test
    void explicitPageBreakAndSpreadSplitPlaceContentOnTargetedPages() {
        List<PageDoc.Block> breakBlocks = PageDoc.parse(FtbText.descriptionLines(
                "First page line\n{page_break}\nSecond page line"));
        assertEquals(3, breakBlocks.size());
        assertTrue(breakBlocks.get(1) instanceof PageDoc.PageBreak);
        SpreadPageLayout.Input breakIn = new SpreadPageLayout.Input("Ch", "Title", null,
                false, false, false, false, false, false, 0, 0, breakBlocks, null, null,
                List.of(), List.of(), 1f);
        SpreadPageLayout.Document breakDoc = SpreadPageLayout.layout(
                BookAppearance.Metrics.DEFAULT, MEASURER, 800, 600, breakIn);
        assertEquals(1, breakDoc.spreads().get(0).left().blocks().size());
        assertEquals(1, breakDoc.spreads().get(0).right().blocks().size());

        List<PageDoc.Block> spreadBlocks = PageDoc.parse(FtbText.descriptionLines(
                "Intro line\n:::spread\n:::left\nLeft side text\n:::right\nRight side text\n:::"));
        assertTrue(spreadBlocks.get(1) instanceof PageDoc.SpreadSplit);
        SpreadPageLayout.Input spreadIn = new SpreadPageLayout.Input("Ch", "Title", null,
                false, false, false, false, false, false, 0, 0, spreadBlocks, null, null,
                List.of(), List.of(), 1f);
        SpreadPageLayout.Document spreadDoc = SpreadPageLayout.layout(
                BookAppearance.Metrics.DEFAULT, MEASURER, 800, 600, spreadIn);
        assertTrue(spreadDoc.spreads().size() >= 2, "spread after non-empty page 1 starts on spread 2");
        assertFalse(spreadDoc.spreads().get(1).left().blocks().isEmpty(), "left blocks land on spread 2 left");
        assertFalse(spreadDoc.spreads().get(1).right().blocks().isEmpty(), "right blocks land on spread 2 right");
    }

    // --- 1-6: RecipePanelStyle theme defaults & InventoryButton title helper ---

    @Test
    void recipePanelStyleFollowsPaperThemeAndExplicitColorOverrides() {
        ClientModel.BookMeta paperBook = new ClientModel.BookMeta("test:paper", "Field Manual", "paper", null,
                "spread", "book_tree", null, null, null, null, null, null);
        int[] paperColors = RecipePanelStyle.resolveColors(paperBook, null,
                RecipePanelStyle.DEFAULT_PANEL, RecipePanelStyle.DEFAULT_EDGE);
        assertEquals(0xFFEDE3CD, paperColors[0], "paper book must get parchment panel instead of black slate");
        assertEquals(0x403A2E22, paperColors[1]);

        int[] explicit = RecipePanelStyle.resolveColors(paperBook,
                new RecipePanelStyle.PanelOverride(null, 0xFF112233, 0xFF445566),
                RecipePanelStyle.DEFAULT_PANEL, RecipePanelStyle.DEFAULT_EDGE);
        assertEquals(0xFF112233, explicit[0]);
        assertEquals(0xFF445566, explicit[1]);
    }
}
