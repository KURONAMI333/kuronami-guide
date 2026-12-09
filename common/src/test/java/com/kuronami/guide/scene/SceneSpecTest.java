package com.kuronami.guide.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The scene file's shape: what is read, what is refused, and what a broken part costs. */
class SceneSpecTest {

    private static final String PISTON = """
            {
              "title": "Pushing",
              "blocks": [
                {"from": [0,0,0], "to": [4,0,4], "state": "minecraft:smooth_stone"},
                {"pos": [2,1,2], "state": "minecraft:piston[facing=east]"}
              ],
              "steps": [
                {"type": "show_base"},
                {"type": "wait", "ticks": 10},
                {"type": "show", "pos": [2,1,2]},
                {"type": "text", "text": "a.key", "at": [2,1,2], "ticks": 40, "keyframe": true, "color": "green"},
                {"type": "sound", "sound": "minecraft:block.piston.extend", "pitch": 3},
                {"type": "set_block", "pos": [3,1,2], "state": "minecraft:stone"},
                {"type": "outline", "from": [2,1,2], "to": [3,1,2]},
                {"type": "redstone", "pos": [1,1,2]},
                {"type": "rotate_camera", "degrees": -90},
                {"type": "hide", "pos": [3,1,2], "side": "north"},
                {"type": "keyframe"}
              ]
            }
            """;

    @Test
    void readsEveryStepType() {
        SceneSpec.Result r = SceneSpec.parse(PISTON);
        assertTrue(r.ok(), r.errors().toString());
        assertTrue(r.errors().isEmpty(), r.errors().toString());
        SceneSpec s = r.spec();
        assertEquals("Pushing", s.title());
        assertEquals(5, s.size(), "size defaults to the stage's largest x or z plus one");
        assertEquals(SceneSpec.DEFAULT_HEIGHT, s.height());
        assertEquals(2, s.blocks().size());
        assertEquals(11, s.steps().size());
        assertInstanceOf(SceneSpec.ShowBase.class, s.steps().get(0));
        assertEquals(10, ((SceneSpec.Wait) s.steps().get(1)).ticks());
        assertEquals("down", ((SceneSpec.Show) s.steps().get(2)).side(), "blocks come down by default");
        SceneSpec.Text text = (SceneSpec.Text) s.steps().get(3);
        assertEquals(new SceneSpec.Pos(2, 1, 2), text.at());
        assertTrue(text.keyframe());
        assertEquals("green", text.color());
        assertEquals(2f, ((SceneSpec.Sound) s.steps().get(4)).pitch(), "pitch is held to what the game can play");
        assertEquals(-90f, ((SceneSpec.RotateCamera) s.steps().get(8)).degrees());
        assertEquals("north", ((SceneSpec.Hide) s.steps().get(9)).side());
    }

    @Test
    void aBrokenStepIsLeftOutAndReported() {
        SceneSpec.Result r = SceneSpec.parse("""
                {"blocks": [{"pos": [0,0,0], "state": "minecraft:stone"}],
                 "steps": [{"type": "explode"}, {"type": "show"}, {"type": "text"}, {"type": "show", "pos": [0,0,0], "side": "sideways"},
                           {"type": "wait", "ticks": 5}]}
                """);
        assertTrue(r.ok());
        assertEquals(4, r.errors().size(), r.errors().toString());
        assertEquals(2, r.spec().steps().size(), "the bad side falls back; unknown, area-less and empty text steps drop");
        assertEquals("down", ((SceneSpec.Show) r.spec().steps().get(0)).side());
    }

    @Test
    void aSceneWithoutBlocksIsRefused() {
        SceneSpec.Result r = SceneSpec.parse("{\"steps\": [{\"type\": \"show_base\"}]}");
        assertFalse(r.ok());
        assertNull(r.spec());
        assertFalse(SceneSpec.parse("not json {").ok());
        assertFalse(SceneSpec.parse("[1,2]").ok());
    }

    @Test
    void positionsStayOnTheStageAndNumbersAreHeld() {
        SceneSpec.Result r = SceneSpec.parse("""
                {"height": 5000, "size": 0, "scale": 99,
                 "blocks": [{"pos": [0,0,0], "state": "minecraft:stone"}, {"pos": [0,-1,0], "state": "minecraft:stone"},
                            {"pos": [0,0], "state": "minecraft:stone"}, {"pos": ["a",0,0], "state": "minecraft:stone"}]}
                """);
        assertTrue(r.ok());
        assertEquals(1, r.spec().blocks().size());
        assertEquals(3, r.errors().size(), r.errors().toString());
        assertEquals(SceneSpec.MAX_HEIGHT, r.spec().height());
        assertEquals(1, r.spec().size());
        assertEquals(4f, r.spec().scale());
    }

    @Test
    void anAreaIsTheSameBoxEitherWayRound() {
        SceneSpec.Area a = new SceneSpec.Area(new SceneSpec.Pos(3, 2, 0), new SceneSpec.Pos(1, 0, 4));
        assertEquals(new SceneSpec.Pos(1, 0, 0), a.min());
        assertEquals(new SceneSpec.Pos(3, 2, 4), a.max());
    }

    @Test
    void refusesAFillThatWouldPlaceTooManyBlocks() {
        SceneSpec.Result r = SceneSpec.parse("""
                {"blocks": [
                  {"from": [0,0,0], "to": [4,0,4], "state": "minecraft:stone"},
                  {"from": [0,0,0], "to": [64,64,64], "state": "minecraft:dirt"}
                ]}
                """);
        assertTrue(r.ok(), "the small fill still makes a scene");
        assertEquals(1, r.spec().blocks().size(), "the huge fill is dropped");
        assertTrue(r.errors().stream().anyMatch(e -> e.startsWith("blocks[1]") && e.contains("" + SceneSpec.MAX_BLOCKS)),
                r.errors().toString());
    }

    @Test
    void refusesASetBlockThatWouldUseTheWholeBudget() {
        SceneSpec.Result r = SceneSpec.parse("""
                {"blocks": [{"from": [0,0,0], "to": [4,0,4], "state": "minecraft:stone"}],
                 "steps": [
                   {"type": "set_block", "pos": [0,1,0], "state": "minecraft:dirt"},
                   {"type": "set_block", "from": [0,0,0], "to": [64,64,64], "state": "minecraft:dirt"}
                 ]}
                """);
        assertTrue(r.ok(), "the small step still plays");
        assertEquals(1, r.spec().steps().size(), "the huge set_block is dropped");
        assertTrue(r.errors().stream().anyMatch(e -> e.startsWith("steps[1]") && e.contains("" + SceneSpec.MAX_BLOCKS)),
                r.errors().toString());
    }

    @Test
    void capsTheStepCount() {
        StringBuilder json = new StringBuilder("{\"blocks\": [{\"pos\": [0,0,0], \"state\": \"minecraft:stone\"}], \"steps\": [");
        for (int i = 0; i < SceneSpec.MAX_STEPS + 5; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"type\": \"wait\", \"ticks\": 1}");
        }
        json.append("]}");
        SceneSpec.Result r = SceneSpec.parse(json.toString());
        assertTrue(r.ok(), r.errors().toString());
        assertEquals(SceneSpec.MAX_STEPS, r.spec().steps().size());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("steps")), r.errors().toString());
    }

    @Test
    void aStructureIdIsReadAlongsideBlocks() {
        SceneSpec.Result r = SceneSpec.parse("""
                {"structure": "mymod:machines/press",
                 "blocks": [{"pos": [0,0,0], "state": "minecraft:stone"}]}
                """);
        assertTrue(r.ok(), r.errors().toString());
        assertEquals("mymod:machines/press", r.spec().structure());
        assertTrue(r.spec().hasStructure());
        assertEquals(1, r.spec().blocks().size(), "the fills are kept to lay over the structure");
    }

    @Test
    void aSceneMayConsistOfItsStructureAlone() {
        SceneSpec.Result r = SceneSpec.parse("{\"structure\": \"minecraft:press\"}");
        assertTrue(r.ok(), r.errors().toString());
        assertTrue(r.spec().blocks().isEmpty());
        assertEquals("minecraft:press", r.spec().structure());
        assertTrue(r.spec().hasStructure());
        assertEquals("", SceneSpec.parse(PISTON).spec().structure(), "scenes without the key have no structure");
        assertFalse(SceneSpec.parse(PISTON).spec().hasStructure());
    }

    @Test
    void aBrokenStructureIdIsLeftOutAndReported() {
        SceneSpec.Result withBlocks = SceneSpec.parse("""
                {"structure": "Not A Path!!",
                 "blocks": [{"pos": [0,0,0], "state": "minecraft:stone"}]}
                """);
        assertTrue(withBlocks.ok(), "the fills alone still make a scene");
        assertEquals("", withBlocks.spec().structure());
        assertFalse(withBlocks.spec().hasStructure());
        assertTrue(withBlocks.errors().stream().anyMatch(e -> e.startsWith("structure:")),
                withBlocks.errors().toString());
        assertFalse(SceneSpec.parse("{\"structure\": \"no/colon/here\"}").ok(),
                "a bare path is not an ns:path id, and there is nothing else to draw");
        assertFalse(SceneSpec.parse("{\"structure\": \"mymod:foo.nbt\"}").ok(),
                "the .nbt suffix belongs to the file the id points at, not the id");
    }

    @Test
    void anEmptyOrNonObjectFileIsRefusedWithoutThrowing() {
        assertFalse(SceneSpec.parse("").ok());
        assertFalse(SceneSpec.parse("null").ok());
        assertFalse(SceneSpec.parse("{\"blocks\": 3}").ok());
    }
}
