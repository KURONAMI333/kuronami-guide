package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The inventory shelf's book filter: a book may turn its own button off, an unknown book keeps it. */
class InventoryShelfBooksTest {

    private static ClientModel.BookFeatures features(boolean inventoryButton) {
        return ClientModel.BookFeatures.DEFAULT.overlay(
                com.google.gson.JsonParser.parseString("{\"inventory_button\": " + inventoryButton + "}")
                        .getAsJsonObject());
    }

    private static ClientModel.BookMeta meta(ClientModel.BookFeatures features) {
        return new ClientModel.BookMeta("test:x", "X", null, null, "column", "tree",
                null, null, null, null, null, null, Map.of(), null, null, null,
                BookShell.EMPTY, true, null, true, features);
    }

    @Test
    void shelfBooksKeepOnlyBooksThatWantAButton() {
        var on = new BookIndexLogic.VisibleBook("test:on", "On", List.of());
        var off = new BookIndexLogic.VisibleBook("test:off", "Off", List.of());
        var plain = new BookIndexLogic.VisibleBook("test:plain", "Plain", List.of());
        Map<String, ClientModel.BookMeta> metas = Map.of(
                "test:on", meta(features(true)),
                "test:off", meta(features(false)));
        assertEquals(List.of(on, plain),
                BookIndexLogic.shelfBooks(List.of(on, off, plain), metas::get),
                "a book with no known form keeps its button");
    }

    @Test
    void shelfBooksWithoutAModelAreEmpty() {
        assertTrue(BookIndexLogic.shelfBooks((ClientModel) null, id -> false).isEmpty());
    }

    @Test
    void shelfBooksRespectAlwaysHiddenChapters() {
        var shown = new BookIndexLogic.VisibleBook("test:shown", "Shown", List.of());
        var hidden = new BookIndexLogic.VisibleBook("test:hidden", "Hidden", List.of());
        List<BookIndexLogic.VisibleBook> visible =
                BookIndexLogic.withoutAlwaysHidden(List.of(shown, hidden),
                        BookIndexLogic.VisibleBook::bookId, id -> id.equals("test:hidden"));
        assertEquals(List.of(shown), visible);
        assertEquals(List.of(shown), BookIndexLogic.shelfBooks(visible, id -> null));
    }
}
