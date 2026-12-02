// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/impl/client/render/TransformingVertexConsumer.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
// Parts originate from Flywheel (https://github.com/Engine-Room/Flywheel), Copyright (c) 2021-2024 Jozufozu, MIT License, see licenses/flywheel/LICENSE.
package com.kuronami.guide.scene.catnip.impl.client.render;

import org.jetbrains.annotations.UnknownNullability;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;


// https://github.com/Engine-Room/Flywheel/blob/2f67f54c8898d91a48126c3c753eefa6cd224f84/common/src/lib/java/dev/engine_room/flywheel/lib/model/baked/TransformingVertexConsumer.java
public class TransformingVertexConsumer implements VertexConsumer {
	@UnknownNullability
	private VertexConsumer delegate;
	@UnknownNullability
	private PoseStack poseStack;

	public void prepare(VertexConsumer delegate, PoseStack poseStack) {
		this.delegate = delegate;
		this.poseStack = poseStack;
	}

	public void clear() {
		delegate = null;
		poseStack = null;
	}

	@Override
	public VertexConsumer addVertex(float x, float y, float z) {
		Matrix4f matrix = poseStack.last().pose();

		delegate.addVertex(
			matrix.m00() * x + matrix.m10() * y + matrix.m20() * z + matrix.m30(),
			matrix.m01() * x + matrix.m11() * y + matrix.m21() * z + matrix.m31(),
			matrix.m02() * x + matrix.m12() * y + matrix.m22() * z + matrix.m32());
		return this;
	}

	@Override
	public VertexConsumer setColor(int red, int green, int blue, int alpha) {
		delegate.setColor(red, green, blue, alpha);
		return this;
	}

	@Override
	public VertexConsumer setUv(float u, float v) {
		delegate.setUv(u, v);
		return this;
	}

	@Override
	public VertexConsumer setUv1(int u, int v) {
		delegate.setUv1(u, v);
		return this;
	}

	@Override
	public VertexConsumer setUv2(int u, int v) {
		delegate.setUv2(u, v);
		return this;
	}

	@Override
	public VertexConsumer setNormal(float x, float y, float z) {
		Matrix3f matrix = poseStack.last().normal();
		delegate.setNormal(
			matrix.m00() * x + matrix.m10() * y + matrix.m20() * z,
			matrix.m01() * x + matrix.m11() * y + matrix.m21() * z,
			matrix.m02() * x + matrix.m12() * y + matrix.m22() * z);
		return this;
	}
}
