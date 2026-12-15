package com.kuronami.guide.client;

import com.google.gson.JsonObject;

/**
 * Whether a book's quests may appear in the automatic HUD rows. A book that turns its HUD off
 * ({@code features.hud: false}) only shows pinned quests; a missing book or flag means shown. Pure Java.
 */
final class HudGate {

    private HudGate() {
    }

    /** The {@code features.hud} flag of a book (a top-level {@code hud} counts too): shown by default. */
    static boolean hudFlag(JsonObject features, JsonObject book) {
        for (JsonObject source : new JsonObject[]{features, book}) {
            if (source == null || !source.has("hud") || !source.get("hud").isJsonPrimitive()
                    || !source.get("hud").getAsJsonPrimitive().isBoolean()) {
                continue;
            }
            return source.get("hud").getAsBoolean();
        }
        return true;
    }

    /** Whether a node whose book is {@code bookId} with HUD flag {@code hud} may show in the automatic rows. */
    static boolean enabled(String bookId, Boolean hud) {
        return bookId == null || hud == null || hud;
    }
}
