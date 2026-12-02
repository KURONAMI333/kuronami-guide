// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/render/SuperByteBufferBuilder.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.render;

import com.mojang.blaze3d.vertex.MeshData;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;

public class SuperByteBufferBuilder {
	protected final MutableTemplateMesh mesh = new MutableTemplateMesh();
	protected final IntList shadeSwapVertices = new IntArrayList();

	protected boolean currentShade;

	public void prepare() {
		mesh.clear();
		shadeSwapVertices.clear();
		currentShade = true;
	}

	public void add(MeshData data, boolean shaded) {
		if (shaded != currentShade) {
			shadeSwapVertices.add(mesh.vertexCount());
			currentShade = shaded;
		}

		mesh.copyFrom(mesh.vertexCount(), data);
	}

	public SuperByteBuffer build() {
		return new ShadeSeparatingSuperByteBuffer(mesh.toImmutable(), shadeSwapVertices.toIntArray());
	}
}
