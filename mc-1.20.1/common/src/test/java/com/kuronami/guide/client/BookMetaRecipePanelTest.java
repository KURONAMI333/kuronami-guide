package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The recipe panel keys reach {@link ClientModel.BookMeta}: the bundle's book settings are the one source, and a book
 * that writes none leaves all three null so the palette applies. Runs here because {@code ClientModel} needs the
 * Minecraft classes the common test runtime does not load.
 */
class BookMetaRecipePanelTest {

    @Test
    void aBookMetaCarriesTheRecipePanelKeys() {
        JsonObject set = JsonParser.parseString("""
                {"recipe_panel": "native", "recipe_panel_edge": "#12345678",
                 "recipe_panel_texture": "mypack:gui/panel"}
                """).getAsJsonObject();
        ClientModel.BookMeta meta = ClientModel.bookMeta("test:main", set, "T");
        assertEquals("native", meta.recipePanel());
        assertEquals("#12345678", meta.recipePanelEdge());
        assertEquals("mypack:gui/panel", meta.recipePanelTexture());

        ClientModel.BookMeta bare = ClientModel.bookMeta("test:main", new JsonObject(), "T");
        assertNull(bare.recipePanel());
        assertNull(bare.recipePanelEdge());
        assertNull(bare.recipePanelTexture());
    }
}
