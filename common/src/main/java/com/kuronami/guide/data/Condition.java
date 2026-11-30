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

    public record Leaf(String type, String item, String value, String mod, Integer min, Integer max, JsonObject raw) {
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
            Condition child = of(not);
            List<Condition> children = new ArrayList<>();
            if (child != null) {
                children.add(child);
            }
            return new Condition(Op.NOT, List.copyOf(children), null, null, o);
        }
        String type = JsonHelp.strOr(o, "type", "");
        String item = null;
        String value = null;
        String mod = null;
        Integer min = null;
        Integer max = null;
        switch (type) {
            case "item_stage" -> {
                item = JsonHelp.str(o, "item");
                min = JsonHelp.integer(o, "min");
                max = JsonHelp.integer(o, "max");
            }
            case "value" -> {
                value = JsonHelp.str(o, "value");
                min = JsonHelp.integer(o, "min");
                max = JsonHelp.integer(o, "max");
            }
            case "mod_loaded" -> mod = JsonHelp.str(o, "mod");
            default -> {
            }
        }
        return new Condition(Op.LEAF, List.of(), null, new Leaf(type, item, value, mod, min, max, o), o);
    }

    private static Condition composite(Op op, JsonArray array, JsonObject o) {
        List<Condition> children = new ArrayList<>();
        for (JsonElement e : array) {
            Condition child = of(e);
            if (child != null) {
                children.add(child);
            }
        }
        return new Condition(op, List.copyOf(children), JsonHelp.integer(o, "min"), null, o);
    }

    public static Condition all(List<Condition> children, Integer threshold) {
        return new Condition(Op.ALL, List.copyOf(children), threshold, null, new JsonObject());
    }

    public static Condition any(List<Condition> children, Integer threshold) {
        return new Condition(Op.ANY, List.copyOf(children), threshold, null, new JsonObject());
    }

    public static Condition itemStage(String item, int min, Integer max) {
        Leaf leaf = new Leaf("item_stage", item, null, null, min, max, new JsonObject());
        return new Condition(Op.LEAF, List.of(), null, leaf, new JsonObject());
    }

    public static Condition value(String value, Integer min, Integer max) {
        Leaf leaf = new Leaf("value", null, value, null, min, max, new JsonObject());
        return new Condition(Op.LEAF, List.of(), null, leaf, new JsonObject());
    }

    public static Condition modLoaded(String mod) {
        Leaf leaf = new Leaf("mod_loaded", null, null, mod, null, null, new JsonObject());
        return new Condition(Op.LEAF, List.of(), null, leaf, new JsonObject());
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
