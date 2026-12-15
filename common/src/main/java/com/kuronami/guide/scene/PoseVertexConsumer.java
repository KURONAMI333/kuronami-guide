package com.kuronami.guide.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A {@link VertexConsumer} that applies one fixed pose to every vertex the caller emits without a pose of its
 * own. The liquid renderer writes section-relative offsets through {@code addVertex(x, y, z)} / {@code setNormal}
 * with no pose at all, so a fluid drawn through a buffer taken straight from the scene's pose stack lands at the
 * origin; wrapping the buffer in this consumer makes those calls land where the scene put the section corner.
 * Pose-less default helpers (such as {@code addVertex(Vector3f)} and the 11-arg {@code addVertex}) route through
 * {@code addVertex(float, float, float)} / {@code setNormal(float, float, float)} and get this pose; overloads
 * that already carry a caller pose forward directly to the delegate so the pose is never applied twice.
 */
final class PoseVertexConsumer implements VertexConsumer {

    private final VertexConsumer delegate;
    private final PoseStack.Pose pose;

    PoseVertexConsumer(VertexConsumer delegate, PoseStack.Pose pose) {
        this.delegate = delegate;
        this.pose = pose;
    }

    VertexConsumer delegate() {
        return delegate;
    }

    PoseStack.Pose pose() {
        return pose;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        delegate.addVertex(pose, x, y, z);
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
    public VertexConsumer setNormal(float nx, float ny, float nz) {
        delegate.setNormal(pose, nx, ny, nz);
        return this;
    }

    @Override
    public VertexConsumer addVertex(PoseStack.Pose ownPose, Vector3f pos) {
        delegate.addVertex(ownPose, pos);
        return this;
    }

    @Override
    public VertexConsumer addVertex(PoseStack.Pose ownPose, float x, float y, float z) {
        delegate.addVertex(ownPose, x, y, z);
        return this;
    }

    @Override
    public VertexConsumer addVertex(Matrix4f matrix, float x, float y, float z) {
        delegate.addVertex(matrix, x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setNormal(PoseStack.Pose ownPose, float nx, float ny, float nz) {
        delegate.setNormal(ownPose, nx, ny, nz);
        return this;
    }

    @Override
    public void putBulkData(PoseStack.Pose ownPose, BakedQuad quad, float r, float g, float b, float a,
                            int light, int overlay) {
        delegate.putBulkData(ownPose, quad, r, g, b, a, light, overlay);
    }

    @Override
    public void putBulkData(PoseStack.Pose ownPose, BakedQuad quad, float[] brightness, float r, float g, float b,
                            float a, int[] light, int overlay, boolean mulColor) {
        delegate.putBulkData(ownPose, quad, brightness, r, g, b, a, light, overlay, mulColor);
    }
}
