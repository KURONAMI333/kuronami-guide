package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guide Wave 2A page parts: inline decorations, the new tokens, tables, the contents list and subpage lists. */
class GuideWave2Test {

    private static final int CHAR = 6;

    /** The column tests' fake measurer (6px a character, 10px a line), with a readable keycap and fixed subpages. */
    private static class Fake implements GuidePageLayout.Measurer {

        private String lastChapter;
        private List<GuidePageLayout.Related> subpageRows = List.of();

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
            return new GuidePageLayout.Size(Math.min(maxWidth, 200), 100);
        }

        @Override
        public GuidePageLayout.Size recipeSize(String target) {
            return new GuidePageLayout.Size(120, 60);
        }

        @Override
        public int partHeight(String target, Map<String, String> args, int maxWidth) {
            return 0;
        }

        @Override
        public String keybindText(String target) {
            return "[" + target + "]";
        }

        @Override
        public List<GuidePageLayout.Related> subPages(String chapterId) {
            lastChapter = chapterId;
            return subpageRows;
        }
    }

    private static List<FtbText.Token> tokens(String raw) {
        return FtbText.descriptionLines(raw).stream().flatMap(l -> l.tokens().stream()).toList();
    }

    private static List<PageDoc.Block> parse(String raw) {
        return PageDoc.parse(FtbText.descriptionLines(raw));
    }

    private static String textOf(List<FtbText.Token> tokens) {
        StringBuilder out = new StringBuilder();
        for (FtbText.Token token : tokens) {
            out.append(token.text());
        }
        return out.toString();
    }

    private static String paragraphText(String raw) {
        return textOf(((PageDoc.Paragraph) parse(raw).get(0)).tokens());
    }

    private static GuidePageLayout.Page columnLayout(List<PageDoc.Block> blocks, GuidePageLayout.Measurer measurer) {
        return GuidePageLayout.layout(800, 600, false, false, "Chapter", "Title", null, "Back", blocks, 0,
                List.of(), List.of(), measurer);
    }

    private static SpreadPageLayout.Input spreadInput(List<PageDoc.Block> blocks) {
        return new SpreadPageLayout.Input("Chapter", "Title", null, false, false, false, false, false,
                false, 0, 0, blocks, null, null, List.of(), List.of(), 1f);
    }

    private static SpreadPageLayout.Document spreadLayout(List<PageDoc.Block> blocks,
                                                          GuidePageLayout.Measurer measurer) {
        return SpreadPageLayout.layout(BookAppearance.Metrics.DEFAULT, measurer, 800, 600, spreadInput(blocks));
    }

    private static List<SpreadPageLayout.PageSide> pages(SpreadPageLayout.Document doc) {
        List<SpreadPageLayout.PageSide> all = new ArrayList<>();
        for (SpreadPageLayout.Spread spread : doc.spreads()) {
            all.add(spread.left());
            all.add(spread.right());
        }
        return all;
    }

    // ------------------------------------------------------------------ inline decorations

    @Test
    void starAndUnderscoreBothItalicize() {
        assertEquals("a \u00a7ob\u00a7r c", paragraphText("a *b* c"));
        assertEquals("a \u00a7ob\u00a7r c", paragraphText("a _b_ c"));
    }

    @Test
    void anUnderscoreInsideAWordIsNotItalic() {
        assertEquals("minecraft:iron_ingot", paragraphText("minecraft:iron_ingot"));
        assertEquals("a_b_ c", paragraphText("a_b_ c"));
    }

    @Test
    void underlineStrikeAndCodeBecomeTokensOrLegacyCodes() {
        PageDoc.Paragraph u = (PageDoc.Paragraph) parse("a __b__ c").get(0);
        assertTrue(u.tokens().stream().anyMatch(t -> t.kind() == FtbText.Token.Kind.UNDERLINE && "b".equals(t.text())),
                "__b__ produces an UNDERLINE token: " + u.tokens());
        assertEquals("a \u00a7mb\u00a7r c", paragraphText("a ~~b~~ c"));
        PageDoc.Paragraph c = (PageDoc.Paragraph) parse("a `b` c").get(0);
        assertTrue(c.tokens().stream().anyMatch(t -> t.kind() == FtbText.Token.Kind.BADGE
                && "b".equals(t.text()) && "neutral".equals(t.badgeTone())),
                "`b` produces a neutral BADGE token: " + c.tokens());
    }

    @Test
    void unclosedMarkersStayLiteral() {
        assertEquals("a *b c", paragraphText("a *b c"));
        assertEquals("a `b c", paragraphText("a `b c"));
        assertEquals("a ~~b c", paragraphText("a ~~b c"));
        assertEquals("a __b c", paragraphText("a __b c"));
    }

    @Test
    void escapedMarkersWriteTheMarkerItself() {
        assertEquals("a *b* c", paragraphText("a \\*b\\* c"));
        assertEquals("a _b_ c", paragraphText("a \\_b\\_ c"));
    }

    // ------------------------------------------------------------------ new tokens

    @Test
    void keybindTokenCarriesTheKeyName() {
        FtbText.Token token = tokens("press {key:key.jump} now").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.KEYBIND).findFirst().orElseThrow();
        assertEquals("key.jump", token.target());
    }

    @Test
    void keybindIsMeasuredAsABoxedLabel() {
        GuidePageLayout.Page page = columnLayout(parse("press {key:key.jump} now"), new Fake());
        GuidePageLayout.PlacedParagraph placed = page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedParagraph)
                .map(b -> (GuidePageLayout.PlacedParagraph) b).findFirst().orElseThrow();
        GuidePageLayout.Piece piece = placed.lines().stream().flatMap(l -> l.pieces().stream())
                .filter(p -> p.token().kind() == FtbText.Token.Kind.KEYBIND).findFirst().orElseThrow();
        assertEquals("[key.jump]", piece.text());
        assertTrue(piece.w() >= 6 * "[key.jump]".length(), "the keycap box carries its padding: " + piece.w());
    }

    @Test
    void tooltipTokenNeedsItsHoverText() {
        FtbText.Token token = tokens("a {tip:Word|a hint} b").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.TOOLTIP).findFirst().orElseThrow();
        assertEquals("Word", token.text());
        assertEquals("a hint", token.target());
        List<FtbText.Token> bare = tokens("a {tip:Word} b");
        assertTrue(bare.stream().noneMatch(t -> t.kind() == FtbText.Token.Kind.TOOLTIP));
        assertTrue(bare.stream().anyMatch(t -> t.text().contains("{tip:Word}")));
    }

    @Test
    void commandTokenInPipeSpaceAndBareForms() {
        FtbText.Token piped = tokens("{command:say hello|Greet}").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.COMMAND).findFirst().orElseThrow();
        assertEquals("say hello", piped.target());
        assertEquals("Greet", piped.text());

        FtbText.Token spaced = tokens("{command:time set day}").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.COMMAND).findFirst().orElseThrow();
        assertEquals("time", spaced.target());
        assertEquals("set day", spaced.text());

        FtbText.Token bare = tokens("{command:spawn}").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.COMMAND).findFirst().orElseThrow();
        assertEquals("spawn", bare.target());
        assertEquals("spawn", bare.text());
    }

    @Test
    void tagTokensBecomeHashTagItems() {
        FtbText.Token tag = tokens("{tag:c:ingots/iron}").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.ITEM).findFirst().orElseThrow();
        assertEquals("#c:ingots/iron", tag.target());
        assertEquals(1, tag.count());

        FtbText.Token counted = tokens("{tag:c:ingots/iron 4}").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.ITEM).findFirst().orElseThrow();
        assertEquals("#c:ingots/iron", counted.target());
        assertEquals(4, counted.count());

        FtbText.Token itemTag = tokens("{item:#c:ingots/iron}").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.ITEM).findFirst().orElseThrow();
        assertEquals("#c:ingots/iron", itemTag.target());
    }

    @Test
    void tagRotationStepsOnceASecondAndWraps() {
        assertEquals(0, GuideItems.tagIndex(0, 3));
        assertEquals(0, GuideItems.tagIndex(999, 3));
        assertEquals(1, GuideItems.tagIndex(1000, 3));
        assertEquals(2, GuideItems.tagIndex(2500, 3));
        assertEquals(0, GuideItems.tagIndex(3000, 3));
        assertEquals(0, GuideItems.tagIndex(5000, 0));
    }

    // ------------------------------------------------------------------ toc and subpages blocks

    @Test
    void tocAndSubpagesTokensBecomeBlocks() {
        assertTrue(parse("{toc}").get(0) instanceof PageDoc.Toc);
        assertEquals("", ((PageDoc.SubPages) parse("{subpages}").get(0)).chapterId());
        assertEquals("basics", ((PageDoc.SubPages) parse("{subpages:basics}").get(0)).chapterId());
        assertEquals("", ((PageDoc.SubPages) parse("{category_index}").get(0)).chapterId());
    }

    @Test
    void tocEntriesListThePagesOwnHeadingsInOrder() {
        List<PageDoc.TocEntry> entries = PageDoc.tocEntries(parse("# Alpha\ntext\n### Beta\n## Gamma"));
        assertEquals(List.of("Alpha", "Beta", "Gamma"), entries.stream().map(PageDoc.TocEntry::title).toList());
        assertEquals(List.of(1, 3, 2), entries.stream().map(PageDoc.TocEntry::level).toList());
    }

    @Test
    void tocColumnLayoutListsRowsAndStaysEmptyWithoutHeadings() {
        GuidePageLayout.Page page = columnLayout(parse("{toc}\n# Alpha\ntext\n## Beta"), new Fake());
        GuidePageLayout.PlacedToc toc = page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedToc)
                .map(b -> (GuidePageLayout.PlacedToc) b).findFirst().orElseThrow();
        assertEquals(2, toc.rows().size());
        assertEquals(0, toc.rows().get(0).headingOrdinal());
        assertEquals(1, toc.rows().get(0).level());
        assertEquals(1, toc.rows().get(1).headingOrdinal());
        assertEquals(2, toc.rows().get(1).level());

        GuidePageLayout.Page bare = columnLayout(parse("{toc}\njust text"), new Fake());
        GuidePageLayout.PlacedToc empty = bare.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedToc)
                .map(b -> (GuidePageLayout.PlacedToc) b).findFirst().orElseThrow();
        assertTrue(empty.rows().isEmpty());
    }

    @Test
    void tocSpreadJumpLandsOnTheHeadingsSpread() {
        List<PageDoc.Block> blocks = new ArrayList<>();
        blocks.add(new PageDoc.Paragraph(List.of(FtbText.Token.text("a".repeat(20 * 24))), false));
        blocks.add(new PageDoc.Heading(2, List.of(FtbText.Token.text("Late"))));
        blocks.add(new PageDoc.Paragraph(List.of(FtbText.Token.text("tail")), false));
        SpreadPageLayout.Document doc = spreadLayout(blocks, new Fake());

        int expected = -1;
        for (SpreadPageLayout.Spread spread : doc.spreads()) {
            for (SpreadPageLayout.PageSide side : List.of(spread.left(), spread.right())) {
                for (GuidePageLayout.Placed placed : side.blocks()) {
                    if (placed instanceof GuidePageLayout.PlacedHeading heading
                            && heading.lines().stream().flatMap(l -> l.pieces().stream())
                            .anyMatch(p -> p.text().contains("Late"))) {
                        expected = spread.spreadIndex();
                    }
                }
            }
        }
        assertTrue(expected > 0, "the heading should sit past the first spread");
        assertEquals(expected, SpreadPageLayout.spreadIndexOfHeading(doc, 0));
        assertEquals(-1, SpreadPageLayout.spreadIndexOfHeading(doc, 9));
    }

    @Test
    void subpagesColumnLayoutListsTheChapterRows() {
        Fake fake = new Fake();
        fake.subpageRows = List.of(
                new GuidePageLayout.Related("basics/a", "Alpha", false),
                new GuidePageLayout.Related("basics/b", "Beta", true));
        GuidePageLayout.Page page = columnLayout(parse("{subpages}"), fake);
        assertEquals("", fake.lastChapter);
        GuidePageLayout.PlacedSubPages sub = page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedSubPages)
                .map(b -> (GuidePageLayout.PlacedSubPages) b).findFirst().orElseThrow();
        assertEquals(List.of("basics/a", "basics/b"), sub.rows().stream().map(GuidePageLayout.SubRow::key).toList());
        assertEquals(List.of("Alpha", "Beta"), sub.rows().stream().map(GuidePageLayout.SubRow::title).toList());

        Fake other = new Fake();
        columnLayout(parse("{subpages:elsewhere}"), other);
        assertEquals("elsewhere", other.lastChapter);
    }

    @Test
    void tocInlineInAParagraphStaysAParagraph() {
        List<PageDoc.Block> inline = parse("see {toc} here");
        assertTrue(inline.stream().noneMatch(b -> b instanceof PageDoc.Toc), inline::toString);
        assertTrue(inline.get(0) instanceof PageDoc.Paragraph, inline::toString);

        List<PageDoc.Block> trailing = parse("{toc} and more words");
        assertTrue(trailing.stream().noneMatch(b -> b instanceof PageDoc.Toc), trailing::toString);

        List<PageDoc.Block> sub = parse("pages {subpages} below");
        assertTrue(sub.stream().noneMatch(b -> b instanceof PageDoc.SubPages), sub::toString);
    }

    @Test
    void tocInATableHeaderDoesNotBreakTheTable() {
        List<PageDoc.Block> blocks = parse("| {toc} | B |\n|---|---|\n| 1 | 2 |");
        assertEquals(1, blocks.size(), blocks::toString);
        PageDoc.Table table = assertEqualsTable(blocks.get(0));
        assertEquals(1, table.rows().size());
        assertEquals(2, table.headers().size());
    }

    private static PageDoc.Table assertEqualsTable(PageDoc.Block block) {
        assertTrue(block instanceof PageDoc.Table, () -> "expected a table, got " + block);
        return (PageDoc.Table) block;
    }

    @Test
    void keyOnlyAndRecipeOnlyHeadingsKeepTocAndJumpOrdinalsAligned() {
        List<PageDoc.TocEntry> entries = PageDoc.tocEntries(parse("# {key:key.jump}\ntext\n## Beta"));
        assertEquals(2, entries.size(), entries::toString);
        assertEquals("key.jump", entries.get(0).title());
        assertEquals("Beta", entries.get(1).title());

        GuidePageLayout.Page page = columnLayout(parse("# {key:key.jump}\ntext\n## Beta"), new Fake());
        int listed = 0;
        for (GuidePageLayout.Placed placed : page.blocks()) {
            if (placed instanceof GuidePageLayout.PlacedHeading heading
                    && GuidePageLayout.headingHasWords(heading)) {
                listed++;
            }
        }
        assertEquals(entries.size(), listed, "the jump numbering must match the toc numbering");

        List<PageDoc.TocEntry> recipeEntries = PageDoc.tocEntries(
                parse("# {recipe:minecraft:apple}\n## Beta"));
        assertEquals(2, recipeEntries.size(), recipeEntries::toString);
    }

    @Test
    void tocInsideARowListsTheWholePagesHeadings() {
        List<PageDoc.Block> blocks = parse("# Alpha\n:::row\n{toc}\n:::col\n# Beta\n:::\n");
        assertEquals(List.of("Alpha", "Beta"),
                PageDoc.tocEntries(blocks).stream().map(PageDoc.TocEntry::title).toList());

        GuidePageLayout.Page page = columnLayout(blocks, new Fake());
        GuidePageLayout.PlacedRow row = page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedRow)
                .map(b -> (GuidePageLayout.PlacedRow) b).findFirst().orElseThrow();
        GuidePageLayout.PlacedToc toc = row.columns().stream()
                .flatMap(c -> c.blocks().stream())
                .filter(b -> b instanceof GuidePageLayout.PlacedToc)
                .map(b -> (GuidePageLayout.PlacedToc) b).findFirst().orElseThrow();
        assertEquals(2, toc.rows().size());
        assertEquals(0, toc.rows().get(0).headingOrdinal());
        assertEquals(1, toc.rows().get(1).headingOrdinal());
    }

    // ------------------------------------------------------------------ tables

    @Test
    void aMarkdownTableParsesWithItsAlignments() {
        List<PageDoc.Block> blocks = parse("| Name | Mass | Note |\n|:---|---:|:---:|\n"
                + "| Iron | 7 | x |\n| {item:minecraft:gold_ingot} | 19 | y |");
        assertEquals(1, blocks.size(), blocks::toString);
        PageDoc.Table table = (PageDoc.Table) blocks.get(0);
        assertEquals(3, table.headers().size());
        assertEquals("Name", textOf(table.headers().get(0)));
        assertEquals(List.of(PageDoc.Align.LEFT, PageDoc.Align.RIGHT, PageDoc.Align.CENTER), table.aligns());
        assertEquals(2, table.rows().size());
        assertEquals("7", textOf(table.rows().get(0).get(1)));
        assertTrue(table.rows().get(1).get(0).stream()
                .anyMatch(t -> t.kind() == FtbText.Token.Kind.ITEM
                        && t.target().equals("minecraft:gold_ingot")));
    }

    @Test
    void tableColumnLayoutFitsTheColumn() {
        List<PageDoc.Block> blocks = parse("| Name | Mass |\n|:---|---:|\n| Iron | 7 |\n| Gold | 19 |");
        GuidePageLayout.Page page = columnLayout(blocks, new Fake());
        GuidePageLayout.PlacedTable table = page.blocks().stream()
                .filter(b -> b instanceof GuidePageLayout.PlacedTable)
                .map(b -> (GuidePageLayout.PlacedTable) b).findFirst().orElseThrow();
        assertTrue(table.w() <= page.contentW(), table.w() + " past " + page.contentW());
        assertEquals(2, table.colWidths().size());
        assertTrue(table.colWidths().stream().allMatch(w -> w >= 24), table.colWidths()::toString);
        assertEquals(3, table.rows().size());
        assertTrue(table.rows().get(0).header());
        assertFalse(table.rows().get(1).header());
    }

    @Test
    void tableSpreadRepeatsTheHeaderOnEveryChunk() {
        List<List<FtbText.Token>> headers = List.of(
                List.of(FtbText.Token.text("Name")), List.of(FtbText.Token.text("Mass")));
        List<List<List<FtbText.Token>>> rows = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            rows.add(List.of(List.of(FtbText.Token.text("Ore" + i)), List.of(FtbText.Token.text("7"))));
        }
        PageDoc.Table table = new PageDoc.Table(headers, rows, List.of(PageDoc.Align.LEFT, PageDoc.Align.RIGHT));
        SpreadPageLayout.Document doc = spreadLayout(List.of(table), new Fake());

        List<GuidePageLayout.PlacedTable> chunks = new ArrayList<>();
        for (SpreadPageLayout.PageSide side : pages(doc)) {
            for (GuidePageLayout.Placed placed : side.blocks()) {
                if (placed instanceof GuidePageLayout.PlacedTable placedTable) {
                    chunks.add(placedTable);
                }
            }
        }
        assertTrue(chunks.size() >= 2, "40 rows should split across pages: " + chunks.size());
        int dataRows = 0;
        for (GuidePageLayout.PlacedTable chunk : chunks) {
            assertTrue(chunk.rows().get(0).header(), "every chunk opens with the header row");
            assertEquals(1, chunk.rows().stream().filter(GuidePageLayout.TableRow::header).count());
            dataRows += chunk.rows().stream().filter(r -> !r.header()).count();
        }
        assertEquals(40, dataRows);
    }

    // ------------------------------------------------------------------ macros

    @Test
    void macrosExpandPercentAndBraceForms() {
        Map<String, String> macros = Map.of("iron", "FE", "iron_ingot", "INGOT");
        assertEquals("INGOT and FE", PageMacros.expand("%iron_ingot% and %iron%", macros));
        assertEquals("INGOT", PageMacros.expand("{macro:iron_ingot}", macros));
        assertEquals("plain", PageMacros.expand("plain", macros));
    }

    @Test
    void macrosFollowChainsAndStopOnCycles() {
        assertEquals("Z", PageMacros.expand("%a%", Map.of("a", "%b%", "b", "Z")));
        assertEquals("%a%", PageMacros.expand("%a%", Map.of("a", "%b%", "b", "%a%")));
        String self = PageMacros.expand("%a%", Map.of("a", "%a% x"));
        assertTrue(self.length() <= PageMacros.MAX_OUTPUT);
        assertTrue(self.endsWith("x"));
    }

    @Test
    void macroExpansionIsCapped() {
        String big = PageMacros.expand("%a%%a%", Map.of("a", "x".repeat(40_000)));
        assertEquals(PageMacros.MAX_OUTPUT, big.length());
        assertEquals("", PageMacros.expand(null, Map.of("a", "x")));
        assertEquals("x", PageMacros.expand("x", null));
        assertEquals("x", PageMacros.expand("x", Map.of()));
    }

    // ------------------------------------------------------------------ templates

    @Test
    void templatesFillArgumentsAndDefaults() {
        Map<String, String> templates = Map.of("test:card", "Name: {{name}} ({{kind|item}})");
        assertEquals("Name: Iron (raw ore)\nnext",
                PageTemplates.expand("{template:test:card name=Iron kind=\"raw ore\"}\nnext", templates::get));
        assertEquals("Name: Iron (item)",
                PageTemplates.expand("{template:test:card name=Iron}", templates::get));
        assertEquals("Name:  (item)",
                PageTemplates.expand("{template:test:card}", templates::get));
    }

    @Test
    void templatesNestAndRingsStop() {
        Map<String, String> templates = Map.of(
                "test:inner", "IN {{v}}",
                "test:outer", "OUT\n{template:test:inner v={{v}}}",
                "test:loop", "{template:test:loop}");
        assertEquals("OUT\nIN deep", PageTemplates.expand("{template:test:outer v=deep}", templates::get));
        assertEquals("", PageTemplates.expand("{template:test:loop}", templates::get));
    }

    @Test
    void templatesStopAtTheDepthCapAndLeaveMissingOnesEmpty() {
        Map<String, String> templates = Map.of(
                "test:a", "{template:test:b}",
                "test:b", "{template:test:c}",
                "test:c", "{template:test:d}",
                "test:d", "{template:test:e}",
                "test:e", "END");
        assertFalse(PageTemplates.expand("{template:test:a}", templates::get).contains("END"));
        assertEquals("a\n\nb", PageTemplates.expand("a\n{template:test:none}\nb", templates::get));
        assertEquals("x {template:test:a} y", PageTemplates.expand("x {template:test:a} y", templates::get));
    }

    @Test
    void templateExpansionIsCapped() {
        String big = PageTemplates.expand("{template:test:big}", id -> "x".repeat(70_000));
        assertEquals(PageTemplates.MAX_OUTPUT, big.length());
    }

    @Test
    void delimitedMacroKeysExpandVerbatimWhileBareWordsRequireMarkers() {
        Map<String, String> macros = Map.of("$(brand)", "**Workshop**", "iron", "Steel");
        assertEquals("**Workshop** uses iron and Steel",
                PageMacros.expand("$(brand) uses iron and %iron%", macros));
    }
}
