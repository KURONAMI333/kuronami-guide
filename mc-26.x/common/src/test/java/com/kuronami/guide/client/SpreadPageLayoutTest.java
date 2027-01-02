package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The spread division: blocks flow left page, right page, next spread; text splits, headings never strand. */
class SpreadPageLayoutTest {

    private static final int CHAR = 6;

    /** The same fake the one-column tests use: 6px a character, 10px a line at 1x. */
    private static class Fake implements GuidePageLayout.Measurer {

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

    /** A wide recipe and a wide picture, so the shrinking to the page width can be seen. */
    private static final class Wide extends Fake {
        @Override
        public GuidePageLayout.Size recipeSize(String target) {
            return "wide".equals(target) ? new GuidePageLayout.Size(400, 100) : super.recipeSize(target);
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredWidth, int declaredHeight, int maxWidth) {
            return "wide.png".equals(target) ? new GuidePageLayout.Size(296, 120)
                    : super.imageSize(target, declaredWidth, declaredHeight, maxWidth);
        }
    }

    private static final Fake MEASURER = new Fake();
    private static final Wide WIDE = new Wide();
    private static final int SCREEN_W = 800;
    private static final int SCREEN_H = 600;

    /** A paragraph of exactly {@code lines} wrapped lines: 24 characters a line at the default sheet's width. */
    private static PageDoc.Paragraph lines(int lines) {
        return new PageDoc.Paragraph(List.of(FtbText.Token.text("a".repeat(lines * 24))), false);
    }

    private static SpreadPageLayout.Input input(List<PageDoc.Block> blocks) {
        return new SpreadPageLayout.Input("Chapter", "Title", null, false, false, false, false, false,
                false, 0, 0, blocks, null, null, List.of(), List.of(), 1f);
    }

    private static SpreadPageLayout.Input input(List<PageDoc.Block> blocks, boolean hasQuest, int stripH,
                                                int miniStripH, List<GuidePageLayout.Related> next) {
        return new SpreadPageLayout.Input("Chapter", "Title", null, false, false, false, false, false,
                hasQuest, stripH, miniStripH, blocks, null, null, next, List.of(), 1f);
    }

    private static SpreadPageLayout.Document layout(GuidePageLayout.Measurer measurer,
                                                    SpreadPageLayout.Input input) {
        return SpreadPageLayout.layout(BookAppearance.Metrics.DEFAULT, measurer, SCREEN_W, SCREEN_H, input);
    }

    private static List<SpreadPageLayout.PageSide> pages(SpreadPageLayout.Document doc) {
        List<SpreadPageLayout.PageSide> all = new ArrayList<>();
        for (SpreadPageLayout.Spread spread : doc.spreads()) {
            all.add(spread.left());
            all.add(spread.right());
        }
        return all;
    }

    /** The number of lines of the {@code index}-th block of a page, when it is a paragraph. */
    private static int paragraphLines(SpreadPageLayout.PageSide page, int index) {
        return ((GuidePageLayout.PlacedParagraph) page.blocks().get(index)).lines().size();
    }

    @Test
    void shortTextFitsTheFirstSpread() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(lines(2))));

        assertEquals(1, doc.spreads().size());
        assertEquals(2, doc.totalPages());
        SpreadPageLayout.PageSide left = doc.spreads().get(0).left();
        SpreadPageLayout.PageSide right = doc.spreads().get(0).right();
        assertNotNull(left.header());
        assertNull(right.header());
        assertEquals(1, left.blocks().size());
        assertEquals(2, paragraphLines(left, 0));
        assertTrue(right.blocks().isEmpty());
    }

    @Test
    void aLongParagraphSplitsAcrossPagesAndSpreads() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(lines(20))));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertEquals(2, doc.spreads().size());
        assertEquals(4, doc.totalPages());
        assertEquals(8, paragraphLines(all.get(0), 0));
        assertEquals(11, paragraphLines(all.get(1), 0));
        assertEquals(1, paragraphLines(all.get(2), 0));
        assertTrue(all.get(3).blocks().isEmpty());
        for (int i = 0; i < all.size(); i++) {
            assertEquals(i + 1, all.get(i).pageNumber());
            for (GuidePageLayout.Placed placed : all.get(i).blocks()) {
                assertTrue(placed.y() + placed.h() <= all.get(i).footerRect().y(),
                        "the body of page " + (i + 1) + " reaches into its footer");
            }
        }
    }

    @Test
    void aHeadingIsNeverStrandedAtTheFootOfItsPage() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(
                lines(6),
                new PageDoc.Heading(2, List.of(FtbText.Token.text("Next part"))),
                lines(3))));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertEquals(1, all.get(0).blocks().size());
        assertTrue(all.get(0).blocks().get(0) instanceof GuidePageLayout.PlacedParagraph);
        assertTrue(all.get(1).blocks().get(0) instanceof GuidePageLayout.PlacedHeading);
    }

    @Test
    void anImageMovesWholeToTheNextPage() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(
                lines(3), new PageDoc.Image("test:textures/gui/pic.png", 0, 0))));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertEquals(1, all.get(0).blocks().size());
        GuidePageLayout.PlacedImage image = (GuidePageLayout.PlacedImage) all.get(1).blocks().get(0);
        assertEquals(100, image.h());
        assertEquals(all.get(1).contentRect().y(), image.y());
    }

    @Test
    void aWideRecipeAndPictureShrinkIntoThePage() {
        SpreadPageLayout.Document recipes = layout(WIDE, input(List.of(new PageDoc.RecipeRow("wide"))));
        GuidePageLayout.PlacedRecipeEmbed embed =
                (GuidePageLayout.PlacedRecipeEmbed) recipes.spreads().get(0).left().blocks().get(0);
        assertEquals(0.37f, embed.scale(), 0.001f);
        assertEquals(37, embed.h());
        assertEquals(recipes.spreads().get(0).left().contentRect().x(), embed.embedX());

        SpreadPageLayout.Document pictures = layout(WIDE, input(List.of(new PageDoc.Image("wide.png", 0, 0))));
        GuidePageLayout.PlacedImage image =
                (GuidePageLayout.PlacedImage) pictures.spreads().get(0).left().blocks().get(0);
        assertEquals(148, image.imageW());
        assertEquals(60, image.imageH());
        assertEquals(pictures.spreads().get(0).left().contentRect().x(), image.imageX());
    }

    @Test
    void theSecondSpreadCarriesTheMiniBandOnlyForAQuestBook() {
        SpreadPageLayout.Document quested = layout(MEASURER, input(List.of(lines(25)), true, 0, 14, List.of()));
        SpreadPageLayout.PageSide secondLeft = quested.spreads().get(1).left();

        assertNull(quested.spreads().get(0).left().miniBand());
        assertNull(quested.spreads().get(0).right().miniBand());
        assertNotNull(secondLeft.miniBand());
        assertEquals(14, secondLeft.miniBand().rect().h());
        assertEquals("Title", secondLeft.miniBand().title());
        assertTrue(secondLeft.blocks().get(0).y() >= secondLeft.miniBand().rect().y() + 14);

        SpreadPageLayout.Document plain = layout(MEASURER, input(List.of(lines(25)), false, 0, 14, List.of()));
        assertNull(plain.spreads().get(1).left().miniBand());
    }

    @Test
    void theQuestStripSitsUnderTheHeaderOnTheFirstPageOnly() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(lines(2)), true, 20, 14, List.of()));
        SpreadPageLayout.PageSide left = doc.spreads().get(0).left();

        assertNotNull(left.stripRect());
        assertEquals(20, left.stripRect().h());
        assertTrue(left.blocks().get(0).y() >= left.stripRect().y() + 20);
        assertNull(doc.spreads().get(0).right().stripRect());
    }

    @Test
    void anEmptyBodyStillReturnsOneSpread() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of()));

        assertEquals(1, doc.spreads().size());
        assertEquals(2, doc.totalPages());
        assertNotNull(doc.spreads().get(0).left().header());
        assertTrue(doc.spreads().get(0).right().blocks().isEmpty());
    }

    @Test
    void relatedItemsFollowTheLastPageOfText() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(lines(6)), false, 0, 0,
                List.of(new GuidePageLayout.Related("test:next", "Next"))));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertNull(all.get(0).related());
        assertNotNull(all.get(1).related());
        assertEquals(1, all.get(1).related().next().size());
        assertEquals("test:next", all.get(1).related().next().get(0).key());
    }

    @Test
    void manyRelatedItemsFlowOntoFurtherSpreads() {
        List<GuidePageLayout.Related> next = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            next.add(new GuidePageLayout.Related("test:n" + i, "Item " + i));
        }
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(lines(6)), false, 0, 0, next));

        List<String> keys = new ArrayList<>();
        for (SpreadPageLayout.PageSide page : pages(doc)) {
            if (page.related() == null) {
                continue;
            }
            for (GuidePageLayout.Pill pill : page.related().next()) {
                keys.add(pill.key());
                assertTrue(pill.y() + pill.h() <= page.footerRect().y(),
                        "pill " + pill.key() + " reaches into its footer");
            }
        }
        assertEquals(25, keys.size());
        for (int i = 0; i < 25; i++) {
            assertEquals("test:n" + i, keys.get(i));
        }
        assertTrue(doc.spreads().size() >= 2, "25 pills should not fit one spread");
    }

    @Test
    void theRelatedSectionSitsCloseUnderTheText() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(lines(6)), false, 0, 0,
                List.of(new GuidePageLayout.Related("test:next", "Next"))));
        SpreadPageLayout.PageSide page = pages(doc).get(1);

        assertNotNull(page.related());
        GuidePageLayout.Pill pill = page.related().next().get(0);
        assertEquals(20, pill.y() - page.related().rect().y(),
                "the first pill row starts 20px under the divider");
        assertEquals(pill.y() + pill.h(), page.related().rect().y() + page.related().rect().h(),
                "the block ends at its last pill row");
    }

    @Test
    void relatedPillRowsSitThreePixelsApart() {
        List<GuidePageLayout.Related> next = List.of(
                new GuidePageLayout.Related("test:a", "A".repeat(200)),
                new GuidePageLayout.Related("test:b", "B".repeat(200)));
        SpreadPageLayout.Input in = new SpreadPageLayout.Input("Chapter", "Title", null, false, false,
                false, false, false, false, 0, 0, List.of(lines(1)), null, null, next, List.of(), 1f);
        SpreadPageLayout.PageSide page = pages(layout(MEASURER, in)).get(0);

        assertNotNull(page.related());
        assertEquals(2, page.related().next().size());
        GuidePageLayout.Pill first = page.related().next().get(0);
        GuidePageLayout.Pill second = page.related().next().get(1);
        assertEquals(20, first.y() - page.related().rect().y());
        assertEquals(first.y() + first.h() + 3, second.y(), "pill rows sit 3px apart");
    }

    @Test
    void theRequiresSectionSitsSixteenPixelsUnderTheNextOne() {
        SpreadPageLayout.Input in = new SpreadPageLayout.Input("Chapter", "Title", null, false, false,
                false, false, false, false, 0, 0, List.of(lines(1)), null, null,
                List.of(new GuidePageLayout.Related("test:next", "Next")),
                List.of(new GuidePageLayout.Related("test:req", "R")), 1f);
        SpreadPageLayout.PageSide page = pages(layout(MEASURER, in)).get(0);

        assertNotNull(page.related());
        GuidePageLayout.Pill next = page.related().next().get(0);
        GuidePageLayout.Pill req = page.related().requires().get(0);
        assertEquals(next.y() + next.h() + 16, req.y(), "requires sits 16px under the next section");
    }

    @Test
    void headerButtonsSitOnATightPitch() {
        SpreadPageLayout.Input input = new SpreadPageLayout.Input("Chapter", "Title", null,
                false, false, false, true, true, false, 0, 0, List.of(), null, null,
                List.of(), List.of(), 1f);
        SpreadPageLayout.Header header = layout(MEASURER, input).spreads().get(0).left().header();

        // Unified nav: left back + right [search, viewToggle(tree), settings] on tight 18px pitch
        assertNotNull(header.back());
        assertNotNull(header.search());
        assertNotNull(header.tree());
        assertNotNull(header.settings());
        assertNull(header.index(), "tree and index collapse to a single view-toggle slot");
        assertEquals(16, header.search().w());
        assertEquals(16, header.tree().w());
        assertEquals(2, header.tree().x() - (header.search().x() + header.search().w()));
        assertEquals(2, header.settings().x() - (header.tree().x() + header.tree().w()));
    }

    @Test
    void aNarrowPageDropsTheLowestPriorityHeaderButtonsFirst() {
        BookAppearance.Metrics narrow = new BookAppearance.Metrics(240, 200, 240, 200,
                new GuidePageLayout.Rect(0, 0, 120, 200), new GuidePageLayout.Rect(120, 0, 120, 200),
                14, 14, 10, 10, 0, 0, 0, null, null, null, null);
        SpreadPageLayout.Input input = new SpreadPageLayout.Input("Chapter", "Title", null,
                true, true, true, true, true, false, 0, 0, List.of(lines(1)), null, null,
                List.of(), List.of(), 1f);
        SpreadPageLayout.Document doc = SpreadPageLayout.layout(narrow, MEASURER, SCREEN_W, SCREEN_H, input);
        SpreadPageLayout.PageSide left = doc.spreads().get(0).left();
        SpreadPageLayout.Header header = left.header();
        assertNotNull(header.back(), "back never drops");
        assertNull(header.recipe(), "cluttered viewer icons are removed from spread header");
        assertNull(header.uses());
        assertNull(header.ponder());
        List<GuidePageLayout.Rect> util = new ArrayList<>();
        util.add(header.back());
        if (header.breadcrumb().w() > 0) {
            util.add(header.breadcrumb());
        }
        for (GuidePageLayout.Rect rect : new GuidePageLayout.Rect[] {header.search(),
                header.tree(), header.index(), header.library(), header.settings()}) {
            if (rect != null) {
                util.add(rect);
            }
        }
        for (GuidePageLayout.Rect rect : util) {
            assertTrue(rect.x() >= left.contentRect().x(),
                    "a header rect starts left of the column: " + rect + " contentX " + left.contentRect().x());
            assertTrue(rect.right() <= left.contentRect().right(),
                    "a header rect ends right of the column: " + rect);
        }
        for (int i = 0; i < util.size(); i++) {
            for (int j = i + 1; j < util.size(); j++) {
                GuidePageLayout.Rect a = util.get(i);
                GuidePageLayout.Rect b = util.get(j);
                boolean overlap = a.x() < b.right() && b.x() < a.right()
                        && a.y() < b.bottom() && b.y() < a.bottom();
                assertTrue(!overlap, "header rects overlap on a narrow page: " + a + " / " + b);
            }
        }
    }

    @Test
    void aCalloutThatMissesThePageFootMovesWholeToTheNextPage() {
        // five paragraph lines leave room for only the first of the callout's three lines on the first page;
        // the box must not be torn in two there, it goes whole onto the facing page
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(
                lines(5),
                new PageDoc.Callout(false, List.of(List.of(FtbText.Token.text("a".repeat(66))))))));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertEquals(1, all.get(0).blocks().size());
        assertTrue(all.get(0).blocks().get(0) instanceof GuidePageLayout.PlacedParagraph);
        assertEquals(1, all.get(1).blocks().size());
        GuidePageLayout.PlacedCallout callout =
                (GuidePageLayout.PlacedCallout) all.get(1).blocks().get(0);
        assertEquals(3, callout.lines().size());
        assertEquals(all.get(1).contentRect().y(), callout.y());
        long boxes = all.stream()
                .flatMap(page -> page.blocks().stream())
                .filter(block -> block instanceof GuidePageLayout.PlacedCallout)
                .count();
        assertEquals(1, boxes);
    }

    @Test
    void aShortParagraphThatMissesThePageFootMovesWholeToTheNextPage() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(lines(6), lines(3))));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertEquals(1, all.get(0).blocks().size());
        assertTrue(all.get(0).blocks().get(0) instanceof GuidePageLayout.PlacedParagraph);
        assertEquals(1, all.get(1).blocks().size());
        GuidePageLayout.PlacedParagraph moved =
                (GuidePageLayout.PlacedParagraph) all.get(1).blocks().get(0);
        assertEquals(3, moved.lines().size());
        assertEquals(all.get(1).contentRect().y(), moved.y());
    }

    @Test
    void aShortBulletThatMissesThePageFootMovesWholeToTheNextPage() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(
                lines(6),
                new PageDoc.Bullet(List.of(FtbText.Token.text("a".repeat(48)))))));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertEquals(1, all.get(0).blocks().size());
        assertEquals(1, all.get(1).blocks().size());
        GuidePageLayout.PlacedBullet bullet =
                (GuidePageLayout.PlacedBullet) all.get(1).blocks().get(0);
        assertEquals(all.get(1).contentRect().y(), bullet.y());
        assertTrue(bullet.lines().size() >= 2 && bullet.lines().size() <= 4);
    }

    @Test
    void theEnlargedBookFitsFarMoreOnOneSpread() {
        BookAppearance.Metrics big = BookAppearance.responsive(854, 480,
                BookAppearance.Metrics.DEFAULT, false);
        assertEquals(680, big.bookW());
        assertEquals(436, big.bookH());

        SpreadPageLayout.Document small = layout(MEASURER, input(List.of(lines(20))));
        SpreadPageLayout.Document doc = SpreadPageLayout.layout(big, MEASURER, 854, 480,
                input(List.of(lines(20))));

        assertTrue(doc.spreads().get(0).left().contentRect().w()
                > small.spreads().get(0).left().contentRect().w());
        assertEquals(1, doc.spreads().size());
        assertEquals(2, doc.totalPages());
        assertTrue(doc.spreads().size() < small.spreads().size());
        for (SpreadPageLayout.PageSide page : pages(doc)) {
            for (GuidePageLayout.Placed placed : page.blocks()) {
                assertTrue(placed.y() + placed.h() <= page.footerRect().y(),
                        "the body of an enlarged page reaches into its footer");
            }
        }
    }

    @Test
    void chromeSwitchesDropHeaderPiecesButKeepTheIndex() {
        java.util.function.Function<BookShell.ChromeSpec, SpreadPageLayout.Input> make = chrome ->
                new SpreadPageLayout.Input("Chapter", "Title", null, true, true, true, true, true,
                        false, 0, 0, List.of(lines(2)), null, null, List.of(), List.of(), 1f, chrome);
        SpreadPageLayout.Header on = layout(MEASURER, make.apply(BookShell.ChromeSpec.EMPTY))
                .spreads().get(0).left().header();
        assertNull(on.recipe());
        assertNull(on.uses());
        assertNull(on.ponder());
        assertNotNull(on.search());
        assertNotNull(on.tree());
        assertNotNull(on.settings());
        assertTrue(on.breadcrumb().w() > 0);

        BookShell.ChromeSpec allOff = new BookShell.ChromeSpec(null, null, null, null, null, null, null, null,
                false, false, false, false);
        SpreadPageLayout.Header off = layout(MEASURER, make.apply(allOff)).spreads().get(0).left().header();
        assertNull(off.tree());
        assertNull(off.settings());
        assertNotNull(off.index(), "when tree is off, index takes the single view-toggle slot");
        assertEquals(0, off.breadcrumb().w(), "breadcrumb off leaves no crumb width");
        assertEquals(on.back().x(), off.back().x(), "back stays anchored at the left edge");
    }

    @Test
    void aBulletCrossingPagesKeepsItsDotOnTheFirstChunkOnly() {
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(
                new PageDoc.Bullet(List.of(FtbText.Token.text("a".repeat(24 * 30)))))));
        int seen = 0;
        for (SpreadPageLayout.PageSide page : pages(doc)) {
            for (int i = 0; i < page.blocks().size(); i++) {
                GuidePageLayout.Placed placed = page.blocks().get(i);
                if (seen == 0) {
                    assertTrue(placed instanceof GuidePageLayout.PlacedBullet,
                            "the first chunk must carry the bullet: " + placed);
                } else {
                    assertTrue(placed instanceof GuidePageLayout.PlacedParagraph,
                            "a continued chunk must not draw a second dot: " + placed);
                    assertEquals(page.contentRect().x() + 10, placed.x(),
                            "the continuation keeps the bullet's text indent");
                }
                seen++;
            }
        }
        assertTrue(seen >= 2, "the bullet should have crossed a page boundary");
    }

    @Test
    void anItemBulletKeepsItsDotAtTheTextIndent() {
        List<PageDoc.Block> blocks = PageDoc.parse(FtbText.descriptionLines(
                "- {item:minecraft:iron_ingot} text"));
        assertEquals(1, blocks.size());
        assertTrue(blocks.get(0) instanceof PageDoc.Bullet);
        SpreadPageLayout.PageSide left = layout(MEASURER, input(blocks)).spreads().get(0).left();
        GuidePageLayout.PlacedBullet bullet = (GuidePageLayout.PlacedBullet) left.blocks().get(0);
        assertEquals(left.contentRect().x() + 10, bullet.x());
        assertEquals(left.contentRect().x() + 3, bullet.dotX());
        assertEquals(bullet.y() + 4, bullet.dotY());
    }

    @Test
    void noTreeButtonGivesTheBreadcrumbItsRoom() {
        String chapter = "C".repeat(120);
        SpreadPageLayout.Input withTree = new SpreadPageLayout.Input(chapter, "Title", null,
                false, false, false, true, false, false, 0, 0, List.of(), null, null,
                List.of(), List.of(), 1f);
        SpreadPageLayout.Input withoutTree = new SpreadPageLayout.Input(chapter, "Title", null,
                false, false, false, false, false, false, 0, 0, List.of(), null, null,
                List.of(), List.of(), 1f);
        int narrow = layout(MEASURER, withTree).spreads().get(0).left().header().breadcrumb().w();
        int wide = layout(MEASURER, withoutTree).spreads().get(0).left().header().breadcrumb().w();
        assertEquals(narrow + 18, wide, "dropping the tree button hands its 16px and gap to the crumb");
    }

    @Test
    void theBreadcrumbStopsFourPixelsBeforeTheButtons() {
        String chapter = "C".repeat(120);
        SpreadPageLayout.Input input = new SpreadPageLayout.Input(chapter, "Title", null,
                false, false, false, true, true, false, 0, 0, List.of(), null, null,
                List.of(), List.of(), 1f);
        SpreadPageLayout.Header header = layout(MEASURER, input).spreads().get(0).left().header();

        int buttonsStart = Integer.MAX_VALUE;
        for (GuidePageLayout.Rect rect : new GuidePageLayout.Rect[] {header.search(),
                header.tree(), header.index(), header.library(), header.settings()}) {
            if (rect != null) {
                buttonsStart = Math.min(buttonsStart, rect.x());
            }
        }
        assertEquals(header.back().right() + 4, header.breadcrumb().x(),
                "the crumb starts 4px after the left-anchored back button");
        assertEquals(buttonsStart - 4, header.breadcrumb().x() + header.breadcrumb().w(),
                "the crumb room ends 4px before the first right-side button");
    }

    @Test
    void defaultSpreadTitleIsLargerThanBodyAndBalancedBetweenUtilityBarAndDivider() {
        SpreadPageLayout.Input input = new SpreadPageLayout.Input("Chapter", "Steam Mill", null,
                true, true, false, false, true, false, 0, 0, List.of(lines(2)), null, null,
                List.of(), List.of(), 1f);
        SpreadPageLayout.PageSide left = layout(MEASURER, input).spreads().get(0).left();
        SpreadPageLayout.Header header = left.header();

        assertEquals(1.25f, header.titleScale(), 0.001f, "default spread page title stands out over body text");
        int utilBottom = header.back().y() + header.back().h();
        assertTrue(header.heroIcon().y() > utilBottom, "hero icon keeps breathing room below the utility bar");
        int gapAbove = header.heroIcon().y() - utilBottom;
        int gapBelow = header.dividerY() - (header.heroIcon().y() + header.heroIcon().h());
        assertTrue(Math.abs(gapAbove - gapBelow) <= 2,
                "hero band sits evenly between the utility bar and divider: above=" + gapAbove + " below=" + gapBelow);
        assertEquals(header.heroIcon().y() + (header.heroIcon().h() - header.titleH() + 1) / 2, header.titleY());
    }

    @Test
    void theEnlargedScissorGrowsAroundTheCentre() {
        assertArrayEquals(new int[] {300, 200, 500, 400},
                SpreadPageLayout.scaledScissor(800, 600, 1f, 300, 200, 500, 400));
        assertArrayEquals(new int[] {275, 175, 525, 425},
                SpreadPageLayout.scaledScissor(800, 600, 1.25f, 300, 200, 500, 400));
    }

    @Test
    void aScaledItemGridKeepsWholeRowsAcrossPages() {
        List<PageDoc.ItemSlot> slots = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            slots.add(new PageDoc.ItemSlot("minecraft:stone", 1));
        }
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(new PageDoc.ItemGrid(slots, 0, 2.0f))));
        assertTrue(doc.spreads().size() > 1, "a 38px pitch needs more than one page");
        int total = 0;
        for (SpreadPageLayout.PageSide side : pages(doc)) {
            for (GuidePageLayout.Placed placed : side.blocks()) {
                if (placed instanceof GuidePageLayout.PlacedItemGrid grid) {
                    assertEquals(34, grid.cell());
                    assertEquals(38, grid.pitch());
                    assertTrue(grid.y() + grid.h() <= side.footerRect().y(),
                            "a grid chunk reaches into the footer: " + grid);
                    total += grid.items().size();
                }
            }
        }
        assertEquals(120, total, "every item lands exactly once");
    }

    @Test
    void aSingleBookPageKeepsOnlyTheChapterCrumbAndBack() {
        String chapter = "C".repeat(200);
        BookShell.ChromeSpec pageChrome = new BookShell.ChromeSpec(null, null, null, null, null, null, null, null,
                null, false, false, false);
        SpreadPageLayout.Input input = new SpreadPageLayout.Input(chapter, "Title", null, true, true, true,
                false, false, false, 0, 0, List.of(), null, null, List.of(), List.of(), 1f, pageChrome);
        SpreadPageLayout.PageSide left = layout(MEASURER, input).spreads().get(0).left();
        SpreadPageLayout.Header header = left.header();
        assertNull(header.recipe());
        assertNull(header.uses());
        assertNull(header.ponder());
        assertNull(header.tree());
        assertNull(header.settings());
        assertNull(header.index(), "no index icon while the chapter crumb already opens the index");
        assertNotNull(header.back());
        assertNotNull(header.search());
        assertEquals(left.contentRect().w() - 16 - 4 - 16 - 4, header.breadcrumb().w(),
                "the chapter name gets the row between left back and right search");

        SpreadPageLayout.Input full = new SpreadPageLayout.Input(chapter, "Title", null, true, true, true,
                true, true, false, 0, 0, List.of(), null, null, List.of(), List.of(), 1f);
        int fullCrumb = layout(MEASURER, full).spreads().get(0).left().header().breadcrumb().w();
        assertTrue(header.breadcrumb().w() > fullCrumb,
                "the slim header gives the chapter name more room: " + fullCrumb + " -> " + header.breadcrumb().w());
    }

    @Test
    void aLabelledItemGridKeepsItsRowsAndLabelsAcrossPages() {
        List<PageDoc.ItemSlot> slots = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            slots.add(new PageDoc.ItemSlot("minecraft:stone", 1));
        }
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(new PageDoc.ItemGrid(slots, 0, 1f, true))));
        assertTrue(doc.spreads().size() > 1, "a labelled grid is tall enough to need more than one page");
        int total = 0;
        for (SpreadPageLayout.PageSide side : pages(doc)) {
            for (GuidePageLayout.Placed placed : side.blocks()) {
                if (placed instanceof GuidePageLayout.PlacedItemGrid grid) {
                    assertTrue(grid.labels());
                    assertTrue(grid.rowH() > grid.cell(), "a labelled row makes room under the cell: " + grid);
                    assertEquals(grid.slotW() + 4, grid.colPitch());
                    assertTrue(grid.y() + grid.h() <= side.footerRect().y(),
                            "a grid chunk reaches into the footer: " + grid);
                    total += grid.items().size();
                }
            }
        }
        assertEquals(120, total, "every item lands exactly once");
    }

    @Test
    void aHeadingCarriesWithItsShortParagraphInsteadOfOrphaning() {
        // Fill most of page 1 so a heading + 1 line would fit, but a 3-line paragraph will carry whole.
        List<PageDoc.Block> blocks = List.of(
                new PageDoc.Paragraph(List.of(FtbText.Token.text(
                        "word ".repeat(35).trim())), false),
                new PageDoc.Heading(2, List.of(FtbText.Token.text("Section"))),
                new PageDoc.Paragraph(List.of(FtbText.Token.text(
                        "short ".repeat(14).trim())), true));
        SpreadPageLayout.Document doc = layout(MEASURER, input(blocks));
        List<SpreadPageLayout.PageSide> all = pages(doc);
        for (SpreadPageLayout.PageSide side : all) {
            if (!side.blocks().isEmpty()) {
                GuidePageLayout.Placed last = side.blocks().get(side.blocks().size() - 1);
                assertTrue(!(last instanceof GuidePageLayout.PlacedHeading),
                        "heading must not sit orphaned at the bottom of page " + side.pageNumber());
            }
        }
    }

    @Test
    void aCardMovesWholeToTheNextPageInsteadOfSplittingMidCard() {
        // Fill most of page 1 so a 4-line card cannot fit the remaining height, but fits easily on page 2.
        PageDoc.Card card = new PageDoc.Card("minecraft:iron_ingot", "鉄の精錬", "基本", "accent", "box", List.of(
                lines(2),
                new PageDoc.Bullet(List.of(FtbText.Token.text("手順 A"))),
                new PageDoc.Bullet(List.of(FtbText.Token.text("手順 B")))));
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(lines(6), card)));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertEquals(1, all.get(0).blocks().size(), "page 1 keeps only the preceding paragraph");
        assertTrue(all.get(0).blocks().get(0) instanceof GuidePageLayout.PlacedParagraph);
        assertEquals(1, all.get(1).blocks().size(), "the whole card moves atomically to page 2");
        GuidePageLayout.PlacedCard placed = (GuidePageLayout.PlacedCard) all.get(1).blocks().get(0);
        assertEquals("鉄の精錬", placed.title());
        assertEquals(3, placed.blocks().size(), "all child blocks stay together inside the single card");
        assertEquals(all.get(1).contentRect().y(), placed.y(), "starts cleanly at top of page 2");
        assertTrue(placed.y() + placed.h() <= all.get(1).footerRect().y(), "never touches footer");
    }

    @Test
    void anOversizedCardTallerThanAnEntirePageSplitsSafelyAcrossPages() {
        List<PageDoc.Block> many = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            many.add(new PageDoc.Paragraph(List.of(FtbText.Token.text("Item line " + i + " " + "x".repeat(18))), false));
        }
        PageDoc.Card giant = new PageDoc.Card("", "Giant Catalog", "", "default", "box", many);
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(giant)));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        int cardChunks = 0;
        int totalChildren = 0;
        for (SpreadPageLayout.PageSide side : all) {
            for (GuidePageLayout.Placed placed : side.blocks()) {
                if (placed instanceof GuidePageLayout.PlacedCard c) {
                    cardChunks++;
                    totalChildren += c.blocks().size();
                    assertTrue(c.y() + c.h() <= side.footerRect().y(),
                            "fallback chunk stays above footer on page " + side.pageNumber());
                }
            }
        }
        assertTrue(cardChunks >= 2, "an oversized card splits across multiple pages safely: " + cardChunks);
        assertEquals(12, totalChildren, "every child block is preserved across chunks");
    }

    @Test
    void aGiantCardParagraphWithItemLabelAndRecipeNeverDuplicatesIconsWhenSplit() {
        List<FtbText.Token> tokens = new ArrayList<>();
        tokens.add(FtbText.Token.text("Intro words ".repeat(18)));
        tokens.add(FtbText.Token.item("minecraft:iron_ingot", 1, java.util.Map.of("label", "true")));
        tokens.add(FtbText.Token.text(" middle words ".repeat(18)));
        tokens.add(FtbText.Token.link(FtbText.Token.Kind.RECIPE, "minecraft:iron_ingot", "Iron Ingot"));
        tokens.add(FtbText.Token.text(" "));
        tokens.add(FtbText.Token.tooltip("Hover tip text long enough to wrap across multiple lines safely", "Hover detail", "test:textures/gui/tip.png"));
        tokens.add(FtbText.Token.text(" trailing words ".repeat(24)));
        PageDoc.Card giant = new PageDoc.Card("", "Giant Paragraph Card", "", "default", "box",
                List.of(new PageDoc.Paragraph(List.copyOf(tokens), false)));

        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(giant)));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        int itemIcons = 0;
        int recipeIcons = 0;
        int tipIcons = 0;
        int cardChunks = 0;
        for (SpreadPageLayout.PageSide side : all) {
            for (GuidePageLayout.Placed placed : side.blocks()) {
                if (placed instanceof GuidePageLayout.PlacedCard c) {
                    cardChunks++;
                    for (GuidePageLayout.Placed child : c.blocks()) {
                        if (child instanceof GuidePageLayout.PlacedParagraph pp) {
                            for (GuidePageLayout.Line line : pp.lines()) {
                                for (GuidePageLayout.Piece piece : line.pieces()) {
                                    if (piece.icon() && piece.token().kind() == FtbText.Token.Kind.ITEM) {
                                        itemIcons++;
                                    } else if (piece.icon() && piece.token().kind() == FtbText.Token.Kind.RECIPE) {
                                        recipeIcons++;
                                    } else if (piece.tipIcon() && piece.token().kind() == FtbText.Token.Kind.TOOLTIP) {
                                        tipIcons++;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(cardChunks >= 2, "giant paragraph inside card must split across pages");
        assertEquals(1, itemIcons, "{item:... label} icon must appear exactly once after split");
        assertEquals(1, recipeIcons, "{recipe:...} icon must appear exactly once after split");
        assertEquals(1, tipIcons, "wrapped {tip:...} icon must appear exactly once after split");
    }

    @Test
    void aCardAtStartOfNarrowedPage1MovesWholeToTallerPage2InsteadOfSplitting() {
        // With hasQuest=true and stripH=40, Page 1 emptyBodyH is shorter than Page 2 emptyBodyH.
        // Build a card taller than Page 1's emptyBodyH (~68px) but fitting inside Page 2's emptyBodyH (~140px).
        PageDoc.Card card = new PageDoc.Card("minecraft:iron_ingot", "Smelting Guide", "Core", "accent", "box",
                List.of(
                        new PageDoc.Bullet(List.of(FtbText.Token.text("Step one"))),
                        new PageDoc.Bullet(List.of(FtbText.Token.text("Step two"))),
                        new PageDoc.Bullet(List.of(FtbText.Token.text("Step three"))),
                        new PageDoc.Bullet(List.of(FtbText.Token.text("Step four"))),
                        new PageDoc.Bullet(List.of(FtbText.Token.text("Step five")))));
        SpreadPageLayout.Document doc = layout(MEASURER, input(List.of(card), true, 40, 14, List.of()));
        List<SpreadPageLayout.PageSide> all = pages(doc);

        assertTrue(all.get(0).blocks().isEmpty(), "narrowed empty page 1 yields to taller page 2");
        assertEquals(1, all.get(1).blocks().size(), "entire card lands atomically at top of page 2");
        GuidePageLayout.PlacedCard placed = (GuidePageLayout.PlacedCard) all.get(1).blocks().get(0);
        assertEquals("Smelting Guide", placed.title());
        assertEquals(5, placed.blocks().size(), "all 5 child bullets remain intact inside a single card");
        assertEquals(all.get(1).contentRect().y(), placed.y());
        assertTrue(placed.y() + placed.h() <= all.get(1).footerRect().y(), "never touches footer");
    }
}
