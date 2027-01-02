package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-Java regression tests for v4.0.0 Pillar 7 layout polish (headings, lightweight tables, orphan prevention). */
class V400Phase2LayoutTest {

    private static final GuidePageLayout.Measurer MEASURER = new GuidePageLayout.Measurer() {
        @Override
        public int lineHeight(float scale) {
            return Math.max(1, Math.round(9 * scale));
        }

        @Override
        public int width(String text, float scale) {
            return Math.round(text.length() * 6 * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            List<String> out = new ArrayList<>();
            if (text == null || text.isEmpty()) {
                return out;
            }
            int perChar = Math.max(1, Math.round(6 * scale));
            int cap = Math.max(1, firstWidth / perChar);
            int idx = 0;
            while (idx < text.length()) {
                int end = Math.min(text.length(), idx + cap);
                out.add(text.substring(idx, end));
                idx = end;
                cap = Math.max(1, width / perChar);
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
            int w = declaredWidth > 0 ? Math.min(declaredWidth, maxWidth) : Math.min(100, maxWidth);
            int h = declaredHeight > 0 ? declaredHeight : 100;
            return new GuidePageLayout.Size(w, h);
        }
    };

    @Test
    void oneColumnHeadingsUseAsymmetricSpacingForH2AndH3() {
        List<PageDoc.Block> blocks = List.of(
                new PageDoc.Paragraph(List.of(FtbText.Token.text("Lead.")), false),
                new PageDoc.Heading(2, List.of(FtbText.Token.text("Section"))),
                new PageDoc.Paragraph(List.of(FtbText.Token.text("Body.")), false),
                new PageDoc.Heading(3, List.of(FtbText.Token.text("Sub"))),
                new PageDoc.Paragraph(List.of(FtbText.Token.text("Detail.")), false)
        );
        GuidePageLayout.Page page = GuidePageLayout.layoutIn(
                new GuidePageLayout.Rect(0, 0, 260, 320), new BookShell.PaddingSpec(0, 0, 0, 0),
                false, false, "", "Title", "", "", blocks, 0,
                List.of(), List.of(), MEASURER, false, List.of(), null, null, false);
        GuidePageLayout.Placed lead = page.blocks().get(0);
        GuidePageLayout.Placed h2 = page.blocks().get(1);
        GuidePageLayout.Placed body = page.blocks().get(2);
        GuidePageLayout.Placed h3 = page.blocks().get(3);
        GuidePageLayout.Placed detail = page.blocks().get(4);

        assertEquals(lead.y() + lead.h() + 14, h2.y());
        assertEquals(h2.y() + h2.h() + 5 + 4, body.y());
        assertEquals(body.y() + body.h() + 12, h3.y());
        assertEquals(h3.y() + h3.h() + 4 + 4, detail.y());
    }

    @Test
    void lightweightTableUsesColumnGapWithoutVerticalBorders() {
        PageDoc.Table table = new PageDoc.Table(
                List.of(
                        List.of(FtbText.Token.text("Name")),
                        List.of(FtbText.Token.text("Speed")),
                        List.of(FtbText.Token.text("Role"))
                ),
                List.of(
                        List.of(
                                List.of(FtbText.Token.text("Furnace")),
                                List.of(FtbText.Token.text("1.0x")),
                                List.of(FtbText.Token.text("General"))
                        ),
                        List.of(
                                List.of(FtbText.Token.text("Smoker")),
                                List.of(FtbText.Token.text("2.0x")),
                                List.of(FtbText.Token.text("Food"))
                        )
                ),
                List.of(PageDoc.Align.LEFT, PageDoc.Align.CENTER, PageDoc.Align.LEFT)
        );
        GuidePageLayout.PlacedTable placed = GuidePageLayout.layoutTable(table, 10, 20, 200, MEASURER, 1f);
        assertEquals(3, placed.colWidths().size());
        int sumCols = placed.colWidths().stream().mapToInt(Integer::intValue).sum();
        assertEquals(sumCols + 2 * GuidePageLayout.TABLE_COL_GAP, placed.w());
        GuidePageLayout.TableRow header = placed.rows().get(0);
        assertEquals(10, header.cells().get(0).x());
        assertEquals(10 + placed.colWidths().get(0) + GuidePageLayout.TABLE_COL_GAP, header.cells().get(1).x());
        assertEquals(header.cells().get(1).x() + placed.colWidths().get(1) + GuidePageLayout.TABLE_COL_GAP,
                header.cells().get(2).x());
        assertEquals(15, GuidePageLayout.EMBED_PAGER_H);
    }

    @Test
    void spreadHeroVisualPreventsTrailingOrphanHeadingAndShortFragment() {
        BookAppearance.Metrics m = BookAppearance.responsive(569, 320, BookAppearance.Metrics.DEFAULT, false);
        // Tall hero image (> 55% of Page 1 body height) followed by heading + 5-line paragraph
        PageDoc.Image heroImg = new PageDoc.Image("example:hero.png", 140, 125);
        PageDoc.Heading heading = new PageDoc.Heading(2, List.of(FtbText.Token.text("Usage Notes")));
        PageDoc.Paragraph longPara = new PageDoc.Paragraph(
                List.of(FtbText.Token.text(
                        "This paragraph wraps across multiple lines so it must never strand a tiny one-line "
                                + "fragment underneath a tall hero visual at the foot of the left page.")),
                true);

        SpreadPageLayout.Input input = new SpreadPageLayout.Input(
                "Specs", "Hero Entry", "", false, false, false, false, true, false,
                0, 0, List.of(heroImg, heading, longPara), "", "", List.of(), List.of(), 1f);
        SpreadPageLayout.Document doc = SpreadPageLayout.layout(m, MEASURER, 569, 320, input);
        SpreadPageLayout.Spread first = doc.spreads().get(0);

        // Hero stays on Page 1 (left); heading + paragraph start cleanly on Page 2 (right)
        assertEquals(1, first.left().blocks().size(),
                "Hero page must not strand heading/fragment at bottom: " + first.left().blocks());
        assertTrue(first.left().blocks().get(0) instanceof GuidePageLayout.PlacedImage);
        assertTrue(first.right().blocks().size() >= 2,
                "Heading and prose must move cleanly to right page top");
        assertTrue(first.right().blocks().get(0) instanceof GuidePageLayout.PlacedHeading);
    }
}
