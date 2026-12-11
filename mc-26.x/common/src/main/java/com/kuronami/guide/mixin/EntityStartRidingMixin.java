package com.kuronami.guide.mixin;

import com.kuronami.guide.server.ProgressService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ride tasks: a player mounted an entity. */
@Mixin(Entity.class)
public abstract class EntityStartRidingMixin {

    @Inject(method = "startRiding(Lnet/minecraft/world/entity/Entity;ZZ)Z", at = @At("RETURN"))
    private void kGuide$startedRiding(Entity vehicle, boolean force, boolean sendEvent, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayer sp && cir.getReturnValueZ()) {
            ProgressService.onRide(sp, vehicle);
        }
    }
}
