package com.kuronami.guide.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-Java unit tests for v4.0.0 Pillar 5 ScrollBookScreen adaptive wide detail layout. */
class WideDetailLayoutTest {

    @Test
    void analyzeExtractsHeroVisualsStructuredBlocksAndHonorsConditionEvaluator() {
        String raw = ""
                + ":::if reached:self\n"
                + "{entity_view:minecraft:iron_golem rotate=true}\n"
                + ":::else\n"
                + "{entity_view:minecraft:iron_golem style=silhouette}\n"
                + ":::\n\n"
                + "{drops:minecraft:iron_ingot*3@100%,minecraft:poppy*1@50%}\n\n"
                + "Detailed documentation text.";
        List<PageDoc.Block> blocks = PageDoc.parse(FtbText.descriptionLines(raw));

        WideDetailLayout.Analysis unlocked = WideDetailLayout.analyze(blocks, "Detailed documentation text.",
                c -> "reached:self".equals(c));
        assertTrue(unlocked.hasHeroVisual());
        assertEquals(1, unlocked.heroes().size());
        assertEquals("normal", unlocked.heroes().get(0).entity().style());
        assertTrue(unlocked.hasStructuredData());

        WideDetailLayout.Analysis locked = WideDetailLayout.analyze(blocks, "Detailed documentation text.",
                c -> false);
        assertEquals(1, locked.heroes().size());
        assertEquals("silhouette", locked.heroes().get(0).entity().style());
    }

    @Test
    void resolveModeSelectsTwoColumnFramedSingleOrStandardByWidthAndContent() {
        WideDetailLayout.Analysis heroWithDrops = new WideDetailLayout.Analysis(
                List.of(new WideDetailLayout.HeroItem("entity_view", null, null, null)), true, 30);
        WideDetailLayout.Analysis heroLongBody = new WideDetailLayout.Analysis(
                List.of(new WideDetailLayout.HeroItem("model_view", null, null, null)), false, 120);
        WideDetailLayout.Analysis heroShortBody = new WideDetailLayout.Analysis(
                List.of(new WideDetailLayout.HeroItem("model_view", null, null, null)), false, 45);
        WideDetailLayout.Analysis textOnly = new WideDetailLayout.Analysis(List.of(), true, 200);

        assertEquals(WideDetailLayout.DetailMode.TWO_COLUMN,
                WideDetailLayout.resolveMode("auto", 455, heroWithDrops));
        assertEquals(WideDetailLayout.DetailMode.TWO_COLUMN,
                WideDetailLayout.resolveMode("auto", 390, heroLongBody));
        assertEquals(WideDetailLayout.DetailMode.FRAMED_SINGLE,
                WideDetailLayout.resolveMode("auto", 455, heroShortBody));
        assertEquals(WideDetailLayout.DetailMode.FRAMED_SINGLE,
                WideDetailLayout.resolveMode("auto", 360, heroWithDrops));
        assertEquals(WideDetailLayout.DetailMode.FRAMED_SINGLE,
                WideDetailLayout.resolveMode("auto", 240, heroLongBody));
        assertEquals(WideDetailLayout.DetailMode.STANDARD,
                WideDetailLayout.resolveMode("auto", 455, textOnly));

        // Explicit shell overrides
        assertEquals(WideDetailLayout.DetailMode.FRAMED_SINGLE,
                WideDetailLayout.resolveMode("single", 500, heroWithDrops));
        assertEquals(WideDetailLayout.DetailMode.TWO_COLUMN,
                WideDetailLayout.resolveMode("two_column", 420, heroShortBody));
        assertEquals(WideDetailLayout.DetailMode.FRAMED_SINGLE,
                WideDetailLayout.resolveMode("two_column", 340, heroShortBody));
    }

    @Test
    void layoutGuaranteesMinimumTextColumnAndNonOverlappingRects() {
        for (int w : new int[]{390, 420, 455, 500, 540}) {
            WideDetailLayout.Plan p = WideDetailLayout.layout(
                    20, 40, w, 240, WideDetailLayout.DetailMode.TWO_COLUMN, false);
            assertEquals(WideDetailLayout.DetailMode.TWO_COLUMN, p.mode());
            assertNull(p.headerRect());
            assertNotNull(p.stageRect());
            assertTrue(p.stageRect().w() >= WideDetailLayout.TWO_COL_LEFT_MIN_W
                    && p.stageRect().w() <= WideDetailLayout.TWO_COL_LEFT_MAX_W,
                    "stageW out of bounds at bodyW=" + w + ": " + p.stageRect().w());
            assertTrue(p.docRect().w() >= WideDetailLayout.TWO_COL_RIGHT_MIN_W,
                    "docW < 206 at bodyW=" + w + ": " + p.docRect().w());
            assertEquals(p.stageRect().right() + WideDetailLayout.TWO_COL_GUTTER, p.docRect().x());
        }

        WideDetailLayout.Plan framed = WideDetailLayout.layout(
                20, 40, 455, 240, WideDetailLayout.DetailMode.FRAMED_SINGLE, false);
        assertNotNull(framed.headerRect());
        assertEquals(WideDetailLayout.FRAMED_HEADER_H, framed.headerRect().h());
        assertNotNull(framed.stageRect());
        assertTrue(framed.stageRect().w() <= WideDetailLayout.FRAMED_STAGE_MAX_W);
        assertTrue(framed.docRect().y() > framed.stageRect().bottom());

        WideDetailLayout.Plan framedMulti = WideDetailLayout.layout(
                20, 40, 455, 240, WideDetailLayout.DetailMode.FRAMED_SINGLE, true);
        assertTrue(framedMulti.docRect().y() - framedMulti.stageRect().bottom()
                > framed.docRect().y() - framed.stageRect().bottom());

        WideDetailLayout.Plan std = WideDetailLayout.layout(
                20, 40, 455, 240, WideDetailLayout.DetailMode.STANDARD, false);
        assertNull(std.stageRect());
        assertNull(std.headerRect());
        assertEquals(455, std.docRect().w());
        assertEquals(240, std.docRect().h());
    }

    @Test
    void bookShellParsesDetailLayoutOverride() {
        var json = JsonParser.parseString(
                "{\"shell\":{\"style\":\"scroll\",\"detail_layout\":\"two_column\"}}").getAsJsonObject();
        BookShell shell = BookShell.fromJson(json);
        assertEquals("two_column", shell.detailLayout());
        assertFalse(shell.styleSpec().detailLayout().isEmpty());

        BookShell empty = BookShell.fromJson(JsonParser.parseString("{\"shell\":{\"style\":\"scroll\"}}").getAsJsonObject());
        assertEquals("auto", empty.detailLayout());
    }
}
