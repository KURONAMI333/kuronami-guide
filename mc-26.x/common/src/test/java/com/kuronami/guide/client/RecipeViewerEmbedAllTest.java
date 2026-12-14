package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link RecipeViewer#embedAll}: a viewer that throws answers empty instead of null (no NPE downstream),
 * same-valued recipes show once, and the written order and the limit hold.
 */
class RecipeViewerEmbedAllTest {

    /** One recipe with just a value key, enough for the carousel logic. */
    private record FakeRecipe(String key) implements EmbeddedRecipe {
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
        public String dedupeKey() {
            return key;
        }
    }

    /** A viewer whose category lookup answers a fixed list, or throws the failure it was given. */
    private static final class FakeViewer implements RecipeViewer {

        final List<EmbeddedRecipe> category = new ArrayList<>();
        RuntimeException runtimeFailure;
        LinkageError linkageFailure;

        @Override
        public void showRecipes(ItemStack stack) {
        }

        @Override
        public void showUses(ItemStack stack) {
        }

        @Override
        public boolean typing() {
            return false;
        }

        @Override
        public ItemStack underMouse() {
            return ItemStack.EMPTY;
        }

        @Override
        public List<EmbeddedRecipe> embedForCategory(Identifier categoryId, int limit) {
            if (runtimeFailure != null) {
                throw runtimeFailure;
            }
            if (linkageFailure != null) {
                throw linkageFailure;
            }
            return category.subList(0, Math.min(limit, category.size()));
        }
    }

    @Test
    void aRuntimeFailureAnswersEmptyInsteadOfNull() {
        FakeViewer viewer = new FakeViewer();
        viewer.runtimeFailure = new IllegalStateException("boom");
        assertDoesNotThrow(() -> viewer.embedAll("type:test:crafting"));
        assertEquals(List.of(), viewer.embedAll("type:test:crafting"));
    }

    @Test
    void aLinkageErrorAnswersEmptyInsteadOfNull() {
        FakeViewer viewer = new FakeViewer();
        viewer.linkageFailure = new NoClassDefFoundError("missing/viewer/Class");
        assertEquals(List.of(), viewer.embedAll("type:test:crafting"));
    }

    @Test
    void recipesWithTheSameKeyShowOnce() {
        FakeViewer viewer = new FakeViewer();
        viewer.category.add(new FakeRecipe("same"));
        viewer.category.add(new FakeRecipe("same"));
        viewer.category.add(new FakeRecipe("other"));
        List<String> keys = viewer.embedAll("type:test:crafting").stream()
                .map(EmbeddedRecipe::dedupeKey).toList();
        assertEquals(List.of("same", "other"), keys);
    }

    @Test
    void anEmptyKeyFallsBackToIdentity() {
        FakeViewer viewer = new FakeViewer();
        FakeRecipe one = new FakeRecipe("");
        viewer.category.add(one);
        viewer.category.add(new FakeRecipe(""));
        viewer.category.add(one);
        assertEquals(2, viewer.embedAll("type:test:crafting").size());
    }

    @Test
    void theLimitCapsAndTheWrittenOrderStays() {
        FakeViewer viewer = new FakeViewer();
        viewer.category.add(new FakeRecipe("a"));
        viewer.category.add(new FakeRecipe("b"));
        viewer.category.add(new FakeRecipe("c"));
        List<String> keys = viewer.embedAll("type:test:crafting limit=2").stream()
                .map(EmbeddedRecipe::dedupeKey).toList();
        assertEquals(List.of("a", "b"), keys);
    }
}
