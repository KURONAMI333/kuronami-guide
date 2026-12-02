// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/PonderPalette.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api;

import com.kuronami.guide.scene.catnip.theme.Color;

public enum PonderPalette {

	WHITE(0xeeeeee),
	BLACK(0x221111),

	RED(0xff5d6c),
	GREEN(0x8cba51),
	BLUE(0x5f6caf),

	SLOW(0x22ff22),
	MEDIUM(0x0084ff),
	FAST(0xff55ff),

	INPUT(0x7fcde0),
	OUTPUT(0xddc166),

	;

	private final Color color;

	PonderPalette(int color) {
		this.color = new Color(color, false).setImmutable();
	}

	public int getColor() {
		return color.getRGB();
	}

	public Color getColorObject() {
		return color;
	}
}
