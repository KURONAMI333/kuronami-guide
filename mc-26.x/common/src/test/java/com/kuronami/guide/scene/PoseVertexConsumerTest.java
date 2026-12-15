package com.kuronami.guide.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fluid wrapper: vertices emitted without a pose land under the scene pose, and chaining stays on the wrapper. */
class PoseVertexConsumerTest {

    /** Records the pose overloads the wrapper forwards to, with the vertex transformed by that pose. */
    private static final class Recording implements VertexConsumer {
        final List<Vector3f> vertices = new ArrayList<>();
        final List<PoseStack.Pose> vertexPoses = new ArrayList<>();
        final List<Vector3f> normals = new ArrayList<>();
        final List<PoseStack.Pose> normalPoses = new ArrayList<>();

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            vertices.add(new Vector3f(x, y, z));
            return this;
        }

        @Override
        public VertexConsumer addVertex(PoseStack.Pose pose, float x, float y, float z) {
            vertexPoses.add(pose);
            vertices.add(pose.pose().transformPosition(new Vector3f(x, y, z)));
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int color) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        /** Abstract only on 26.3+ (javap); present without {@code @Override} so every row compiles. */
        public VertexConsumer setUv3(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float nx, float ny, float nz) {
            normals.add(new Vector3f(nx, ny, nz));
            return this;
        }

        @Override
        public VertexConsumer setNormal(PoseStack.Pose pose, float nx, float ny, float nz) {
            normalPoses.add(pose);
            normals.add(new Vector3f(nx, ny, nz));
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            return this;
        }
    }

    @Test
    void aPoselessVertexIsStampedWithTheWrapperPose() {
        PoseStack pose = new PoseStack();
        pose.translate(10, 20, 30);
        Recording delegate = new Recording();
        PoseVertexConsumer wrapper = new PoseVertexConsumer(delegate, pose.last());

        VertexConsumer chained = wrapper.addVertex(1, 2, 3).setColor(1, 2, 3, 4).setUv(0.5f, 0.25f)
                .setNormal(0, 1, 0);
        assertSame(wrapper, chained, "every forward returns the wrapper so chained calls stay on it");
        assertEquals(1, delegate.vertices.size());
        assertSame(pose.last(), delegate.vertexPoses.get(0), "the vertex carries the wrapper's pose");
        Vector3f landed = delegate.vertices.get(0);
        assertEquals(11f, landed.x, 1e-4);
        assertEquals(22f, landed.y, 1e-4);
        assertEquals(33f, landed.z, 1e-4);
        assertSame(pose.last(), delegate.normalPoses.get(0), "the normal carries the wrapper's pose");
        assertEquals(new Vector3f(0, 1, 0), delegate.normals.get(0));
    }

    @Test
    void aVertexThatAlreadyCarriesAPoseKeepsIt() {
        PoseStack own = new PoseStack();
        own.translate(-5, 0, 0);
        Recording delegate = new Recording();
        PoseVertexConsumer wrapper = new PoseVertexConsumer(delegate, new PoseStack().last());

        assertSame(wrapper, wrapper.addVertex(own.last(), 1, 0, 0));
        assertSame(own.last(), delegate.vertexPoses.get(0), "the caller's pose is forwarded untouched");
        assertEquals(-4f, delegate.vertices.get(0).x, 1e-4);
        assertTrue(delegate.vertices.get(0).y == 0f);
    }
}
