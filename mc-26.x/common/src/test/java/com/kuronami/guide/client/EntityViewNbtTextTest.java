package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An {@code {entity_view:...}} token carrying dressing NBT: the token scan, the page block and the lang
 *  resolution of a translated name written into its quoted attribute. */
class EntityViewNbtTextTest {

    @Test
    void quotedNbtBracesDoNotCutTheToken() {
        String line = "{entity_view:minecraft:armor_stand nbt=\"{ArmorItems:[{id:\\\"minecraft:iron_helmet\\\"}]}\""
                + " name=\"Bob\"}";
        List<FtbText.Line> lines = FtbText.descriptionLines(line);
        assertEquals(1, lines.size(), lines.toString());
        assertEquals(1, lines.get(0).tokens().size(), lines.get(0).tokens().toString());
        FtbText.Token token = lines.get(0).tokens().get(0);
        assertEquals(FtbText.Token.Kind.ENTITY_VIEW, token.kind());
        assertEquals("minecraft:armor_stand", token.target());
        assertEquals("{ArmorItems:[{id:\"minecraft:iron_helmet\"}]}", token.args().get("nbt"));
        assertEquals("Bob", token.args().get("name"));

        List<PageDoc.Block> blocks = PageDoc.parse(lines);
        assertEquals(1, blocks.size(), blocks.toString());
        PageDoc.EntityView view = assertInstanceOf(PageDoc.EntityView.class, blocks.get(0));
        assertEquals("{ArmorItems:[{id:\"minecraft:iron_helmet\"}]}", view.nbt());
    }

    @Test
    void quotedBraceInAnotherTokensAttributeDoesNotCutItEither() {
        List<FtbText.Line> lines = FtbText.descriptionLines(
                "{spotlight:minecraft:apple text=\"a } b\"}");
        assertEquals(1, lines.get(0).tokens().size(), lines.get(0).tokens().toString());
        FtbText.Token token = lines.get(0).tokens().get(0);
        assertEquals(FtbText.Token.Kind.SPOTLIGHT, token.kind());
        assertEquals("a } b", token.args().get("text"));
    }

    @Test
    void langKeyInsideTokenAttributeResolvesWhenItFits() {
        Map<String, String> lang = Map.of("patchouli.testns.guide.entry.welcome.page.2.name", "装備スタンド");
        String resolved = ClientText.resolveMarkdownLangKeys(
                "{entity_view:minecraft:pig name=\"$(patchouli.testns.guide.entry.welcome.page.2.name)\"}",
                lang::get);
        assertEquals("{entity_view:minecraft:pig name=\"装備スタンド\"}", resolved);

        String paragraph = ClientText.resolveMarkdownLangKeys("Say $(patchouli.testns.guide.name) now",
                k -> "patchouli.testns.guide.name".equals(k) ? "はい" : null);
        assertEquals("Say はい now", paragraph);
    }

    @Test
    void langKeyWhoseWordingWouldBreakTheTokenStaysAsWritten() {
        String line = "{entity_view:minecraft:pig name=\"$(patchouli.testns.guide.name)\"}";
        String resolved = ClientText.resolveMarkdownLangKeys(line,
                k -> "bad \"quoted\" text");
        assertEquals(line, resolved);
        assertTrue(resolved.contains("$(patchouli.testns.guide.name)"));
    }
}
