package com.kuronami.guide.scene;

import java.util.Collection;
import java.util.Optional;

/**
 * Picks the front-most visible block under a screen point, with no GL state involved: the point is unprojected
 * through the same rotation the renderer draws with (flip Y, yaw around Y, pitch around X) and marched against
 * each visible block's unit cube. The first cube the ray reaches is the one drawn in front, so an 8192-block
 * scene costs one ray-box test per block and nothing else.
 */
public final class ScenePicker {

    /** How far in front of the frame centre the picking ray starts, in block units. */
    private static final double RAY_ORIGIN_DISTANCE = 1024.0;

    private ScenePicker() {
    }

    /**
     * The view the last draw used: the scene centre the blocks turn around, the yaw/pitch in degrees, the pixels
     * one block spans, and the frame the scene was drawn into (screen coordinates).
     */
    public record View(double centerX, double centerY, double centerZ, float yawDegrees, float pitchDegrees,
                       double scale, int frameX, int frameY, int frameW, int frameH) {
    }

    /** One block cell in plain coordinates, so picking needs no Minecraft types and stays unit-testable. */
    public record Cell(int x, int y, int z) {
    }

    /**
     * The front-most block at {@code (mouseX, mouseY)} among {@code blocks} at or below {@code maxVisibleY},
     * or empty when the ray passes every cube by.
     */
    public static Optional<Cell> pick(Collection<Cell> blocks, int maxVisibleY,
                                          double mouseX, double mouseY, View view) {
        if (blocks == null || blocks.isEmpty() || view == null || view.scale() <= 0
                || view.frameW() <= 0 || view.frameH() <= 0) {
            return Optional.empty();
        }
        double centerX = view.frameX() + view.frameW() / 2.0;
        double centerY = view.frameY() + view.frameH() / 2.0;
        double vx = (mouseX - centerX) / view.scale();
        double vy = (mouseY - centerY) / view.scale();
        double[] origin = inverseRotate(vx, vy, RAY_ORIGIN_DISTANCE, view.yawDegrees(), view.pitchDegrees());
        double[] dir = inverseRotate(0, 0, -1, view.yawDegrees(), view.pitchDegrees());
        double ox = view.centerX() + origin[0];
        double oy = view.centerY() + origin[1];
        double oz = view.centerZ() + origin[2];

        Cell best = null;
        double bestT = Double.POSITIVE_INFINITY;
        for (Cell pos : blocks) {
            if (pos == null || pos.y() > maxVisibleY) {
                continue;
            }
            double t = rayBox(ox, oy, oz, dir[0], dir[1], dir[2],
                    pos.x(), pos.y(), pos.z());
            if (t < bestT) {
                bestT = t;
                best = pos;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Projects a scene-space point to screen coordinates through the same rotation the renderer draws with:
     * the point relative to the view centre turns by {@link #forwardRotate}, then lands at the frame centre
     * plus the turned offset scaled. Returns {@code [screenX, screenY]}.
     */
    public static double[] forwardProject(double x, double y, double z, View view) {
        double[] rotated = forwardRotate(x - view.centerX(), y - view.centerY(), z - view.centerZ(),
                view.yawDegrees(), view.pitchDegrees());
        double centerX = view.frameX() + view.frameW() / 2.0;
        double centerY = view.frameY() + view.frameH() / 2.0;
        return new double[] {centerX + rotated[0] * view.scale(), centerY + rotated[1] * view.scale()};
    }

    /** The draw rotation (flip Y, then yaw, then pitch), applied to a scene-space vector. */
    static double[] forwardRotate(double x, double y, double z, float yawDegrees, float pitchDegrees) {
        double flippedY = -y;
        double yaw = Math.toRadians(yawDegrees);
        double cosY = Math.cos(yaw);
        double sinY = Math.sin(yaw);
        double x2 = cosY * x + sinY * z;
        double z2 = -sinY * x + cosY * z;
        double pitch = Math.toRadians(pitchDegrees);
        double cosP = Math.cos(pitch);
        double sinP = Math.sin(pitch);
        double y3 = cosP * flippedY - sinP * z2;
        double z3 = sinP * flippedY + cosP * z2;
        return new double[] {x2, y3, z3};
    }

    /**
     * Whether the picking ray at {@code (mouseX, mouseY)} meets the fractional box {@code [minX,maxX] x
     * [minY,maxY] x [minZ,maxZ]} (scene coordinates), so a box annotation can answer a hover the same way a
     * block cell does.
     */
    public static boolean boxHit(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                 double mouseX, double mouseY, View view) {
        if (view == null || view.scale() <= 0 || view.frameW() <= 0 || view.frameH() <= 0) {
            return false;
        }
        double centerX = view.frameX() + view.frameW() / 2.0;
        double centerY = view.frameY() + view.frameH() / 2.0;
        double vx = (mouseX - centerX) / view.scale();
        double vy = (mouseY - centerY) / view.scale();
        double[] origin = inverseRotate(vx, vy, RAY_ORIGIN_DISTANCE, view.yawDegrees(), view.pitchDegrees());
        double[] dir = inverseRotate(0, 0, -1, view.yawDegrees(), view.pitchDegrees());
        double t = rayBox(view.centerX() + origin[0], view.centerY() + origin[1], view.centerZ() + origin[2],
                dir[0], dir[1], dir[2], minX, minY, minZ, maxX, maxY, maxZ);
        return Double.isFinite(t);
    }

    /** The inverse of the draw rotation (flip Y after yaw and pitch), applied to a view-space vector. */
    static double[] inverseRotate(double x, double y, double z, float yawDegrees, float pitchDegrees) {
        // pitch (around X) reversed
        double pitch = Math.toRadians(-pitchDegrees);
        double cosP = Math.cos(pitch);
        double sinP = Math.sin(pitch);
        double y1 = cosP * y - sinP * z;
        double z1 = sinP * y + cosP * z;
        // yaw (around Y) reversed
        double yaw = Math.toRadians(-yawDegrees);
        double cosY = Math.cos(yaw);
        double sinY = Math.sin(yaw);
        double x2 = cosY * x + sinY * z1;
        double z2 = -sinY * x + cosY * z1;
        // the Y flip is its own inverse
        return new double[]{x2, -y1, z2};
    }

    /** Entry distance along the ray into the unit cube at {@code (x, y, z)}, or +inf when the ray misses it. */
    static double rayBox(double ox, double oy, double oz, double dx, double dy, double dz,
                         double x, double y, double z) {
        return rayBox(ox, oy, oz, dx, dy, dz, x, y, z, x + 1, y + 1, z + 1);
    }

    /** Entry distance along the ray into the fractional box, or +inf when the ray misses it. */
    static double rayBox(double ox, double oy, double oz, double dx, double dy, double dz,
                         double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double tEnter = Double.NEGATIVE_INFINITY;
        double tExit = Double.POSITIVE_INFINITY;

        if (Math.abs(dx) < 1e-12) {
            if (ox < minX || ox > maxX) {
                return Double.POSITIVE_INFINITY;
            }
        } else {
            double t1 = (minX - ox) / dx;
            double t2 = (maxX - ox) / dx;
            tEnter = Math.max(tEnter, Math.min(t1, t2));
            tExit = Math.min(tExit, Math.max(t1, t2));
        }
        if (Math.abs(dy) < 1e-12) {
            if (oy < minY || oy > maxY) {
                return Double.POSITIVE_INFINITY;
            }
        } else {
            double t1 = (minY - oy) / dy;
            double t2 = (maxY - oy) / dy;
            tEnter = Math.max(tEnter, Math.min(t1, t2));
            tExit = Math.min(tExit, Math.max(t1, t2));
        }
        if (Math.abs(dz) < 1e-12) {
            if (oz < minZ || oz > maxZ) {
                return Double.POSITIVE_INFINITY;
            }
        } else {
            double t1 = (minZ - oz) / dz;
            double t2 = (maxZ - oz) / dz;
            tEnter = Math.max(tEnter, Math.min(t1, t2));
            tExit = Math.min(tExit, Math.max(t1, t2));
        }
        if (tExit < tEnter || tExit < 0) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.max(tEnter, 0);
    }

}
