package com.kuronami.guide.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fluid wrapper: vertices emitted without a pose land under the scene pose, and chaining stays on the wrapper. */
class PoseVertexConsumerTest {

    /** Records the matrix overloads the wrapper forwards to, with the vertex transformed by that matrix. */
    private static final class Recording implements VertexConsumer {
        final List<Vector3f> vertices = new ArrayList<>();
        final List<Matrix4f> vertexMatrices = new ArrayList<>();
        final List<Vector3f> normals = new ArrayList<>();
        final List<Matrix3f> normalMatrices = new ArrayList<>();

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            vertices.add(new Vector3f((float) x, (float) y, (float) z));
            return this;
        }

        @Override
        public VertexConsumer vertex(Matrix4f matrix, float x, float y, float z) {
            vertexMatrices.add(matrix);
            vertices.add(matrix.transformPosition(new Vector3f(x, y, z)));
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer normal(float nx, float ny, float nz) {
            normals.add(new Vector3f(nx, ny, nz));
            return this;
        }

        @Override
        public VertexConsumer normal(Matrix3f matrix, float nx, float ny, float nz) {
            normalMatrices.add(matrix);
            normals.add(new Vector3f(nx, ny, nz));
            return this;
        }

        @Override
        public void endVertex() {
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
        }

        @Override
        public void unsetDefaultColor() {
        }
    }

    @Test
    void aPoselessVertexIsStampedWithTheWrapperPose() {
        PoseStack pose = new PoseStack();
        pose.translate(10, 20, 30);
        Recording delegate = new Recording();
        PoseVertexConsumer wrapper = new PoseVertexConsumer(delegate, pose.last());

        VertexConsumer chained = wrapper.vertex(1, 2, 3).color(1, 2, 3, 4).uv(0.5f, 0.25f)
                .normal(0, 1, 0);
        assertSame(wrapper, chained, "every forward returns the wrapper so chained calls stay on it");
        assertEquals(1, delegate.vertices.size());
        assertSame(pose.last().pose(), delegate.vertexMatrices.get(0), "the vertex carries the wrapper's pose");
        Vector3f landed = delegate.vertices.get(0);
        assertEquals(11f, landed.x, 1e-4);
        assertEquals(22f, landed.y, 1e-4);
        assertEquals(33f, landed.z, 1e-4);
        assertSame(pose.last().normal(), delegate.normalMatrices.get(0), "the normal carries the wrapper's pose");
        assertEquals(new Vector3f(0, 1, 0), delegate.normals.get(0));
    }

    @Test
    void aVertexThatAlreadyCarriesAMatrixKeepsIt() {
        PoseStack own = new PoseStack();
        own.translate(-5, 0, 0);
        Recording delegate = new Recording();
        PoseVertexConsumer wrapper = new PoseVertexConsumer(delegate, new PoseStack().last());

        assertSame(wrapper, wrapper.vertex(own.last().pose(), 1, 0, 0));
        assertSame(own.last().pose(), delegate.vertexMatrices.get(0), "the caller's matrix is forwarded untouched");
        assertEquals(-4f, delegate.vertices.get(0).x, 1e-4);
        assertTrue(delegate.vertices.get(0).y == 0f);
    }
}
