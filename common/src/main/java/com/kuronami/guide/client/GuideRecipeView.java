package com.kuronami.guide.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The game-side half of embedded recipes: reads a vanilla recipe from the client's recipe manager into a
 * {@link GuideRecipe} and draws the slots. A recipe type the book cannot lay out becomes an item row with a link that
 * opens the recipe viewer, so the `{recipe:}` link never silently disappears.
 */
public final class GuideRecipeView {

    /** A drawn, interactive part of the recipe block. */
    public record Hit(int x, int y, int w, int h, String item, String recipe, boolean viewer) {
    }

    private GuideRecipeView() {
    }

    /** Resolves a recipe id on the client; empty when no level is loaded or the id is unknown. */
    public static Optional<GuideRecipe> resolve(ResourceLocation id) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) {
            return Optional.empty();
        }
        Optional<RecipeHolder<?>> found = level.getRecipeManager().byKey(id);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Recipe<?> recipe = found.get().value();
        String result = itemId(recipe.getResultItem(level.registryAccess()));
        List<String> ingredients = new ArrayList<>();
        for (Ingredient ingredient : recipe.getIngredients()) {
            ingredients.add(firstItem(ingredient));
        }
        if (recipe.getType() == RecipeType.CRAFTING) {
            if (recipe instanceof ShapedRecipe shaped) {
                return Optional.of(GuideRecipe.shaped(id.toString(), Math.max(1, shaped.getWidth()),
                        Math.max(1, shaped.getHeight()), ingredients, result));
            }
            return Optional.of(GuideRecipe.shapeless(id.toString(), ingredients, result));
        }
        if (isCooking(recipe.getType())) {
            return Optional.of(GuideRecipe.cooking(id.toString(),
                    ingredients.isEmpty() ? "" : ingredients.get(0), result));
        }
        return Optional.of(GuideRecipe.fallback(id.toString(), ingredients, result));
    }

    /** The ingredients and result of an embedded recipe, as item ids for the G-key page index. */
    public static Collection<String> recipeItems(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null) {
            return List.of();
        }
        return resolve(key).map(recipe -> {
            List<String> out = new ArrayList<>();
            for (List<String> row : recipe.grid()) {
                for (String item : row) {
                    if (!item.isEmpty()) {
                        out.add(item);
                    }
                }
            }
            if (!recipe.result().isEmpty()) {
                out.add(recipe.result());
            }
            return out;
        }).orElse(List.of());
    }

    private static boolean isCooking(RecipeType<?> type) {
        return type == RecipeType.SMELTING || type == RecipeType.BLASTING
                || type == RecipeType.SMOKING || type == RecipeType.CAMPFIRE_COOKING;
    }

    private static String firstItem(Ingredient ingredient) {
        for (ItemStack stack : ingredient.getItems()) {
            if (!stack.isEmpty()) {
                return itemId(stack);
            }
        }
        return "";
    }

    private static String itemId(ItemStack stack) {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /**
     * Draws a recipe block at {@code x, y} and returns its clickable slots. {@code slot} is the cell size in GUI px.
     * The arrow is plain text so the block needs no texture from a resource pack.
     */
    public static List<Hit> draw(GuiGraphics g, Font font, GuideRecipe recipe, int x, int y, int slot, int mouseX,
                                 int mouseY, int contentTop, int contentBottom) {
        List<Hit> hits = new ArrayList<>();
        int gap = 2;
        List<GuideRecipeLayout.Cell> cells = GuideRecipeLayout.cells(recipe, x, y, slot, gap);
        for (GuideRecipeLayout.Cell cell : cells) {
            int cx = cell.x();
            int cy = cell.y();
            if (cy + slot <= contentTop || cy >= contentBottom) {
                continue;
            }
            g.fill(cx, cy, cx + slot, cy + slot, 0x33ffffff);
            ItemStack stack = itemStack(cell.item());
            if (!stack.isEmpty()) {
                if (slot == 16) {
                    g.renderItem(stack, cx, cy);
                } else {
                    g.pose().pushPose();
                    g.pose().translate(cx, cy, 0);
                    g.pose().scale(slot / 16f, slot / 16f, 1f);
                    g.renderItem(stack, 0, 0);
                    g.pose().popPose();
                }
            }
            hits.add(new Hit(cx, cy, slot, slot, cell.item(), "", true));
        }
        if (recipe.kind() != GuideRecipe.Kind.FALLBACK && !recipe.result().isEmpty()) {
            int arrowX = x + recipe.cols() * (slot + gap);
            int arrowY = y + (GuideRecipeLayout.height(recipe, slot, gap) - font.lineHeight) / 2;
            if (arrowY + font.lineHeight > contentTop && arrowY < contentBottom) {
                g.drawString(font, Component.translatable("screen.kuronami_guide.recipe_arrow").getString(),
                        arrowX, arrowY, 0xffffffff);
            }
        }
        if (recipe.kind() == GuideRecipe.Kind.FALLBACK && RecipeViewer.Holder.get() != null) {
            int linkY = y + GuideRecipeLayout.height(recipe, slot, gap) + 2;
            String label = Component.translatable("screen.kuronami_guide.open_recipe_viewer").getString();
            if (linkY + font.lineHeight > contentTop && linkY < contentBottom) {
                int w = font.width(label);
                g.drawString(font, label, x, linkY, 0xff55aaff);
                if (mouseX >= x && mouseX < x + w && mouseY >= linkY && mouseY < linkY + font.lineHeight) {
                    hits.add(new Hit(x, linkY, w, font.lineHeight, "", recipe.id(), false));
                }
            }
        }
        return hits;
    }

    private static ItemStack itemStack(String id) {
        if (id == null || id.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return ItemStack.EMPTY;
        }
        return BuiltInRegistries.ITEM.getOptional(rl).map(ItemStack::new).orElse(ItemStack.EMPTY);
    }
}
