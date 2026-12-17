package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The description side of the G-key page index, using the token shape the guidebook converter writes. */
class GuideItemsTest {

    @Test
    void converterDescriptionIndexesBothLiteralItemsAndEmbeddedRecipes() {
        String raw = "{item:minecraft:raw_iron} を {embed:minecraft:iron_ingot} で熔かす。\n"
                + "{embed:minecraft:iron_pickaxe}";
        Map<String, Collection<String>> recipes = Map.of(
                "minecraft:iron_ingot", List.of("minecraft:raw_iron"),
                "minecraft:iron_pickaxe", List.of("minecraft:iron_ingot", "minecraft:stick"));
        assertEquals(List.of("minecraft:raw_iron", "minecraft:iron_ingot", "minecraft:stick"),
                GuideItems.items(raw, recipes::get));
    }

    @Test
    void anItemNameTokenIsIndexedLikeAnItem() {
        String raw = "{item_name:minecraft:iron_ingot} and {item_name:#minecraft:planks}";
        assertEquals(List.of("minecraft:iron_ingot"), GuideItems.items(raw, id -> List.of()));
    }

    @Test
    void categorizeSplitsTokensByRoleAndDropsTags() {
        String raw = "{spotlight:minecraft:furnace,#minecraft:logs} "
                + "{item_grid:minecraft:iron_ingot*2,minecraft:coal} "
                + "{embed:minecraft:iron_pickaxe} {item:minecraft:raw_iron} {item_name:#minecraft:planks}";
        Map<String, Collection<String>> recipes = Map.of("minecraft:iron_pickaxe",
                List.of("minecraft:iron_ingot", "minecraft:stick"));
        GuideItems.Categorized got = GuideItems.categorize(FtbText.descriptionLines(raw), recipes::get);
        assertEquals(List.of("minecraft:furnace"), got.primary());
        assertEquals(List.of("minecraft:iron_ingot", "minecraft:coal", "minecraft:stick"), got.featured());
        assertEquals(List.of("minecraft:raw_iron"), got.mentioned());
    }

    @Test
    void anUnknownRecipeDoesNotStopTheOtherItems() {
        String raw = "{item:minecraft:raw_iron} {embed:missing:recipe}";
        assertEquals(List.of("minecraft:raw_iron"), GuideItems.items(raw, id -> List.of()));
        assertTrue(GuideItems.items(null, id -> List.of()).isEmpty());
    }
}
