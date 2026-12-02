// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/element/TrackedElementBase.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.element;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;

import com.kuronami.guide.scene.ponder.api.element.TrackedElement;
import com.kuronami.guide.scene.ponder.api.level.PonderLevel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

public abstract class TrackedElementBase<T> extends PonderElementBase implements TrackedElement<T> {

	private final WeakReference<T> reference;

	public TrackedElementBase(T wrapped) {
		this.reference = new WeakReference<>(wrapped);
	}

	@Override
	public void ifPresent(Consumer<T> func) {
		T resolved = reference.get();
		if (resolved == null)
			return;
		func.accept(resolved);
	}

	@Override
	public void renderFirst(PonderLevel world, MultiBufferSource buffer, GuiGraphics graphics, float pt) {
	}

	@Override
	public void renderLayer(PonderLevel world, MultiBufferSource buffer, RenderType type, GuiGraphics graphics, float pt) {
	}

	@Override
	public void renderLast(PonderLevel world, MultiBufferSource buffer, GuiGraphics graphics, float pt) {
	}

}
