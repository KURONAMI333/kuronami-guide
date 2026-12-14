package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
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

/** REI's crate view: crate and table id at the top, the possible rewards in an 8 by 2 grid. */
public final class CrateViewerReiCategory implements DisplayCategory<CrateViewerReiDisplay> {

    public static final CategoryIdentifier<CrateViewerReiDisplay> ID =
            CategoryIdentifier.of(Constants.MOD_ID, "crate");

    private static final int COLUMNS = 8;
    private static final int ROWS = 2;
    private static final int WIDTH = 156;
    private static final int HEIGHT = 88;

    /** REI draws its own light or dark panel, so each label carries a colour for both. */
    private static final int TEXT_LIGHT = 0xFF404040;
    private static final int TEXT_DARK = 0xFFBBBBBB;
    private static final int DIM_LIGHT = 0xFF666666;
    private static final int DIM_DARK = 0xFF909090;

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
        // REI's own recipe panel, which follows its light and dark themes; the labels carry both colours below
        widgets.add(Widgets.createRecipeBase(bounds));
        CrateViewerData.Recipe recipe = display.recipe();
        Font font = Minecraft.getInstance().font;
        int textW = bounds.width - 34;

        widgets.add(Widgets.createSlot(new Point(bounds.x + 6, bounds.y + 4))
                .entry(EntryStacks.of(recipe.crate())).markInput());
        widgets.add(Widgets.createLabel(new Point(bounds.x + 30, bounds.y + 4),
                        Component.literal(trim(recipe.crate().getHoverName().getString(), textW, font))
                                .withStyle(ChatFormatting.UNDERLINE))
                .noShadow().color(TEXT_LIGHT, TEXT_DARK));
        widgets.add(Widgets.createLabel(new Point(bounds.x + 30, bounds.y + 16),
                        Component.literal(trim(recipe.tableId(), textW, font)))
                .noShadow().color(DIM_LIGHT, DIM_DARK));
        widgets.add(Widgets.createLabel(new Point(bounds.x + 30, bounds.y + 26),
                        Component.literal(trim(Component.translatable("kuronami_guide.viewer.crate.rewards",
                                recipe.contents().size()).getString(), textW, font)))
                .noShadow().color(TEXT_LIGHT, TEXT_DARK));

        for (int i = 0; i < Math.min(recipe.contents().size(), COLUMNS * ROWS); i++) {
            int x = bounds.x + 6 + (i % COLUMNS) * 18;
            int y = bounds.y + 40 + (i / COLUMNS) * 18;
            // the chance goes on the slot as a tooltip: JEI and EMI do the same, and a label under each slot
            // would not fit the 18px grid (2026-10-25)
            widgets.add(Widgets.withTooltip(Widgets.createSlot(new Point(x, y))
                            .entry(EntryStacks.of(recipe.contents().get(i).stack())).markOutput(),
                    Component.literal(CrateOdds.percent(recipe.chance(i)))));
        }
        int hidden = recipe.contents().size() - COLUMNS * ROWS;
        if (hidden > 0) {
            widgets.add(Widgets.createLabel(new Point(bounds.x + 6, bounds.y + 77),
                            Component.translatable("kuronami_guide.viewer.crate.more", hidden))
                    .noShadow().color(DIM_LIGHT, DIM_DARK));
        }
        return widgets;
    }

    @Override
    public int getDisplayWidth(CrateViewerReiDisplay display) {
        return WIDTH;
    }

    @Override
    public int getDisplayHeight() {
        return HEIGHT;
    }

    private static String trim(String text, int width, Font font) {
        return font.width(text) <= width ? text
                : font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }
}
