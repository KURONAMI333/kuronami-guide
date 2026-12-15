package com.kuronami.guide.scene;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shown-range arithmetic behind the layer cut, the single layer and the materials tally. */
class GuideSceneRangeTest {

    private static SceneRange.Counted<String> cell(String block, int y, int tie) {
        return new SceneRange.Counted<>(block, y, tie);
    }

    private static List<SceneRange.Counted<String>> sample() {
        return List.of(
                cell("stone", 0, 1), cell("stone", 0, 1), cell("dirt", 0, 2),
                cell("stone", 1, 1), cell("glass", 1, 3),
                cell("dirt", 2, 2), cell("glass", 2, 3), cell("glass", 2, 3));
    }

    @Test
    void singleLayerShowsExactlyTheVisibleLayerBelowTheTop() {
        assertTrue(SceneRange.inRange(1, 1, 3, true));
        assertFalse(SceneRange.inRange(0, 1, 3, true));
        assertFalse(SceneRange.inRange(2, 1, 3, true));
        // at the top the single layer is the top layer alone, never the whole stack
        assertFalse(SceneRange.inRange(0, 3, 3, true));
        assertFalse(SceneRange.inRange(2, 3, 3, true));
        assertTrue(SceneRange.inRange(3, 3, 3, true));
    }

    @Test
    void cumulativeShowsEverythingUpToTheVisibleLayer() {
        assertTrue(SceneRange.inRange(0, 1, 3, false));
        assertTrue(SceneRange.inRange(1, 1, 3, false));
        assertFalse(SceneRange.inRange(2, 1, 3, false));
    }

    @Test
    void tallyCountsAllLayersMostNumerousFirst() {
        List<Map.Entry<String, Integer>> all = SceneRange.tally(sample(), 2, 2, false);
        assertEquals(List.of(Map.entry("stone", 3), Map.entry("glass", 3), Map.entry("dirt", 2)), all);
    }

    @Test
    void tallyCountsCumulativeUpToTheVisibleLayer() {
        List<Map.Entry<String, Integer>> upTo1 = SceneRange.tally(sample(), 1, 2, false);
        assertEquals(List.of(Map.entry("stone", 3), Map.entry("dirt", 1), Map.entry("glass", 1)), upTo1);
    }

    @Test
    void tallyCountsOnlyTheVisibleLayerWhenSingle() {
        List<Map.Entry<String, Integer>> layer1 = SceneRange.tally(sample(), 1, 2, true);
        assertEquals(List.of(Map.entry("stone", 1), Map.entry("glass", 1)), layer1);
        List<Map.Entry<String, Integer>> layer0 = SceneRange.tally(sample(), 0, 2, true);
        assertEquals(List.of(Map.entry("stone", 2), Map.entry("dirt", 1)), layer0);
        // single at the top counts the top layer alone
        List<Map.Entry<String, Integer>> top = SceneRange.tally(sample(), 2, 2, true);
        assertEquals(List.of(Map.entry("glass", 2), Map.entry("dirt", 1)), top);
    }
}
