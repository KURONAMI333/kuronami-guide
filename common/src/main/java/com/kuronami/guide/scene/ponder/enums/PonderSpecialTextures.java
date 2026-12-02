// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/enums/PonderSpecialTextures.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.enums;

import com.mojang.blaze3d.systems.RenderSystem;

import com.kuronami.guide.scene.catnip.render.BindableTexture;
import com.kuronami.guide.scene.ponder.Ponder;
import net.minecraft.resources.ResourceLocation;

public enum PonderSpecialTextures implements BindableTexture {

	BLANK("blank.png"),

	;

	public static final String ASSET_PATH = "textures/gui/scene/special/";
	private final ResourceLocation location;

	PonderSpecialTextures(String filename) {
		location = Ponder.asResource(ASSET_PATH + filename);
	}

	@Override
	public void bind() {
		RenderSystem.setShaderTexture(0, location);
	}

	@Override
	public ResourceLocation getLocation() {
		return location;
	}

}
