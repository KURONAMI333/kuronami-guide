// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/levelWrappers/SchematicLevelAccessor.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.levelWrappers;

import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

public interface SchematicLevelAccessor extends LevelAccessor {
	Set<BlockPos> getAllPositions();

	List<Entity> getEntityList();

	Map<BlockPos, BlockState> getBlockMap();

	BoundingBox getBounds();

	void setBounds(BoundingBox bounds);

	Iterable<BlockEntity> getBlockEntities();

	Iterable<BlockEntity> getRenderedBlockEntities();
}
