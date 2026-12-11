package com.kuronami.guide.mixin;

import com.kuronami.guide.FabricDamage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player overrides actuallyHurt without calling super, so players need their own hook (see FabricActuallyHurtMixin). */
@Mixin(Player.class)
public abstract class FabricPlayerActuallyHurtMixin {

    @Unique
    private float kGuide$healthBefore;

    @Inject(method = "actuallyHurt", at = @At("HEAD"))
    private void kGuide$before(ServerLevel level, DamageSource source, float amount, CallbackInfo ci) {
        kGuide$healthBefore = ((Player) (Object) this).getHealth();
    }

    @Inject(method = "actuallyHurt", at = @At("RETURN"))
    private void kGuide$after(ServerLevel level, DamageSource source, float amount, CallbackInfo ci) {
        FabricDamage.report((Player) (Object) this, source, kGuide$healthBefore);
    }
}
