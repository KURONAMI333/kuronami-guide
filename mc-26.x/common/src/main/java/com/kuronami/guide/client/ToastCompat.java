package com.kuronami.guide.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;

/**
 * Wave X3A bridge to the 26.x {@link Toast}: a subclass paints through {@link #renderCompat} and returns
 * the visibility it wants, as the 1.21.1 {@code render} did. The manager is captured from {@link #update}
 * because {@code extractRenderState} no longer receives it. No {@code getSoundEvent} override: our toasts
 * keep the vanilla in/out sounds until the own-sound mixin is re-ported (see the X3A report).
 */
public abstract class ToastCompat implements Toast {

    private ToastManager manager;
    private Visibility wanted = Visibility.SHOW;

    @Override
    public final void update(ToastManager manager, long fullyVisibleFor) {
        this.manager = manager;
    }

    @Override
    public final Visibility getWantedVisibility() {
        return wanted;
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor g, Font font, long fullyVisibleFor) {
        wanted = renderCompat(g, font, fullyVisibleFor);
    }

    protected abstract Visibility renderCompat(GuiGraphicsExtractor g, Font font, long time);

    /** The display-time multiplier the paints read off the old {@code ToastComponent}. */
    protected final double displayMultiplier() {
        return manager == null ? 1.0 : manager.getNotificationDisplayTimeMultiplier();
    }
}
