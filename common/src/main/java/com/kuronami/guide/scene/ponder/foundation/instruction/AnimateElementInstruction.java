// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/AnimateElementInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import java.util.function.BiConsumer;
import java.util.function.Function;

import com.kuronami.guide.scene.ponder.api.element.ElementLink;
import com.kuronami.guide.scene.ponder.api.element.PonderSceneElement;
import com.kuronami.guide.scene.ponder.foundation.PonderScene;
import net.minecraft.world.phys.Vec3;

public class AnimateElementInstruction<T extends PonderSceneElement> extends TickingInstruction {

	protected Vec3 deltaPerTick;
	protected Vec3 totalDelta;
	protected Vec3 target;
	protected ElementLink<T> link;
	protected T element;

	private final BiConsumer<T, Vec3> setter;
	private final Function<T, Vec3> getter;

	protected AnimateElementInstruction(ElementLink<T> link, Vec3 totalDelta, int ticks,
										BiConsumer<T, Vec3> setter, Function<T, Vec3> getter) {
		super(false, ticks);
		this.link = link;
		this.setter = setter;
		this.getter = getter;
		this.deltaPerTick = totalDelta.scale(1d / ticks);
		this.totalDelta = totalDelta;
		this.target = totalDelta;
	}

	@Override
	protected final void firstTick(PonderScene scene) {
		super.firstTick(scene);
		element = scene.resolve(link);
		if (element == null)
			return;
		target = getter.apply(element)
			.add(totalDelta);
	}

	@Override
	public void tick(PonderScene scene) {
		super.tick(scene);
		if (element == null)
			return;
		if (remainingTicks == 0) {
			setter.accept(element, target);
			setter.accept(element, target);
			return;
		}
		setter.accept(element, getter.apply(element)
			.add(deltaPerTick));
	}

}
