// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/scene/VectorUtil.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.scene;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

public interface VectorUtil {
	Vec3 centerOf(int x, int y, int z);

	Vec3 centerOf(BlockPos pos);

	Vec3 topOf(int x, int y, int z);

	Vec3 topOf(BlockPos pos);

	Vec3 blockSurface(BlockPos pos, Direction face);

	Vec3 blockSurface(BlockPos pos, Direction face, float margin);

	Vec3 of(double x, double y, double z);
}
