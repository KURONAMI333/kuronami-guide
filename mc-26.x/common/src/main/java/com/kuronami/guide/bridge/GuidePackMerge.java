package com.kuronami.guide.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Folds the pack's own {@code groups.json} and {@code settings.json} into the groups and settings
 * {@link GuideBundleMapper} writes from the books.
 * <p>
 * A quest pack declares its chapter groups (FTB Quests' {@code chapter_groups.snbt}) and the group order itself. The
 * mapper only knows the books, so without this merge every imported group was replaced by one group per book and the
 * pack's own order was lost. Pack groups come first, ordered by their {@code order} field when present; a book group
 * whose id the pack already named is not added twice. Settings from the pack keep the values the mapper derived when
 * both name the same key, so an auto-claim feature still decides how a book pays out.
 */
public final class GuidePackMerge {

    private GuidePackMerge() {
    }

    /** Pack groups first, in their declared order, then the mapper's book groups whose id is new. */
    public static JsonArray mergeGroups(JsonArray packGroups, JsonArray bookGroups) {
        JsonArray out = new JsonArray();
        Set<String> seen = new LinkedHashSet<>();
        List<JsonObject> ordered = new ArrayList<>();
        if (packGroups != null) {
            for (JsonElement e : packGroups) {
                if (e != null && e.isJsonObject()) {
                    ordered.add(e.getAsJsonObject());
                }
            }
        }
        // sort is stable, so groups without an order keep the order the pack file lists them in
        ordered.sort((a, b) -> Integer.compare(orderOf(a), orderOf(b)));
        int nextOrder = 0;
        for (JsonObject group : ordered) {
            String id = idOf(group);
            if (id != null && !seen.add(id)) {
                continue;
            }
            // Re-index every group sequentially after sorting so groups from multiple namespaces with the same
            // declared order (or mixed ordered/unordered groups) never collide or interleave in ClientModel.
            JsonObject copy = group.deepCopy();
            copy.addProperty("order", nextOrder++);
            out.add(copy);
        }
        if (bookGroups != null) {
            for (JsonElement e : bookGroups) {
                if (e == null || !e.isJsonObject()) {
                    continue;
                }
                JsonObject group = e.getAsJsonObject();
                String id = idOf(group);
                if (id != null && !seen.add(id)) {
                    continue;
                }
                JsonObject copy = group.deepCopy();
                copy.addProperty("order", nextOrder++);
                out.add(copy);
            }
        }
        return out;
    }

    /** The mapper's settings with every pack key the mapper did not write, so neither side loses a value. */
    public static JsonObject mergeSettings(JsonObject packSettings, JsonObject bookSettings) {
        JsonObject out = bookSettings == null ? new JsonObject() : bookSettings.deepCopy();
        if (packSettings != null) {
            for (var e : packSettings.entrySet()) {
                if (!out.has(e.getKey())) {
                    out.add(e.getKey(), e.getValue() == null ? null : e.getValue().deepCopy());
                }
            }
        }
        return out;
    }

    private static String idOf(JsonObject group) {
        JsonElement id = group.get("id");
        return id != null && id.isJsonPrimitive() && id.getAsJsonPrimitive().isString() ? id.getAsString() : null;
    }

    private static int orderOf(JsonObject group) {
        JsonElement order = group.get("order");
        return order != null && order.isJsonPrimitive() && order.getAsJsonPrimitive().isNumber()
                ? order.getAsInt() : Integer.MAX_VALUE;
    }
}
