package com.kuronami.guide.mixin;

import com.kuronami.guide.server.ProgressService;
import com.kuronami.guide.server.SkillExperience;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pufferfish's Skills {@code criterion} experience and soft-progress advancement sync on the server. */
@Mixin(PlayerAdvancements.class)
public abstract class AdvancementCriterionMixin {

    @Shadow
    private ServerPlayer player;

    @Inject(method = "award", at = @At("RETURN"))
    private void kGuide$criterion(AdvancementHolder advancement, String criterionName, CallbackInfoReturnable<Boolean> cir) {
        // only a criterion this call actually awarded counts: an already-held criterion (or an automatic
        // re-check awarding nothing new) returns false and must not pay experience a second time
        if (cir.getReturnValueZ() && player != null) {
            if (advancement != null && advancement.id() != null) {
                SkillExperience.onCriterion(player, advancement.id(), criterionName);
            }
            ProgressService.onAdvancementChanged(player);
        }
    }

    @Inject(method = "revoke", at = @At("RETURN"))
    private void kGuide$criterionRevoke(AdvancementHolder advancement, String criterionName,
                                        CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && player != null) {
            ProgressService.onAdvancementChanged(player);
        }
    }
}
