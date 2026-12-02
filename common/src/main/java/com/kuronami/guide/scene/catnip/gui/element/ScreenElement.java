// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/gui/element/ScreenElement.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.gui.element;

import net.minecraft.client.gui.GuiGraphics;

public interface ScreenElement {

	void render(GuiGraphics graphics, int x, int y);
}
