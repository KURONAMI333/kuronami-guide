package com.kuronami.guide.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public record Lifetime(Long resetAfterSeconds, Integer max) {

    public static Lifetime of(JsonElement e) {
        if (e == null || !e.isJsonObject()) {
            return null;
        }
        JsonObject o = e.getAsJsonObject();
        return new Lifetime(JsonHelp.number(o, "reset_after"), JsonHelp.integer(o, "max"));
    }

    public static Lifetime fromRepeat(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
            return e.getAsBoolean() ? new Lifetime(0L, null) : null;
        }
        if (!e.isJsonObject()) {
            return null;
        }
        JsonObject o = e.getAsJsonObject();
        return new Lifetime(JsonHelp.number(o, "cooldown"), JsonHelp.integer(o, "max"));
    }
}
