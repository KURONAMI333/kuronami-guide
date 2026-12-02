// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/client/render/model/ShadeSeparatedResultConsumer.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.client.render.model;

import com.mojang.blaze3d.vertex.MeshData;

import net.minecraft.client.renderer.RenderType;

public interface ShadeSeparatedResultConsumer {
	void accept(RenderType renderType, boolean shaded, MeshData data);
}
