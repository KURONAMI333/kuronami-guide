package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
import com.kuronami.guide.client.QuestViewerStyle;
import com.kuronami.guide.progress.CrateOdds;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * A crate as a recipe: the crate at the top, the items it can give in an 8 by 2 grid below, and the table's id.
 * It draws on JEI's own light recipe frame and standard slots, in JEI's text colours.
 */
public final class CrateViewerJeiCategory implements IRecipeCategory<CrateViewerData.Recipe> {

    public static final RecipeType<CrateViewerData.Recipe> TYPE =
            RecipeType.create(Constants.MOD_ID, "crate", CrateViewerData.Recipe.class);

    private static final int COLUMNS = 8;
    private static final int ROWS = 2;
    private static final int SLOT = 18;
    private static final int WIDTH = 156;
    private static final int HEIGHT = 88;

    private final IDrawable icon;

    public CrateViewerJeiCategory(IGuiHelper helper) {
        this.icon = helper.createDrawableIngredient(VanillaTypes.ITEM_STACK, ViewerIcons.crate());
    }

    @Override
    public RecipeType<CrateViewerData.Recipe> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("kuronami_guide.viewer.category.crates");
    }

    /** JEI's own light frame is the panel this entry sits in, and the text colours are chosen for it. */
    @Override
    public boolean needsRecipeBorder() {
        return true;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, CrateViewerData.Recipe recipe, IFocusGroup focuses) {
        builder.addInputSlot(6, 4).setStandardSlotBackground().addItemStack(recipe.crate());
        for (int i = 0; i < Math.min(recipe.contents().size(), COLUMNS * ROWS); i++) {
            int x = 6 + (i % COLUMNS) * SLOT;
            int y = 40 + (i / COLUMNS) * SLOT;
            double chance = recipe.chance(i);
            builder.addOutputSlot(x, y).setStandardSlotBackground()
                    .addItemStack(recipe.contents().get(i).stack())
                    .addRichTooltipCallback((slot, tooltip) ->
                            tooltip.add(Component.literal(CrateOdds.percent(chance))));
        }
    }

    @Override
    public void draw(CrateViewerData.Recipe recipe, IRecipeSlotsView slots, GuiGraphics graphics,
                     double mouseX, double mouseY) {
        Font font = Minecraft.getInstance().font;
        int right = WIDTH - 4;
        graphics.drawString(font, Component.literal(trim(recipe.crate().getHoverName().getString(), right - 30, font))
                .withStyle(ChatFormatting.UNDERLINE), 30, 5, QuestViewerStyle.textColor(), false);
        graphics.drawString(font, trim(recipe.tableId(), right - 30, font), 30, 16,
                QuestViewerStyle.dimColor(), false);
        graphics.drawString(font, trim(Component.translatable("kuronami_guide.viewer.crate.rewards",
                recipe.contents().size()).getString(), right - 30, font), 30, 26,
                QuestViewerStyle.textColor(), false);
        QuestViewerStyle.groove(graphics, 2, 35, WIDTH - 4);
        int hidden = recipe.contents().size() - COLUMNS * ROWS;
        if (hidden > 0) {
            graphics.drawString(font, Component.translatable("kuronami_guide.viewer.crate.more", hidden),
                    6, 77, QuestViewerStyle.dimColor(), false);
        }
    }

    @Override
    public ResourceLocation getRegistryName(CrateViewerData.Recipe recipe) {
        return recipe.id();
    }

    private static String trim(String text, int width, Font font) {
        return font.width(text) <= width ? text
                : font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }
}
