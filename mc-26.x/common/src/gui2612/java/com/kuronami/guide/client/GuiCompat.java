package com.kuronami.guide.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;
import org.joml.Matrix4f;

/**
 * Wave X3A drawing/input bridge for 26.1.2: the 1.21.1 {@code GuiGraphics} calls the screens were
 * written against, on top of {@link GuiGraphicsExtractor} and its {@code RenderPipeline} {@code blit}.
 * 26.1.2 also keeps the open screen and the toast manager on Minecraft itself, hence the split
 * from the 26.2 copy.
 */
public final class GuiCompat {

    private GuiCompat() {
    }

    /** The 11-argument 1.21.1 {@code blit}: destination size in the texture is explicit. */
    public static void blit(GuiGraphicsExtractor g, Identifier texture, int x, int y, float u, float v,
                            int width, int height, int srcWidth, int srcHeight, int texWidth, int texHeight) {
        g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, srcWidth, srcHeight, texWidth, texHeight);
    }

    /**
     * The 1.21.1 {@code blit} whose source region is the size drawn: (x, y, u, v, width, height, texWidth,
     * texHeight). The 26.x pipeline call takes the source size explicitly, so it is the drawn size here. (This
     * overload used to take the width and height first; with int u/v at the call sites that silently bound the
     * book's arrows and strips to the wrong arguments and scattered the sheet across the screen.)
     */
    public static void blit(GuiGraphicsExtractor g, Identifier texture, int x, int y, float u, float v,
                            int width, int height, int texWidth, int texHeight) {
        g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, width, height, texWidth, texHeight);
    }

    /**
     * The full blit with an ARGB tint multiplied in. 26.x extracts the draw calls, so the tint has to travel
     * with the call itself; there is no shader-colour state left to set ahead of it.
     */
    public static void blitTinted(GuiGraphicsExtractor g, Identifier texture, int x, int y, float u, float v,
                                  int width, int height, int srcWidth, int srcHeight, int texWidth, int texHeight, int color) {
        g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, srcWidth, srcHeight, texWidth, texHeight, color);
    }

    /** The drawn-size blit above, with an ARGB tint. */
    public static void blitTinted(GuiGraphicsExtractor g, Identifier texture, int x, int y, float u, float v,
                                  int width, int height, int texWidth, int texHeight, int color) {
        g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, width, height, texWidth, texHeight, color);
    }

    /** A widget drawn by hand (an edit box the screen paints itself), as {@code render} did in 1.21.1. */
    public static void renderWidget(GuiGraphicsExtractor g, AbstractWidget widget, int mouseX, int mouseY, float partialTick) {
        widget.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    /** The current 2D pose as a 4x4 matrix, for the vertex writers that still take one (z is flattened to 1). */
    public static Matrix4f matrix(GuiGraphicsExtractor g) {
        Matrix3x2fStack s = g.pose();
        Matrix4f m = new Matrix4f();
        m.m00(s.m00());
        m.m01(s.m01());
        m.m10(s.m10());
        m.m11(s.m11());
        m.m20(s.m20());
        m.m21(s.m21());
        return m;
    }

    public static boolean keyDown(int code) {
        var window = net.minecraft.client.Minecraft.getInstance().getWindow();
        return window != null && InputConstants.isKeyDown(window, code);
    }

    public static boolean controlDown() {
        return keyDown(InputConstants.KEY_LCONTROL) || keyDown(InputConstants.KEY_RCONTROL);
    }

    public static boolean shiftDown() {
        return keyDown(InputConstants.KEY_LSHIFT) || keyDown(InputConstants.KEY_RSHIFT);
    }

    public static boolean altDown() {
        return keyDown(InputConstants.KEY_LALT) || keyDown(InputConstants.KEY_RALT);
    }

    public static boolean metaDown() {
        return keyDown(InputConstants.KEY_LSUPER) || keyDown(InputConstants.KEY_RSUPER);
    }

    /** The keyboard key type: 26.1.2/26.2 name it KEYSYM, 26.3+ KEYBOARD. */
    public static final InputConstants.Type KEYBOARD_TYPE = InputConstants.Type.KEYSYM;

    /** The open screen: a Minecraft field on 26.1.2, a Gui accessor from 26.2 on. */
    public static net.minecraft.client.gui.screens.Screen screen(net.minecraft.client.Minecraft mc) {
        return mc.screen;
    }

    public static void setScreen(net.minecraft.client.Minecraft mc, net.minecraft.client.gui.screens.Screen screen) {
        mc.setScreen(screen);
    }

    public static net.minecraft.client.gui.components.toasts.ToastManager toastManager(net.minecraft.client.Minecraft mc) {
        return mc.getToastManager();
    }

    /** The second KeyEvent component: scancode on 26.1.2/26.2, keycode on 26.3+. */
    public static int scanCode(net.minecraft.client.input.KeyEvent event) {
        return event.scancode();
    }

    public static net.minecraft.advancements.AdvancementTree advancementTree(net.minecraft.client.multiplayer.ClientAdvancements advancements) {
        return advancements.getTree();
    }

    public static net.minecraft.network.chat.Component displayTitle(net.minecraft.advancements.DisplayInfo display) {
        return display.getTitle();
    }

    public static net.minecraft.world.item.ItemStackTemplate displayIcon(net.minecraft.advancements.DisplayInfo display) {
        return display.getIcon();
    }

    public static net.minecraft.client.input.KeyEvent keyEvent(int key, int scanCode, int modifiers) {
        return new net.minecraft.client.input.KeyEvent(key, scanCode, modifiers);
    }

    public static net.minecraft.client.resources.sounds.SimpleSoundInstance uiSound(net.minecraft.sounds.SoundEvent event, float volume, float pitch) {
        return net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(event, volume, pitch);
    }

    public static net.minecraft.client.resources.sounds.SimpleSoundInstance uiSound(net.minecraft.sounds.SoundEvent event, float volume) {
        return net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(event, volume);
    }

    public static net.minecraft.client.resources.sounds.SimpleSoundInstance uiSound(net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> event, float volume) {
        return net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(event, volume);
    }

    /** Whether the player hid the HUD with F1: an Options flag on 26.1.2, the Hud toggle state from 26.2 on. */
    public static boolean isGuiHidden(net.minecraft.client.Minecraft mc) {
        return mc.options.hideGui;
    }

    /** Registers a derived texture built from pixels. 26.4 textures are provider/handle based and have no equivalent yet, so there this is a no-op and the caller falls back. */
    public static boolean registerDerivedTexture(Identifier id, com.mojang.blaze3d.platform.NativeImage image) {
        net.minecraft.client.Minecraft.getInstance().getTextureManager().register(id,
                new net.minecraft.client.renderer.texture.DynamicTexture(() -> "kuronami_guide derived", image));
        return true;
    }
}
