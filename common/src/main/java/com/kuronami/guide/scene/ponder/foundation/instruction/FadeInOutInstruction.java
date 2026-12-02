// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/FadeInOutInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;

public abstract class FadeInOutInstruction extends TickingInstruction {

	protected static final int fadeTime = 5;

	public FadeInOutInstruction(int duration) {
		super(false, duration + 2 * fadeTime);
	}

	protected abstract void show(PonderScene scene);

	protected abstract void hide(PonderScene scene);

	protected abstract void applyFade(PonderScene scene, float fade);

	@Override
	protected void firstTick(PonderScene scene) {
		super.firstTick(scene);
		show(scene);
		applyFade(scene, 0);
	}

	@Override
	public void tick(PonderScene scene) {
		super.tick(scene);
		int elapsed = totalTicks - remainingTicks;

		if (elapsed < fadeTime) {
			float fade = (elapsed / (float) fadeTime);
			applyFade(scene, fade * fade);

		} else if (remainingTicks < fadeTime) {
			float fade = (remainingTicks / (float) fadeTime);
			applyFade(scene, fade * fade);

		} else
			applyFade(scene, 1);

		if (remainingTicks == 0) {
			applyFade(scene, 0);
			hide(scene);
		}

	}

}
