package com.kuronami.guide.scene;

/**
 * The depth range a drawn scene needs, worked out purely from its bounds, its draw scale and where the host
 * projection already put the view ({@code mvZ}, the model-view matrix's z translation). A big structure, or the
 * same one zoomed in, reaches much farther toward the viewer than a small one; a fixed near/far pair either cuts
 * its near corner off or squeezes its depth until faces z-fight. The centre is pushed back until the whole
 * diagonal sits inside {@code [zNear, zFar]} and still in front of the GUI plane ({@code zCenter + halfDepth < 0}).
 */
final class SceneDepth {

    private SceneDepth() {
    }

    /** One depth setup: where to centre the scene and the near/far planes to project with. */
    record Depth(float zCenter, float zNear, float zFar, float zPad, float dist, double halfDepth, double extent) {
    }

    /**
     * The depth setup for a scene spanning {@code minX..maxX} × {@code minY..maxY} × {@code minZ..maxZ} (block
     * coordinates, inclusive) drawn at {@code scale} against a host model-view whose z translation is {@code mvZ}.
     */
    static Depth compute(int minX, int maxX, int minY, int maxY, int minZ, int maxZ, double scale, float mvZ) {
        double extent = Math.hypot(Math.hypot(maxX - minX + 1, maxY - minY + 1), maxZ - minZ + 1);
        double halfDepth = Math.max(1.0, extent * 0.5 * scale);
        float zPad = Math.max(1000.0f, (float) (halfDepth * 2.5 + 200.0));
        float zCenter = -(float) (halfDepth * 1.5 + 200.0);
        if (-(mvZ + zCenter) - zPad < 10.0f) {
            zCenter = -mvZ - zPad - 10.0f;
        }
        float dist = -(mvZ + zCenter);
        float zNear = Math.max(10.0f, dist - zPad);
        float zFar = dist + zPad;
        return new Depth(zCenter, zNear, zFar, zPad, dist, halfDepth, extent);
    }
}
