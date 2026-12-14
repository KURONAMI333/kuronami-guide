package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Wave 2B page parts: spotlight, entity view, image albums, item grids and fenced rows — parsing and both layouts. */
class GuideWave2BTest {

    /** The usual fake measurer: 6px a character, 10px a line at 1x, images 200x100 unless declared smaller. */
    private static final class Fake implements GuidePageLayout.Measurer {

        @Override
        public int lineHeight(float scale) {
            return Math.round(10 * scale);
        }

        @Override
        public int width(String text, float scale) {
            return Math.round(text.length() * 6f * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            List<String> out = new ArrayList<>();
            if (text.isEmpty()) {
                return out;
            }
            int perChar = Math.max(1, Math.round(6 * scale));
            int room = Math.max(perChar, firstWidth);
            StringBuilder line = new StringBuilder();
            int used = 0;
            for (String word : text.split(" ")) {
                if (word.isEmpty()) {
                    continue;
                }
                int wordW = word.length() * perChar;
                if (used > 0 && used + perChar + wordW > room) {
                    out.add(line.toString());
                    line.setLength(0);
                    used = 0;
                    room = Math.max(perChar, width);
                }
                if (wordW > room) {
                    for (char c : word.toCharArray()) {
                        if (used + perChar > room && used > 0) {
                            out.add(line.toString());
                            line.setLength(0);
                            used = 0;
                            room = Math.max(perChar, width);
                        }
                        line.append(c);
                        used += perChar;
                    }
                } else {
                    if (used > 0) {
                        line.append(' ');
                        used += perChar;
                    }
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
            return new GuidePageLayout.Size(Math.min(maxWidth, 200), 100);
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

    private static List<PageDoc.Block> parse(String raw) {
        return PageDoc.parse(FtbText.descriptionLines(raw));
    }

    private static PageDoc.Paragraph paragraph(String text) {
        return new PageDoc.Paragraph(List.of(FtbText.Token.text(text)), false);
    }

    private static GuidePageLayout.Page column(List<PageDoc.Block> blocks) {
        return GuidePageLayout.layout(960, 540, true, true, "Machines", "Title", "Sub", "Back",
                blocks, 0, List.of(), List.of(), MEASURER);
    }

    private static SpreadPageLayout.Document spread(List<PageDoc.Block> blocks) {
        SpreadPageLayout.Input input = new SpreadPageLayout.Input("Chapter", "Title", null, false, false,
                false, false, false, false, 0, 0, blocks, null, null, List.of(), List.of(), 1f);
        return SpreadPageLayout.layout(BookAppearance.Metrics.DEFAULT, MEASURER, 800, 600, input);
    }

    private static List<GuidePageLayout.Placed> spreadBlocks(SpreadPageLayout.Document doc) {
        List<GuidePageLayout.Placed> all = new ArrayList<>();
        for (SpreadPageLayout.Spread s : doc.spreads()) {
            all.addAll(s.left().blocks());
            all.addAll(s.right().blocks());
        }
        return all;
    }

    private static <T extends GuidePageLayout.Placed> T find(List<GuidePageLayout.Placed> blocks, Class<T> type) {
        for (GuidePageLayout.Placed placed : blocks) {
            if (type.isInstance(placed)) {
                return type.cast(placed);
            }
        }
        return null;
    }

    private static String joinedText(List<PageDoc.Block> blocks) {
        StringBuilder out = new StringBuilder();
        for (PageDoc.Block block : blocks) {
            switch (block) {
                case PageDoc.Paragraph p -> {
                    for (FtbText.Token t : p.tokens()) {
                        out.append(t.text());
                    }
                    out.append('\n');
                }
                case PageDoc.Row r -> {
                    for (List<PageDoc.Block> column : r.columns()) {
                        out.append(joinedText(column));
                    }
                }
                default -> {
                }
            }
        }
        return out.toString();
    }

    private static int maxRowDepth(List<PageDoc.Block> blocks, int depth) {
        int max = depth;
        for (PageDoc.Block block : blocks) {
            if (block instanceof PageDoc.Row row) {
                for (List<PageDoc.Block> column : row.columns()) {
                    max = Math.max(max, maxRowDepth(column, depth + 1));
                }
            }
        }
        return max;
    }

    // --------------------------------------------------------------- spotlight parsing

    @Test
    void spotlightDefaults() {
        List<PageDoc.Block> blocks = parse("{spotlight:minecraft:iron_ingot}");
        assertEquals(1, blocks.size());
        PageDoc.Spotlight spot = (PageDoc.Spotlight) blocks.get(0);
        assertEquals(List.of("minecraft:iron_ingot"), spot.items());
        assertEquals("", spot.title());
        assertEquals("", spot.caption());
        assertTrue(spot.linkRecipe());
    }

    @Test
    void spotlightFullAndCaptionAlias() {
        PageDoc.Spotlight spot = (PageDoc.Spotlight) parse(
                "{spotlight:minecraft:iron_ingot,minecraft:coal,#minecraft:planks "
                        + "title=\"Iron bits\" text=\"For the press\" link_recipe=false}").get(0);
        assertEquals(3, spot.items().size());
        assertEquals("#minecraft:planks", spot.items().get(2));
        assertEquals("Iron bits", spot.title());
        assertEquals("For the press", spot.caption());
        assertFalse(spot.linkRecipe());

        PageDoc.Spotlight alias = (PageDoc.Spotlight) parse(
                "{spotlight:minecraft:apple caption=\"Eaten raw\"}").get(0);
        assertEquals("Eaten raw", alias.caption());
        assertTrue(alias.linkRecipe());
    }

    // --------------------------------------------------------------- entity view parsing

    @Test
    void entityViewDefaults() {
        PageDoc.EntityView view = (PageDoc.EntityView) parse("{entity_view:minecraft:pig}").get(0);
        assertEquals("minecraft:pig", view.entityId());
        assertEquals(1.0f, view.scale());
        assertEquals(0.0f, view.offset());
        assertTrue(view.rotate());
        assertEquals(-45.0f, view.defaultRotation());
        assertEquals("", view.name());
        assertEquals(100, view.height());
    }

    @Test
    void entityViewFullAndClamps() {
        PageDoc.EntityView view = (PageDoc.EntityView) parse(
                "{entity_view:minecraft:pig scale=2.5 offset=4 rotate=false rotation=30 name=\"Porky\" height=140}").get(0);
        assertEquals(2.5f, view.scale());
        assertEquals(4.0f, view.offset());
        assertFalse(view.rotate());
        assertEquals(30.0f, view.defaultRotation());
        assertEquals("Porky", view.name());
        assertEquals(140, view.height());

        PageDoc.EntityView big = (PageDoc.EntityView) parse(
                "{entity_view:minecraft:pig scale=9 height=999}").get(0);
        assertEquals(4.0f, big.scale());
        assertEquals(220, big.height());

        PageDoc.EntityView small = (PageDoc.EntityView) parse(
                "{entity_view:minecraft:pig scale=0.01 height=10}").get(0);
        assertEquals(0.1f, small.scale());
        assertEquals(60, small.height());
    }

    // --------------------------------------------------------------- image parsing

    @Test
    void imageLegacySizeStays() {
        PageDoc.Image image = (PageDoc.Image) parse("{image:test:textures/a.png width:180 height:120}").get(0);
        assertEquals(List.of("test:textures/a.png"), image.targets());
        assertEquals(180, image.width());
        assertEquals(120, image.height());
        assertEquals("", image.caption());
        assertFalse(image.border());
        assertTrue(image.zoomable());
    }

    @Test
    void imageAlbumCaptionBorderZoomAndGalleryAlias() {
        PageDoc.Image image = (PageDoc.Image) parse(
                "{image:ns:a.png,ns:b.png caption=\"Two pics\" border=true zoom=false}").get(0);
        assertEquals(List.of("ns:a.png", "ns:b.png"), image.targets());
        assertEquals("Two pics", image.caption());
        assertTrue(image.border());
        assertFalse(image.zoomable());

        PageDoc.Image gallery = (PageDoc.Image) parse("{gallery:ns:a.png title=\"T\"}").get(0);
        assertEquals(List.of("ns:a.png"), gallery.targets());
        assertEquals("T", gallery.caption());
    }

    // --------------------------------------------------------------- item grid parsing

    @Test
    void itemGridCountsTagAndCols() {
        PageDoc.ItemGrid grid = (PageDoc.ItemGrid) parse(
                "{item_grid:minecraft:iron_ingot*4,minecraft:coal,#minecraft:planks cols=3}").get(0);
        assertEquals(3, grid.items().size());
        assertEquals("minecraft:iron_ingot", grid.items().get(0).target());
        assertEquals(4, grid.items().get(0).count());
        assertEquals(1, grid.items().get(1).count());
        assertEquals("#minecraft:planks", grid.items().get(2).target());
        assertEquals(3, grid.cols());

        PageDoc.ItemGrid auto = (PageDoc.ItemGrid) parse("{item_grid:minecraft:coal}").get(0);
        assertEquals(0, auto.cols());

        PageDoc.ItemGrid huge = (PageDoc.ItemGrid) parse("{item_grid:minecraft:coal*10000}").get(0);
        assertEquals(9999, huge.items().get(0).count());
    }

    // --------------------------------------------------------------- row fence parsing

    @Test
    void rowFenceWeightsAndColumns() {
        List<PageDoc.Block> blocks = parse(":::row 1:2\nLeft text\n:::col\nRight text\n:::");
        assertEquals(1, blocks.size());
        PageDoc.Row row = (PageDoc.Row) blocks.get(0);
        assertEquals(2, row.columns().size());
        assertEquals(List.of(1, 2), row.weights());
        assertTrue(joinedText(row.columns().get(0)).contains("Left text"));
        assertTrue(joinedText(row.columns().get(1)).contains("Right text"));
    }

    @Test
    void unclosedRowClosesAtTheEnd() {
        List<PageDoc.Block> blocks = parse(":::row\nOnly text");
        assertEquals(1, blocks.size());
        PageDoc.Row row = (PageDoc.Row) blocks.get(0);
        assertEquals(1, row.columns().size());
        assertTrue(joinedText(row.columns().get(0)).contains("Only text"));
    }

    @Test
    void rowNestingStopsAtThreeAndStrayMarkersAreSafe() {
        List<PageDoc.Block> blocks = parse(":::row\na\n:::row\nb\n:::row\nc\n:::row\nd\n:::\n:::\n:::\n:::");
        assertEquals(1, blocks.size());
        assertTrue(maxRowDepth(blocks, 0) <= 3, "depth " + maxRowDepth(blocks, 0));
        String text = joinedText(blocks);
        assertTrue(text.contains("a") && text.contains("b") && text.contains("c") && text.contains("d"), text);

        List<PageDoc.Block> stray = parse(":::\nhello");
        assertTrue(joinedText(stray).contains("hello"), joinedText(stray));
    }

    // --------------------------------------------------------------- one-column layout

    @Test
    void columnLayoutPlacesEveryNewBlock() {
        List<PageDoc.Block> blocks = List.of(
                new PageDoc.Spotlight(List.of("minecraft:iron_ingot"), "", "Watch it melt", true),
                new PageDoc.EntityView("minecraft:pig", 1f, 0f, true, -45f, "", 100),
                new PageDoc.Image(List.of("test:a.png", "test:b.png"), 0, 0, "Two pics", true, true),
                new PageDoc.ItemGrid(List.of(
                        new PageDoc.ItemSlot("minecraft:iron_ingot", 4),
                        new PageDoc.ItemSlot("minecraft:coal", 1),
                        new PageDoc.ItemSlot("minecraft:stick", 1),
                        new PageDoc.ItemSlot("minecraft:apple", 1),
                        new PageDoc.ItemSlot("#minecraft:planks", 1)), 0),
                new PageDoc.Row(List.of(
                        List.of(paragraph("Left column words")),
                        List.of(paragraph("Right column words"))), List.of(1, 2)));
        GuidePageLayout.Page page = column(blocks);

        GuidePageLayout.PlacedSpotlight spot = find(page.blocks(), GuidePageLayout.PlacedSpotlight.class);
        assertNotNull(spot);
        assertEquals(36, spot.boxW());
        assertEquals(36, spot.boxH());
        assertFalse(spot.titleLines().isEmpty());
        assertFalse(spot.captionLines().isEmpty());

        GuidePageLayout.PlacedEntityView view = find(page.blocks(), GuidePageLayout.PlacedEntityView.class);
        assertNotNull(view);
        assertEquals(100, view.boxH());
        assertEquals(100 + 3 + 10, view.h());
        assertTrue(view.nameLines().isEmpty());

        GuidePageLayout.PlacedImage image = find(page.blocks(), GuidePageLayout.PlacedImage.class);
        assertNotNull(image);
        assertEquals(2, image.targets().size());
        assertTrue(image.border());
        assertTrue(image.zoomable());
        assertNotNull(image.prevButton());
        assertNotNull(image.nextButton());
        assertFalse(image.captionLines().isEmpty());
        assertTrue(image.h() > image.imageH());

        GuidePageLayout.PlacedItemGrid grid = find(page.blocks(), GuidePageLayout.PlacedItemGrid.class);
        assertNotNull(grid);
        assertEquals(5, grid.cols());
        assertEquals(5 * 20 - 2, grid.w());

        GuidePageLayout.PlacedRow row = find(page.blocks(), GuidePageLayout.PlacedRow.class);
        assertNotNull(row);
        assertFalse(row.stacked());
        assertEquals(2, row.columns().size());
        assertTrue(row.columns().get(0).x() < row.columns().get(1).x());
        assertTrue(row.columns().get(0).w() < row.columns().get(1).w());
        assertEquals(1, row.columns().get(0).blocks().size());
    }

    @Test
    void columnRowStacksWhenAColumnWouldBeTooNarrow() {
        List<List<PageDoc.Block>> columns = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            columns.add(List.of(paragraph("Column number " + i)));
        }
        GuidePageLayout.Page page = column(List.of(new PageDoc.Row(columns, List.of(1, 1, 1, 1, 1, 1, 1))));
        GuidePageLayout.PlacedRow row = find(page.blocks(), GuidePageLayout.PlacedRow.class);
        assertNotNull(row);
        assertTrue(row.stacked());
        assertEquals(7, row.columns().size());
        for (int i = 1; i < row.columns().size(); i++) {
            assertTrue(row.columns().get(i).y() > row.columns().get(i - 1).y(),
                    "the pile runs downward: " + row.columns());
            assertEquals(row.columns().get(0).x(), row.columns().get(i).x());
        }
    }

    // --------------------------------------------------------------- spread layout

    @Test
    void spreadPlacesSpotlightEntityAndCaptionedImage() {
        SpreadPageLayout.Document doc = spread(List.of(
                new PageDoc.Spotlight(List.of("minecraft:apple"), "Fruit", null, true),
                new PageDoc.EntityView("minecraft:pig", 1f, 0f, true, -45f, "Porky", 80),
                new PageDoc.Image(List.of("test:a.png", "test:b.png"), 0, 0, "Two pics", true, true)));
        List<GuidePageLayout.Placed> all = spreadBlocks(doc);
        assertNotNull(find(all, GuidePageLayout.PlacedSpotlight.class));
        GuidePageLayout.PlacedEntityView view = find(all, GuidePageLayout.PlacedEntityView.class);
        assertNotNull(view);
        assertFalse(view.nameLines().isEmpty());
        GuidePageLayout.PlacedImage image = find(all, GuidePageLayout.PlacedImage.class);
        assertNotNull(image);
        assertFalse(image.captionLines().isEmpty());
    }

    @Test
    void spreadItemGridSplitsByRowsAcrossPages() {
        List<PageDoc.ItemSlot> items = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            items.add(new PageDoc.ItemSlot("minecraft:coal", 1));
        }
        SpreadPageLayout.Document doc = spread(List.of(new PageDoc.ItemGrid(items, 0)));
        int chunks = 0;
        int total = 0;
        for (GuidePageLayout.Placed placed : spreadBlocks(doc)) {
            if (placed instanceof GuidePageLayout.PlacedItemGrid grid) {
                chunks++;
                total += grid.items().size();
                assertTrue(grid.cols() <= 7, "cols " + grid.cols());
            }
        }
        assertTrue(chunks >= 2, "chunks " + chunks);
        assertEquals(60, total);
    }

    @Test
    void spreadRowSideBySideAndStacked() {
        SpreadPageLayout.Document wide = spread(List.of(new PageDoc.Row(List.of(
                List.of(paragraph("Left")), List.of(paragraph("Right"))), List.of(1, 1))));
        GuidePageLayout.PlacedRow row = find(spreadBlocks(wide), GuidePageLayout.PlacedRow.class);
        assertNotNull(row);
        assertFalse(row.stacked());
        assertEquals(2, row.columns().size());

        SpreadPageLayout.Document narrow = spread(List.of(new PageDoc.Row(List.of(
                List.of(paragraph("One")), List.of(paragraph("Two")), List.of(paragraph("Three"))),
                List.of(1, 1, 1))));
        GuidePageLayout.PlacedRow stacked = find(spreadBlocks(narrow), GuidePageLayout.PlacedRow.class);
        assertNotNull(stacked);
        assertTrue(stacked.stacked());
    }
}
