package com.kuronami.guide.item;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The hidden-item lists, the recipe-viewer tag they feed, and the book recipe that must stay gone. */
class HiddenItemsTest {

    private static final List<String> EXPECTED = List.of(
            "guide_book",
            "quest_task_block",
            "quest_barrier",
            "quest_detector",
            "task_screen_1",
            "task_screen_3",
            "task_screen_5",
            "task_screen_7",
            "task_screen_configurator",
            "loot_crate_opener",
            "loot_crate");

    @Test
    void allPathsCoverEveryHiddenItemOnce() {
        assertEquals(EXPECTED, HiddenItems.ALL_PATHS);
        assertEquals(EXPECTED.size(), new HashSet<>(HiddenItems.ALL_PATHS).size());
        for (String path : EXPECTED) {
            assertTrue(HiddenItems.isHiddenPath(path));
            assertTrue(HiddenItems.isHiddenPath("kuronami_guide:" + path));
        }
        assertFalse(HiddenItems.isHiddenPath("task_screen_aux"));
        assertFalse(HiddenItems.isHiddenPath(null));
    }

    @Test
    void adminNamesAreThePathsWithoutTheCrate() {
        assertEquals(10, HiddenItems.ADMIN_ITEM_NAMES.size());
        assertEquals(HiddenItems.ADMIN_ITEM_NAMES.size(), new HashSet<>(HiddenItems.ADMIN_ITEM_NAMES).size());
        assertTrue(HiddenItems.ALL_PATHS.containsAll(HiddenItems.ADMIN_ITEM_NAMES));
        assertFalse(HiddenItems.ADMIN_ITEM_NAMES.contains("loot_crate"),
                "the crate's table id is a component: it is not handed out by name");
        assertEquals(List.of(), HiddenItems.ADMIN_ITEM_NAMES.stream()
                .filter(name -> !HiddenItems.ALL_PATHS.contains(name)).toList());
    }

    @Test
    void viewerTagListsEveryHiddenItem() throws Exception {
        JsonObject tag = resourceJson("data/c/tags/item/hidden_from_recipe_viewers.json");
        assertFalse(tag.get("replace").getAsBoolean());
        Set<String> values = new HashSet<>();
        for (var value : tag.getAsJsonArray("values")) {
            values.add(value.getAsString());
        }
        Set<String> expected = new HashSet<>();
        for (String path : HiddenItems.ALL_PATHS) {
            expected.add("kuronami_guide:" + path);
        }
        assertEquals(expected, values);
    }

    @Test
    void theBookRecipeAndItsUnlockAdvancementAreGone() {
        assertNull(resource("data/kuronami_guide/recipe/guide_book.json"));
        assertNull(resource("data/kuronami_guide/advancement/recipes/guide_book.json"));
    }

    private static InputStream resource(String path) {
        return HiddenItemsTest.class.getClassLoader().getResourceAsStream(path);
    }

    private static JsonObject resourceJson(String path) throws Exception {
        try (InputStream in = resource(path)) {
            assertNotNull(in, path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
