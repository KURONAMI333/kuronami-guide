package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The split between {@link EmbeddedRecipe#render} and {@link EmbeddedRecipe#renderOverlay}: the recipe pass never
 * draws the viewer's tooltip (a host that clips the recipe draws it later, above the clip), and the default
 * overlay draws nothing for viewers that have no overlays.
 */
class EmbeddedRecipeOverlayTest {

    /** Records which pass drew it; a host reads the same split for the deferred overlay. */
    private static final class Recording implements EmbeddedRecipe {

        final List<String> calls = new ArrayList<>();

        @Override
        public int width() {
            return 1;
        }

        @Override
        public int height() {
            return 1;
        }

        @Override
        public void render(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY, float partialTick) {
            calls.add("render");
        }

        @Override
        public void renderOverlay(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY,
                float partialTick) {
            calls.add("overlay");
        }
    }

    /** The bare minimum: no overlay override, so the interface default applies. */
    private static final EmbeddedRecipe PLAIN = new EmbeddedRecipe() {
        @Override
        public int width() {
            return 1;
        }

        @Override
        public int height() {
            return 1;
        }

        @Override
        public void render(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY, float partialTick) {
        }
    };

    @Test
    void theDefaultOverlayDrawsNothing() {
        assertDoesNotThrow(() -> PLAIN.renderOverlay(null, 0, 0, 0, 0, 0f));
    }

    @Test
    void theDefaultLookupTakesNothing() {
        assertFalse(PLAIN.openSlotLookup(0, 0, false));
        assertFalse(PLAIN.openSlotLookup(0, 0, true));
    }

    @Test
    void aViewerWithASlotLookupHandlesIt() {
        EmbeddedRecipe lookup = new EmbeddedRecipe() {
            @Override
            public int width() {
                return 1;
            }

            @Override
            public int height() {
                return 1;
            }

            @Override
            public void render(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY, float partialTick) {
            }

            @Override
            public boolean openSlotLookup(int mouseX, int mouseY, boolean uses) {
                return uses;
            }
        };
        assertFalse(lookup.openSlotLookup(0, 0, false));
        assertTrue(lookup.openSlotLookup(0, 0, true));
    }

    @Test
    void renderAndOverlayAreSeparatePasses() {
        Recording recipe = new Recording();

        recipe.render(null, 0, 0, 0, 0, 0f);
        assertEquals(List.of("render"), recipe.calls, "the recipe pass must not draw the overlay");

        recipe.renderOverlay(null, 0, 0, 0, 0, 0f);
        assertEquals(List.of("render", "overlay"), recipe.calls, "the overlay pass draws only the overlay");
    }
}
