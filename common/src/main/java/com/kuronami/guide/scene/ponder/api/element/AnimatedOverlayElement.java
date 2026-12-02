// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/element/AnimatedOverlayElement.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.element;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;
import com.kuronami.guide.scene.SceneScreen;
import com.kuronami.guide.scene.SceneUi;
import net.minecraft.client.gui.GuiGraphics;

public interface AnimatedOverlayElement extends PonderOverlayElement {

	void setFade(float fade);

	float getFade(float partialTicks);

	@Override
	default void render(PonderScene scene, SceneScreen screen, GuiGraphics graphics, float partialTicks) {
		render(scene, screen, graphics, partialTicks, getFade(partialTicks));
	}

	void render(PonderScene scene, SceneScreen screen, GuiGraphics graphics, float partialTicks, float fade);
}
