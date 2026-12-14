package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
import com.kuronami.guide.client.QuestViewerStyle;
import com.kuronami.guide.progress.ProgressRules;
import com.mojang.blaze3d.platform.InputConstants;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.gui.inputs.IJeiInputHandler;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * A quest as a recipe: the guide book at the top, its icon and title, and the item the task needs or the reward gives.
 * Clicking the title opens the quest. It draws on JEI's own light recipe frame and standard slot, in JEI's text
 * colours, so it reads as part of JEI rather than as a card pasted over it.
 */
public final class QuestViewerJeiCategory implements IRecipeCategory<QuestViewerRecipe> {

    public static final RecipeType<QuestViewerRecipe> TYPE =
            RecipeType.create(Constants.MOD_ID, "quest", QuestViewerRecipe.class);

    private final IDrawable icon;

    public QuestViewerJeiCategory(IGuiHelper helper) {
        this.icon = helper.createDrawableIngredient(VanillaTypes.ITEM_STACK, QuestViewerRecipe.book());
    }

    /** JEI's own light frame is the panel this entry sits in, and the text colours are chosen for it. */
    @Override
    public boolean needsRecipeBorder() {
        return true;
    }

    @Override
    public RecipeType<QuestViewerRecipe> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("kuronami_guide.viewer.category.quests");
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public int getWidth() {
        return QuestViewerRecipe.WIDTH;
    }

    @Override
    public int getHeight() {
        return QuestViewerRecipe.HEIGHT;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, QuestViewerRecipe recipe, IFocusGroup focuses) {
        IRecipeSlotBuilder slot = recipe.needsItem()
                ? builder.addInputSlot(6, 30)
                : builder.addOutputSlot(6, 30);
        slot.setStandardSlotBackground();
        slot.addItemStacks(recipe.stacks());
    }

    @Override
    public void draw(QuestViewerRecipe recipe, IRecipeSlotsView slots, GuiGraphics graphics,
                     double mouseX, double mouseY) {
        Font font = Minecraft.getInstance().font;
        ProgressRules.State state = recipe.state();
        String stateText = recipe.stateLabel().getString();
        int right = QuestViewerRecipe.WIDTH - 4;
        int stateX = right - font.width(stateText);
        int markX = stateX - 9;
        int titleWidth = Math.max(20, markX - 4 - 26);
        boolean overTitle = mouseX >= 26 && mouseX < 26 + titleWidth && mouseY >= 2 && mouseY < 14;

        graphics.renderItem(recipe.icon(), 2, 2);
        graphics.renderItemDecorations(font, recipe.icon(), 2, 2);
        String title = trim(recipe.title(), titleWidth, font);
        graphics.drawString(font,
                overTitle ? Component.literal(title).withStyle(ChatFormatting.UNDERLINE) : Component.literal(title),
                26, 3, QuestViewerStyle.linkColor(overTitle), false);
        graphics.drawString(font, trim(recipe.chapter(), titleWidth, font), 26, 13,
                QuestViewerStyle.dimColor(), false);
        QuestViewerStyle.mark(graphics, state, markX, 5, 7);
        graphics.drawString(font, stateText, stateX, 4, QuestViewerStyle.stateTextColor(state), false);
        QuestViewerStyle.groove(graphics, 2, 24, QuestViewerRecipe.WIDTH - 4);
        // say which way the item goes: the same slot is an input for a task and an output for a reward
        Component need = Component.translatable(recipe.needsItem()
                        ? "screen.kuronami_guide.needs_list"
                        : "screen.kuronami_guide.rewards_list",
                recipe.needLabelComponent());
        graphics.drawString(font, trim(need.getString(), right - 28, font),
                28, 35, QuestViewerStyle.textColor(), false);
    }

    @Override
    public void createRecipeExtras(IRecipeExtrasBuilder builder, QuestViewerRecipe recipe, IFocusGroup focuses) {
        builder.addInputHandler(new IJeiInputHandler() {
            private final ScreenRectangle area = new ScreenRectangle(0, 0, QuestViewerRecipe.WIDTH, 24);

            @Override
            public ScreenRectangle getArea() {
                return area;
            }

            @Override
            public boolean handleInput(double mouseX, double mouseY, IJeiUserInput input) {
                // only a real left click opens the quest: JEI also probes handlers with other buttons and with
                // simulated input, and opening during a simulation would replace the screen again on every pass
                if (input.isSimulate() || input.getKey().getType() != InputConstants.Type.MOUSE
                        || input.getKey().getValue() != InputConstants.MOUSE_BUTTON_LEFT) {
                    return false;
                }
                recipe.open();
                return true;
            }
        });
    }

    @Override
    public ResourceLocation getRegistryName(QuestViewerRecipe recipe) {
        return recipe.id();
    }

    private static String trim(String text, int width, Font font) {
        if (font.width(text) <= width) {
            return text;
        }
        String ellipsis = "…";
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width(ellipsis))) + ellipsis;
    }
}
