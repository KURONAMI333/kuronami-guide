// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/TextInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import com.kuronami.guide.scene.ponder.api.scene.Selection;
import com.kuronami.guide.scene.ponder.foundation.PonderScene;
import com.kuronami.guide.scene.ponder.foundation.element.OutlinerElement;
import com.kuronami.guide.scene.ponder.foundation.element.TextWindowElement;

public class TextInstruction extends FadeInOutInstruction {

	private final TextWindowElement element;
	private OutlinerElement outline;

	public TextInstruction(TextWindowElement element, int duration) {
		super(duration);
		this.element = element;
	}

	public TextInstruction(TextWindowElement element, int duration, Selection selection) {
		this(element, duration);
		outline = new OutlinerElement(o -> selection.makeOutline(o)
			.lineWidth(1 / 16f));
	}

	@Override
	public void tick(PonderScene scene) {
		super.tick(scene);
		if (outline != null)
			outline.setColor(element.getPalette().getColor());
	}

	@Override
	protected void show(PonderScene scene) {
		scene.addElement(element);
		element.setVisible(true);
		if (outline != null) {
			scene.addElement(outline);
			outline.setFade(1);
			outline.setVisible(true);
		}
	}

	@Override
	protected void hide(PonderScene scene) {
		element.setVisible(false);
		if (outline != null) {
			outline.setFade(0);
			outline.setVisible(false);
		}
	}

	@Override
	protected void applyFade(PonderScene scene, float fade) {
		element.setFade(fade);
	}

}
