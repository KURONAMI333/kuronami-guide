package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

public record Condition(Op op, List<Condition> children, Integer threshold, Leaf leaf, JsonObject raw) {

    public enum Op {
        ALL, ANY, NOT, LEAF
    }

    /** One leaf condition. {@code min}/{@code max} are the bounds every kind may carry: a number outside them or a
     *  bound that cannot be read (written as a string, a boolean, or a number too large for a double) makes the
     *  whole condition invalid, so a broken bound can never quietly open a gate. */
    public record Leaf(String type, String item, String value, String mod, Double min, Double max, JsonObject raw) {
    }

    public static Condition of(JsonElement e) {
        if (e == null || !e.isJsonObject()) {
            return null;
        }
        JsonObject o = e.getAsJsonObject();
        JsonArray all = JsonHelp.arr(o, "all");
        if (all != null) {
            return composite(Op.ALL, all, o);
        }
        JsonArray any = JsonHelp.arr(o, "any");
        if (any != null) {
            return composite(Op.ANY, any, o);
        }
        JsonElement not = o.get("not");
        if (not != null && not.isJsonObject()) {
            return new Condition(Op.NOT, List.of(of(not)), null, null, o);
        }
        String type = JsonHelp.strOr(o, "type", "");
        String item = null;
        String value = null;
        String mod = null;
        switch (type) {
            case "item_stage" -> item = JsonHelp.str(o, "item");
            case "value", "spent_value" -> value = JsonHelp.str(o, "value");
            case "mod_loaded" -> mod = JsonHelp.str(o, "mod");
            case "advancement" -> value = JsonHelp.str(o, "advancement");
            default -> {
            }
        }
        // every leaf keeps its bounds, whatever its kind: a bound that cannot be read as a finite number
        // invalidates the whole condition instead of silently dropping the bound (STAGE4_API_DESIGN section 2)
        Double min = bound(o, "min");
        Double max = bound(o, "max");
        if ((o.has("min") && min == null) || (o.has("max") && max == null)) {
            return invalid(o);
        }
        return new Condition(Op.LEAF, List.of(), null, new Leaf(type, item, value, mod, min, max, o), o);
    }


    /** The bound written under {@code key}: its number, or null when it is absent or cannot be read as one. */
    private static Double bound(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        double v;
        try {
            v = e.getAsJsonPrimitive().getAsDouble();
        } catch (NumberFormatException ex) {
            return null;
        }
        return Double.isFinite(v) ? v : null;
    }

    private static Condition composite(Op op, JsonArray array, JsonObject o) {
        List<Condition> children = new ArrayList<>();
        for (JsonElement e : array) {
            // a broken child is kept as an unsatisfiable leaf, not dropped: dropping it opens the gate
            children.add(childOf(e));
        }
        return new Condition(op, List.copyOf(children), JsonHelp.integer(o, "min"), null, o);
    }

    private static Condition childOf(JsonElement e) {
        Condition child = of(e);
        if (child != null) {
            return child;
        }
        return invalid(e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject());
    }

    /** A leaf that can never be met, kept in place so a gate cannot quietly open (2026-11-30 review). */
    public static Condition invalid(JsonObject raw) {
        JsonObject marked = raw == null ? new JsonObject() : raw.deepCopy();
        marked.addProperty("_invalid", true);
        Leaf leaf = new Leaf("invalid", null, null, null, null, null, marked);
        return new Condition(Op.LEAF, List.of(), null, leaf, marked);
    }

    /**
     * The one resolution of a relative {@code item_stage} item reference: a fully qualified ref stands, a
     * {@code chapter/item} ref takes the chapter's namespace, a bare {@code item} ref takes the chapter itself. The
     * validator and the reader both resolve through here, so a ref the validator accepts is the ref the runtime
     * looks up.
     */
    public static String resolveItemRef(String ref, String namespace, String chapterId) {
        if (ref == null || ref.contains(":")) {
            return ref;
        }
        return ref.contains("/") ? namespace + ":" + ref : chapterId + "/" + ref;
    }

    /** This tree with every {@code item_stage} ref resolved against the given chapter; other leaves untouched. */
    public static Condition withItemRefsResolved(Condition c, String namespace, String chapterId) {
        if (c == null) {
            return null;
        }
        if (c.op() == Op.LEAF) {
            Leaf leaf = c.leaf();
            if (leaf == null || !"item_stage".equals(leaf.type())) {
                return c;
            }
            Leaf resolved = new Leaf(leaf.type(), resolveItemRef(leaf.item(), namespace, chapterId),
                    leaf.value(), leaf.mod(), leaf.min(), leaf.max(), leaf.raw());
            return new Condition(Op.LEAF, List.of(), null, resolved, c.raw());
        }
        List<Condition> children = new ArrayList<>();
        for (Condition child : c.children()) {
            children.add(withItemRefsResolved(child, namespace, chapterId));
        }
        return new Condition(c.op(), List.copyOf(children), c.threshold(), null, c.raw());
    }

    public static boolean isInvalid(Condition c) {
        return c != null && c.op() == Op.LEAF && c.leaf() != null
                && "invalid".equals(c.leaf().type());
    }

    /** The v1 {@code requires.points} gate is an OPEN tile whose take button still refuses the points. */
    public static Condition reachable(Condition c) {
        if (c == null || c.op() != Op.LEAF || c.leaf() == null) {
            return c;
        }
        Leaf old = c.leaf();
        JsonObject raw = old.raw() == null ? new JsonObject() : old.raw().deepCopy();
        raw.addProperty("_reachable_points", true);
        Leaf marked = new Leaf(old.type(), old.item(), old.value(), old.mod(), old.min(), old.max(), raw);
        return new Condition(Op.LEAF, List.of(), null, marked, raw);
    }

    public static boolean isReachablePoints(Condition c) {
        return c != null && c.op() == Op.LEAF && c.leaf() != null && c.leaf().raw() != null
                && c.leaf().raw().has("_reachable_points");
    }

    /** A v1 {@code requires.spent_points} gate reads the points already spent in the chapter. */
    public static Condition spent(String value, Double min, Double max) {
        Leaf leaf = new Leaf("spent_value", null, value, null, min, max, new JsonObject());
        return new Condition(Op.LEAF, List.of(), null, leaf, leaf.raw());
    }

    public static Condition all(List<Condition> children, Integer threshold) {
        return new Condition(Op.ALL, List.copyOf(children), threshold, null, new JsonObject());
    }

    public static Condition any(List<Condition> children, Integer threshold) {
        return new Condition(Op.ANY, List.copyOf(children), threshold, null, new JsonObject());
    }

    public static Condition itemStage(String item, double min, Double max) {
        Leaf leaf = new Leaf("item_stage", item, null, null, min, max, new JsonObject());
        return new Condition(Op.LEAF, List.of(), null, leaf, new JsonObject());
    }

    public static Condition value(String value, Double min, Double max) {
        Leaf leaf = new Leaf("value", null, value, null, min, max, new JsonObject());
        return new Condition(Op.LEAF, List.of(), null, leaf, new JsonObject());
    }

    public static Condition modLoaded(String mod) {
        Leaf leaf = new Leaf("mod_loaded", null, null, mod, null, null, new JsonObject());
        return new Condition(Op.LEAF, List.of(), null, leaf, new JsonObject());
    }

    /** An advancement gate ({@code {"type": "advancement", "advancement": "ns:path"}}): the id rides in
     *  {@code value}; only the server answers it, through the built-in advancement condition. */
    public static Condition advancement(String advancement) {
        JsonObject raw = new JsonObject();
        raw.addProperty("type", "advancement");
        raw.addProperty("advancement", advancement);
        Leaf leaf = new Leaf("advancement", null, advancement, null, null, null, raw);
        return new Condition(Op.LEAF, List.of(), null, leaf, raw);
    }

    public List<Condition> flatten() {
        List<Condition> out = new ArrayList<>();
        collect(out);
        return List.copyOf(out);
    }

    private void collect(List<Condition> out) {
        out.add(this);
        for (Condition child : children) {
            child.collect(out);
        }
    }
}
