package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

final class JsonHelp {

    private JsonHelp() {
    }

    static JsonObject obj(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : null;
    }

    static JsonArray arr(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : null;
    }

    static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    static String strOr(JsonObject o, String key, String fallback) {
        String s = str(o, key);
        return s == null ? fallback : s;
    }

    static Boolean bool(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : null;
    }

    static boolean boolOr(JsonObject o, String key, boolean fallback) {
        Boolean b = bool(o, key);
        return b == null ? fallback : b;
    }

    static Long number(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        if (e == null || !e.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (!p.isNumber()) {
            return null;
        }
        return p.getAsLong();
    }

    static Integer integer(JsonObject o, String key) {
        Long n = number(o, key);
        if (n == null || n < Integer.MIN_VALUE || n > Integer.MAX_VALUE) {
            return null;
        }
        return n.intValue();
    }

    static boolean exists(JsonObject o, String key) {
        return o != null && o.has(key) && !o.get(key).isJsonNull();
    }
}
