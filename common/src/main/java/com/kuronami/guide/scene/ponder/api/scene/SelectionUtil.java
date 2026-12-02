// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/scene/SelectionUtil.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.scene;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;

public interface SelectionUtil {
	Selection everywhere();

	Selection position(int x, int y, int z);

	Selection position(BlockPos pos);

	Selection fromTo(int x, int y, int z, int x2, int y2, int z2);

	Selection fromTo(BlockPos pos1, BlockPos pos2);

	Selection column(int x, int z);

	Selection layer(int y);

	Selection layersFrom(int y);

	Selection layers(int y, int height);

	Selection cuboid(BlockPos origin, Vec3i size);
}
