package com.kuronami.guide.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-Java unit tests for v4.0.0 Pillar 4 two-mode adaptive gallery layout and JSON config compatibility. */
class OverviewAdaptiveLayoutTest {

    @Test
    void resolveCardModeAutoRequiresStrictMajorityForSpecimen() {
        // 3 of 4 specimen-capable -> strict majority -> SPECIMEN
        List<OverviewAdaptiveLayout.EntrySignal> majority = List.of(
                OverviewAdaptiveLayout.inspectEntry("a", "{entity_view:minecraft:iron_golem}", false, false),
                OverviewAdaptiveLayout.inspectEntry("b", "{model_view:minecraft:lantern}", false, false),
                OverviewAdaptiveLayout.inspectEntry("c", "Secret", true, false),
                OverviewAdaptiveLayout.inspectEntry("d", "Plain text entry.", false, false)
        );
        assertEquals(OverviewAdaptiveLayout.CardMode.SPECIMEN,
                OverviewAdaptiveLayout.resolveCardMode("auto", majority));

        // Exact 50/50 split (1 of 2, or 2 of 4) stays ROW
        List<OverviewAdaptiveLayout.EntrySignal> halfTwo = List.of(
                OverviewAdaptiveLayout.inspectEntry("a", "{entity_view:minecraft:iron_golem}", false, false),
                OverviewAdaptiveLayout.inspectEntry("b", "Table & recipe entry.", false, false)
        );
        assertEquals(OverviewAdaptiveLayout.CardMode.ROW,
                OverviewAdaptiveLayout.resolveCardMode("auto", halfTwo));

        List<OverviewAdaptiveLayout.EntrySignal> halfFour = List.of(
                OverviewAdaptiveLayout.inspectEntry("a", "{entity_view:minecraft:iron_golem}", false, false),
                OverviewAdaptiveLayout.inspectEntry("b", "{model_view:minecraft:lantern}", false, false),
                OverviewAdaptiveLayout.inspectEntry("c", "Plain description.", false, false),
                OverviewAdaptiveLayout.inspectEntry("d", "Another text entry.", false, false)
        );
        assertEquals(OverviewAdaptiveLayout.CardMode.ROW,
                OverviewAdaptiveLayout.resolveCardMode("auto", halfFour));

        // Single specimen entry (1 of 1: 2 > 1) -> SPECIMEN
        List<OverviewAdaptiveLayout.EntrySignal> singleSpecimen = List.of(
                OverviewAdaptiveLayout.inspectEntry("a", "{entity_view:minecraft:iron_golem}", false, false)
        );
        assertEquals(OverviewAdaptiveLayout.CardMode.SPECIMEN,
                OverviewAdaptiveLayout.resolveCardMode("auto", singleSpecimen));

        // Unknown silhouette or large icon also qualifies as specimen-capable
        List<OverviewAdaptiveLayout.EntrySignal> silhouettes = List.of(
                OverviewAdaptiveLayout.inspectEntry("u1", "Secret", true, false),
                OverviewAdaptiveLayout.inspectEntry("u2", "Large", false, true)
        );
        assertEquals(OverviewAdaptiveLayout.CardMode.SPECIMEN,
                OverviewAdaptiveLayout.resolveCardMode("auto", silhouettes));
    }

    @Test
    void explicitGalleryModeOverridesAlwaysWin() {
        List<OverviewAdaptiveLayout.EntrySignal> plain = List.of(
                OverviewAdaptiveLayout.inspectEntry("a", "Plain text", false, false)
        );
        assertEquals(OverviewAdaptiveLayout.CardMode.SPECIMEN,
                OverviewAdaptiveLayout.resolveCardMode("specimen", plain));

        List<OverviewAdaptiveLayout.EntrySignal> specimens = List.of(
                OverviewAdaptiveLayout.inspectEntry("a", "{entity_view:minecraft:warden}", true, true)
        );
        assertEquals(OverviewAdaptiveLayout.CardMode.ROW,
                OverviewAdaptiveLayout.resolveCardMode("row", specimens));
    }

    @Test
    void specimenIconSizeScalesDynamicallyWithEntryCount() {
        assertEquals(42, OverviewAdaptiveLayout.specimenIconSize(4, 96, 80));
        assertEquals(42, OverviewAdaptiveLayout.specimenIconSize(6, 96, 80));
        assertEquals(34, OverviewAdaptiveLayout.specimenIconSize(7, 96, 80));
        assertEquals(34, OverviewAdaptiveLayout.specimenIconSize(12, 96, 80));
        assertEquals(28, OverviewAdaptiveLayout.specimenIconSize(13, 96, 80));
        assertEquals(28, OverviewAdaptiveLayout.specimenIconSize(24, 96, 80));
        // Clamped cleanly when card itself is tight
        assertTrue(OverviewAdaptiveLayout.specimenIconSize(3, 40, 40) <= 22);
    }

    @Test
    void rowModeUsesSpaciousTwoColForSmallChaptersAndCompactForLargeChapters() {
        List<String> four = List.of("a", "b", "c", "d");
        OverviewAdaptiveLayout.AdaptivePlan fewPlan = OverviewAdaptiveLayout.layout(
                10, 20, 360, 220, OverviewConfig.GallerySpec.DEFAULT, four, OverviewAdaptiveLayout.CardMode.ROW);
        assertEquals(OverviewAdaptiveLayout.CardMode.ROW, fewPlan.mode());
        assertTrue(fewPlan.spaciousRow());
        assertEquals(2, fewPlan.grid().columns());
        assertEquals(OverviewAdaptiveLayout.ROW_FEW_CARD_H, fewPlan.grid().cardH());
        assertEquals(OverviewAdaptiveLayout.ROW_FEW_ICON_PAD, fewPlan.iconSize());

        List<String> nine = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            nine.add("item_" + i);
        }
        OverviewAdaptiveLayout.AdaptivePlan manyPlan = OverviewAdaptiveLayout.layout(
                10, 20, 360, 220, OverviewConfig.GallerySpec.DEFAULT, nine, OverviewAdaptiveLayout.CardMode.ROW);
        assertFalse(manyPlan.spaciousRow());
        assertEquals(2, manyPlan.grid().columns());
        assertEquals(OverviewAdaptiveLayout.ROW_MANY_CARD_H, manyPlan.grid().cardH());
        assertEquals(OverviewAdaptiveLayout.ROW_MANY_ICON_PAD, manyPlan.iconSize());
    }

    @Test
    void rowModeFallsBackToSingleColumnBelow300Px() {
        List<String> four = List.of("a", "b", "c", "d");
        OverviewAdaptiveLayout.AdaptivePlan narrow = OverviewAdaptiveLayout.layout(
                0, 0, 260, 200, OverviewConfig.GallerySpec.DEFAULT, four, OverviewAdaptiveLayout.CardMode.ROW);
        assertEquals(1, narrow.grid().columns());
        assertEquals(260, narrow.grid().cardW());
    }

    @Test
    void overviewConfigParsesGalleryModeAndCardLayoutAliasesWithOverlay() {
        var baseJson = JsonParser.parseString(
                "{\"overview\":{\"mode\":\"gallery\",\"gallery_mode\":\"specimen\"}}").getAsJsonObject();
        OverviewConfig.GallerySpec base = OverviewConfig.parseGalleryFrom(baseJson);
        assertEquals("specimen", base.galleryMode());
        assertTrue(base.galleryModeExplicit());

        var childJson = JsonParser.parseString(
                "{\"gallery\":{\"card_layout\":\"row\"}}").getAsJsonObject();
        OverviewConfig.GallerySpec child = OverviewConfig.parseGalleryFrom(childJson);
        assertEquals("row", child.galleryMode());
        assertEquals("row", base.overlay(child).galleryMode());

        // Implicit child keeps parent's explicit mode
        OverviewConfig.GallerySpec implicitChild = OverviewConfig.parseGalleryFrom(
                JsonParser.parseString("{\"gallery\":{\"density\":\"compact\"}}").getAsJsonObject());
        assertEquals("specimen", base.overlay(implicitChild).galleryMode());
    }
}
