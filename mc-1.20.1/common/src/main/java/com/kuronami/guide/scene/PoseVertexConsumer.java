package com.kuronami.guide.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * A {@link VertexConsumer} that applies one fixed pose to every vertex the caller emits without a pose of its
 * own. The liquid renderer writes section-relative offsets through {@code vertex(x, y, z)} / {@code normal(...)}
 * with no pose at all, so a fluid drawn through a buffer taken straight from the scene's pose stack lands at the
 * origin; wrapping the buffer in this consumer makes those calls land where the scene put the section corner.
 * Overloads that already carry a caller matrix forward directly to the delegate so the pose is never applied twice.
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
    public VertexConsumer vertex(double x, double y, double z) {
        delegate.vertex(pose.pose(), (float) x, (float) y, (float) z);
        return this;
    }

    @Override
    public VertexConsumer color(int red, int green, int blue, int alpha) {
        delegate.color(red, green, blue, alpha);
        return this;
    }

    @Override
    public VertexConsumer uv(float u, float v) {
        delegate.uv(u, v);
        return this;
    }

    @Override
    public VertexConsumer overlayCoords(int u, int v) {
        delegate.overlayCoords(u, v);
        return this;
    }

    @Override
    public VertexConsumer uv2(int u, int v) {
        delegate.uv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer normal(float nx, float ny, float nz) {
        delegate.normal(pose.normal(), nx, ny, nz);
        return this;
    }

    @Override
    public void endVertex() {
        delegate.endVertex();
    }

    @Override
    public void defaultColor(int red, int green, int blue, int alpha) {
        delegate.defaultColor(red, green, blue, alpha);
    }

    @Override
    public void unsetDefaultColor() {
        delegate.unsetDefaultColor();
    }

    @Override
    public VertexConsumer vertex(Matrix4f matrix, float x, float y, float z) {
        delegate.vertex(matrix, x, y, z);
        return this;
    }

    @Override
    public VertexConsumer normal(Matrix3f matrix, float nx, float ny, float nz) {
        delegate.normal(matrix, nx, ny, nz);
        return this;
    }

    @Override
    public void putBulkData(PoseStack.Pose ownPose, BakedQuad quad, float r, float g, float b, int light, int overlay) {
        delegate.putBulkData(ownPose, quad, r, g, b, light, overlay);
    }

    @Override
    public void putBulkData(PoseStack.Pose ownPose, BakedQuad quad, float[] brightness, float r, float g, float b,
                            int[] light, int overlay, boolean mulColor) {
        delegate.putBulkData(ownPose, quad, brightness, r, g, b, light, overlay, mulColor);
    }
}
