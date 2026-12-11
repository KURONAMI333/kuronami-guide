package com.kuronami.guide.client;

import com.mojang.blaze3d.platform.InputConstants;


import com.kuronami.guide.client.compat.CrateViewerData;
import com.kuronami.guide.progress.CrateOdds;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.ArrayList;
import java.util.List;

/**
 * What a crate just gave (FTB Quests' {@code RewardNotificationsScreen}). Icons and amounts only: a crate is opened to
 * see the loot, not to read instructions.
 */
public final class CrateLootScreen extends GuideScreen {

    private static final int CELL = 22;
    private static final int PAD = 12;

    private record Entry(ItemStack stack, int count, double chance) {
    }

    private final List<Entry> entries;

    public CrateLootScreen(List<ItemStack> items, String tableId) {
        super(Component.translatable("screen.kuronami_guide.crate_loot"));
        this.entries = group(items, tableId);
    }

    private static List<Entry> group(List<ItemStack> items, String tableId) {
        List<ItemStack> stacks = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (ItemStack stack : items) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            int found = -1;
            for (int i = 0; i < stacks.size(); i++) {
                if (ItemStack.isSameItemSameComponents(stacks.get(i), stack)) {
                    found = i;
                    break;
                }
            }
            if (found < 0) {
                stacks.add(stack.copyWithCount(1));
                counts.add(stack.getCount());
            } else {
                counts.set(found, counts.get(found) + stack.getCount());
            }
        }
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            out.add(new Entry(stack, counts.get(i), CrateViewerData.chanceOf(tableId, stack)));
        }
        return out;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int columns() {
        return Math.max(1, Math.min(9, entries.size()));
    }

    private int rows() {
        return Math.max(1, (entries.size() + columns() - 1) / columns());
    }

    @Override
    public void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Ui.textScale = ClientConfig.textScale();
        int w = columns() * CELL + PAD * 2;
        int h = rows() * CELL + PAD * 2 + 18;
        int left = (width - w) / 2;
        int top = (height - h) / 2;
        Ui.surface(g, left, top, w, h, Ui.R4, Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, left, top, w, h, Ui.R4, Ui.HAIRLINE);
        Ui.textCenter(g, font, title, width / 2, top + 8, Ui.TEXT);
        Entry hovered = null;
        for (int i = 0; i < entries.size(); i++) {
            int col = i % columns();
            int row = i / columns();
            int x = left + PAD + col * CELL;
            int y = top + PAD + 16 + row * CELL;
            Entry entry = entries.get(i);
            g.item(entry.stack(), x, y);
            g.itemDecorations(font, entry.stack(), x, y, entry.count() > 1 ? "×" + entry.count() : "");
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
                hovered = entry;
            }
        }
        if (hovered != null) {
            if (Double.isFinite(hovered.chance())) {
                List<Component> lines = new ArrayList<>(hovered.stack().getTooltipLines(Item.TooltipContext.EMPTY,
                        minecraft == null ? null : minecraft.player, TooltipFlag.Default.NORMAL));
                lines.add(Component.literal(CrateOdds.percent(hovered.chance())));
                g.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
            } else {
                g.setTooltipForNextFrame(font, hovered.stack(), mouseX, mouseY);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        onClose();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            GuiCompat.setScreen(minecraft, null);
        }
    }
}
