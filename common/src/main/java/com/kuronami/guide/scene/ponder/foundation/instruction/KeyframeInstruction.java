// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/KeyframeInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;

public class KeyframeInstruction extends PonderInstruction {

	public static final KeyframeInstruction IMMEDIATE = new KeyframeInstruction(false);
	public static final KeyframeInstruction DELAYED = new KeyframeInstruction(true);

	private final boolean delayed;

	private KeyframeInstruction(boolean delayed) {
		this.delayed = delayed;
	}

	@Override
	public boolean isComplete() {
		return true;
	}

	@Override
	public void tick(PonderScene scene) {
	}

	@Override
	public void onScheduled(PonderScene scene) {
		scene.markKeyframe(delayed ? 6 : 0);
	}
}
