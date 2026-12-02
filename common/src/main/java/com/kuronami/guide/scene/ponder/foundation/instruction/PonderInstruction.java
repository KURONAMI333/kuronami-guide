// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/PonderInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import java.util.function.Consumer;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;

public abstract class PonderInstruction {

	public boolean isBlocking() {
		return false;
	}

	public void reset(PonderScene scene) {
	}

	public abstract boolean isComplete();

	public void onScheduled(PonderScene scene) {
	}

	public abstract void tick(PonderScene scene);

	public static PonderInstruction simple(Consumer<PonderScene> callback) {
		return new Simple(callback);
	}

	private static class Simple extends PonderInstruction {

		private final Consumer<PonderScene> callback;

		public Simple(Consumer<PonderScene> callback) {
			this.callback = callback;
		}

		@Override
		public boolean isComplete() {
			return true;
		}

		@Override
		public void tick(PonderScene scene) {
			callback.accept(scene);
		}

	}

}
