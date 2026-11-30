package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.questtree.points.Expression;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The v1 skill-point settings a named value can carry (DATA_SPEC "本" values). A shape that cannot be read falls back
 * to the same default v1 uses, so a pack's formula never stops the server (2026-10-20 review).
 */
public record PointsDecl(JsonElement perLevel, int levelLimit, int spentLimit, JsonArray sources,
                         Exchange exchange, int respecCost, boolean stopWhenMaxed, boolean resetOnDeath,
                         boolean unlockedByDefault, String pool, JsonObject raw) {

    /** The parsed {@code exchange} block; {@code costAt} reads the curve at the purchases already made. */
    public record Exchange(int cost, int limit, JsonElement curve) {
        public int costAt(int level) {
            if (curve == null || !curve.isJsonObject()) {
                return cost;
            }
            JsonObject c = curve.getAsJsonObject();
            String type = str(c, "type");
            // a pack may write the curve without its data block (or with a non-object one): use the fixed cost
            JsonElement data = c.get("data");
            if (data == null || !data.isJsonObject()) {
                return cost;
            }
            JsonObject d = data.getAsJsonObject();
            if ("values".equals(type) && d.has("values") && d.get("values").isJsonArray()) {
                JsonArray values = d.getAsJsonArray("values");
                if (values.isEmpty()) {
                    return cost;
                }
                JsonElement v = values.get(Math.max(0, Math.min(level, values.size() - 1)));
                return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()
                        ? Math.max(0, v.getAsInt()) : cost;
            }
            if ("expression".equals(type) && d.has("expression") && d.get("expression").isJsonPrimitive()) {
                String expr = d.get("expression").getAsString();
                // a pack's formula is data, not code: a huge or deeply nested one is unusable, not worth crashing on
                if (Expression.tooComplex(expr)) {
                    return cost;
                }
                try {
                    Expression e = EXCHANGE_CURVES.computeIfAbsent(expr, Expression::parse);
                    double value = e.eval(Map.of("level", (double) level));
                    return Double.isFinite(value) ? Math.max(0, (int) Math.round(value)) : cost;
                } catch (RuntimeException | StackOverflowError ex) {
                    return cost;
                }
            }
            return cost;
        }
    }

    private static final Map<String, Expression> CURVES = new ConcurrentHashMap<>();
    private static final Map<String, Expression> EXCHANGE_CURVES = new ConcurrentHashMap<>();

    /** A datapack reload can change a formula under the same text, so parsed curves never outlive the reader. */
    public static void clearCurves() {
        CURVES.clear();
        EXCHANGE_CURVES.clear();
    }

    /** Whether an object declares any v1 point setting; {@code start}/{@code max}/{@code owner} are plain values. */
    public static boolean declares(JsonObject json) {
        if (json == null) {
            return false;
        }
        for (String k : new String[]{"per_level", "level_limit", "spent_limit", "sources", "exchange",
                "respec", "stop_when_maxed", "reset_on_death", "unlocked_by_default", "pool"}) {
            if (json.has(k)) {
                return true;
            }
        }
        return false;
    }

    /** Null when the value is a plain number rather than a point pool. */
    public static PointsDecl of(JsonObject json) {
        return declares(json) ? parse(json) : null;
    }

    /** The v1 chapter {@code points} block always makes a point value, even when it only writes {@code start}. */
    public static PointsDecl ofPoints(JsonObject json) {
        return parse(json);
    }

    private static PointsDecl parse(JsonObject json) {
        JsonObject o = json == null ? new JsonObject() : json;
        int levelLimit = intOr(o, "level_limit", Integer.MAX_VALUE);
        int spentLimit = intOr(o, "spent_limit", Integer.MAX_VALUE);
        JsonArray sources = o.has("sources") && o.get("sources").isJsonArray() ? o.getAsJsonArray("sources") : new JsonArray();
        String pool = str(o, "pool");
        return new PointsDecl(o.get("per_level"), levelLimit, spentLimit, sources,
                exchangeOf(o), respecCost(o), bool(o, "stop_when_maxed", false),
                bool(o, "reset_on_death", false), bool(o, "unlocked_by_default", true),
                pool == null || pool.isBlank() ? null : pool, o);
    }

    private static Exchange exchangeOf(JsonObject o) {
        JsonObject e = obj(o, "exchange");
        if (e == null) {
            return new Exchange(0, Integer.MAX_VALUE, null);
        }
        JsonElement curve = e.get("cost_per_level");
        int cost = intOr(e, "xp_levels", 0);
        if (cost > 0) {
            cost = Math.max(1, cost);
        }
        int limit = intOr(e, "level_limit", Integer.MAX_VALUE);
        Exchange exchange = new Exchange(cost, limit, curve);
        if (cost <= 0 && curve != null) {
            cost = exchange.costAt(0);
            exchange = new Exchange(cost, limit, curve);
        }
        return exchange;
    }

    private static int respecCost(JsonObject o) {
        JsonObject respec = obj(o, "respec");
        return respec == null ? 0 : Math.max(0, intOr(respec, "cost", 0));
    }

    /**
     * Experience needed to go from {@code level} to the next one (Pufferfish: expression of "level", or a values list
     * read at {@code min(level, size - 1)}). Each requirement is a whole number rounded the way Pufferfish's Skills
     * rounds it, so a level converted from Pufferfish's total and the level-ups that follow agree (2026-10-20). A
     * requirement is never below 1; a broken or too-deep formula falls back to 100 the same way the exchange curve does.
     */
    public double experienceForLevel(int level) {
        JsonElement per = perLevel;
        if (per == null) {
            return 100;
        }
        if (per.isJsonPrimitive() && per.getAsJsonPrimitive().isNumber()) {
            return Math.max(1, Math.round(per.getAsDouble()));
        }
        JsonObject data = null;
        if (per.isJsonObject()) {
            data = obj(per.getAsJsonObject(), "data");
        }
        if (data != null && data.has("values") && data.get("values").isJsonArray()) {
            JsonArray values = data.getAsJsonArray("values");
            if (values.isEmpty()) {
                return 100;
            }
            long need = 100;
            for (int i = 0; i <= Math.max(0, Math.min(level, values.size() - 1)); i++) {
                JsonElement v = values.get(i);
                if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
                    need = v.getAsLong();
                }
            }
            return Math.max(1, need);
        }
        String expr = null;
        if (per.isJsonPrimitive()) {
            expr = per.getAsString();
        } else if (data != null) {
            JsonElement e = data.get("expression");
            if (e != null && e.isJsonPrimitive()) {
                expr = e.getAsString();
            }
        }
        if (expr == null || Expression.tooComplex(expr)) {
            return 100;
        }
        try {
            Expression e = CURVES.computeIfAbsent(expr, Expression::parse);
            double value = e.eval(Map.of("level", (double) level));
            return Double.isFinite(value) ? Math.max(1, Math.round(value)) : 100;
        } catch (RuntimeException | StackOverflowError ex) {
            return 100;
        }
    }

    private static JsonObject obj(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static int intOr(JsonObject o, String key, int fallback) {
        Long n = JsonHelp.number(o, key);
        if (n == null || n < Integer.MIN_VALUE || n > Integer.MAX_VALUE) {
            return fallback;
        }
        return n.intValue();
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        Boolean b = JsonHelp.bool(o, key);
        return b == null ? fallback : b;
    }
}
