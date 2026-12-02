// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/element/ElementLink.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.element;

import java.util.UUID;

public interface ElementLink<T extends PonderElement> {
	UUID getId();

	T cast(PonderElement e);
}
