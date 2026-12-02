// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/element/MinecartElement.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.element;

import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public interface MinecartElement extends AnimatedSceneElement {
	void setPositionOffset(Vec3 position, boolean immediate);

	void setRotation(float angle, boolean immediate);

	Vec3 getPositionOffset();

	Vec3 getRotation();

	interface MinecartConstructor {
		AbstractMinecart create(Level w, double x, double y, double z);
	}
}
