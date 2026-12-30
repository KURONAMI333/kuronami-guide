package com.kuronami.guide.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The inventory shelf's book filter: a book may keep its library card but lose its shelf icon. */
class InventoryShelfBooksTest {

    @Test
    void shelfKeepsOnlyBooksWhoseInventoryButtonIsOn() {
        BookIndexLogic.VisibleBook a = new BookIndexLogic.VisibleBook("mod_a:guide", "A", List.of());
        BookIndexLogic.VisibleBook b = new BookIndexLogic.VisibleBook("mod_b:guide", "B", List.of());
        BookIndexLogic.VisibleBook c = new BookIndexLogic.VisibleBook("mod_c:guide", "C", List.of());
        List<BookIndexLogic.VisibleBook> all = List.of(a, b, c);

        assertEquals(all, BookIndexLogic.shelfBooks(all, id -> meta(id, true)));
        assertEquals(List.of(a, c),
                BookIndexLogic.shelfBooks(all, id -> meta(id, !id.equals("mod_b:guide"))));
        // a book with no form written keeps its shelf icon: the default is true
        assertEquals(all, BookIndexLogic.shelfBooks(all, id -> null));
        // every book off: an empty shelf, and the caller must not fall back to the generic button
        assertEquals(List.of(), BookIndexLogic.shelfBooks(all, id -> meta(id, false)));
    }

    private static ClientModel.BookMeta meta(String id, boolean inventoryButton) {
        ClientModel.BookFeatures features = ClientModel.BookFeatures.of(
                JsonParser.parseString("{\"inventory_button\": " + inventoryButton + "}").getAsJsonObject());
        return new ClientModel.BookMeta(id, id, null, null, features.pageLayout(), features.indexLayout(),
                null, null, null, null, null, null, Map.of(), null, null, null, BookShell.EMPTY,
                true, null, true, features);
    }
}
