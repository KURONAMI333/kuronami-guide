package com.kuronami.guide.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public record Lifetime(Long resetAfterSeconds, Integer max, String reset) {

    public static Lifetime of(JsonElement e) {
        if (e == null || !e.isJsonObject()) {
            return null;
        }
        JsonObject o = e.getAsJsonObject();
        return new Lifetime(JsonHelp.number(o, "reset_after"), JsonHelp.integer(o, "max"), reset(o));
    }

    public static Lifetime fromRepeat(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
            return e.getAsBoolean() ? new Lifetime(0L, null, null) : null;
        }
        if (!e.isJsonObject()) {
            return null;
        }
        JsonObject o = e.getAsJsonObject();
        return new Lifetime(JsonHelp.number(o, "cooldown"), JsonHelp.integer(o, "max"), reset(o));
    }

    /** A scheduled round ends at the calendar boundary instead of after {@code reset_after} seconds. */
    public boolean scheduled() {
        return reset != null;
    }

    private static String reset(JsonObject o) {
        String value = JsonHelp.str(o, "reset");
        return "daily".equals(value) || "weekly".equals(value) ? value : null;
    }
}
