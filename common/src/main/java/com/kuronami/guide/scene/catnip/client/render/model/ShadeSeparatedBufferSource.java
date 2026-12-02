// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/client/render/model/ShadeSeparatedBufferSource.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.client.render.model;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.RenderType;

public interface ShadeSeparatedBufferSource {
	VertexConsumer getBuffer(RenderType chunkRenderType, boolean shade);
}
