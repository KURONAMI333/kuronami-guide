package com.kuronami.guide.scene;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-Java unit tests for {@link AnnotationPinLayout} and {@link SceneSpec#annotationStyle()} (v4.0.0 Pillar 3).
 */
final class AnnotationPinLayoutTest {

    @Test
    void collisionResolutionSeparatesClusteredPinsInsideFrameAndMarksLeaders() {
        List<AnnotationPinLayout.PinInput> clustered = List.of(
                new AnnotationPinLayout.PinInput(0, 100, 80, 0xFFE69040, false),
                new AnnotationPinLayout.PinInput(1, 101, 80, 0xFF5EC4FF, true),
                new AnnotationPinLayout.PinInput(2, 100, 81, 0xFF70D070, false),
                new AnnotationPinLayout.PinInput(3, 102, 82, 0xFFE06080, false));

        List<AnnotationPinLayout.PlacedPin> placed = AnnotationPinLayout.resolveCollisions(clustered, 0, 0, 215, 172);
        assertEquals(4, placed.size());
        assertFalse(AnnotationPinLayout.hasOverlapOrOverflow(placed, 0, 0, 215, 172),
                "clustered pins must resolve without overlap or frame overflow");

        boolean anyLeader = placed.stream().anyMatch(AnnotationPinLayout.PlacedPin::needsLeader);
        assertTrue(anyLeader, "displaced pins must request a subtle 1px leader line");
        for (int i = 0; i < placed.size(); i++) {
            assertEquals(i + 1, placed.get(i).number());
            assertEquals(AnnotationPinLayout.PIN_SIZE, placed.get(i).size());
        }
    }

    @Test
    void ySliceVisibilityHidesAnnotationsOutsideActiveRange() {
        // Box spans block Y=2..3 (exclusive top 4 -> block layers 2 and 3)
        assertTrue(AnnotationPinLayout.isBoxVisible(2.0, 4.0, 4, 4, false), "all layers visible");
        assertTrue(AnnotationPinLayout.isBoxVisible(2.0, 4.0, 2, 4, false), "cumulative up to Y=2 intersects");
        assertFalse(AnnotationPinLayout.isBoxVisible(2.0, 4.0, 1, 4, false), "cumulative below box hides pin");

        // Single-layer slice
        assertFalse(AnnotationPinLayout.isBoxVisible(2.0, 4.0, 1, 4, true));
        assertTrue(AnnotationPinLayout.isBoxVisible(2.0, 4.0, 2, 4, true));
        assertTrue(AnnotationPinLayout.isBoxVisible(2.0, 4.0, 3, 4, true));
        assertFalse(AnnotationPinLayout.isBoxVisible(2.0, 4.0, 4, 4, true));
    }

    @Test
    void hitTestReturnsTopmostPinIndexAndMissesOutside() {
        List<AnnotationPinLayout.PinInput> spaced = List.of(
                new AnnotationPinLayout.PinInput(0, 40, 50, 0xFF5EC4FF, true),
                new AnnotationPinLayout.PinInput(1, 140, 90, 0xFFE69040, false));
        List<AnnotationPinLayout.PlacedPin> placed = AnnotationPinLayout.resolveCollisions(spaced, 0, 0, 200, 160);
        AnnotationPinLayout.PlacedPin p0 = placed.get(0);
        AnnotationPinLayout.PlacedPin p1 = placed.get(1);
        assertEquals(0, AnnotationPinLayout.hitTest(placed, p0.x() + 6, p0.y() + 6));
        assertEquals(1, AnnotationPinLayout.hitTest(placed, p1.x() + 6, p1.y() + 6));
        assertEquals(-1, AnnotationPinLayout.hitTest(placed, 2, 2));
    }

    @Test
    void sceneSpecAnnotationStyleDefaultsToPinsAndKeepsLegacyConstructors() {
        SceneSpec.Result def = SceneSpec.parse("{\"blocks\":[{\"pos\":[0,0,0],\"state\":\"minecraft:stone\"}]}");
        assertTrue(def.ok(), "errors: " + def.errors());
        assertEquals("pins", def.spec().annotationStyle());

        SceneSpec.Result wire = SceneSpec.parse(
                "{\"annotation_style\":\"wireframe\",\"blocks\":[{\"pos\":[0,0,0],\"state\":\"minecraft:stone\"}]}");
        assertTrue(wire.ok(), "errors: " + wire.errors());
        assertEquals("wireframe", wire.spec().annotationStyle());

        SceneSpec.Result hidden = SceneSpec.parse(
                "{\"annotation_style\":\"hidden\",\"blocks\":[{\"pos\":[0,0,0],\"state\":\"minecraft:stone\"}]}");
        assertTrue(hidden.ok(), "errors: " + hidden.errors());
        assertEquals("hidden", hidden.spec().annotationStyle());

        // Legacy 9-arg constructor stays binary- and source-compatible
        SceneSpec legacy = new SceneSpec("", 5, 1.0f, 140, List.of(), List.of(), true, -35f, -25f);
        assertEquals("pins", legacy.annotationStyle());
    }
}
