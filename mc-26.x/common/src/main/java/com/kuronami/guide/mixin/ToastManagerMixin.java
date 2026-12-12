package com.kuronami.guide.mixin;

import com.kuronami.guide.client.ClientConfig;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.QtSounds;
import com.kuronami.guide.client.ToastSoundGate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Our toasts slide in and out with the mod's own sounds; every other toast keeps vanilla's. */
@Mixin(ToastManager.class)
public abstract class ToastManagerMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "lambda$update$0", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/toasts/Toast$Visibility;playSound(Lnet/minecraft/client/sounds/SoundManager;)V"))
    private void kGuide$toastSound(CallbackInfoReturnable<Boolean> ci) {
        if (!ToastSoundGate.ownSound) {
            return;
        }
        ToastSoundGate.ownSound = false;
        if (ClientProgress.importPending()) {
            // an import's reload re-reads progress; our toast burst would talk over the finished sound
            ci.cancel();
            return;
        }
        if (ClientConfig.completionSounds) {
            boolean show = ToastSoundGate.visibility == Toast.Visibility.SHOW;
            minecraft.getSoundManager().play(com.kuronami.guide.client.GuiCompat.uiSound(
                    show ? QtSounds.TOAST_IN : QtSounds.TOAST_OUT, 1, 0.8f));
        }
        ci.cancel();
    }
}
