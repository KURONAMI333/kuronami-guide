package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The description markup the details sheet draws, including the three link tokens and FTB Quests' image token. */
class FtbTextTest {

    private static List<FtbText.Token> tokens(String raw) {
        return FtbText.descriptionLines(raw).stream().flatMap(l -> l.tokens().stream()).toList();
    }

    @Test
    void colorsAndLineBreaks() {
        assertEquals("§aGreen", FtbText.legacyColors("&aGreen"));
        assertEquals("A & B", FtbText.legacyColors("A \\& B"));
        List<FtbText.Line> lines = FtbText.descriptionLines("one\\ntwo\nthree");
        assertEquals(3, lines.size());
        assertEquals("one", lines.get(0).tokens().get(0).text());
        assertEquals("three", lines.get(2).tokens().get(0).text());
    }

    @Test
    void imageKeepsItsSizeAndUnknownPropertiesDoNotCostIt() {
        FtbText.Token image = tokens("before {image:test:textures/gui/pic.png width:150 height:90 align:center} after").stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.IMAGE).findFirst().orElseThrow();
        assertEquals("test:textures/gui/pic.png", image.target());
        assertEquals(150, image.width());
        assertEquals(90, image.height());
    }

    @Test
    void anImageTargetMustBeANamespacedTexturePath() {
        assertTrue(tokens("before {image:test:textures/gui/pic.png width:20} after").stream()
                .anyMatch(t -> t.kind() == FtbText.Token.Kind.IMAGE));
        for (String bad : List.of(
                "{image:https://example.com/pic.png}",
                "{image:test:\\pic.png}",
                "{image:/test:pic.png}",
                "{image:Test:pic.png}",
                "{image:test:}")) {
            assertTrue(tokens("x " + bad + " y").stream().noneMatch(t -> t.kind() == FtbText.Token.Kind.IMAGE),
                    "not an image: " + bad);
        }
    }

    @Test
    void linksCarryTargetAndLabel() {
        List<FtbText.Token> t = tokens("{open_url:https://example.com docs}{quest:two/iron The Iron Age}{recipe:minecraft:iron_ingot Iron}");
        assertEquals(FtbText.Token.Kind.OPEN_URL, t.get(0).kind());
        assertEquals("https://example.com", t.get(0).target());
        assertEquals("docs", t.get(0).text());
        assertEquals(FtbText.Token.Kind.QUEST, t.get(1).kind());
        assertEquals("two/iron", t.get(1).target());
        assertEquals("The Iron Age", t.get(1).text());
        assertEquals(FtbText.Token.Kind.RECIPE, t.get(2).kind());
        assertEquals("minecraft:iron_ingot", t.get(2).target());
    }

    @Test
    void anEmbedTokenIsSeparateFromTheRecipeLink() {
        List<FtbText.Token> t = tokens("{recipe:minecraft:iron_ingot Iron} then {embed:minecraft:iron_pickaxe}");
        assertEquals(FtbText.Token.Kind.RECIPE, t.get(0).kind());
        FtbText.Token embed = t.stream().filter(v -> v.kind() == FtbText.Token.Kind.RECIPE_EMBED).findFirst().orElseThrow();
        assertEquals("minecraft:iron_pickaxe", embed.target());
        for (String bad : List.of("{embed:}", "{embed:https://example.com/x}", "{embed:Test:Thing}", "{embed:minecraft:}")) {
            assertTrue(tokens("x " + bad + " y").stream().noneMatch(v -> v.kind() == FtbText.Token.Kind.RECIPE_EMBED),
                    "not an embed: " + bad);
        }
    }

    @Test
    void anEmbedTokenCarriesCommasTagsCategoriesAndLimits() {
        List<FtbText.Token> multi = tokens("{embed:minecraft:a, minecraft:b}");
        FtbText.Token first = multi.stream()
                .filter(v -> v.kind() == FtbText.Token.Kind.RECIPE_EMBED).findFirst().orElseThrow();
        assertEquals("minecraft:a,minecraft:b", first.target());
        List<FtbText.Token> tagged = tokens("{embed:#forge:ingots/iron limit=4}");
        assertEquals("#forge:ingots/iron limit=4", tagged.stream()
                .filter(v -> v.kind() == FtbText.Token.Kind.RECIPE_EMBED).findFirst().orElseThrow().target());
        List<FtbText.Token> typed = tokens("{embed:type:minecraft:smelting}");
        assertEquals("type:minecraft:smelting", typed.stream()
                .filter(v -> v.kind() == FtbText.Token.Kind.RECIPE_EMBED).findFirst().orElseThrow().target());
        assertTrue(tokens("{embed:Test:Thing, minecraft:}").stream()
                .noneMatch(v -> v.kind() == FtbText.Token.Kind.RECIPE_EMBED));
    }

    @Test
    void aSceneTokenNamesItsFileAndStandsAlone() {
        List<FtbText.Line> lines = FtbText.descriptionLines("{scene:test:machines/press}");
        assertFalse(lines.get(0).blank(), "a line with only a scene is not a paragraph break");
        FtbText.Token scene = lines.get(0).tokens().stream()
                .filter(v -> v.kind() == FtbText.Token.Kind.SCENE).findFirst().orElseThrow();
        assertEquals("test:machines/press", scene.target());
        for (String bad : List.of("{scene:}", "{scene:Test:Press}", "{scene:https://example.com/x}")) {
            assertTrue(tokens("x " + bad + " y").stream().noneMatch(v -> v.kind() == FtbText.Token.Kind.SCENE),
                    "not a scene: " + bad);
        }
    }

    @Test
    void anItemTokenCarriesItsIdAndCount() {
        List<FtbText.Token> t = tokens("bring {item:minecraft:diamond} and {item:minecraft:iron_ingot 4} or {item:coal x8}");
        assertEquals(FtbText.Token.Kind.ITEM, t.get(1).kind());
        assertEquals("minecraft:diamond", t.get(1).target());
        assertEquals(1, t.get(1).count());
        assertEquals("minecraft:iron_ingot", t.get(3).target());
        assertEquals(4, t.get(3).count());
        assertEquals("coal", t.get(5).target());
        assertEquals(8, t.get(5).count());
    }

    @Test
    void anItemTokenCanCarryItsLiveLabel() {
        FtbText.Token plain = tokens("{item:minecraft:iron_ingot}").get(0);
        assertEquals(FtbText.Token.Kind.ITEM, plain.kind());
        assertFalse(plain.hasItemLabel(), "the icon alone is the old behaviour");
        assertEquals(1, plain.count());
        FtbText.Token counted = tokens("{item:minecraft:iron_ingot 4}").get(0);
        assertFalse(counted.hasItemLabel());
        assertEquals(4, counted.count());

        FtbText.Token label = tokens("{item:minecraft:iron_ingot label}").get(0);
        assertTrue(label.hasItemLabel());
        assertEquals(1, label.count());
        FtbText.Token countAndLabel = tokens("{item:minecraft:iron_ingot 4 label}").get(0);
        assertTrue(countAndLabel.hasItemLabel());
        assertEquals(4, countAndLabel.count());
        FtbText.Token labelThenCount = tokens("{item:minecraft:iron_ingot label 4}").get(0);
        assertTrue(labelThenCount.hasItemLabel());
        assertEquals(4, labelThenCount.count());
        assertTrue(tokens("{item:minecraft:iron_ingot name}").get(0).hasItemLabel());
        assertTrue(tokens("{item:minecraft:iron_ingot label=yes}").get(0).hasItemLabel());
        assertFalse(tokens("{item:minecraft:iron_ingot label=false}").get(0).hasItemLabel());
        FtbText.Token tagged = tokens("{tag:minecraft:planks label}").get(0);
        assertEquals("#minecraft:planks", tagged.target());
        assertTrue(tagged.hasItemLabel());
    }

    @Test
    void anItemNameTokenCarriesItsTargetWithoutAnIcon() {
        FtbText.Token named = tokens("{item_name:minecraft:iron_ingot}").get(0);
        assertEquals(FtbText.Token.Kind.ITEM_NAME, named.kind());
        assertEquals("minecraft:iron_ingot", named.target());
        FtbText.Token tagged = tokens("{item_name:#minecraft:planks}").get(0);
        assertEquals(FtbText.Token.Kind.ITEM_NAME, tagged.kind());
        assertEquals("#minecraft:planks", tagged.target());
        for (String bad : List.of("{item_name:}", "{item_name:Test:Thing}", "{item_name:https://example.com/x}")) {
            assertTrue(tokens("x " + bad + " y").stream().noneMatch(t -> t.kind() == FtbText.Token.Kind.ITEM_NAME),
                    "not an item name: " + bad);
        }
    }

    @Test
    void anEntityTokenCarriesItsId() {
        List<FtbText.Token> t = tokens("clear {entity:minecraft:zombie} and {entity:skeleton}");
        assertEquals(FtbText.Token.Kind.ENTITY, t.get(1).kind());
        assertEquals("minecraft:zombie", t.get(1).target());
        assertEquals("skeleton", t.get(3).target());
    }

    @Test
    void anEntityIdThatCouldNotParseStaysProse() {
        for (String bad : List.of("{entity:https://example.com/x}", "{entity:Zombie}", "{entity:}", "{entity:minecraft:}")) {
            assertTrue(tokens("x " + bad + " y").stream().noneMatch(t -> t.kind() == FtbText.Token.Kind.ENTITY),
                    "not an entity: " + bad);
        }
    }

    @Test
    void anItemIdThatCouldNotParseStaysProse() {
        for (String bad : List.of("{item:https://example.com/x}", "{item:Test:Diamond}", "{item:}", "{item:minecraft:}")) {
            assertTrue(tokens("x " + bad + " y").stream().noneMatch(t -> t.kind() == FtbText.Token.Kind.ITEM),
                    "not an item: " + bad);
        }
        assertEquals(9999, tokens("{item:minecraft:diamond 10000}").get(0).count());
        assertEquals(1, tokens("{item:minecraft:diamond many}").get(0).count());
    }

    @Test
    void anItemAloneIsNotABlankLine() {
        List<FtbText.Line> lines = FtbText.descriptionLines("{item:minecraft:diamond}\\n\\ntext");
        assertFalse(lines.get(0).blank());
        assertTrue(lines.get(1).blank());
    }

    @Test
    void pageBreakIsAParagraphAndTrailingBlankLinesGo() {
        List<FtbText.Line> lines = FtbText.descriptionLines("first {@pagebreak} second\\n\\n");
        assertEquals(3, lines.size());
        assertTrue(lines.get(1).blank());
        assertEquals(" second", lines.get(2).tokens().get(0).text());
    }

    @Test
    void unknownBracesStayProse() {
        assertEquals("use {unknown:thing} here", tokens("use {unknown:thing} here").get(0).text());
    }

    @Test
    void jsonLinesAreResolvedOneByOne() {
        String raw = "plain &aone\n{\"text\":\"json\"}\n[{\"text\":\"array\"}]\nlast";
        String out = FtbText.resolveJsonLines(raw, line ->
                line.startsWith("{\"text\"") || line.startsWith("[{") ? "<component>" : null);
        assertEquals("plain &aone\n<component>\n<component>\nlast", out);
    }

    @Test
    void aLineThatIsOnlyPartlyJsonStaysAsWritten() {
        String raw = "before {\"text\":\"json\"} after";
        assertEquals(raw, FtbText.resolveJsonLines(raw, line -> "<component>"));
    }

    @Test
    void bracketedPlainTextIsNotAnArray() {
        String raw = "[Optional]\n[{\"text\":\"array\"}]\nplain [brackets]";
        String out = FtbText.resolveJsonLines(raw, line -> line.startsWith("[{") ? "<component>" : null);
        assertEquals("[Optional]\n<component>\nplain [brackets]", out);
    }

    @Test
    void aComponentFormattedOverLinesIsResolvedWhole() {
        String array = "[\n  {\"text\": \"one\"},\n  {\"text\": \"two\"}\n]";
        assertEquals("<component>", FtbText.resolveJsonLines(array,
                text -> text.startsWith("[") && text.indexOf('\n') >= 0 ? "<component>" : null));
        String object = "{\n  \"text\": \"one\",\n  \"color\": \"red\"\n}";
        assertEquals("<component>", FtbText.resolveJsonLines(object,
                text -> text.startsWith("{") && text.indexOf('\n') >= 0 ? "<component>" : null));
    }

    @Test
    void wrappingKeepsTheColourAndBreaksLongWords() {
        assertEquals(List.of("§aone ", "§atwo ", "§athree"),
                FtbText.wrap("§aone two three", 5, 5, FtbTextTest::visibleWidth));
        assertEquals(List.of("§labcd", "§lefgh", "§lij"),
                FtbText.wrap("§labcdefghij", 4, 4, FtbTextTest::visibleWidth));
    }

    @Test
    void onlyAWordThatFitsAWholeLineMovesDown() {
        assertTrue(FtbText.movesFirstWordDown(8, "abcd x", 10, FtbTextTest::visibleWidth),
                "a short word that does not fit the rest of the line moves down");
        assertFalse(FtbText.movesFirstWordDown(8, "abcdefghijkl ", 10, FtbTextTest::visibleWidth),
                "a word wider than a whole line is broken where it stands");
        assertFalse(FtbText.movesFirstWordDown(0, "abcdefghijkl ", 10, FtbTextTest::visibleWidth),
                "nothing moves at the start of a line");
        assertFalse(FtbText.movesFirstWordDown(2, "ab cd", 10, FtbTextTest::visibleWidth),
                "a word that fits the rest of the line stays");
    }


    @Test
    void aTooltipDrawsAnOptionalTextureIconBeforeItsLabel() {
        List<FtbText.Token> t = tokens("{tip:Label|Hover|rice_to_meet_you:textures/mob_effect/upstream.png}");
        assertEquals(1, t.size());
        FtbText.Token tip = t.get(0);
        assertEquals(FtbText.Token.Kind.TOOLTIP, tip.kind());
        assertEquals("Label", tip.text());
        assertEquals("Hover", tip.target());
        assertEquals("rice_to_meet_you:textures/mob_effect/upstream.png", tip.tooltipIcon());
        assertEquals("ns:textures/a.png", FtbText.Token.tooltip("L", "H", "ns:textures/a.png").tooltipIcon());
    }

    @Test
    void aTwoArgumentTooltipHasNoIcon() {
        FtbText.Token tip = tokens("{tip:Label|Hover}").get(0);
        assertEquals(FtbText.Token.Kind.TOOLTIP, tip.kind());
        assertEquals("Label", tip.text());
        assertEquals("Hover", tip.target());
        assertEquals("", tip.tooltipIcon());
        assertEquals("", FtbText.Token.tooltip("Label", "Hover").tooltipIcon());
    }

    @Test
    void anInvalidTooltipIconPathStaysPartOfTheHoverText() {
        for (String bad : List.of(
                "ns:no_extension",
                "ns:textures/a b.png",
                "ns:../secret.png",
                "https://example.com/a.png",
                "Ns:textures/a.png",
                "ns:textures/A.png")) {
            FtbText.Token tip = tokens("{tip:Label|Hover|" + bad + "}").get(0);
            assertEquals(FtbText.Token.Kind.TOOLTIP, tip.kind(), bad);
            assertEquals("Hover|" + bad, tip.target(), bad);
            assertEquals("", tip.tooltipIcon(), bad);
        }
    }

    @Test
    void badgeTokensParseTextAndAllTones() {
        FtbText.Token plain = tokens("{badge:基本}").get(0);
        assertEquals(FtbText.Token.Kind.BADGE, plain.kind());
        assertEquals("基本", plain.text());
        assertEquals("neutral", plain.badgeTone());

        FtbText.Token accent = tokens("{badge:Step 1 tone=accent}").get(0);
        assertEquals(FtbText.Token.Kind.BADGE, accent.kind());
        assertEquals("Step 1", accent.text());
        assertEquals("accent", accent.badgeTone());

        FtbText.Token warn = tokens("{badge:\"火傷注意\" tone=warn}").get(0);
        assertEquals("火傷注意", warn.text());
        assertEquals("warn", warn.badgeTone());

        FtbText.Token ok = tokens("{badge:達成 tone=ok}").get(0);
        assertEquals("達成", ok.text());
        assertEquals("ok", ok.badgeTone());

        FtbText.Token fallback = tokens("{badge:Misc tone=unknown}").get(0);
        assertEquals("Misc", fallback.text());
        assertEquals("neutral", fallback.badgeTone());

        for (String bad : List.of("{badge:}", "{badge:   }", "{badge:tone=accent}", "{badge:\"unclosed}")) {
            assertTrue(tokens("x " + bad + " y").stream().noneMatch(t -> t.kind() == FtbText.Token.Kind.BADGE),
                    "not a badge: " + bad);
        }
    }

    @Test
    void markTokensParseTextAndTones() {
        FtbText.Token accent = tokens("{mark:重要ポイント}").get(0);
        assertEquals(FtbText.Token.Kind.MARK, accent.kind());
        assertEquals("重要ポイント", accent.text());
        assertEquals("accent", accent.markTone());

        FtbText.Token warn = tokens("{mark:焦げやすい tone=warn}").get(0);
        assertEquals(FtbText.Token.Kind.MARK, warn.kind());
        assertEquals("焦げやすい", warn.text());
        assertEquals("warn", warn.markTone());

        for (String bad : List.of("{mark:}", "{mark:   }", "{mark:tone=warn}")) {
            assertTrue(tokens("x " + bad + " y").stream().noneMatch(t -> t.kind() == FtbText.Token.Kind.MARK),
                    "not a mark: " + bad);
        }
    }

    @Test
    void anItemTokenCanCarryBadgeModeAndTone() {
        FtbText.Token neutral = tokens("{item:minecraft:iron_ingot badge}").get(0);
        assertEquals(FtbText.Token.Kind.ITEM, neutral.kind());
        assertEquals("minecraft:iron_ingot", neutral.target());
        assertTrue(neutral.hasItemBadge());
        assertEquals("neutral", neutral.itemBadgeTone());
        assertEquals(1, neutral.count());

        FtbText.Token accent = tokens("{item:minecraft:iron_ingot 4 badge tone=accent}").get(0);
        assertTrue(accent.hasItemBadge());
        assertEquals("accent", accent.itemBadgeTone());
        assertEquals(4, accent.count());

        FtbText.Token tagged = tokens("{tag:minecraft:planks badge tone=accent}").get(0);
        assertEquals("#minecraft:planks", tagged.target());
        assertTrue(tagged.hasItemBadge());
        assertEquals("accent", tagged.itemBadgeTone());

        FtbText.Token plain = tokens("{item:minecraft:iron_ingot label}").get(0);
        assertTrue(plain.hasItemLabel());
        assertFalse(plain.hasItemBadge());
    }

    private static int visibleWidth(String s) {
        return s.replaceAll("§.", "").length();
    }
}
