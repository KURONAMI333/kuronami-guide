// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/element/ElementLinkImpl.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.element;

import java.util.UUID;

import com.kuronami.guide.scene.ponder.api.element.ElementLink;
import com.kuronami.guide.scene.ponder.api.element.PonderElement;

public class ElementLinkImpl<T extends PonderElement> implements ElementLink<T> {

	private final Class<T> elementClass;
	private final UUID id;

	public ElementLinkImpl(Class<T> elementClass) {
		this(elementClass, UUID.randomUUID());
	}

	public ElementLinkImpl(Class<T> elementClass, UUID id) {
		this.elementClass = elementClass;
		this.id = id;
	}

	@Override
	public UUID getId() {
		return id;
	}

	@Override
	public T cast(PonderElement e) {
		return elementClass.cast(e);
	}

}
