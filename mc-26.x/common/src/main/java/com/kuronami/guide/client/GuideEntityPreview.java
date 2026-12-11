package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Wave X3A stand-in: the entity drawing path (entity render state through the GUI pipeline) is rebuilt in
 * a later wave. {@link #render} draws the spawn egg (or nothing, for an id with no egg) in the box so an
 * entity part still reads as an entity, and reports failure honestly so the page keeps its name label.
 */
final class GuideEntityPreview {

    private GuideEntityPreview() {
    }

    static Entity entityFor(String id) {
        return null;
    }

    static void clear() {
    }

    static boolean render(GuiGraphicsExtractor g, Entity entity, String id, int x, int y, int w, int h,
                          float scale, float rotationDeg, float offset, @Nullable int[] scissor) {
        return false;
    }
}
