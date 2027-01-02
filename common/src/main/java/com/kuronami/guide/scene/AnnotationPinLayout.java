package com.kuronami.guide.scene;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java 2D pin layout and Y-layer visibility resolver for 3D scene box annotations ({@code annotation_style: "pins"}).
 * Written for Java 17 compatibility so all three version bands share byte-identical logic and headless unit tests.
 * <p>
 * Replaces always-on 12-edge rainbow wireframes with calm rounded {@code 13x13} numbered pins ({@code 1}, {@code 2}, ...)
 * anchored to each box's upper-face center, repelling pins closer than {@link #MIN_SEP}px and marking displaced pins
 * for a subtle {@code 1px} leader line back to their projected anchor.
 */
public final class AnnotationPinLayout {

    /** Rounded square badge side in GUI pixels: holds an 8px MC numeral cleanly with 2px vertical margin. */
    public static final int PIN_SIZE = 13;
    /** Minimum center-to-center distance between any two pins after collision resolution. */
    public static final int MIN_SEP = 14;
    /** Displacement threshold above which a 1px leader line links the pin back to its 3D anchor. */
    public static final double LEADER_THRESHOLD = 4.0;
    private static final int MAX_ITERATIONS = 14;

    private AnnotationPinLayout() {
    }

    /** Normalized {@code annotation_style}: {@code "pins"} (default), {@code "wireframe"}, or {@code "hidden"}. */
    public static String normalizeStyle(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "pins";
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if ("pins".equals(norm) || "wireframe".equals(norm) || "hidden".equals(norm)) {
            return norm;
        }
        return "pins";
    }

    /**
     * Whether a box annotation spanning {@code [boxMinY, boxMaxY]} in block units intersects the scene's currently
     * visible Y range. When sliced away by {@code singleLayer} or {@code visibleMaxY}, its pin hides automatically.
     */
    public static boolean isBoxVisible(double boxMinY, double boxMaxY, int visibleMaxY, int sceneMaxY,
                                       boolean singleLayer) {
        double loD = Math.min(boxMinY, boxMaxY);
        double hiD = Math.max(boxMinY, boxMaxY);
        int lo = (int) Math.floor(loD);
        int hi = Math.max(lo, (int) Math.ceil(hiD) - 1);
        if (singleLayer) {
            return lo <= visibleMaxY && hi >= visibleMaxY;
        }
        if (visibleMaxY >= sceneMaxY) {
            return true;
        }
        return lo <= visibleMaxY;
    }

    /** Input anchor for one visible box annotation before 2D repulsion. */
    public record PinInput(int index, double anchorX, double anchorY, int explicitColor, boolean useThemeColor) {
    }

    /** Resolved screen-space pin rectangle ({@code x, y, size}) and leader flag. */
    public record PlacedPin(int index, int number, double anchorX, double anchorY,
                            int x, int y, int size, int explicitColor, boolean useThemeColor,
                            boolean needsLeader) {
        public double centerX() {
            return x + size / 2.0;
        }

        public double centerY() {
            return y + size / 2.0;
        }
    }

    /**
     * Places pins at their projected upper-face centers, clamps them inside {@code [frameX+2, frameX+frameW-PIN_SIZE-2]}
     * x {@code [frameY+2, frameY+frameH-PIN_SIZE-2]}, and resolves overlaps closer than {@link #MIN_SEP}px.
     */
    public static List<PlacedPin> resolveCollisions(List<PinInput> inputs,
                                                    int frameX, int frameY, int frameW, int frameH) {
        if (inputs == null || inputs.isEmpty() || frameW <= 0 || frameH <= 0) {
            return List.of();
        }
        int n = inputs.size();
        double half = PIN_SIZE / 2.0;
        double minCx = frameX + 2 + half;
        double maxCx = Math.max(minCx, frameX + frameW - 2 - half);
        double minCy = frameY + 2 + half;
        double maxCy = Math.max(minCy, frameY + frameH - 2 - half);

        double[] cx = new double[n];
        double[] cy = new double[n];
        for (int i = 0; i < n; i++) {
            PinInput in = inputs.get(i);
            cx[i] = clamp(in.anchorX(), minCx, maxCx);
            cy[i] = clamp(in.anchorY(), minCy, maxCy);
        }

        for (int iter = 0; iter < MAX_ITERATIONS; iter++) {
            boolean moved = false;
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    double dx = cx[j] - cx[i];
                    double dy = cy[j] - cy[i];
                    double dist = Math.hypot(dx, dy);
                    if (dist >= MIN_SEP) {
                        continue;
                    }
                    double ux;
                    double uy;
                    if (dist < 1e-4) {
                        // Deterministic spread for identical projections: fan horizontally and slightly upward
                        double angle = ((i + j) % 6) * (Math.PI / 3.0) - Math.PI / 6.0;
                        ux = Math.cos(angle);
                        uy = Math.sin(angle);
                    } else {
                        ux = dx / dist;
                        uy = dy / dist;
                    }
                    double push = (MIN_SEP - dist) * 0.52 + 0.25;
                    cx[i] = clamp(cx[i] - ux * push, minCx, maxCx);
                    cy[i] = clamp(cy[i] - uy * push, minCy, maxCy);
                    cx[j] = clamp(cx[j] + ux * push, minCx, maxCx);
                    cy[j] = clamp(cy[j] + uy * push, minCy, maxCy);
                    moved = true;
                }
            }
            if (!moved) {
                break;
            }
        }

        List<PlacedPin> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            PinInput in = inputs.get(i);
            int px = (int) Math.round(cx[i] - half);
            int py = (int) Math.round(cy[i] - half);
            px = Math.max(frameX + 2, Math.min(px, Math.max(frameX + 2, frameX + frameW - PIN_SIZE - 2)));
            py = Math.max(frameY + 2, Math.min(py, Math.max(frameY + 2, frameY + frameH - PIN_SIZE - 2)));
            double disp = Math.hypot((px + half) - in.anchorX(), (py + half) - in.anchorY());
            out.add(new PlacedPin(in.index(), i + 1, in.anchorX(), in.anchorY(),
                    px, py, PIN_SIZE, in.explicitColor(), in.useThemeColor(), disp > LEADER_THRESHOLD));
        }
        return List.copyOf(out);
    }

    /** Returns the annotation index of the top-most placed pin under {@code (mouseX, mouseY)}, or {@code -1}. */
    public static int hitTest(List<PlacedPin> pins, int mouseX, int mouseY) {
        if (pins == null || pins.isEmpty()) {
            return -1;
        }
        for (int i = pins.size() - 1; i >= 0; i--) {
            PlacedPin p = pins.get(i);
            if (mouseX >= p.x() && mouseX < p.x() + p.size()
                    && mouseY >= p.y() && mouseY < p.y() + p.size()) {
                return p.index();
            }
        }
        return -1;
    }

    /** True when any pin sits outside the frame bounds or overlaps another pin closer than {@code PIN_SIZE - 2}. */
    public static boolean hasOverlapOrOverflow(List<PlacedPin> pins, int frameX, int frameY, int frameW, int frameH) {
        if (pins == null || pins.isEmpty()) {
            return false;
        }
        for (int i = 0; i < pins.size(); i++) {
            PlacedPin a = pins.get(i);
            if (a.x() < frameX || a.y() < frameY
                    || a.x() + a.size() > frameX + frameW || a.y() + a.size() > frameY + frameH) {
                return true;
            }
            for (int j = i + 1; j < pins.size(); j++) {
                PlacedPin b = pins.get(j);
                double dist = Math.hypot(a.centerX() - b.centerX(), a.centerY() - b.centerY());
                if (dist < PIN_SIZE - 2) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
