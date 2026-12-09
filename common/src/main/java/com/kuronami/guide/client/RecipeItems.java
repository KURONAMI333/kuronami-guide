package com.kuronami.guide.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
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
        for (Ingredient ingredient : recipe.getIngredients()) {
            for (ItemStack stack : ingredient.getItems()) {
                if (!stack.isEmpty()) {
                    out.add(itemId(stack));
                    break;
                }
            }
        }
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
        ResourceLocation key = ResourceLocation.tryParse(id);
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (key == null || level == null) {
            return null;
        }
        return level.getRecipeManager().byKey(key).map(holder -> holder.value()).orElse(null);
    }

    private static ItemStack resultStack(Recipe<?> recipe) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        return level == null ? ItemStack.EMPTY : recipe.getResultItem(level.registryAccess());
    }

    private static String itemId(ItemStack stack) {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
}
