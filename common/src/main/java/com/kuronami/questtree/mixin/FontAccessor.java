package com.kuronami.questtree.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The glyph sets behind a font, so the pixel theme can build a font whose default glyphs come from its own set. */
@Mixin(Font.class)
public interface FontAccessor {

    @Invoker("getFontSet")
    FontSet questTree$getFontSet(ResourceLocation id);
}
