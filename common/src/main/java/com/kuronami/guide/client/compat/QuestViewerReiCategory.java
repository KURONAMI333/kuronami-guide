package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.gui.Renderer;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.client.gui.widgets.Widgets;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.util.EntryStacks;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** REI's category: quest icon and title at the top, the item in one slot, and the player's state on the right. */
public final class QuestViewerReiCategory implements DisplayCategory<QuestViewerReiDisplay> {

    public static final CategoryIdentifier<QuestViewerReiDisplay> ID =
            CategoryIdentifier.of(Constants.MOD_ID, "quest");

    /** REI draws its own light or dark panel, so each label carries a colour for both. */
    private static final int TEXT_LIGHT = 0xFF404040;
    private static final int TEXT_DARK = 0xFFBBBBBB;
    private static final int DIM_LIGHT = 0xFF666666;
    private static final int DIM_DARK = 0xFF909090;
    private static final int LINK_LIGHT = 0xFF2B4C7E;
    private static final int LINK_DARK = 0xFF8AB4F8;

    @Override
    public CategoryIdentifier<? extends QuestViewerReiDisplay> getCategoryIdentifier() {
        return ID;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("kuronami_guide.viewer.category.quests");
    }

    @Override
    public Renderer getIcon() {
        var icon = EntryStacks.of(QuestViewerRecipe.book());
        return new Renderer() {
            @Override
            public void render(GuiGraphics graphics, Rectangle bounds, int mouseX, int mouseY, float delta) {
                icon.render(graphics, bounds, mouseX, mouseY, delta);
            }
        };
    }

    @Override
    public List<Widget> setupDisplay(QuestViewerReiDisplay display, Rectangle bounds) {
        List<Widget> widgets = new ArrayList<>();
        // REI's own recipe panel, which follows its light and dark themes; the labels carry both colours below
        widgets.add(Widgets.createRecipeBase(bounds));

        QuestViewerRecipe recipe = display.recipe();
        Font font = Minecraft.getInstance().font;
        String stateText = recipe.stateLabel().getString();
        int stateX = bounds.x + bounds.width - 8 - font.width(stateText);
        int titleWidth = Math.max(20, stateX - (bounds.x + 28));

        var slot = Widgets.createSlot(new Point(bounds.x + 10, bounds.y + 32))
                .entries(display.getInputEntries().isEmpty()
                        ? display.getOutputEntries().get(0) : display.getInputEntries().get(0));
        widgets.add(recipe.needsItem() ? slot.markInput() : slot.markOutput());

        if (!recipe.stacks().isEmpty()) {
            widgets.add(Widgets.createClickableLabel(new Point(bounds.x + 28, bounds.y + 3),
                    Component.literal(trim(recipe.title(), titleWidth, font)).withStyle(ChatFormatting.UNDERLINE),
                    label -> recipe.open())
                    .noShadow().color(LINK_LIGHT, LINK_DARK));
        }
        widgets.add(Widgets.createLabel(new Point(bounds.x + 28, bounds.y + 14),
                        Component.literal(trim(recipe.chapter(), titleWidth, font)))
                .noShadow().color(DIM_LIGHT, DIM_DARK));
        widgets.add(Widgets.createLabel(new Point(stateX, bounds.y + 3), Component.literal(stateText))
                .noShadow().color(TEXT_LIGHT, TEXT_DARK));
        Component need = Component.translatable(recipe.needsItem()
                        ? "screen.kuronami_guide.needs_list"
                        : "screen.kuronami_guide.rewards_list",
                recipe.needLabelComponent());
        widgets.add(Widgets.createLabel(new Point(bounds.x + 30, bounds.y + 36),
                        Component.literal(trim(need.getString(), bounds.width - 40, font)))
                .noShadow().color(TEXT_LIGHT, TEXT_DARK));
        return widgets;
    }

    @Override
    public int getDisplayWidth(QuestViewerReiDisplay display) {
        return QuestViewerRecipe.WIDTH;
    }

    @Override
    public int getDisplayHeight() {
        return QuestViewerRecipe.HEIGHT;
    }

    private static String trim(String text, int width, Font font) {
        if (font.width(text) <= width) {
            return text;
        }
        String ellipsis = "…";
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width(ellipsis))) + ellipsis;
    }
}
