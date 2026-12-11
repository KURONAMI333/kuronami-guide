package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tree -> page and page -> tree keep the same node; both are written as quest links in the same way. */
class GuideLinksTest {

    @Test
    void nodeToPageAndBackLandsOnTheNodeItWasOpenedFrom() {
        String node = "guide:intro/forge";
        String treeLink = "{quest:" + node + " forge}";
        FtbText.Token fromTree = FtbText.descriptionLines(treeLink).stream()
                .flatMap(line -> line.tokens().stream())
                .filter(t -> t.kind() == FtbText.Token.Kind.QUEST)
                .findFirst().orElseThrow();
        String pageNode = GuideLinks.pageTarget(fromTree.target());
        assertEquals(node, pageNode);
        String pageLink = "{quest:" + GuideLinks.pageTarget(pageNode) + " Back to tree}";
        FtbText.Token fromPage = FtbText.descriptionLines(pageLink).stream()
                .flatMap(line -> line.tokens().stream())
                .filter(t -> t.kind() == FtbText.Token.Kind.QUEST)
                .findFirst().orElseThrow();
        assertEquals(node, GuideLinks.resolveQuestTarget(fromPage.target(), "guide:intro"));
        assertEquals(node, fromTree.target());
    }

    @Test
    void aBareLinkTargetBelongsToTheCurrentChapter() {
        assertEquals("guide:intro/forge", GuideLinks.resolveQuestTarget("forge", "guide:intro"));
        assertEquals("other:chapter/forge", GuideLinks.resolveQuestTarget("other:chapter/forge", "guide:intro"));
        assertEquals("", GuideLinks.resolveQuestTarget(null, "guide:intro"));
    }

    @Test
    void sectionAnchorsSplitOffBeforeResolving() {
        GuideLinks.QuestTarget t = GuideLinks.resolveQuestTargetWithSection("guide:intro/forge#basics", "guide:intro");
        assertEquals("guide:intro/forge", t.nodeKey());
        assertEquals("basics", t.section());

        t = GuideLinks.resolveQuestTargetWithSection("forge#basics", "guide:intro");
        assertEquals("guide:intro/forge", t.nodeKey());
        assertEquals("basics", t.section());

        t = GuideLinks.resolveQuestTargetWithSection("#basics", "guide:intro");
        assertEquals("", t.nodeKey());
        assertEquals("basics", t.section());

        t = GuideLinks.resolveQuestTargetWithSection("forge", "guide:intro");
        assertEquals("guide:intro/forge", t.nodeKey());
        assertEquals(null, t.section());

        // the old entry point keeps stripping the anchor
        assertEquals("guide:intro/forge", GuideLinks.resolveQuestTarget("forge#basics", "guide:intro"));
        assertEquals("", GuideLinks.resolveQuestTarget("#basics", "guide:intro"));
        assertEquals("", GuideLinks.resolveQuestTarget(null, "guide:intro"));
    }

    @Test
    void aConverterDescriptionRoundTripsThroughTheParser() {
        String raw = "説明 {quest:guide:intro/iron 鉄の時代}\\n{embed:minecraft:iron_pickaxe}";
        List<FtbText.Line> lines = FtbText.descriptionLines(raw);
        assertTrue(lines.stream().flatMap(l -> l.tokens().stream())
                .anyMatch(t -> t.kind() == FtbText.Token.Kind.QUEST
                        && t.target().equals("guide:intro/iron")));
        assertTrue(lines.stream().flatMap(l -> l.tokens().stream())
                .anyMatch(t -> t.kind() == FtbText.Token.Kind.RECIPE_EMBED
                        && t.target().equals("minecraft:iron_pickaxe")));
        assertTrue(lines.stream().flatMap(l -> l.tokens().stream())
                .anyMatch(t -> t.kind() == FtbText.Token.Kind.QUEST && t.text().contains("鉄の時代")));
    }
}
