// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/element/PonderOverlayElement.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.element;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;
import com.kuronami.guide.scene.SceneScreen;
import com.kuronami.guide.scene.SceneUi;
import net.minecraft.client.gui.GuiGraphics;

public interface PonderOverlayElement extends PonderElement {

	void render(PonderScene scene, SceneScreen screen, GuiGraphics graphics, float partialTicks);

}
