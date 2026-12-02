// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/gui/ILightingSettings.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.gui;

import com.mojang.blaze3d.platform.Lighting;

public interface ILightingSettings {

	void applyLighting();

	ILightingSettings DEFAULT_3D = Lighting::setupFor3DItems;
	ILightingSettings DEFAULT_FLAT = Lighting::setupForFlatItems;

}
