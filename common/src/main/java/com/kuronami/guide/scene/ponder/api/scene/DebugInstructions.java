// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/scene/DebugInstructions.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.scene;

import java.util.function.Consumer;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;
import com.kuronami.guide.scene.ponder.foundation.instruction.PonderInstruction;

public interface DebugInstructions {
	void debugSchematic();

	void addInstructionInstance(PonderInstruction instruction);

	void enqueueCallback(Consumer<PonderScene> callback);
}
