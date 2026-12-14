package com.kuronami.guide.client.compat;

import com.kuronami.guide.client.QuestViewerStyle;
import com.kuronami.guide.progress.CrateOdds;
import dev.emi.emi.api.recipe.BasicEmiRecipe;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.DrawableWidget;
import dev.emi.emi.api.widget.TextWidget;
import dev.emi.emi.api.widget.WidgetHolder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** EMI's crate entry: the crate in, its possible rewards out in an 8 by 2 grid. */
public final class CrateViewerEmiRecipe extends BasicEmiRecipe {

    private static final int COLUMNS = 8;
    private static final int ROWS = 2;
    private static final int WIDTH = 156;
    private static final int HEIGHT = 88;

    private final CrateViewerData.Recipe recipe;

    public CrateViewerEmiRecipe(CrateViewerData.Recipe recipe) {
        super(CrateViewerEmiCategory.CATEGORY, ResourceLocation.fromNamespaceAndPath(
                recipe.id().getNamespace(), "/" + recipe.id().getPath()), WIDTH, HEIGHT);
        this.recipe = recipe;
        this.inputs = List.of(EmiStack.of(recipe.crate()));
        this.outputs = recipe.contents().stream().map(content -> EmiStack.of(content.stack())).toList();
    }

    @Override
    public void addWidgets(WidgetHolder widgets) {
        Font font = Minecraft.getInstance().font;
        int right = WIDTH - 4;
        widgets.addSlot(EmiStack.of(recipe.crate()), 6, 4);
        widgets.add(new TextWidget(Component.literal(trim(recipe.crate().getHoverName().getString(), right - 30, font))
                .withStyle(ChatFormatting.UNDERLINE).getVisualOrderText(), 30, 5, QuestViewerStyle.textColor(), false));
        widgets.add(new TextWidget(Component.literal(trim(recipe.tableId(), right - 30, font)).getVisualOrderText(),
                30, 16, QuestViewerStyle.dimColor(), false));
        widgets.add(new TextWidget(Component.literal(trim(Component.translatable(
                "kuronami_guide.viewer.crate.rewards", recipe.contents().size()).getString(), right - 30, font))
                .getVisualOrderText(), 30, 26, QuestViewerStyle.textColor(), false));
        widgets.add(new DrawableWidget(2, 35, WIDTH - 4, 2, (graphics, mouseX, mouseY, delta) ->
                QuestViewerStyle.groove(graphics, 0, 0, WIDTH - 4)));

        for (int i = 0; i < Math.min(recipe.contents().size(), COLUMNS * ROWS); i++) {
            int x = 6 + (i % COLUMNS) * 18;
            int y = 40 + (i / COLUMNS) * 18;
            widgets.addSlot(EmiStack.of(recipe.contents().get(i).stack()), x, y).recipeContext(this)
                    .appendTooltip(Component.literal(CrateOdds.percent(recipe.chance(i))));
        }
        int hidden = recipe.contents().size() - COLUMNS * ROWS;
        if (hidden > 0) {
            widgets.add(new TextWidget(Component.translatable("kuronami_guide.viewer.crate.more", hidden)
                    .getVisualOrderText(), 6, 77, QuestViewerStyle.dimColor(), false));
        }
    }

    private static String trim(String text, int width, Font font) {
        return font.width(text) <= width ? text
                : font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }
}
