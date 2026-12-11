package com.kuronami.guide.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The forward projection annotations draw with, and the fractional box a hover ray answers against. */
class ScenePickerProjectTest {

    private static ScenePicker.View view(float yaw, float pitch) {
        return new ScenePicker.View(0.5, 0.5, 0.5, yaw, pitch, 10, 0, 0, 100, 100);
    }

    @Test
    void theViewCentreProjectsToTheFrameCentre() {
        double[] at = ScenePicker.forwardProject(0.5, 0.5, 0.5, view(0, 0));
        assertEquals(50.0, at[0], 0.0001);
        assertEquals(50.0, at[1], 0.0001);
    }

    @Test
    void aPointOneBlockRightLandsOneScaledBlockRight() {
        // yaw 0, pitch 0: scene x stays screen x, scene y flips, so (1,0,0) off centre is +10px across.
        double[] at = ScenePicker.forwardProject(1.5, 0.5, 0.5, view(0, 0));
        assertEquals(60.0, at[0], 0.0001);
        assertEquals(50.0, at[1], 0.0001);
        double[] up = ScenePicker.forwardProject(0.5, 1.5, 0.5, view(0, 0));
        assertEquals(50.0, up[0], 0.0001);
        assertEquals(40.0, up[1], 0.0001, "one block up in the scene is one scaled block up on screen");
    }

    @Test
    void theInverseRayMeetsTheProjectedBoxCentre() {
        ScenePicker.View view = view(-35, -30);
        double[] centre = ScenePicker.forwardProject(0.5, 0.5, 0.5, view);
        assertTrue(ScenePicker.boxHit(0, 0, 0, 1, 1, 1, centre[0], centre[1], view),
                "the ray through the projected centre of the box meets the box");
        assertFalse(ScenePicker.boxHit(0, 0, 0, 1, 1, 1, 99, 1, view), "a far corner is nowhere near the box");
        assertFalse(ScenePicker.boxHit(0, 0, 0, 1, 1, 1, centre[0], centre[1],
                new ScenePicker.View(0.5, 0.5, 0.5, -35, -30, 0, 0, 0, 100, 100)),
                "a zero scale picks nothing");
    }
}
