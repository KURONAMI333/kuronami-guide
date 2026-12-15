package com.kuronami.guide.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.joml.Matrix4fc;
import com.mojang.blaze3d.vertex.QuadInstance;
import org.joml.Vector3fc;

/**
 * A {@link VertexConsumer} that applies one fixed pose to every vertex the caller emits without a pose of its
 * own. A tessellator that writes offsets through {@code addVertex(x, y, z)} / {@code setNormal} with no pose at
 * all lands at the origin when its buffer is taken straight from a posed stack; wrapping the buffer in this
 * consumer stamps the pose on those calls instead. Pose-carrying overloads forward untouched, so a caller's own
 * pose is never applied twice.
 * <p>
 * Written against the 26.x {@code VertexConsumer} surface (measured by javap on 26.1.2 / 26.2 / 26.3 / 26.4):
 * the pose-less methods are the abstract ones, the pose overloads are interface defaults that route through
 * them, and {@code putBulkData} is gone in favour of {@code putBakedQuad}. {@code setUv3} is abstract only from
 * 26.3 on, so it is implemented here without {@code @Override} to compile on every row.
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
    public VertexConsumer setColor(int color) {
        delegate.setColor(color);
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

    /**
     * Abstract only on 26.3+ (javap), so implemented without {@code @Override} to compile on 26.1.2 / 26.2 too.
     * Not forwarded: the delegate interface has no {@code setUv3} to call on those rows, and this wrapper's
     * callers (the fluid tessellator) never write a third UV set.
     */
    public VertexConsumer setUv3(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setNormal(float nx, float ny, float nz) {
        delegate.setNormal(pose, nx, ny, nz);
        return this;
    }

    @Override
    public VertexConsumer setLineWidth(float width) {
        delegate.setLineWidth(width);
        return this;
    }

    @Override
    public VertexConsumer addVertex(PoseStack.Pose ownPose, Vector3fc pos) {
        delegate.addVertex(ownPose, pos);
        return this;
    }

    @Override
    public VertexConsumer addVertex(PoseStack.Pose ownPose, float x, float y, float z) {
        delegate.addVertex(ownPose, x, y, z);
        return this;
    }

    @Override
    public VertexConsumer addVertex(Matrix4fc matrix, float x, float y, float z) {
        delegate.addVertex(matrix, x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setNormal(PoseStack.Pose ownPose, float nx, float ny, float nz) {
        delegate.setNormal(ownPose, nx, ny, nz);
        return this;
    }

    @Override
    public VertexConsumer setNormal(PoseStack.Pose ownPose, Vector3fc normal) {
        delegate.setNormal(ownPose, normal);
        return this;
    }

    @Override
    public void putBakedQuad(PoseStack.Pose ownPose, BakedQuad quad, QuadInstance instance) {
        delegate.putBakedQuad(ownPose, quad, instance);
    }
}
