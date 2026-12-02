// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/TickingInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;

public abstract class TickingInstruction extends PonderInstruction {

	private final boolean blocking;
	protected int totalTicks;
	protected int remainingTicks;

	public TickingInstruction(boolean blocking, int ticks) {
		this.blocking = blocking;
		remainingTicks = totalTicks = ticks;
	}

	@Override
	public void reset(PonderScene scene) {
		super.reset(scene);
		remainingTicks = totalTicks;
	}

	protected void firstTick(PonderScene scene) {
	}

	@Override
	public void onScheduled(PonderScene scene) {
		super.onScheduled(scene);
		if (isBlocking())
			scene.addToSceneTime(totalTicks);
	}

	@Override
	public void tick(PonderScene scene) {
		if (remainingTicks == totalTicks)
			firstTick(scene);
		if (remainingTicks > 0)
			remainingTicks--;
	}

	@Override
	public boolean isComplete() {
		return remainingTicks == 0;
	}

	@Override
	public boolean isBlocking() {
		return blocking;
	}

}
