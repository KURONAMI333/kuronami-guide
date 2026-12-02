// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/api/element/TextElementBuilder.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.ponder.api.element;

import com.kuronami.guide.scene.ponder.api.PonderPalette;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

public interface TextElementBuilder {

	TextElementBuilder colored(PonderPalette color);

	TextElementBuilder pointAt(Vec3 vec);

	TextElementBuilder independent(int y);

	default TextElementBuilder independent() {
		return independent(0);
	}

	TextElementBuilder text(String defaultText);

	TextElementBuilder text(String defaultText, Object... params);

	TextElementBuilder sharedText(ResourceLocation key);

	TextElementBuilder sharedText(ResourceLocation key, Object... params);

	TextElementBuilder sharedText(String key);

	TextElementBuilder sharedText(String key, Object... params);

	TextElementBuilder placeNearTarget();

	TextElementBuilder attachKeyFrame();
}
