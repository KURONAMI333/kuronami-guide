package com.kuronami.guide.mixin;

import com.kuronami.guide.server.SkillExperience;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** heal experience: the health actually gained (nothing when already full or when another mod cancels the heal). */
@Mixin(LivingEntity.class)
public abstract class LivingHealMixin {

    @Unique
    private float kGuide$before;
    /** A heal listener may heal again inside heal(): only the outermost call is measured, so nothing counts twice. */
    @Unique
    private int kGuide$depth;

    @Inject(method = "heal", at = @At("HEAD"))
    private void kGuide$beforeHeal(float amount, CallbackInfo ci) {
        if (kGuide$depth++ == 0) {
            kGuide$before = ((LivingEntity) (Object) this).getHealth();
        }
    }

    @Inject(method = "heal", at = @At("RETURN"))
    private void kGuide$afterHeal(float amount, CallbackInfo ci) {
        // counting down in finally keeps a throw from our own report (or an addon listener it calls) from leaving the
        // counter stuck, which would silence every later heal for this entity (2026-10-22 release review)
        try {
            if (kGuide$depth == 1 && (Object) this instanceof ServerPlayer sp) {
                float gained = sp.getHealth() - kGuide$before;
                if (gained > 0) {
                    SkillExperience.onHeal(sp, gained);
                }
            }
        } finally {
            if (kGuide$depth > 0) {
                kGuide$depth--;
            }
        }
    }
}
