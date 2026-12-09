package com.kuronami.guidegametest.addon;

import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.api.client.PagePart;
import com.kuronami.guide.api.client.PartContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * The client half of the trial mod's page parts. Each piece only draws what its server snapshot carries, and the
 * one pressable piece fires the named event; it never changes a value itself.
 */
public final class AddonParts {

    private static final int FRAME = 0xFF2B2F36;
    private static final int SLOT_EMPTY = 0xFF15181D;
    private static final int SLOT_FILL = 0xFF8A93A3;
    private static final int RUNNING = 0xFF7FB069;
    private static final int AETHER = 0xFFFF6FA5;
    private static final int TEXT = 0xFFE8E8E8;
    private static final int BUTTON = 0xFF3A4152;

    private AddonParts() {
    }

    public static void registerAll() {
        GuideClientApi.registerPart(AddonIds.MACHINE_SLOTS, new MachineSlots());
        GuideClientApi.registerPart(AddonIds.AETHER_BAR, new AetherBar());
        GuideClientApi.registerPart(AddonIds.WAREHOUSE_LIST, new WarehouseList());
        GuideClientApi.registerPart(AddonIds.FACE_BUTTON, new FaceButton());
    }

    private static Font font() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null ? null : minecraft.font;
    }

    private static void slot(GuiGraphics graphics, int x, int y, boolean filled) {
        graphics.fill(x, y, x + 18, y + 18, SLOT_EMPTY);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, filled ? SLOT_FILL : SLOT_EMPTY);
        graphics.fill(x, y, x + 18, y + 1, FRAME);
        graphics.fill(x, y + 17, x + 18, y + 18, FRAME);
        graphics.fill(x, y, x + 1, y + 18, FRAME);
        graphics.fill(x + 17, y, x + 18, y + 18, FRAME);
    }

    /** A machine's input and output slots with its yield under them. */
    private static final class MachineSlots implements PagePart {

        @Override
        public int measure(PartContext context, int maxWidth) {
            return 34;
        }

        @Override
        public void render(PartContext context, GuiGraphics graphics, int x, int y, int width,
                           int mouseX, int mouseY) {
            CompoundTag data = context.data();
            int inputs = Math.max(0, data.getInt("input_slots"));
            int outputs = Math.max(0, data.getInt("output_slots"));
            int yieldPercent = Math.max(0, Math.min(100, data.getInt("yield_percent")));
            boolean running = data.getInt("running") == 1;
            for (int i = 0; i < inputs; i++) {
                slot(graphics, x + 6 + i * 20, y + 2, true);
            }
            for (int i = 0; i < outputs; i++) {
                slot(graphics, x + width - 24 - (outputs - 1 - i) * 20, y + 2, true);
            }
            int barY = y + 24;
            graphics.fill(x + 6, barY, x + width - 6, barY + 5, SLOT_EMPTY);
            int filled = (int) Math.round((width - 12) * (yieldPercent / 100.0));
            if (filled > 0) {
                graphics.fill(x + 6, barY, x + 6 + filled, barY + 5, running ? RUNNING : AETHER);
            }
        }
    }

    /** A tank's or a worn container's remaining amount as one segmented bar. */
    private static final class AetherBar implements PagePart {

        @Override
        public int measure(PartContext context, int maxWidth) {
            return 12;
        }

        @Override
        public void render(PartContext context, GuiGraphics graphics, int x, int y, int width,
                           int mouseX, int mouseY) {
            CompoundTag data = context.data();
            long value = Math.max(0, data.getLong("value"));
            long capacity = Math.max(1, data.getLong("capacity"));
            double fraction = Math.min(1.0, value / (double) capacity);
            graphics.fill(x, y, x + width, y + 9, SLOT_EMPTY);
            int filled = (int) Math.round(width * fraction);
            if (filled > 0) {
                graphics.fill(x, y, x + filled, y + 9, AETHER);
            }
            for (int i = 1; i < 8; i++) {
                int tick = x + (int) Math.round(width * (i / 8.0));
                graphics.fill(tick, y, tick + 1, y + 9, FRAME);
            }
        }
    }

    /** The warehouse contents as rows of item id and count. */
    private static final class WarehouseList implements PagePart {

        @Override
        public int measure(PartContext context, int maxWidth) {
            return 4 + Math.max(1, entries(context.data()).size()) * 11;
        }

        @Override
        public void render(PartContext context, GuiGraphics graphics, int x, int y, int width,
                           int mouseX, int mouseY) {
            List<CompoundTag> rows = entries(context.data());
            graphics.fill(x, y, x + width, y + measure(context, width), FRAME);
            Font font = font();
            int rowY = y + 3;
            if (rows.isEmpty()) {
                if (font != null) {
                    graphics.drawString(font, "—", x + 4, rowY, TEXT);
                }
                return;
            }
            for (CompoundTag row : rows) {
                String label = row.getString("id");
                String count = Integer.toString(row.getInt("count"));
                if (font != null) {
                    graphics.drawString(font, label, x + 4, rowY, TEXT);
                    graphics.drawString(font, count,
                            x + width - 4 - font.width(count), rowY, TEXT);
                }
                rowY += 11;
            }
        }

        private static List<CompoundTag> entries(CompoundTag data) {
            List<CompoundTag> out = new ArrayList<>();
            if (data != null && data.contains("entries", Tag.TAG_LIST)) {
                for (Tag entry : data.getList("entries", Tag.TAG_COMPOUND)) {
                    if (entry instanceof CompoundTag row) {
                        out.add(row);
                    }
                }
            }
            return out;
        }
    }

    /** A pressable face toggle: pressing fires the toggle event and asks for fresh data, nothing more. */
    private static final class FaceButton implements PagePart {

        @Override
        public int measure(PartContext context, int maxWidth) {
            return 18;
        }

        @Override
        public void render(PartContext context, GuiGraphics graphics, int x, int y, int width,
                           int mouseX, int mouseY) {
            CompoundTag data = context.data();
            String face = data.getString("face");
            if (face.isEmpty()) {
                face = context.arg("face");
            }
            boolean extracting = data.getInt("extracting") == 1;
            boolean hovered = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + 18;
            graphics.fill(x, y, x + width, y + 18, hovered ? 0xFF46506B : BUTTON);
            Font font = font();
            if (font != null) {
                String label = face + (extracting ? "  extracting" : "  intake");
                graphics.drawString(font, label, x + 5, y + 5, TEXT);
            }
        }

        @Override
        public boolean mouseClicked(PartContext context, double x, double y, int button) {
            if (button != 0 || x < 0 || y < 0 || y >= 18) {
                return false;
            }
            GuideClientApi.sendEvent(AddonIds.FACE_TOGGLED);
            GuideClientApi.requestPartData(context);
            return true;
        }
    }
}
