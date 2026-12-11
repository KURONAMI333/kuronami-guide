package com.kuronami.guide.mixin;

import com.kuronami.guide.server.SkillExperience;
import net.minecraft.advancements.criterion.FishingRodHookedTrigger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;

/**
 * fish_item experience: the advancement trigger receives exactly the caught items.
 * <p>
 * Wave X2 version adapter: identical to the main source set copy except the trigger class lives in
 * {@code net.minecraft.advancements.criterion} on 26.1.2 (it moved to {@code advancements.triggers} in 26.2).
 */
@Mixin(FishingRodHookedTrigger.class)
public abstract class FishingTriggerMixin {

    @Inject(method = "trigger", at = @At("HEAD"))
    private void kGuide$fished(ServerPlayer player, ItemStack rod, FishingHook hook, Collection<ItemStack> items, CallbackInfo ci) {
        for (ItemStack st : items) {
            SkillExperience.onFish(player, st.copy());
        }
    }
}
