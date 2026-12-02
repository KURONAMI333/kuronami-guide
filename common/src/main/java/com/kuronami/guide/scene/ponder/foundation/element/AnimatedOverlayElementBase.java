// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/element/AnimatedOverlayElementBase.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.element;

import com.kuronami.guide.scene.catnip.animation.LerpedFloat;
import com.kuronami.guide.scene.ponder.api.element.AnimatedOverlayElement;

public abstract class AnimatedOverlayElementBase extends PonderElementBase implements AnimatedOverlayElement {

	protected LerpedFloat fade;

	public AnimatedOverlayElementBase() {
		fade = LerpedFloat.linear()
			.startWithValue(0);
	}

	@Override
	public void setFade(float fade) {
		this.fade.setValue(fade);
	}

	@Override
	public float getFade(float partialTicks) {
		return this.fade.getValue(partialTicks);
	}

}
