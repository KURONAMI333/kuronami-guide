// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/gui/element/RenderElement.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.gui.element;

import net.minecraft.client.gui.GuiGraphics;

public interface RenderElement extends FadableScreenElement {

	static RenderElement of(ScreenElement renderable) {
		return new AbstractRenderElement.SimpleRenderElement(renderable);
	}

	<T extends RenderElement> T at(float x, float y);

	<T extends RenderElement> T at(float x, float y, float z);

	<T extends RenderElement> T withBounds(int width, int height);

	<T extends RenderElement> T withAlpha(float alpha);

	int getWidth();

	int getHeight();

	float getX();

	float getY();

	float getZ();

	void render(GuiGraphics graphics);

	@Override
	default void render(GuiGraphics graphics, int x, int y, float alpha) {
		this.at(x, y).withAlpha(alpha).render(graphics);
	}
}
