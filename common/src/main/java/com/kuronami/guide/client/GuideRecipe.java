package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.List;

/**
 * A recipe reduced to what the guidebook needs to draw it: item ids in a grid, a result id, and a kind that says whether
 * the grid is a crafting shape, a furnace-like pair or an unsupported recipe shown as an item row. No Minecraft classes
 * are used here, so the layout can be tested without the game.
 */
public final class GuideRecipe {

    public enum Kind {
        /** Shaped or shapeless crafting; ingredients keep their grid. */
        CRAFTING,
        /** Smelting, blasting, smoking or campfire cooking: one input and one result. */
        COOKING,
        /** A recipe type the book cannot lay out: the item row is shown and a viewer link is offered. */
        FALLBACK
    }

    private final String id;
    private final Kind kind;
    private final List<List<String>> grid;
    private final String result;

    private GuideRecipe(String id, Kind kind, List<List<String>> grid, String result) {
        this.id = id;
        this.kind = kind;
        this.grid = List.copyOf(grid);
        this.result = result;
    }

    public static GuideRecipe shaped(String id, int width, int height, List<String> ingredients, String result) {
        List<List<String>> grid = new ArrayList<>();
        int at = 0;
        for (int row = 0; row < height; row++) {
            List<String> cells = new ArrayList<>();
            for (int col = 0; col < width; col++) {
                cells.add(at < ingredients.size() ? ingredients.get(at++) : "");
            }
            grid.add(List.copyOf(cells));
        }
        return new GuideRecipe(id, Kind.CRAFTING, grid, result);
    }

    public static GuideRecipe shapeless(String id, List<String> ingredients, String result) {
        List<List<String>> grid = new ArrayList<>();
        grid.add(ingredients.isEmpty() ? List.of("") : List.copyOf(ingredients));
        return new GuideRecipe(id, Kind.CRAFTING, grid, result);
    }

    public static GuideRecipe cooking(String id, String input, String result) {
        return new GuideRecipe(id, Kind.COOKING, List.of(List.of(input)), result);
    }

    public static GuideRecipe fallback(String id, List<String> items, String result) {
        List<List<String>> grid = new ArrayList<>();
        grid.add(items.isEmpty() ? List.of("") : List.copyOf(items));
        return new GuideRecipe(id, Kind.FALLBACK, grid, result);
    }

    public String id() {
        return id;
    }

    public Kind kind() {
        return kind;
    }

    /** Ingredient ids by row then column; an empty string is an empty slot. */
    public List<List<String>> grid() {
        return grid;
    }

    public String result() {
        return result;
    }

    public int cols() {
        int max = 0;
        for (List<String> row : grid) {
            max = Math.max(max, row.size());
        }
        return max;
    }

    public int rows() {
        return grid.size();
    }
}
