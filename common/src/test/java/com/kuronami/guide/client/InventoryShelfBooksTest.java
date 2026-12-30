package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The inventory shelf's book filter: a book whose form turns {@code inventory_button} off gets no button. */
class InventoryShelfBooksTest {

    private static final BookIndexLogic.VisibleBook A = new BookIndexLogic.VisibleBook("mod_a:guide", "A", List.of());
    private static final BookIndexLogic.VisibleBook B = new BookIndexLogic.VisibleBook("mod_b:guide", "B", List.of());
    private static final BookIndexLogic.VisibleBook C = new BookIndexLogic.VisibleBook("mod_c:guide", "C", List.of());

    @Test
    void booksThatTurnTheButtonOffAreLeftOut() {
        List<BookIndexLogic.VisibleBook> all = List.of(A, B, C);
        assertEquals(List.of(A, C), BookIndexLogic.shelfBooks(all, id -> meta(id,
                id.equals("mod_b:guide") ? "{\"inventory_button\": false}" : "{\"inventory_button\": true}")));
        // a book with no form written stays: the default is true
        assertEquals(all, BookIndexLogic.shelfBooks(all, id -> null));
        // every book off: an empty shelf, never a generic fallback
        assertEquals(List.of(), BookIndexLogic.shelfBooks(all,
                id -> meta(id, "{\"inventory_button\": false}")));
    }

    @Test
    void thePresetValuesReachTheShelf() {
        assertEquals(List.of(), BookIndexLogic.shelfBooks(List.of(A), id -> meta(id, "{\"preset\": \"minimal\"}")));
        assertEquals(List.of(A), BookIndexLogic.shelfBooks(List.of(A), id -> meta(id, "{\"preset\": \"guidebook\"}")));
        assertEquals(List.of(A), BookIndexLogic.shelfBooks(List.of(A), id -> meta(id, "{\"preset\": \"quest_tree\"}")));
    }

    private static ClientModel.BookMeta meta(String id, String featuresJson) {
        JsonObject features = JsonParser.parseString(featuresJson).getAsJsonObject();
        ClientModel.BookFeatures switches = ClientModel.BookFeatures.of(features);
        return new ClientModel.BookMeta(id, id, null, null, switches.pageLayout(), switches.indexLayout(),
                null, null, null, null, null, null, Map.of(), null, null, null,
                BookShell.EMPTY, true, null, true, switches);
    }
}
