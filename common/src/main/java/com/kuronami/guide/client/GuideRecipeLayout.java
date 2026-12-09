package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a {@link GuideRecipe} into slot rectangles. Pure arithmetic, shared by the quest sheet and the guide page so a
 * recipe lands in the same place in both, and unit-testable without a Minecraft session.
 */
public final class GuideRecipeLayout {

    /** Width of the arrow drawn between a recipe's inputs and its result. */
    public static final int ARROW = 12;

    /** A slot and what it holds; empty {@code item} means a blank grid cell. */
    public record Cell(int x, int y, int size, String item, boolean result) {
    }

    private GuideRecipeLayout() {
    }

    /** Slot rectangles for every ingredient and, when known, the result. */
    public static List<Cell> cells(GuideRecipe recipe, int x, int y, int slot, int gap) {
        List<Cell> cells = new ArrayList<>();
        int cols = recipe.cols();
        int rows = recipe.rows();
        for (int row = 0; row < rows; row++) {
            List<String> line = recipe.grid().get(row);
            for (int col = 0; col < line.size(); col++) {
                cells.add(new Cell(x + col * (slot + gap), y + row * (slot + gap), slot, line.get(col), false));
            }
        }
        if (!recipe.result().isEmpty()) {
            int resultX = x + cols * (slot + gap) + (recipe.kind() == GuideRecipe.Kind.FALLBACK ? 0 : ARROW + gap);
            int gridH = rows * slot + (rows - 1) * gap;
            int resultY = y + (gridH - slot) / 2;
            cells.add(new Cell(resultX, resultY, slot, recipe.result(), true));
        }
        return cells;
    }

    /** Height of the whole block, for advancing the description's cursor. */
    public static int height(GuideRecipe recipe, int slot, int gap) {
        return recipe.rows() * slot + (recipe.rows() - 1) * gap;
    }

    /** Width from {@code x} to the right edge of the last drawn slot. */
    public static int width(GuideRecipe recipe, int slot, int gap) {
        int cols = recipe.cols();
        int w = cols * slot + Math.max(0, cols - 1) * gap;
        if (!recipe.result().isEmpty()) {
            w += recipe.kind() == GuideRecipe.Kind.FALLBACK ? gap + slot : gap + ARROW + gap + slot;
        }
        return w;
    }
}
