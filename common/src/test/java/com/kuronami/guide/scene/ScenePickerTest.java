package com.kuronami.guide.scene;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Picking a drawn scene back: front block first, the layers below the cut after it, nothing outside the cubes. */
class ScenePickerTest {

    private static ScenePicker.View view(double centerY, float yaw, float pitch) {
        return new ScenePicker.View(0.5, centerY, 0.5, yaw, pitch, 10, 0, 0, 100, 100);
    }

    @Test
    void theFrontBlockUnderThePointWins() {
        // yaw 0, pitch 0: the viewer looks along -z, so the block at z=2 is in front of the one at z=0
        List<ScenePicker.Cell> blocks = List.of(new ScenePicker.Cell(0, 0, 0), new ScenePicker.Cell(0, 0, 2));
        var hit = ScenePicker.pick(blocks, 15, 50, 50, view(0.5, 0, 0));
        assertEquals(new ScenePicker.Cell(0, 0, 2), hit.orElseThrow());
    }

    @Test
    void afterTheLayerCutTheBlockBelowIsPicked() {
        // pitch -90 looks straight down the stack: y=2 is hit first, and only the cut leaves y=1 to hit
        List<ScenePicker.Cell> stack = List.of(new ScenePicker.Cell(0, 0, 0), new ScenePicker.Cell(0, 1, 0), new ScenePicker.Cell(0, 2, 0));
        var top = ScenePicker.pick(stack, 15, 50, 50, view(1.5, 0, -90));
        assertEquals(new ScenePicker.Cell(0, 2, 0), top.orElseThrow());
        var cut = ScenePicker.pick(stack, 1, 50, 50, view(1.5, 0, -90));
        assertEquals(new ScenePicker.Cell(0, 1, 0), cut.orElseThrow(), "the hidden top layer must not claim the point");
    }

    @Test
    void aPointBesideEveryBlockMisses() {
        List<ScenePicker.Cell> blocks = List.of(new ScenePicker.Cell(0, 0, 0), new ScenePicker.Cell(0, 0, 2));
        assertTrue(ScenePicker.pick(blocks, 15, 99, 99, view(0.5, 0, 0)).isEmpty());
        assertTrue(ScenePicker.pick(blocks, 15, 50, 50,
                new ScenePicker.View(0.5, 0.5, 0.5, 0, 0, 0, 0, 0, 100, 100)).isEmpty(),
                "a zero scale picks nothing");
        assertTrue(ScenePicker.pick(List.of(), 15, 50, 50, view(0.5, 0, 0)).isEmpty());
    }
}
