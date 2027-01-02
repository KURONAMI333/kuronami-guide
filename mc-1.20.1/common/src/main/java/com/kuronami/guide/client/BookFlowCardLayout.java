package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java horizontal flow-card layout for simple {@code book_tree} chapters (v4.0.0 Pillar 6A), written to Java 17
 * compatibility so all three version bands share identical arithmetic.
 * <p>
 * When a chapter has 2–4 visible nodes arranged across at most 3 unique X columns and 2 unique Y rows inside a canvas
 * at least {@value #MIN_CANVAS_W}px wide (and {@code tree.card_mode} is not {@code "nodes"}), this layout discards
 * excessive source coordinate voids and arranges equal-width {@value #CARD_H}px horizontal step cards centred on the
 * board with clean directional arrows between prerequisites.
 */
final class BookFlowCardLayout {

    static final int MIN_CANVAS_W = 280;
    static final int MIN_AUTO_NODES = 2;
    static final int MAX_AUTO_NODES = 4;
    static final int MAX_AUTO_COLS = 3;
    static final int MAX_AUTO_ROWS = 2;
    static final int CARD_MIN_W = 76;
    static final int CARD_MAX_W = 128;
    static final int CARD_H = 48;
    private static final double AXIS_EPS = 0.15;

    private BookFlowCardLayout() {
    }

    /** Minimal pure node input for flow-card classification and layout. */
    record FlowNode(String key, double gx, double gy, List<String> requireKeys) {
    }

    /** One placed horizontal step card in absolute book/screen coordinates. */
    record PlacedCard(String key, int col, int row, GuidePageLayout.Rect rect) {
    }

    /** One directional arrow connecting a prerequisite card to a dependent card. */
    record FlowEdge(String fromKey, String toKey, int x1, int y1, int x2, int y2) {
    }

    /** Complete layout plan; {@code active == false} means the caller should render the standard 2D node map. */
    record FlowPlan(boolean active, int cols, int rows, int cardW, int cardH,
                    List<PlacedCard> cards, List<FlowEdge> edges) {
        static final FlowPlan INACTIVE = new FlowPlan(false, 0, 0, 0, 0, List.of(), List.of());
    }

    /** Normalized {@code tree.card_mode} value ({@code auto}, {@code cards}, or {@code nodes}). */
    static String normalizeCardMode(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "auto";
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if ("cards".equals(norm) || "nodes".equals(norm) || "auto".equals(norm)) {
            return norm;
        }
        return "auto";
    }

    /** Computes the flow-card layout if eligible under {@code requestedMode}, else {@link FlowPlan#INACTIVE}. */
    static FlowPlan layout(List<FlowNode> nodes, int canvasX, int canvasY, int canvasW, int canvasH,
                           @Nullable String requestedMode) {
        String mode = normalizeCardMode(requestedMode);
        if ("nodes".equals(mode) || nodes == null || nodes.isEmpty() || canvasW < MIN_CANVAS_W || canvasH < CARD_H + 8) {
            return FlowPlan.INACTIVE;
        }
        if ("auto".equals(mode) && (nodes.size() < MIN_AUTO_NODES || nodes.size() > MAX_AUTO_NODES)) {
            return FlowPlan.INACTIVE;
        }

        List<Double> colCenters = uniqueAxisClusters(nodes, true);
        List<Double> rowCenters = uniqueAxisClusters(nodes, false);
        int cols = colCenters.size();
        int rows = rowCenters.size();
        if (cols <= 0 || rows <= 0) {
            return FlowPlan.INACTIVE;
        }
        if ("auto".equals(mode) && (cols > MAX_AUTO_COLS || rows > MAX_AUTO_ROWS)) {
            return FlowPlan.INACTIVE;
        }
        // Even in explicit "cards" mode, verify cards actually fit without colliding in the same cell
        Map<String, int[]> cellByKey = new HashMap<>(nodes.size() * 2);
        Set<Long> occupied = new HashSet<>();
        for (FlowNode n : nodes) {
            int c = nearestCluster(colCenters, n.gx());
            int r = nearestCluster(rowCenters, n.gy());
            long cellId = (((long) r) << 32) | (c & 0xFFFFFFFFL);
            if (!occupied.add(cellId)) {
                return FlowPlan.INACTIVE;
            }
            cellByKey.put(n.key(), new int[]{c, r});
        }

        int cardW = Math.max(CARD_MIN_W, Math.min(CARD_MAX_W, (canvasW - 44) / cols));
        int cardH = CARD_H;
        // Ensure cards fit horizontally with comfortable arrow room
        int minGapX = cols > 1 ? 14 : 0;
        if (cols * cardW + (cols - 1) * minGapX > canvasW - 12) {
            cardW = Math.max(CARD_MIN_W, (canvasW - 12 - (cols - 1) * minGapX) / cols);
            if (cols * cardW + (cols - 1) * minGapX > canvasW - 8) {
                return FlowPlan.INACTIVE;
            }
        }
        int gapX = cols > 1 ? Math.max(minGapX, Math.min(26, (canvasW - 16 - cols * cardW) / (cols - 1))) : 0;
        int minGapY = rows > 1 ? 12 : 0;
        if (rows * cardH + (rows - 1) * minGapY > canvasH - 8) {
            return FlowPlan.INACTIVE;
        }
        int gapY = rows > 1 ? Math.max(minGapY, Math.min(24, (canvasH - 16 - rows * cardH) / (rows - 1))) : 0;

        int totalW = cols * cardW + (cols - 1) * gapX;
        int totalH = rows * cardH + (rows - 1) * gapY;
        int startX = canvasX + Math.max(4, (canvasW - totalW) / 2);
        int startY = canvasY + Math.max(4, (canvasH - totalH) / 2);

        List<PlacedCard> placed = new ArrayList<>(nodes.size());
        Map<String, PlacedCard> placedByKey = new HashMap<>(nodes.size() * 2);
        for (FlowNode n : nodes) {
            int[] cell = cellByKey.get(n.key());
            int x = startX + cell[0] * (cardW + gapX);
            int y = startY + cell[1] * (cardH + gapY);
            PlacedCard pc = new PlacedCard(n.key(), cell[0], cell[1], new GuidePageLayout.Rect(x, y, cardW, cardH));
            placed.add(pc);
            placedByKey.put(n.key(), pc);
        }

        List<FlowEdge> edges = new ArrayList<>();
        for (FlowNode n : nodes) {
            PlacedCard to = placedByKey.get(n.key());
            if (to == null || n.requireKeys() == null) {
                continue;
            }
            for (String req : n.requireKeys()) {
                PlacedCard from = placedByKey.get(req);
                if (from == null || from == to) {
                    continue;
                }
                edges.add(connectCards(from, to));
            }
        }
        return new FlowPlan(true, cols, rows, cardW, cardH, List.copyOf(placed), List.copyOf(edges));
    }

    private static FlowEdge connectCards(PlacedCard from, PlacedCard to) {
        GuidePageLayout.Rect a = from.rect();
        GuidePageLayout.Rect b = to.rect();
        int ax = a.x() + a.w() / 2;
        int ay = a.y() + a.h() / 2;
        int bx = b.x() + b.w() / 2;
        int by = b.y() + b.h() / 2;
        if (to.col() > from.col()) {
            return new FlowEdge(from.key(), to.key(), a.right() + 1, ay, b.x() - 1, by);
        }
        if (to.col() < from.col()) {
            return new FlowEdge(from.key(), to.key(), a.x() - 1, ay, b.right() + 1, by);
        }
        if (to.row() > from.row()) {
            return new FlowEdge(from.key(), to.key(), ax, a.bottom() + 1, bx, b.y() - 1);
        }
        return new FlowEdge(from.key(), to.key(), ax, a.y() - 1, bx, b.bottom() + 1);
    }

    private static List<Double> uniqueAxisClusters(List<FlowNode> nodes, boolean xAxis) {
        List<Double> vals = new ArrayList<>(nodes.size());
        for (FlowNode n : nodes) {
            vals.add(xAxis ? n.gx() : n.gy());
        }
        Collections.sort(vals);
        List<Double> clusters = new ArrayList<>();
        for (double v : vals) {
            if (clusters.isEmpty() || Math.abs(v - clusters.get(clusters.size() - 1)) > AXIS_EPS) {
                clusters.add(v);
            }
        }
        return clusters;
    }

    private static int nearestCluster(List<Double> clusters, double value) {
        int best = 0;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < clusters.size(); i++) {
            double d = Math.abs(value - clusters.get(i));
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }
}
