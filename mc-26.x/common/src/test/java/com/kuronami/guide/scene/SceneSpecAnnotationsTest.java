package com.kuronami.guide.scene;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Scene projections and annotations: the opening angles each projection asks for, and how broken annotations fall. */
class SceneSpecAnnotationsTest {

    private static final String STONE = "\"blocks\": [{\"pos\": [0,0,0], \"state\": \"minecraft:stone\"}]";

    private static SceneSpec parse(String extra) {
        SceneSpec.Result r = SceneSpec.parse("{" + STONE + extra + "}");
        assertTrue(r.ok(), r.errors().toString());
        return r.spec();
    }

    @Test
    void noProjectionKeyKeepsTheDefaultOpeningAngles() {
        SceneSpec s = parse(", \"yaw\": 5, \"pitch\": 2");
        assertEquals("default", s.projection());
        assertEquals(-30f, s.initialYaw(), 0.001f, "the -35 base plus the written yaw offset");
        assertEquals(-28f, s.initialPitch(), 0.001f, "the -30 base plus the written pitch offset");
        assertTrue(s.annotations().isEmpty());
    }

    @Test
    void isometricOpensAtTheTrueIsometricAngles() {
        SceneSpec s = parse(", \"projection\": \"isometric\"");
        assertEquals("isometric", s.projection());
        assertEquals(-45f, s.initialYaw(), 0.001f);
        assertEquals(-35.264f, s.initialPitch(), 0.001f);
        SceneSpec offset = parse(", \"projection\": \"isometric\", \"yaw\": 10, \"pitch\": -5");
        assertEquals(-35f, offset.initialYaw(), 0.001f, "written offsets still add on top");
        assertEquals(-40.264f, offset.initialPitch(), 0.001f);
    }

    @Test
    void perspectiveIsAcceptedAndKeepsTheDefaultAngles() {
        SceneSpec s = parse(", \"projection\": \"perspective\"");
        assertEquals("perspective", s.projection());
        assertEquals(-35f, s.initialYaw(), 0.001f);
        assertEquals(-30f, s.initialPitch(), 0.001f);
    }

    @Test
    void anUnknownProjectionIsReportedAndFallsBackToDefault() {
        SceneSpec.Result r = SceneSpec.parse("{" + STONE + ", \"projection\": \"fisheye\"}");
        assertTrue(r.ok());
        assertEquals("default", r.spec().projection());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("projection")), r.errors().toString());
    }

    @Test
    void everyAnnotationKindParsesWithItsDefaults() {
        SceneSpec.Result r = SceneSpec.parse("{" + STONE + ", \"annotations\": ["
                + "{\"type\": \"box\", \"from\": [0,0,0], \"to\": [1.5,2,1], \"tooltip\": \"the frame\", \"text\": \"frame\"},"
                + "{\"type\": \"line\", \"from\": [0,1,0], \"to\": [2,1,0], \"color\": \"#ff0000\", \"text\": \"the run\"},"
                + "{\"type\": \"diamond\", \"pos\": [1,2,1], \"color\": \"#80ff0000\"}"
                + "]}");
        assertTrue(r.ok(), r.errors().toString());
        assertEquals(3, r.spec().annotations().size());

        SceneSpec.BoxAnnotation box = (SceneSpec.BoxAnnotation) r.spec().annotations().get(0);
        assertEquals(new SceneSpec.Pt(0, 0, 0), box.from());
        assertEquals(new SceneSpec.Pt(1.5, 2, 1), box.to());
        assertEquals(SceneSpec.DEFAULT_ANNOTATION_COLOR, box.color(), "no colour named takes the default");
        assertEquals("the frame", box.hoverText(), "the tooltip wins over the text");

        SceneSpec.LineAnnotation line = (SceneSpec.LineAnnotation) r.spec().annotations().get(1);
        assertEquals("#ff0000", line.color());
        assertEquals("the run", line.hoverText(), "the text shows when no tooltip was written");

        SceneSpec.DiamondAnnotation diamond = (SceneSpec.DiamondAnnotation) r.spec().annotations().get(2);
        assertEquals(new SceneSpec.Pt(1, 2, 1), diamond.pos());
        assertEquals("#80ff0000", diamond.color());
        assertEquals("", diamond.hoverText());
    }

    @Test
    void aBrokenAnnotationIsLeftOutAndReported() {
        SceneSpec.Result r = SceneSpec.parse("{" + STONE + ", \"annotations\": ["
                + "{\"type\": \"box\", \"from\": [0,0,0], \"to\": [1,1,1], \"color\": \"red\"},"
                + "{\"type\": \"circle\", \"pos\": [0,0,0]},"
                + "{\"type\": \"diamond\", \"pos\": [0,0]},"
                + "{\"type\": \"diamond\", \"pos\": [1,1,1]}"
                + "]}");
        assertTrue(r.ok());
        assertEquals(1, r.spec().annotations().size(), "only the sound diamond stays: " + r.errors());
        assertInstanceOf(SceneSpec.DiamondAnnotation.class, r.spec().annotations().get(0));
        assertEquals(3, r.errors().size(), r.errors().toString());
    }

    @Test
    void annotationsStopAtTheCap() {
        StringBuilder json = new StringBuilder("{" + STONE + ", \"annotations\": [");
        for (int i = 0; i < SceneSpec.MAX_ANNOTATIONS + 6; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"type\": \"diamond\", \"pos\": [0,0,0]}");
        }
        json.append("]}");
        SceneSpec.Result r = SceneSpec.parse(json.toString());
        assertTrue(r.ok());
        assertEquals(SceneSpec.MAX_ANNOTATIONS, r.spec().annotations().size());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("annotations")), r.errors().toString());
    }

    @Test
    void theOlderConstructorsStillMeanDefaultProjection() {
        SceneSpec nine = new SceneSpec("t", 3, 1f, 170, List.of(), List.of(), false, 0f, 0f);
        assertEquals("default", nine.projection());
        assertTrue(nine.annotations().isEmpty());
        SceneSpec ten = new SceneSpec("t", 3, 1f, 170, List.of(), List.of(), false, 0f, 0f, "example:tpl");
        assertEquals("default", ten.projection());
        assertEquals("example:tpl", ten.structure());
        assertTrue(ten.annotations().isEmpty());
    }
}
