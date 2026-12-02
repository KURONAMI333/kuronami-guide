// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/AnimateWorldSectionInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import java.util.function.BiConsumer;
import java.util.function.Function;

import com.kuronami.guide.scene.ponder.api.element.ElementLink;
import com.kuronami.guide.scene.ponder.api.element.WorldSectionElement;
import net.minecraft.world.phys.Vec3;

public class AnimateWorldSectionInstruction extends AnimateElementInstruction<WorldSectionElement> {

	public static AnimateWorldSectionInstruction rotate(ElementLink<WorldSectionElement> link, Vec3 rotation,
														int ticks) {
		return new AnimateWorldSectionInstruction(link, rotation, ticks,
			(wse, v) -> wse.setAnimatedRotation(v, ticks == 0), WorldSectionElement::getAnimatedRotation);
	}

	public static AnimateWorldSectionInstruction move(ElementLink<WorldSectionElement> link, Vec3 offset, int ticks) {
		return new AnimateWorldSectionInstruction(link, offset, ticks, (wse, v) -> wse.setAnimatedOffset(v, ticks == 0),
			WorldSectionElement::getAnimatedOffset);
	}

	protected AnimateWorldSectionInstruction(ElementLink<WorldSectionElement> link, Vec3 totalDelta, int ticks,
											 BiConsumer<WorldSectionElement, Vec3> setter, Function<WorldSectionElement, Vec3> getter) {
		super(link, totalDelta, ticks, setter, getter);
	}

}
