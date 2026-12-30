package com.kuronami.guide.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The hidden utility items: the path list, the admin names and the data files that hide them. */
class HiddenItemsTest {

    private static final Path RESOURCES = Path.of("src/main/resources");

    @Test
    void allPathsNameTheElevenItemsOnce() {
        assertEquals(11, HiddenItems.ALL_PATHS.size());
        assertEquals(11, new LinkedHashSet<>(HiddenItems.ALL_PATHS).size(), "no path is listed twice");
        assertTrue(HiddenItems.isHiddenPath("guide_book"));
        assertTrue(HiddenItems.isHiddenPath("quest_barrier"));
        assertTrue(HiddenItems.isHiddenPath("loot_crate"));
        assertFalse(HiddenItems.isHiddenPath("guide_book_alt"));
        assertFalse(HiddenItems.isHiddenPath(null));
    }

    @Test
    void adminNamesAreTheTenGiveableItems() {
        assertEquals(10, HiddenItems.ADMIN_ITEM_NAMES.size());
        assertEquals(10, new LinkedHashSet<>(HiddenItems.ADMIN_ITEM_NAMES).size(), "no name is listed twice");
        assertTrue(HiddenItems.ALL_PATHS.containsAll(HiddenItems.ADMIN_ITEM_NAMES));
        assertFalse(HiddenItems.ADMIN_ITEM_NAMES.contains("loot_crate"),
                "the loot crate needs a table's data, so it is not handed out by name");
    }

    @Test
    void recipeViewerTagHidesEveryPath() throws IOException {
        Path file = RESOURCES.resolve("data/c/tags/items/hidden_from_recipe_viewers.json");
        assertTrue(Files.isRegularFile(file), "the recipe viewer tag exists");
        JsonObject tag = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        assertFalse(tag.get("replace").getAsBoolean(), "replace must stay false so other mods keep their entries");
        JsonArray values = tag.getAsJsonArray("values");
        List<String> ids = new ArrayList<>();
        values.forEach(value -> ids.add(value.getAsString()));
        assertEquals(HiddenItems.ALL_PATHS.stream().map(path -> "kuronami_guide:" + path).toList(), ids);
    }

    @Test
    void genericBookRecipeAndAdvancementAreGone() {
        assertFalse(Files.exists(RESOURCES.resolve("data/kuronami_guide/recipes/guide_book.json")));
        assertFalse(Files.exists(RESOURCES.resolve("data/kuronami_guide/advancements/recipes/guide_book.json")));
    }
}
