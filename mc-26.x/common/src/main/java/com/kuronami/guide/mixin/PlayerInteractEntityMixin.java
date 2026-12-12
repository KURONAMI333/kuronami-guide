package com.kuronami.guide.mixin;

import com.kuronami.guide.server.GiverService;
import com.kuronami.guide.server.ProgressService;
import com.kuronami.guide.server.Restrictions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * interact_entity tasks: a player right-clicked an entity. A restriction on the held item's {@code use} action also
 * refuses the interaction (DATA_MODEL.md "制限"). An entity linked as a quest giver opens the book instead of its own
 * interaction (2026-10-22, G3); sneaking still reaches the entity's normal interaction.
 */
@Mixin(Player.class)
public abstract class PlayerInteractEntityMixin {

    @Inject(method = "interactOn", at = @At("HEAD"), cancellable = true)
    private void kGuide$beforeInteractOn(Entity entity, InteractionHand hand, net.minecraft.world.phys.Vec3 hitPos,
                                            CallbackInfoReturnable<InteractionResult> cir) {
        // a quest giver answers first: a held item that a "use" rule refuses must not take the book away from it
        // (2026-10-22 review, L4)
        if ((Object) this instanceof ServerPlayer sp && GiverService.onInteract(sp, entity)) {
            cir.setReturnValue(InteractionResult.SUCCESS);
            return;
        }
        if ((Object) this instanceof ServerPlayer sp
                && Restrictions.blockedItem(sp, sp.getItemInHand(hand), "use")) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "interactOn", at = @At("RETURN"))
    private void kGuide$interacted(Entity entity, InteractionHand hand, net.minecraft.world.phys.Vec3 hitPos, CallbackInfoReturnable<InteractionResult> cir) {
        if ((Object) this instanceof ServerPlayer sp && cir.getReturnValue().consumesAction()) {
            ProgressService.onInteractEntity(sp, entity);
        }
    }
}
