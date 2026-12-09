package com.kuronami.guide.mixin;

import com.kuronami.guide.server.ProgressService;
import com.kuronami.guide.server.Restrictions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * use_item tasks: an item was used (eaten, drunk, thrown, drawn, placed by use). A restriction on the item's
 * {@code use} action refuses it before anything happens (DATA_MODEL.md "制限").
 */
@Mixin(ItemStack.class)
public abstract class ItemStackUseMixin {

    @Unique
    private static final ThreadLocal<ItemStack> KGUIDE_USED_STACK = new ThreadLocal<>();

    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void kGuide$beforeUse(Level level, Player player, InteractionHand hand,
                                     CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        // clear first (2026-12-09 review): a previous call that threw between HEAD and RETURN left its stack
        // here, and a cancelled call below must not let the RETURN half read it as this call's item
        KGUIDE_USED_STACK.remove();
        if (player instanceof ServerPlayer sp) {
            ItemStack self = (ItemStack) (Object) this;
            if (Restrictions.blockedItem(sp, self, "use")) {
                cir.setReturnValue(InteractionResultHolder.fail(self));
                return;
            }
            KGUIDE_USED_STACK.set(self.copy());
        }
    }

    @Inject(method = "use", at = @At("RETURN"))
    private void kGuide$used(Level level, Player player, InteractionHand hand,
                                CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        ItemStack stack = KGUIDE_USED_STACK.get();
        KGUIDE_USED_STACK.remove();
        if (stack != null && player instanceof ServerPlayer sp && cir.getReturnValue().getResult().consumesAction()) {
            // the copy is taken before the use: eating the last item leaves an empty stack at RETURN
            ProgressService.onUseItem(sp, stack);
        }
    }
}
