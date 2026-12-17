package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * One recipe as the installed recipe viewer (JEI, EMI or REI) draws it, borrowed whole: the page never lays out its
 * own slots. All coordinates are in the recipe's own space, whose {@code (0, 0)} is its top-left corner and whose
 * size is {@link #width()} by {@link #height()}; a caller that scales the recipe transforms the pointer into this
 * space before handing it over, the same way it transforms the pose stack.
 */
public interface EmbeddedRecipe {

    int width();

    int height();

    /** Draws the recipe with its top-left at {@code x, y}; {@code mouseX, mouseY} are in the same space. */
    void render(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY, float partialTick);

    /**
     * Draws what sits above the recipe: the viewer's tooltip for the hovered slot and its highlight. A host that
     * clips the recipe to a page calls this after the clip is lifted, so the tooltip is not cut at the page edge;
     * {@code x, y} are the recipe's top-left and {@code mouseX, mouseY} are in the same space as {@link #render}.
     * Viewers whose overlays draw nothing do nothing.
     */
    default void renderOverlay(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY, float partialTick) {
    }

    /** The tooltip lines under the pointer in this space, or empty: JEI draws its own, so it leaves this empty. */
    default List<Component> tooltip(int mouseX, int mouseY) {
        return List.of();
    }

    /** Forwards a press in this space to the viewer's own slot handling; {@code true} when the press was taken. */
    default boolean mouseClicked(int mouseX, int mouseY, int button) {
        return false;
    }

    /**
     * Opens the viewer's lookup for the ingredient under the pointer: the recipes that make it ({@code uses} false,
     * the viewer's R key) or the recipes that use it ({@code uses} true, its U key). Any ingredient type works, not
     * only items. Coordinates are in this recipe's own space, like {@link #mouseClicked}; viewers without a slot
     * lookup return false.
     */
    default boolean openSlotLookup(int mouseX, int mouseY, boolean uses) {
        return false;
    }

    /** Advances any cycling ingredients; viewers without them do nothing. */
    default void tick() {
    }

    /**
     * A value key for carousel de-duplication: two recipes with the same non-empty key are the same recipe. Viewers
     * leave it empty when they cannot name a recipe by value, and the carousel then falls back to identity.
     */
    default String dedupeKey() {
        return "";
    }
}
