package com.kuronami.guide.scene;

import net.minecraft.client.gui.Font;

/** The screen a guide scene is drawn into. Stands in for Ponder's PonderUI as the element render target. */
public interface SceneScreen {
	Font getFontRenderer();

	int width();

	int height();
}
