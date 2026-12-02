// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/scene/OverlayInstructions.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.scene;

import com.kuronami.guide.scene.catnip.math.Pointing;
import com.kuronami.guide.scene.ponder.api.PonderPalette;
import com.kuronami.guide.scene.ponder.api.element.InputElementBuilder;
import com.kuronami.guide.scene.ponder.api.element.TextElementBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public interface OverlayInstructions {
	TextElementBuilder showText(int duration);

	TextElementBuilder showOutlineWithText(Selection selection, int duration);

	InputElementBuilder showControls(Vec3 sceneSpace, Pointing direction, int duration);

	void chaseBoundingBoxOutline(PonderPalette color, Object slot, AABB boundingBox, int duration);

	void showCenteredScrollInput(BlockPos pos, Direction side, int duration);

	void showScrollInput(Vec3 location, Direction side, int duration);

	void showRepeaterScrollInput(BlockPos pos, int duration);

	void showFilterSlotInput(Vec3 location, int duration);

	void showFilterSlotInput(Vec3 location, Direction side, int duration);

	void showLine(PonderPalette color, Vec3 start, Vec3 end, int duration);

	void showBigLine(PonderPalette color, Vec3 start, Vec3 end, int duration);

	void showOutline(PonderPalette color, Object slot, Selection selection, int duration);
}
