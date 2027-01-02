package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java smart-focus, rail-docking, and next-step selection arithmetic for {@link ProgressScreen} (v4.0.0 Pillar 6B),
 * written to Java 17 compatibility so all three version bands share identical behavior.
 * <p>
 * Preserves the full-tree initial fit view while letting explicit focus ({@code Space} / {@code [◎]}) jump cleanly to
 * the centroid of {@code CLAIM -> OPEN -> ROOT} nodes at zoom {@code [0.90, 1.35]} and toggle back to full fit on a
 * second press. Also enforces exclusive rail docking ({@code >= 640px} auto-pin, temporary {@code 24px} yield when a
 * quick card opens below {@code 720px}).
 */
final class TreeSmartFocus {

    static final float FOCUS_MIN_ZOOM = 0.90f;
    static final float FOCUS_MAX_ZOOM = 1.35f;
    static final float FOCUS_SINGLE_ZOOM = 1.15f;
    static final int AUTO_PIN_MIN_W = 640;
    static final int YIELD_RAIL_BELOW_W = 720;

    static final int TIER_OTHER = 0;
    static final int TIER_ROOT = 1;
    static final int TIER_OPEN = 2;
    static final int TIER_CLAIM = 3;

    private TreeSmartFocus() {
    }

    /** Minimal pure representation of one visible node on the quest/skill map. */
    record FocusNode(String key, double gx, double gy, double size, int tier) {
    }

    /** Computed target camera ({@code [panX, panY, zoom]}) and winning priority tier. */
    record FocusResult(float panX, float panY, float zoom, int tier, int matchedCount) {
        float[] toView() {
            return new float[]{panX, panY, zoom};
        }
    }

    /**
     * Computes a smart-focus camera aimed at the highest-priority non-empty group ({@code CLAIM -> OPEN -> ROOT -> all})
     * inside the visible map viewport {@code (leftEdge, topEdge, availW, availH)}.
     */
    @Nullable
    static FocusResult computeFocus(List<FocusNode> nodes, float leftEdge, float topEdge,
                                    float availW, float availH, double unit, double nodeSize) {
        if (nodes == null || nodes.isEmpty()) {
            return null;
        }
        int bestTier = -1;
        for (FocusNode n : nodes) {
            if (n != null && n.tier() > bestTier) {
                bestTier = n.tier();
            }
        }
        if (bestTier < 0) {
            return null;
        }
        List<FocusNode> group = new ArrayList<>();
        for (FocusNode n : nodes) {
            if (n != null && n.tier() == bestTier) {
                group.add(n);
            }
        }
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        double sumX = 0.0;
        double sumY = 0.0;
        for (FocusNode n : group) {
            double wx = n.gx() * unit;
            double wy = n.gy() * unit;
            double half = Math.max(0.25, n.size()) * nodeSize / 2.0;
            minX = Math.min(minX, wx - half);
            minY = Math.min(minY, wy - half);
            maxX = Math.max(maxX, wx + half);
            maxY = Math.max(maxY, wy + half);
            sumX += wx;
            sumY += wy;
        }
        double cx = group.size() == 1 ? sumX : (minX + maxX) / 2.0;
        double cy = group.size() == 1 ? sumY : (minY + maxY) / 2.0;
        float w = Math.max(40f, availW);
        float h = Math.max(40f, availH);
        float zoom;
        if (group.size() == 1) {
            zoom = FOCUS_SINGLE_ZOOM;
        } else {
            double spanX = Math.max(nodeSize, maxX - minX);
            double spanY = Math.max(nodeSize, maxY - minY);
            float fit = (float) Math.min((w * 0.78) / spanX, (h * 0.78) / spanY);
            zoom = Math.max(FOCUS_MIN_ZOOM, Math.min(FOCUS_MAX_ZOOM, fit));
        }
        float panX = (float) (leftEdge + w / 2.0 - cx * zoom);
        float panY = (float) (topEdge + h / 2.0 - cy * zoom);
        return new FocusResult(panX, panY, zoom, bestTier, group.size());
    }

    /** True when the current camera is already centred close to {@code target} (so a 2nd press toggles back to fit). */
    static boolean isNearView(@Nullable float[] current, @Nullable float[] target) {
        if (current == null || target == null || current.length < 3 || target.length < 3) {
            return false;
        }
        return Math.abs(current[0] - target[0]) <= 24f
                && Math.abs(current[1] - target[1]) <= 24f
                && Math.abs(current[2] - target[2]) <= 0.12f;
    }

    /** Picks the single best next actionable node ({@code CLAIM} first, else {@code OPEN}) for the bottom hint chip. */
    @Nullable
    static FocusNode pickNextActionNode(@Nullable List<FocusNode> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return null;
        }
        FocusNode best = null;
        for (FocusNode n : nodes) {
            if (n == null || n.tier() < TIER_OPEN) {
                continue;
            }
            if (best == null || n.tier() > best.tier()) {
                best = n;
            }
        }
        return best;
    }

    /** Whether the left rail should start docked open when the player has not explicitly persisted a preference. */
    static boolean shouldDefaultDockRail(int screenW, boolean explicitPreferenceSet, boolean savedKeepRailOpen) {
        if (explicitPreferenceSet) {
            return savedKeepRailOpen;
        }
        return screenW >= AUTO_PIN_MIN_W;
    }

    /** Whether a docked left rail should temporarily yield to its 24px icon column while a QuickCard is open. */
    static boolean shouldYieldRailForQuickCard(int screenW, boolean quickCardOpen) {
        return quickCardOpen && screenW < YIELD_RAIL_BELOW_W;
    }

    /** Reserved left edge of the map canvas &amp; header when the rail is docked (or closed/yielded). */
    static int reservedLeftEdge(int screenW, boolean railDocked, boolean quickCardOpen,
                                int expandedRailW, int closedRailW) {
        boolean effectivelyDocked = railDocked && !shouldYieldRailForQuickCard(screenW, quickCardOpen);
        int w = effectivelyDocked ? Math.max(closedRailW, expandedRailW) : closedRailW;
        return w + 8;
    }
}
