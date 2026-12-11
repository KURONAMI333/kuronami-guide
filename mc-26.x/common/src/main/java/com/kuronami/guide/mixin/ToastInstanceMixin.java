package com.kuronami.guide.mixin;

import com.kuronami.guide.client.OwnSoundToast;
import com.kuronami.guide.client.ToastSoundGate;
import net.minecraft.client.gui.components.toasts.Toast;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records whether the toast being updated carries our own in/out sounds (see {@link ToastSoundGate}). */
@Mixin(targets = "net.minecraft.client.gui.components.toasts.ToastManager$ToastInstance")
public abstract class ToastInstanceMixin {

    @Shadow
    @Final
    private Toast toast;

    @Shadow
    private Toast.Visibility visibility;

    @Inject(method = "update", at = @At("HEAD"))
    private void kGuide$beginUpdate(CallbackInfo ci) {
        ToastSoundGate.ownSound = false;
    }

    @Inject(method = "update", at = @At("RETURN"))
    private void kGuide$endUpdate(CallbackInfo ci) {
        ToastSoundGate.ownSound = toast instanceof OwnSoundToast;
        ToastSoundGate.visibility = visibility;
    }
}
