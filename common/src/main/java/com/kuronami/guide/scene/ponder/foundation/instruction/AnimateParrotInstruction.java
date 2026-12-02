// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/AnimateParrotInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import java.util.function.BiConsumer;
import java.util.function.Function;

import com.kuronami.guide.scene.ponder.api.element.ElementLink;
import com.kuronami.guide.scene.ponder.api.element.ParrotElement;
import net.minecraft.world.phys.Vec3;

public class AnimateParrotInstruction extends AnimateElementInstruction<ParrotElement> {

	public static AnimateParrotInstruction rotate(ElementLink<ParrotElement> link, Vec3 rotation, int ticks) {
		return new AnimateParrotInstruction(link, rotation, ticks, (wse, v) -> wse.setRotation(v, ticks == 0),
			ParrotElement::getRotation);
	}

	public static AnimateParrotInstruction move(ElementLink<ParrotElement> link, Vec3 offset, int ticks) {
		return new AnimateParrotInstruction(link, offset, ticks, (wse, v) -> wse.setPositionOffset(v, ticks == 0),
			ParrotElement::getPositionOffset);
	}

	protected AnimateParrotInstruction(ElementLink<ParrotElement> link, Vec3 totalDelta, int ticks,
									   BiConsumer<ParrotElement, Vec3> setter, Function<ParrotElement, Vec3> getter) {
		super(link, totalDelta, ticks, setter, getter);
	}

}
