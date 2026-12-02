// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/ParticleEmitter.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api;

import com.kuronami.guide.scene.ponder.api.level.PonderLevel;

@FunctionalInterface
public interface ParticleEmitter {
	void create(PonderLevel world, double x, double y, double z);
}
