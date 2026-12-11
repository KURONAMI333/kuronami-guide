package com.kuronami.guide.data;

import com.google.gson.JsonElement;

public record Amount(long min, long max, boolean ranged) {

    public static Amount of(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return new Amount(0, 0, false);
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
            long v = e.getAsLong();
            return new Amount(v, v, false);
        }
        if (e.isJsonObject()) {
            com.google.gson.JsonObject o = e.getAsJsonObject();
            Long min = JsonHelp.number(o, "min");
            Long max = JsonHelp.number(o, "max");
            return new Amount(min == null ? 0 : min, max == null ? Long.MAX_VALUE : max, true);
        }
        return new Amount(0, 0, false);
    }
}
