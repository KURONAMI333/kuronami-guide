package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;

/**
 * Wave X3A bridge for 26.1.2-26.3: screens write the 1.21.1 shape ({@code renderScreen} plus the legacy
 * mouse/key/char hooks) and this class adapts {@code extractRenderState} and the event records to it.
 */
public abstract class GuideScreen extends Screen {

    protected GuideScreen(Component title) {
        super(title);
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        this.hostGraphics = g;
        renderScreen(g, mouseX, mouseY, partialTick);
    }

    /** The extractor of the frame being drawn; the legacy blurred-background helper draws into it. */
    protected GuiGraphicsExtractor hostGraphics;

    /**
     * The 1.21.1 {@code renderBlurredBackground(partialTick)} screens call by hand.
     * No-op on 26.x: the framework already ran {@code extractBackground} (blur)
     * before {@code extractRenderState}, and GuiRenderState allows one blur per
     * frame, so a second call crashes ("Can only blur once per frame").
     */
    protected void renderBlurredBackground(float partialTick) {
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
    }

    /**
     * The 1.21.1 {@code renderBackground} call screens make by hand. No-op on
     * 26.x for the same reason as {@link #renderBlurredBackground}: the
     * framework already extracted the background this frame.
     */
    protected void renderBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
    }

    protected abstract void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick);

    protected boolean mouseClicked(double mouseX, double mouseY, int button) {
        return super.mouseClicked(new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(button, 0)), false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return mouseClicked(event.x(), event.y(), event.button());
    }

    protected boolean mouseReleased(double mouseX, double mouseY, int button) {
        return super.mouseReleased(new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(button, 0)));
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return mouseReleased(event.x(), event.y(), event.button());
    }

    protected boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return super.mouseDragged(new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(button, 0)), dragX, dragY);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return mouseDragged(event.x(), event.y(), event.button(), dragX, dragY);
    }

    protected boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return super.keyPressed(GuiCompat.keyEvent(keyCode, scanCode, modifiers));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return keyPressed(event.key(), GuiCompat.scanCode(event), event.modifiers());
    }

    protected boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        return super.keyReleased(GuiCompat.keyEvent(keyCode, scanCode, modifiers));
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        return keyReleased(event.key(), GuiCompat.scanCode(event), event.modifiers());
    }

    protected boolean charTyped(char codePoint, int modifiers) {
        return super.charTyped(new CharacterEvent(codePoint));
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return charTyped((char) event.codepoint(), 0);
    }
}
