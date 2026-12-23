package com.kuronami.guide.client;

import com.kuronami.guide.Constants;

import java.util.function.Function;

/** Resolves the display name shown for the mod that owns a guide book. */
final class InventoryBookNames {

    private InventoryBookNames() {
    }

    static String modName(String bookId, Function<String, String> lookup) {
        if (bookId == null) {
            return null;
        }
        int colon = bookId.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String namespace = bookId.substring(0, colon);
        if ("minecraft".equals(namespace) || Constants.MOD_ID.equals(namespace)) {
            return null;
        }
        String name = lookup.apply(namespace);
        return name == null || name.isBlank() ? null : name;
    }
}
