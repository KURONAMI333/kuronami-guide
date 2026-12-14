package com.kuronami.guide.client;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which viewer categories a recipe carousel may show. The common test source set runs without the game, so this
 * check lives on the NeoForge side where {@link ResourceLocation} is on the classpath.
 */
class RecipeViewerCategoryTest {

    private static ResourceLocation id(String value) {
        ResourceLocation id = ResourceLocation.tryParse(value);
        assertNotNull(id, value);
        return id;
    }

    @Test
    void informationAndGuideCategoriesAreNotRecipes() {
        // a viewer's information pages and the guide's own quest/crate screens are not crafting recipes
        assertTrue(RecipeViewer.isNonRecipeCategory(id("jei:information")));
        assertTrue(RecipeViewer.isNonRecipeCategory(id("emi:info")));
        assertTrue(RecipeViewer.isNonRecipeCategory(id("minecraft:plugins/information")));
        assertTrue(RecipeViewer.isNonRecipeCategory(id("roughlyenoughitems:plugins/information")));
        assertTrue(RecipeViewer.isNonRecipeCategory(id("kuronami_guide:quest")));
        assertTrue(RecipeViewer.isNonRecipeCategory(id("kuronami_guide:crate")));
        assertFalse(RecipeViewer.isNonRecipeCategory(id("minecraft:crafting")));
        assertFalse(RecipeViewer.isNonRecipeCategory(id("minecraft:smelting")));
        assertFalse(RecipeViewer.isNonRecipeCategory(null));
    }
}
