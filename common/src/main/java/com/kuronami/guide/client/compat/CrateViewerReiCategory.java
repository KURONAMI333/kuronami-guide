package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
import com.kuronami.guide.client.QuestViewerStyle;
import com.kuronami.guide.progress.CrateOdds;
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

/** REI's crate view: crate and table id at the top, the possible rewards in a 4 by 3 grid. */
public final class CrateViewerReiCategory implements DisplayCategory<CrateViewerReiDisplay> {

    public static final CategoryIdentifier<CrateViewerReiDisplay> ID =
            CategoryIdentifier.of(Constants.MOD_ID, "crate");

    private static final int COLUMNS = 4;
    private static final int ROWS = 3;

    @Override
    public CategoryIdentifier<? extends CrateViewerReiDisplay> getCategoryIdentifier() {
        return ID;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("kuronami_guide.viewer.category.crates");
    }

    @Override
    public Renderer getIcon() {
        var icon = EntryStacks.of(ViewerIcons.crate());
        return new Renderer() {
            @Override
            public void render(GuiGraphics graphics, Rectangle bounds, int mouseX, int mouseY, float delta) {
                icon.render(graphics, bounds, mouseX, mouseY, delta);
            }
        };
    }

    @Override
    public List<Widget> setupDisplay(CrateViewerReiDisplay display, Rectangle bounds) {
        List<Widget> widgets = new ArrayList<>();
        // REI's own base is light; the labels below use the mod's palette, so the card is drawn here instead
        // (2026-10-24: light text on REI's light base was unreadable)
        widgets.add(Widgets.createDrawableWidget((graphics, mouseX, mouseY, delta) ->
                QuestViewerStyle.card(graphics, bounds.x, bounds.y, bounds.width, bounds.height)));
        CrateViewerData.Recipe recipe = display.recipe();
        Font font = Minecraft.getInstance().font;

        widgets.add(Widgets.createSlot(new Point(bounds.x + 10, bounds.y + 8))
                .entry(EntryStacks.of(recipe.crate())).markInput());
        widgets.add(Widgets.createLabel(new Point(bounds.x + 30, bounds.y + 4),
                Component.literal(trim(recipe.crate().getHoverName().getString(), bounds.width - 34, font))
                        .withStyle(ChatFormatting.UNDERLINE)
                        .withStyle(style -> style.withColor(QuestViewerStyle.textColor()))));
        widgets.add(Widgets.createLabel(new Point(bounds.x + 30, bounds.y + 16),
                Component.literal(trim(recipe.tableId(), bounds.width - 34, font))
                        .withStyle(style -> style.withColor(QuestViewerStyle.dimColor()))));
        widgets.add(Widgets.createLabel(new Point(bounds.x + 30, bounds.y + 26),
                Component.literal(trim(Component.translatable("kuronami_guide.viewer.crate.rewards",
                        recipe.contents().size()).getString(), bounds.width - 34, font))
                        .withStyle(style -> style.withColor(QuestViewerStyle.textColor()))));

        for (int i = 0; i < Math.min(recipe.contents().size(), COLUMNS * ROWS); i++) {
            int x = bounds.x + 10 + (i % COLUMNS) * 18;
            int y = bounds.y + 40 + (i / COLUMNS) * 18;
            // the chance goes on the slot as a tooltip: JEI and EMI do the same, and a label under each slot
            // would not fit the 18px grid (2026-10-25)
            widgets.add(Widgets.withTooltip(Widgets.createSlot(new Point(x, y))
                            .entry(EntryStacks.of(recipe.contents().get(i).stack())).markOutput(),
                    Component.literal(CrateOdds.percent(recipe.chance(i)))));
        }
        return widgets;
    }

    @Override
    public int getDisplayWidth(CrateViewerReiDisplay display) {
        return 170;
    }

    @Override
    public int getDisplayHeight() {
        return 84;
    }

    private static String trim(String text, int width, Font font) {
        return font.width(text) <= width ? text
                : font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }
}
