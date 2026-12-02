// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/gui/TextureSheetSegment.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.gui;

import com.kuronami.guide.scene.catnip.render.BindableTexture;

public interface TextureSheetSegment extends BindableTexture {

	int getStartX();

	int getStartY();

	int getWidth();

	int getHeight();

}
