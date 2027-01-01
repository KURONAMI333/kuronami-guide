package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The guide page's one column: every description construct maps to exactly one block. */
class PageDocTest {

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

    @Test
    void headingLevels() {
        List<PageDoc.Block> blocks = parse("# One\n## Two\n### Three");
        assertEquals(3, blocks.size());
        assertEquals(1, ((PageDoc.Heading) blocks.get(0)).level());
        assertEquals(2, ((PageDoc.Heading) blocks.get(1)).level());
        assertEquals(3, ((PageDoc.Heading) blocks.get(2)).level());
        assertEquals("One", textOf(((PageDoc.Heading) blocks.get(0)).tokens()));
        assertEquals("Two", textOf(((PageDoc.Heading) blocks.get(1)).tokens()));
        assertEquals("Three", textOf(((PageDoc.Heading) blocks.get(2)).tokens()));
    }

    @Test
    void sectionAnchorsMatchHeadingsBySlugTextAndPrefix() {
        List<PageDoc.Block> blocks = parse("# Getting Started\n## 鉄の作り方\n## Smelting Basics");
        // slug and folded-text forms name the first heading
        assertEquals(0, PageDoc.matchHeadingIndex(blocks, "getting-started"));
        assertEquals(0, PageDoc.matchHeadingIndex(blocks, "Getting Started"));
        assertEquals(0, PageDoc.matchHeadingIndex(blocks, "GETTING STARTED"));
        // a Japanese heading answers to its own text
        assertEquals(1, PageDoc.matchHeadingIndex(blocks, "鉄の作り方"));
        // a prefix of the folded text (or of its slug) reaches the heading it starts
        assertEquals(2, PageDoc.matchHeadingIndex(blocks, "smelting"));
        assertEquals(2, PageDoc.matchHeadingIndex(blocks, "Smelt"));
        assertEquals(2, PageDoc.matchHeadingIndex(blocks, "smelting-basics"));
        // nothing answers, or nothing was asked
        assertEquals(-1, PageDoc.matchHeadingIndex(blocks, "missing"));
        assertEquals(-1, PageDoc.matchHeadingIndex(blocks, ""));
        assertEquals(-1, PageDoc.matchHeadingIndex(blocks, null));
        assertEquals(-1, PageDoc.matchHeadingIndex(null, "x"));
        assertEquals(-1, PageDoc.matchHeadingIndex(List.of(), "x"));
    }

    @Test
    void aHashWithoutSpaceStaysAParagraph() {
        List<PageDoc.Block> blocks = parse("##NoSpace");
        assertEquals(1, blocks.size());
        assertTrue(blocks.get(0) instanceof PageDoc.Paragraph);
        assertEquals("##NoSpace", textOf(((PageDoc.Paragraph) blocks.get(0)).tokens()));
    }

    @Test
    void bulletMarkers() {
        List<PageDoc.Block> blocks = parse("- dash\n* star\n・dot");
        assertEquals(3, blocks.size());
        for (PageDoc.Block block : blocks) {
            assertTrue(block instanceof PageDoc.Bullet, "expected a bullet: " + block);
        }
        assertEquals("dash", textOf(((PageDoc.Bullet) blocks.get(0)).tokens()));
        assertEquals("star", textOf(((PageDoc.Bullet) blocks.get(1)).tokens()));
        assertEquals("dot", textOf(((PageDoc.Bullet) blocks.get(2)).tokens()));
    }

    @Test
    void aStarWithoutSpaceStaysAParagraph() {
        assertTrue(parse("*star").get(0) instanceof PageDoc.Paragraph);
    }

    @Test
    void anIndentedOrDecoratedBulletIsStillABullet() {
        List<PageDoc.Block> blocks = parse("  - indented\n§7- coloured\n- {item:minecraft:iron_ingot} text");
        assertEquals(3, blocks.size());
        for (PageDoc.Block block : blocks) {
            assertTrue(block instanceof PageDoc.Bullet, "expected a bullet: " + block);
        }
        assertEquals("indented", textOf(((PageDoc.Bullet) blocks.get(0)).tokens()));
        assertEquals("§7coloured", textOf(((PageDoc.Bullet) blocks.get(1)).tokens()),
                "the colour code in front of the marker stays on the text");
        List<FtbText.Token> item = ((PageDoc.Bullet) blocks.get(2)).tokens();
        assertEquals(FtbText.Token.Kind.ITEM, item.get(0).kind());
        assertEquals("minecraft:iron_ingot", item.get(0).target());
    }

    @Test
    void rulesAndItalicsAreNotBullets() {
        assertTrue(parse("---").get(0) instanceof PageDoc.Rule);
        assertTrue(parse("***").get(0) instanceof PageDoc.Rule);
        assertTrue(parse("*italic*").get(0) instanceof PageDoc.Paragraph);
        assertTrue(parse("**bold**").get(0) instanceof PageDoc.Paragraph);
    }

    @Test
    void calloutsGroupAndKeepTheirKind() {
        List<PageDoc.Block> normal = parse("> one\n> two");
        assertEquals(1, normal.size());
        PageDoc.Callout callout = (PageDoc.Callout) normal.get(0);
        assertFalse(callout.warning());
        assertEquals(2, callout.lines().size());
        assertEquals("one", textOf(callout.lines().get(0)));
        assertEquals("two", textOf(callout.lines().get(1)));

        List<PageDoc.Block> warning = parse("> ! careful\n>! also");
        assertEquals(1, warning.size());
        PageDoc.Callout warn = (PageDoc.Callout) warning.get(0);
        assertTrue(warn.warning());
        assertEquals(2, warn.lines().size());
        assertEquals("careful", textOf(warn.lines().get(0)));
        assertEquals("also", textOf(warn.lines().get(1)));
    }

    @Test
    void aChangeOfCalloutKindStartsANewBlock() {
        List<PageDoc.Block> blocks = parse("> note\n> ! warn");
        assertEquals(2, blocks.size());
        assertFalse(((PageDoc.Callout) blocks.get(0)).warning());
        assertTrue(((PageDoc.Callout) blocks.get(1)).warning());
    }

    @Test
    void rules() {
        List<PageDoc.Block> blocks = parse("---\ntext\n***");
        assertEquals(3, blocks.size());
        assertTrue(blocks.get(0) instanceof PageDoc.Rule);
        assertTrue(blocks.get(1) instanceof PageDoc.Paragraph);
        assertTrue(blocks.get(2) instanceof PageDoc.Rule);
    }

    @Test
    void boldBecomesMarkupAndAnUnclosedMarkerStays() {
        String paired = textOf(((PageDoc.Paragraph) parse("a **bold** b").get(0)).tokens());
        assertEquals("a \u00a7lbold\u00a7r b", paired);
        String unclosed = textOf(((PageDoc.Paragraph) parse("a **bold b").get(0)).tokens());
        assertEquals("a **bold b", unclosed);
    }

    @Test
    void aBlankLineIsAParagraphBreakAndASingleNewlineIsNot() {
        List<PageDoc.Block> tight = parse("one\ntwo");
        assertEquals(2, tight.size());
        assertFalse(((PageDoc.Paragraph) tight.get(0)).paragraphBreak());
        assertFalse(((PageDoc.Paragraph) tight.get(1)).paragraphBreak());

        List<PageDoc.Block> spaced = parse("one\n\ntwo");
        assertEquals(2, spaced.size());
        assertFalse(((PageDoc.Paragraph) spaced.get(0)).paragraphBreak());
        assertTrue(((PageDoc.Paragraph) spaced.get(1)).paragraphBreak());
    }

    @Test
    void aSceneStandaloneSplitsSurroundingText() {
        List<PageDoc.Block> blocks = parse("before {scene:test:machines/press} after");
        assertEquals(3, blocks.size());
        assertTrue(blocks.get(0) instanceof PageDoc.Paragraph);
        assertTrue(blocks.get(1) instanceof PageDoc.Scene);
        assertTrue(blocks.get(2) instanceof PageDoc.Paragraph);
        assertEquals("test:machines/press", ((PageDoc.Scene) blocks.get(1)).target());
        assertEquals("before ", textOf(((PageDoc.Paragraph) blocks.get(0)).tokens()));
        assertEquals(" after", textOf(((PageDoc.Paragraph) blocks.get(2)).tokens()));
    }

    @Test
    void anImageKeepsItsDeclaredSize() {
        List<PageDoc.Block> blocks = parse("x {image:test:textures/gui/pic.png width:150 height:90} y");
        assertEquals(3, blocks.size());
        PageDoc.Image image = (PageDoc.Image) blocks.get(1);
        assertEquals("test:textures/gui/pic.png", image.target());
        assertEquals(150, image.width());
        assertEquals(90, image.height());
    }

    @Test
    void anEmbedBecomesARecipeRow() {
        List<PageDoc.Block> blocks = parse("x {embed:minecraft:iron_pickaxe} y");
        assertEquals(3, blocks.size());
        assertTrue(blocks.get(1) instanceof PageDoc.RecipeRow);
        assertEquals("minecraft:iron_pickaxe", ((PageDoc.RecipeRow) blocks.get(1)).target());
    }

    @Test
    void aLineOfOnlyWhitespaceTokensIsDropped() {
        List<PageDoc.Block> blocks = parse("one\n   \ntwo");
        assertEquals(2, blocks.size());
        assertTrue(((PageDoc.Paragraph) blocks.get(1)).paragraphBreak());
    }

    @Test
    void anEmptyDescriptionHasNoBlocks() {
        assertTrue(PageDoc.parse(List.of()).isEmpty());
        assertTrue(parse("").isEmpty());
    }

    @Test
    void flavourLinesGroupAndTheirSignatureLeavesTheLines() {
        List<PageDoc.Block> blocks = parse("> ~ The forge remembers every hammer.\n> ~ -- Old Marta");
        assertEquals(1, blocks.size());
        PageDoc.Flavor flavor = (PageDoc.Flavor) blocks.get(0);
        assertEquals(1, flavor.lines().size());
        assertEquals("The forge remembers every hammer.", textOf(flavor.lines().get(0)));
        assertTrue(flavor.attribution() != null, "the signed line is the attribution");
        assertEquals("Old Marta", textOf(flavor.attribution()));
    }

    @Test
    void flavourWithoutASignatureHasNoAttribution() {
        List<PageDoc.Block> blocks = parse(">~ First voice.\n>~ Second voice.");
        assertEquals(1, blocks.size());
        PageDoc.Flavor flavor = (PageDoc.Flavor) blocks.get(0);
        assertEquals(2, flavor.lines().size());
        assertEquals("First voice.", textOf(flavor.lines().get(0)));
        assertEquals("Second voice.", textOf(flavor.lines().get(1)));
        assertEquals(null, flavor.attribution());
    }

    @Test
    void flavourWithAnEmDashSignature() {
        List<PageDoc.Block> blocks = parse("> ~ A quiet line.\n> ~ — a quiet hand");
        assertEquals(1, blocks.size());
        PageDoc.Flavor flavor = (PageDoc.Flavor) blocks.get(0);
        assertEquals(1, flavor.lines().size());
        assertEquals("A quiet line.", textOf(flavor.lines().get(0)));
        assertEquals("a quiet hand", textOf(flavor.attribution()));
    }

    @Test
    void aPlainCalloutAfterFlavourStaysACallout() {
        List<PageDoc.Block> blocks = parse("> ~ flavour\n> note");
        assertEquals(2, blocks.size());
        assertTrue(blocks.get(0) instanceof PageDoc.Flavor);
        assertTrue(blocks.get(1) instanceof PageDoc.Callout);
    }

    @Test
    void aPartBecomesAPartRowWithItsArguments() {
        List<PageDoc.Block> blocks = parse("{part:test:machine_slots machine=fantasyindustrial:press label=\"steam press\"}");
        assertEquals(1, blocks.size());
        PageDoc.PartRow row = (PageDoc.PartRow) blocks.get(0);
        assertEquals("test:machine_slots", row.target());
        assertEquals("fantasyindustrial:press", row.args().get("machine"));
        assertEquals("steam press", row.args().get("label"));
    }

    @Test
    void aPartSplitsSurroundingTextLikeAnEmbed() {
        List<PageDoc.Block> blocks = parse("x {part:test:meter level=3} y");
        assertEquals(3, blocks.size());
        assertTrue(blocks.get(1) instanceof PageDoc.PartRow);
        assertEquals("3", ((PageDoc.PartRow) blocks.get(1)).args().get("level"));
    }

    @Test
    void aRepeatedPartArgumentKeepsItsLastValue() {
        List<PageDoc.Block> blocks = parse("{part:test:meter level=1 level=2}");
        assertEquals("2", ((PageDoc.PartRow) blocks.get(0)).args().get("level"));
    }

    @Test
    void malformedPartSyntaxStaysProse() {
        for (String raw : List.of(
                "{part:test:meter level}",
                "{part:test:meter level=}",
                "{part:test:meter label=\"unclosed}",
                "{part: level=1}",
                "{part:TEST:meter level=1}")) {
            List<PageDoc.Block> blocks = parse(raw);
            assertEquals(1, blocks.size(), raw);
            assertTrue(blocks.get(0) instanceof PageDoc.Paragraph, raw + " -> " + blocks.get(0));
            assertTrue(textOf(((PageDoc.Paragraph) blocks.get(0)).tokens()).contains("{part:"), raw);
        }
    }

    @Test
    void aSceneAloneIsOneBlock() {
        List<PageDoc.Block> blocks = parse("{scene:test:one}");
        assertEquals(1, blocks.size());
        assertTrue(blocks.get(0) instanceof PageDoc.Scene);
    }

    @Test
    void aSpotlightTakesItsScaleFromScaleOrSize() {
        assertEquals(1.5f, ((PageDoc.Spotlight) parse("{spotlight:minecraft:iron_ingot scale=1.5}").get(0))
                .scale(), 0.001f);
        assertEquals(1.5f, ((PageDoc.Spotlight) parse("{spotlight:minecraft:iron_ingot size=large}").get(0))
                .scale(), 0.001f);
        assertEquals(1.5f, ((PageDoc.Spotlight) parse("{spotlight:minecraft:iron_ingot size=48px}").get(0))
                .scale(), 0.001f, "48px over a 32px base");
        assertEquals(2.0f, ((PageDoc.Spotlight) parse("{spotlight:minecraft:iron_ingot size=XL}").get(0))
                .scale(), 0.001f);
        assertEquals(1.0f, ((PageDoc.Spotlight) parse("{spotlight:minecraft:iron_ingot}").get(0))
                .scale(), 0.001f);
    }

    @Test
    void aSpotlightScaleIsClampedToItsRange() {
        assertEquals(3.0f, ((PageDoc.Spotlight) parse("{spotlight:minecraft:iron_ingot scale=9}").get(0))
                .scale(), 0.001f);
        assertEquals(0.5f, ((PageDoc.Spotlight) parse("{spotlight:minecraft:iron_ingot scale=0.1}").get(0))
                .scale(), 0.001f);
        assertEquals(1.0f, ((PageDoc.Spotlight) parse("{spotlight:minecraft:iron_ingot scale=nope}").get(0))
                .scale(), 0.001f, "an unreadable scale keeps the default");
        assertEquals(1.0f, new PageDoc.Spotlight(List.of(), "", "", true).scale(), 0.001f);
    }

    @Test
    void anItemGridTakesItsScaleFromScaleOrSize() {
        assertEquals(2.0f, ((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone scale=2.0}").get(0))
                .scale(), 0.001f);
        assertEquals(1.5f, ((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone size=large}").get(0))
                .scale(), 0.001f);
        assertEquals(2.0f, ((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone size=32}").get(0))
                .scale(), 0.001f, "32px over a 16px base");
        assertEquals(1.0f, ((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone}").get(0))
                .scale(), 0.001f);
    }

    @Test
    void anItemGridScaleIsClampedToItsRange() {
        assertEquals(3.0f, ((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone scale=9}").get(0))
                .scale(), 0.001f);
        assertEquals(0.75f, ((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone scale=0.1}").get(0))
                .scale(), 0.001f);
        assertEquals(1.0f, new PageDoc.ItemGrid(List.of(), 0).scale(), 0.001f);
    }

    @Test
    void anItemGridReadsItsLabelSwitch() {
        assertTrue(((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone labels=true}").get(0)).labels());
        assertTrue(((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone label=true}").get(0)).labels());
        assertFalse(((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone}").get(0)).labels());
        assertFalse(((PageDoc.ItemGrid) parse("{item_grid:minecraft:stone labels=false}").get(0)).labels());
        assertFalse(new PageDoc.ItemGrid(List.of(), 0).labels());
    }

    @Test
    void aLabelledItemAndAnItemNameCountAsHeadingWords() {
        assertFalse(PageDoc.headingListed(List.of(FtbText.Token.item("minecraft:iron_ingot", 1))),
                "an icon alone is no words");
        assertTrue(PageDoc.headingListed(List.of(FtbText.Token.item("minecraft:iron_ingot", 1,
                Map.of("label", "true")))));
        assertTrue(PageDoc.headingListed(List.of(FtbText.Token.item("minecraft:iron_ingot", 1,
                Map.of("badge", "true")))));
        assertTrue(PageDoc.headingListed(List.of(FtbText.Token.itemName("minecraft:iron_ingot"))));
    }

    @Test
    void inlineShorthandsCreateBadgeMarkAndUnderlineTokensWhileUnclosedStayLiteral() {
        PageDoc.Paragraph p = (PageDoc.Paragraph) parse("手順: `右クリック` で ==強火== にして __弱火__ を保つ").get(0);
        assertTrue(p.tokens().stream().anyMatch(t -> t.kind() == FtbText.Token.Kind.BADGE
                && "右クリック".equals(t.text()) && "neutral".equals(t.badgeTone())));
        assertTrue(p.tokens().stream().anyMatch(t -> t.kind() == FtbText.Token.Kind.MARK
                && "強火".equals(t.text()) && "accent".equals(t.markTone())));
        assertTrue(p.tokens().stream().anyMatch(t -> t.kind() == FtbText.Token.Kind.UNDERLINE
                && "弱火".equals(t.text())));

        // Unclosed backtick, highlight and underline stay literal
        assertEquals("a `unclosed", textOf(((PageDoc.Paragraph) parse("a `unclosed").get(0)).tokens()));
        assertEquals("a ==unclosed", textOf(((PageDoc.Paragraph) parse("a ==unclosed").get(0)).tokens()));
        assertEquals("a __unclosed", textOf(((PageDoc.Paragraph) parse("a __unclosed").get(0)).tokens()));
        assertTrue(((PageDoc.Paragraph) parse("a `unclosed").get(0)).tokens().stream()
                .noneMatch(t -> t.kind() == FtbText.Token.Kind.BADGE));
        assertTrue(((PageDoc.Paragraph) parse("a ==unclosed").get(0)).tokens().stream()
                .noneMatch(t -> t.kind() == FtbText.Token.Kind.MARK));
        assertTrue(((PageDoc.Paragraph) parse("a __unclosed").get(0)).tokens().stream()
                .noneMatch(t -> t.kind() == FtbText.Token.Kind.UNDERLINE));
    }

    @Test
    void doubleUnderscoreNeverMisfiresInsideIdentifiersOrBlankSpans() {
        for (String ident : List.of("foo__bar", "foo__bar__baz", "a_b_c", "minecraft:iron_ingot",
                "____", "__   __", "a __ b __ c")) {
            PageDoc.Paragraph p = (PageDoc.Paragraph) parse(ident).get(0);
            assertTrue(p.tokens().stream().noneMatch(t -> t.kind() == FtbText.Token.Kind.UNDERLINE),
                    "must not underline: " + ident + " -> " + p.tokens());
            assertEquals(ident, textOf(p.tokens()), "must stay intact: " + ident);
        }
        PageDoc.Paragraph jp = (PageDoc.Paragraph) parse("これは__重要語__です").get(0);
        assertTrue(jp.tokens().stream().anyMatch(t -> t.kind() == FtbText.Token.Kind.UNDERLINE
                && "重要語".equals(t.text())), "Japanese prose around __...__ parses cleanly: " + jp.tokens());
    }

    @Test
    void cardFenceParsesAttributesAndNestedBlocksAndPlaysNiceWithIfAndRow() {
        String doc = """
                :::card icon=minecraft:iron_ingot title="鉄インゴット" tag="素材" tone=accent style=bar
                基本の `精錬` 素材。
                - ==溶鉱炉== で焼く
                :::if reached:self
                解放済み
                :::
                :::
                """;
        List<PageDoc.Block> blocks = parse(doc);
        assertEquals(1, blocks.size());
        PageDoc.Card card = (PageDoc.Card) blocks.get(0);
        assertEquals("minecraft:iron_ingot", card.icon());
        assertEquals("鉄インゴット", card.title());
        assertEquals("素材", card.tag());
        assertEquals("accent", card.tone());
        assertEquals("bar", card.style());
        assertEquals(3, card.blocks().size());
        assertTrue(card.blocks().get(0) instanceof PageDoc.Paragraph);
        assertTrue(card.blocks().get(1) instanceof PageDoc.Bullet);
        assertTrue(card.blocks().get(2) instanceof PageDoc.Conditional);
        assertEquals("reached:self", ((PageDoc.Conditional) card.blocks().get(2)).condition());

        // Card nested inside :::if keeps its own :::
        String nested = ":::if reached:self\n:::card title=\"内側\"\n本文\n:::\n:::";
        List<PageDoc.Block> outer = parse(nested);
        assertEquals(1, outer.size());
        PageDoc.Conditional cond = (PageDoc.Conditional) outer.get(0);
        assertEquals(1, cond.thenBlocks().size());
        assertTrue(cond.thenBlocks().get(0) instanceof PageDoc.Card);
        assertEquals("内側", ((PageDoc.Card) cond.thenBlocks().get(0)).title());
    }
}
