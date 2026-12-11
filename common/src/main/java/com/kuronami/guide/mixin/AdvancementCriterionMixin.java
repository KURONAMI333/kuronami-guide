package com.kuronami.guide.mixin;

import com.kuronami.guide.server.SkillExperience;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pufferfish's Skills {@code criterion} experience: every awarded advancement criterion on the server. */
@Mixin(PlayerAdvancements.class)
public abstract class AdvancementCriterionMixin {

    @Shadow
    private ServerPlayer player;

    @Inject(method = "award", at = @At("HEAD"))
    private void kGuide$criterion(AdvancementHolder advancement, String criterionName, CallbackInfoReturnable<Boolean> cir) {
        if (player != null && advancement != null && advancement.id() != null) {
            SkillExperience.onCriterion(player, advancement.id(), criterionName);
        }
    }
}
