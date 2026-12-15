package com.kuronami.guide.scene;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The shown-range arithmetic behind the layer cut, the single layer and the materials tally. Pure Java. */
final class SceneRange {

    private SceneRange() {
    }

    /** One counted cell: its key, its layer, and its tie-break (registration order). */
    record Counted<T>(T key, int y, int tie) {
    }

    /**
     * Whether layer {@code y} is in the shown range: up to {@code visibleMaxY} cumulative, or exactly that layer
     * when the single-layer view is on, even at the top (where the single layer is the top layer alone).
     */
    static boolean inRange(int y, int visibleMaxY, int maxY, boolean singleLayer) {
        if (singleLayer) {
            return y == visibleMaxY;
        }
        return y <= visibleMaxY;
    }

    /**
     * Counts the cells inside the shown range, most numerous first, ties by registration order. The pure core of
     * {@code GuideScene.blockCounts()}, over any key: all layers at the top, cumulative up to {@code visibleMaxY},
     * or the one layer in the single-layer view.
     */
    static <T> List<Map.Entry<T, Integer>> tally(List<Counted<T>> cells, int visibleMaxY, int maxY,
                                                  boolean singleLayer) {
        Map<T, Integer> counts = new LinkedHashMap<>();
        Map<T, Integer> ties = new LinkedHashMap<>();
        for (Counted<T> cell : cells) {
            if (!inRange(cell.y(), visibleMaxY, maxY, singleLayer)) {
                continue;
            }
            counts.merge(cell.key(), 1, Integer::sum);
            ties.merge(cell.key(), cell.tie(), Math::min);
        }
        List<Map.Entry<T, Integer>> out = new ArrayList<>();
        counts.forEach((key, count) -> out.add(Map.entry(key, count)));
        out.sort(Comparator.<Map.Entry<T, Integer>>comparingInt(Map.Entry::getValue).reversed()
                .thenComparingInt(e -> ties.getOrDefault(e.getKey(), 0)));
        return out;
    }
}
