package com.kuronami.guide.client;

import net.minecraft.client.gui.components.toasts.Toast;

/**
 * Hands the in-flight toast off from {@code ToastInstance.update()} to the visibility-sound call that
 * {@code ToastManager} makes right after it, so the manager mixin can swap the vanilla sound for ours
 * without naming the package-private instance type. Single client thread, one toast at a time.
 */
public final class ToastSoundGate {
    public static boolean ownSound;
    public static Toast.Visibility visibility;

    private ToastSoundGate() {
    }
}
