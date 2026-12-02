// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/scene/EffectInstructions.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.scene;

import com.kuronami.guide.scene.ponder.api.ParticleEmitter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.phys.Vec3;

public interface EffectInstructions {
	void emitParticles(Vec3 location, ParticleEmitter emitter, float amountPerCycle, int cycles);

	<T extends ParticleOptions> ParticleEmitter simpleParticleEmitter(T data, Vec3 motion);

	<T extends ParticleOptions> ParticleEmitter particleEmitterWithinBlockSpace(T data, Vec3 motion);

	void indicateRedstone(BlockPos pos);

	void indicateSuccess(BlockPos pos);

	void createRedstoneParticles(BlockPos pos, int color, int amount);
}
