package com.kuronami.guide.scene;

import net.minecraft.world.level.block.RenderShape;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Picking priority: a block is hit before the fluid in front of it; a fluid-only cell is hit on a solid miss. */
class GuideScenePickPriorityTest {

    private static ScenePicker.View view() {
        return new ScenePicker.View(0.5, 0.5, 0.5, 0, 0, 10, 0, 0, 100, 100);
    }

    @Test
    void cellsAreClassifiedByWhatDrawsThem() {
        assertTrue(GuideScene.isSolidCell(RenderShape.MODEL));
        // 26.x has no ENTITYBLOCK_ANIMATED RenderShape (javap: only MODEL/INVISIBLE in all four rows),
        // so a block-entity block is a MODEL cell here and is picked/drawn as one solid cell.
        assertFalse(GuideScene.isSolidCell(RenderShape.INVISIBLE));
        assertTrue(GuideScene.isPureFluidCell(RenderShape.INVISIBLE, false));
        assertFalse(GuideScene.isPureFluidCell(RenderShape.INVISIBLE, true), "an empty cell picks nothing");
        assertFalse(GuideScene.isPureFluidCell(RenderShape.MODEL, false),
                "a waterlogged block is the solid cell, not the fluid fallback");
    }

    @Test
    void aSolidHitBeatsTheFluidInFrontOfIt() {
        // yaw/pitch 0 at the frame centre: the z=2 fluid cell is in front of the z=0 solid, below the same point
        var solid = new ScenePicker.Cell(0, 0, 0);
        var fluid = new ScenePicker.Cell(0, 0, 2);
        assertEquals(fluid, ScenePicker.pick(List.of(fluid), 15, 50, 50, view()).orElseThrow(),
                "the fluid alone claims the point");
        assertEquals(solid, GuideScene.pickPriority(List.of(solid), List.of(fluid), 15, 50, 50, view())
                .orElseThrow(), "a solid under the point wins over the fluid in front of it");
    }

    @Test
    void aFluidCellIsPickedWhenNoSolidIsUnderThePoint() {
        var fluid = new ScenePicker.Cell(0, 0, 2);
        assertEquals(fluid, GuideScene.pickPriority(List.of(), List.of(fluid), 15, 50, 50, view()).orElseThrow());
    }
}
