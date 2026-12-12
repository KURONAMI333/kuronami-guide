package com.kuronami.guide.mixin;

import com.kuronami.guide.server.SkillExperience;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** eat_food experience. 26.x removed Player.eat; finishUsingItem is where a use completes. */
@Mixin(ItemStack.class)
public abstract class PlayerEatMixin {

    @Inject(method = "finishUsingItem", at = @At("HEAD"))
    private void kGuide$eat(Level level, LivingEntity user, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack stack = (ItemStack) (Object) this;
        if (user instanceof ServerPlayer sp && stack.has(DataComponents.FOOD)) {
            SkillExperience.onEat(sp, stack.copy());
        }
    }
}
