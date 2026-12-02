// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/instruction/LineInstruction.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.foundation.instruction;

import com.kuronami.guide.scene.ponder.api.PonderPalette;
import com.kuronami.guide.scene.ponder.foundation.PonderScene;
import net.minecraft.world.phys.Vec3;

public class LineInstruction extends TickingInstruction {

	private final PonderPalette color;
	private final Vec3 start;
	private final Vec3 end;
	private final boolean big;

	public LineInstruction(PonderPalette color, Vec3 start, Vec3 end, int ticks, boolean big) {
		super(false, ticks);
		this.color = color;
		this.start = start;
		this.end = end;
		this.big = big;
	}

	@Override
	public void tick(PonderScene scene) {
		super.tick(scene);
		scene.getOutliner()
			.showLine(start, start, end)
			.lineWidth(big ? 1 / 8f : 1 / 16f)
			.colored(color.getColor());
	}

}
