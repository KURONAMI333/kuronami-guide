package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The slot arithmetic shared by the quest sheet and the guide page. */
class GuideRecipeLayoutTest {

    @Test
    void shapedCraftingKeepsTheGridAndCentresTheResult() {
        GuideRecipe recipe = GuideRecipe.shaped("minecraft:iron_pickaxe", 3, 2,
                List.of("a", "b", "c", "d", "", ""), "minecraft:iron_pickaxe");
        List<GuideRecipeLayout.Cell> cells = GuideRecipeLayout.cells(recipe, 10, 20, 16, 2);
        assertEquals(7, cells.size(), "six grid slots plus the result");
        assertEquals(new GuideRecipeLayout.Cell(10, 20, 16, "a", false), cells.get(0));
        assertEquals(new GuideRecipeLayout.Cell(46, 20, 16, "c", false), cells.get(2));
        assertEquals(new GuideRecipeLayout.Cell(10, 38, 16, "d", false), cells.get(3));
        GuideRecipeLayout.Cell result = cells.get(6);
        assertTrue(result.result());
        assertEquals("minecraft:iron_pickaxe", result.item());
        assertEquals(10 + 3 * (16 + 2) + GuideRecipeLayout.ARROW + 2, result.x());
        assertEquals(20 + (2 * 16 + 2 - 16) / 2, result.y());
        assertEquals(2 * 16 + 2, GuideRecipeLayout.height(recipe, 16, 2));
    }

    @Test
    void cookingIsOneInputOneResult() {
        GuideRecipe recipe = GuideRecipe.cooking("minecraft:iron_ingot", "minecraft:raw_iron", "minecraft:iron_ingot");
        List<GuideRecipeLayout.Cell> cells = GuideRecipeLayout.cells(recipe, 0, 0, 16, 2);
        assertEquals(2, cells.size());
        assertEquals("minecraft:raw_iron", cells.get(0).item());
        assertTrue(cells.get(1).result());
        assertEquals(16, GuideRecipeLayout.height(recipe, 16, 2));
    }

    @Test
    void aFallbackHasNoArrowAndItsItemsStayInOneRow() {
        GuideRecipe recipe = GuideRecipe.fallback("mod:custom", List.of("a", "b", "c"), "d");
        List<GuideRecipeLayout.Cell> cells = GuideRecipeLayout.cells(recipe, 5, 5, 16, 2);
        assertEquals(4, cells.size());
        assertEquals(5, cells.get(0).x());
        assertEquals(5 + 3 * (16 + 2), cells.get(3).x());
        assertEquals(16, GuideRecipeLayout.height(recipe, 16, 2));
    }

    @Test
    void widthCoversTheResultButNotBeyond() {
        GuideRecipe shaped = GuideRecipe.shaped("x", 2, 1, List.of("a", "b"), "c");
        int lastX = GuideRecipeLayout.cells(shaped, 0, 0, 16, 2).stream()
                .mapToInt(c -> c.x() + c.size()).max().orElseThrow();
        assertEquals(lastX, GuideRecipeLayout.width(shaped, 16, 2));
    }
}
