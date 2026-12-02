// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/mixin/accessor/TimerAccessor.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.mixin.accessor;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.client.DeltaTracker;

@Mixin(DeltaTracker.Timer.class)
public interface TimerAccessor {
	@Accessor("deltaTickResidual")
	float catnip$getDeltaTickResidual();
}
