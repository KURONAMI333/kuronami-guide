package com.kuronami.questtree.client;

import com.kuronami.questtree.Constants;
import com.kuronami.questtree.mixin.FontAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

/**
 * The pixel theme's font: Japanese from {@code font/ui.json} (PixelMplus12), everything else from minecraft:default.
 * Text that names its own font keeps it. The glyph sets are looked up on every draw, so a resource reload is seen.
 */
final class KgFont {

    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "ui");

    private static Font font;

    private KgFont() {
    }

    /** The font KG's own screens draw with under the current theme. */
    static Font get() {
        Font vanilla = Minecraft.getInstance().font;
        if (!Ui.PIXEL) {
            return vanilla;
        }
        if (font == null) {
            FontAccessor sets = (FontAccessor) vanilla;
            font = new Font(id -> sets.questTree$getFontSet(Style.DEFAULT_FONT.equals(id) ? ID : id), false);
        }
        return font;
    }
}
