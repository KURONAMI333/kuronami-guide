package com.kuronami.guide.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The hidden items: their path lists, the recipe-viewer tag and the removed book recipe. */
class HiddenItemsTest {

    @Test
    void allPathsAreTheElevenHiddenItemsWithoutDuplicates() {
        List<String> expected = List.of("guide_book", "quest_task_block", "quest_barrier",
                "quest_detector", "task_screen_1", "task_screen_3", "task_screen_5",
                "task_screen_7", "task_screen_configurator", "loot_crate_opener", "loot_crate");
        assertEquals(expected, HiddenItems.ALL_PATHS);
        assertEquals(11, new LinkedHashSet<>(HiddenItems.ALL_PATHS).size());
        for (String path : HiddenItems.ALL_PATHS) {
            assertTrue(HiddenItems.isHiddenPath(path), path);
        }
        assertFalse(HiddenItems.isHiddenPath("task_screen_aux"));
        assertFalse(HiddenItems.isHiddenPath("guide_book_item"));
        assertFalse(HiddenItems.isHiddenPath(""));
        assertFalse(HiddenItems.isHiddenPath(null));
    }

    @Test
    void adminNamesAreTheTenGivableItemsWithoutDuplicates() {
        assertEquals(10, HiddenItems.ADMIN_ITEM_NAMES.size());
        assertEquals(10, new LinkedHashSet<>(HiddenItems.ADMIN_ITEM_NAMES).size());
        assertTrue(HiddenItems.ALL_PATHS.containsAll(HiddenItems.ADMIN_ITEM_NAMES));
        assertFalse(HiddenItems.ADMIN_ITEM_NAMES.contains("loot_crate"),
                "the crate needs a table id, so it is not a plain admin item");
        assertTrue(HiddenItems.ADMIN_ITEM_NAMES.contains("guide_book"));
        assertTrue(HiddenItems.ADMIN_ITEM_NAMES.contains("task_screen_configurator"));
    }

    @Test
    void recipeViewerTagHidesExactlyTheElevenItems() {
        JsonObject tag = resource("/data/c/tags/item/hidden_from_recipe_viewers.json");
        assertNotNull(tag, "the recipe-viewer tag must ship");
        assertTrue(tag.has("replace"));
        assertFalse(tag.get("replace").getAsBoolean());
        JsonArray values = tag.getAsJsonArray("values");
        List<String> ids = new ArrayList<>();
        values.forEach(e -> ids.add(e.getAsString()));
        List<String> expected = HiddenItems.ALL_PATHS.stream().map(p -> "kuronami_guide:" + p).toList();
        assertEquals(expected, ids);
        assertEquals(11, new LinkedHashSet<>(ids).size());
    }

    @Test
    void theBookRecipeAndItsUnlockAdvancementAreGone() {
        assertNull(getClass().getResource("/data/kuronami_guide/recipe/guide_book.json"),
                "the generic guide-book recipe must not ship");
        assertNull(getClass().getResource("/data/kuronami_guide/advancement/recipes/guide_book.json"),
                "the recipe-unlock advancement must not ship (resEarly and resLate both dropped it)");
    }

    private static JsonObject resource(String path) {
        try (InputStream in = HiddenItemsTest.class.getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
