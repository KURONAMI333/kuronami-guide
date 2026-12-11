package com.kuronami.guide.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The item ids a vanilla recipe mentions, read off the client's recipe manager for the G-key page index and for the
 * {@code {recipe:}} link's icon. Reading only: how a recipe is drawn belongs to the installed recipe viewer
 * ({@link EmbeddedRecipe}), never to the book.
 */
final class RecipeItems {

    private RecipeItems() {
    }

    /** The ingredients and result of a recipe, as item ids; empty when no level is loaded or the id is unknown. */
    static Collection<String> recipeItems(String id) {
        Recipe<?> recipe = recipe(id);
        if (recipe == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        // 26.x clients no longer hold a RecipeManager (recipes arrive as displays), so a recipe's
        // ingredients cannot be read here. recipe(id) below therefore always returns null today.
        ItemStack result = resultStack(recipe);
        if (!result.isEmpty()) {
            out.add(itemId(result));
        }
        return out;
    }

    /** The result of a recipe as a stack for a link's icon, or empty when the recipe cannot be read. */
    static ItemStack resultStack(String id) {
        Recipe<?> recipe = recipe(id);
        return recipe == null ? ItemStack.EMPTY : resultStack(recipe);
    }

    private static Recipe<?> recipe(String id) {
        Identifier key = Identifier.tryParse(id);
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (key == null || level == null) {
            return null;
        }
        return null; // no RecipeManager on a 26.x client; kept null until displays can be read
    }

    private static ItemStack resultStack(Recipe<?> recipe) {
        return ItemStack.EMPTY;
    }

    private static String itemId(ItemStack stack) {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
}
