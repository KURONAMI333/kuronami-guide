package com.kuronami.guide.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Wave 1 (1.20.1) placeholder for the pinned-quests store seam. The real {@code Pins} reads and writes the
 * player's pin file through the client game directory and lands with the loader port in Wave 2; Wave 1 keeps
 * only its pure list reading, verbatim, which is what the pins tests exercise.
 */
final class Pins {

    private Pins() {
    }

    /** The string entries of one world's pin list; numbers and objects from a hand-edited file are skipped. */
    static java.util.List<String> keysOf(JsonObject all, String world) {
        java.util.List<String> keys = new java.util.ArrayList<>();
        JsonElement list = all.get(world);
        if (list != null && list.isJsonArray()) {
            for (JsonElement e : list.getAsJsonArray()) {
                if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                    keys.add(e.getAsString());
                }
            }
        }
        return keys;
    }
}
