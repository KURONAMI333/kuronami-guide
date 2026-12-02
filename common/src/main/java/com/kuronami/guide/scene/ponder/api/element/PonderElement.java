// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/element/PonderElement.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.element;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;

public interface PonderElement {
	default void whileSkipping(PonderScene scene) {
	}

	default void tick(PonderScene scene) {
	}

	default void reset(PonderScene scene) {
	}

	boolean isVisible();

	void setVisible(boolean visible);
}
