package com.kuronami.guide.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The scene depth range: every corner of the drawn bounds stays inside [near, far] and in front of the GUI plane. */
class SceneDepthTest {

    private static void assertAllInside(SceneDepth.Depth depth) {
        double dist = depth.dist();
        assertTrue(dist - depth.halfDepth() >= depth.zNear() - 1e-3,
                "the nearest corner is clipped: near " + depth.zNear() + " vs " + (dist - depth.halfDepth()));
        assertTrue(dist + depth.halfDepth() <= depth.zFar() + 1e-3,
                "the farthest corner is clipped: far " + depth.zFar() + " vs " + (dist + depth.halfDepth()));
        assertTrue(depth.zCenter() + depth.halfDepth() < 0,
                "the scene must sit in front of the GUI plane: " + (depth.zCenter() + depth.halfDepth()));
        assertTrue(depth.zNear() > 0 && depth.zFar() > depth.zNear());
    }

    @Test
    void aSmallStructureAtTheFabricGuiDepthFits() {
        assertAllInside(SceneDepth.compute(0, 0, 0, 0, 0, 0, 10, -2000f));
    }

    @Test
    void aSevenCubeAtTripleZoomFitsOnBothLoaders() {
        // the fitted pixels-per-block times the 3x zoom cap, against Fabric's and NeoForge's GUI depths
        for (float mvZ : new float[]{-2000f, -11000f}) {
            assertAllInside(SceneDepth.compute(0, 6, 0, 6, 0, 6, 90, mvZ));
        }
    }

    @Test
    void aShallowGuiDepthPushesTheSceneBack() {
        // a shallow host model-view leaves little room in front: the centre escapes backward
        // and the near plane lands exactly on the 10-unit floor the escape is built around
        SceneDepth.Depth depth = SceneDepth.compute(0, 6, 0, 6, 0, 6, 30, -300f);
        assertAllInside(depth);
        assertEquals(10f, depth.zNear(), "the near plane sits on the escape floor when the centre is pushed back");
    }

    @Test
    void aMissingModelViewDepthStillFits() {
        // mvZ ~ 0 (no host transform): the escape branch still keeps the whole scene in front of the plane
        SceneDepth.Depth depth = SceneDepth.compute(0, 2, 0, 2, 0, 2, 20, 0f);
        assertAllInside(depth);
        assertEquals(10f, depth.zNear(), 1e-3);
    }
}
