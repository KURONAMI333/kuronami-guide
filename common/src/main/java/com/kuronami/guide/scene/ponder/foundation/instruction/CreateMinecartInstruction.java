// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/CreateMinecartInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import com.kuronami.guide.scene.ponder.api.element.MinecartElement;
import net.minecraft.core.Direction;

public class CreateMinecartInstruction extends FadeIntoSceneInstruction<MinecartElement> {

	public CreateMinecartInstruction(int fadeInTicks, Direction fadeInFrom, MinecartElement element) {
		super(fadeInTicks, fadeInFrom, element);
	}

	@Override
	protected Class<MinecartElement> getElementClass() {
		return MinecartElement.class;
	}

}
