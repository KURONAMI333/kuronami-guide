package com.kuronami.guide.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.progress.UnmappedTypes;

import java.util.ArrayList;
import java.util.List;

/**
 * The JSON side of FTB Quests' reward-table chest commands (2026-10-22): which tables are empty, what a table puts in
 * a chest, and the table made from a chest's items. The container and the editor stay in the command; this part runs
 * without the game.
 */
public final class RewardTableEdit {

    /** One item reward as a chest sees it: an id and a count (KQT item rewards carry no components). */
    public record Item(String id, int count) {
    }

    /**
     * One parsed table entry, kept at its original position so a choice keeps the index the client showed.
     * {@code reward} is null when the entry cannot be paid (not an object, no object reward, a non-number weight, or a
     * reward an import kept for a type no mod here registers).
     */
    public record Entry(JsonObject reward, double weight) {
    }

    private RewardTableEdit() {
    }

    /** The entries of a table in order; broken entries stay in place with a null reward. */
    public static List<Entry> entries(JsonObject table) {
        List<Entry> entries = new ArrayList<>();
        JsonElement all = table == null ? null : table.get("entries");
        if (all == null || !all.isJsonArray()) {
            return entries;
        }
        for (JsonElement e : all.getAsJsonArray()) {
            if (e == null || !e.isJsonObject()) {
                entries.add(new Entry(null, 0));
                continue;
            }
            JsonObject o = e.getAsJsonObject();
            JsonElement reward = o.get("reward");
            if (reward == null || !reward.isJsonObject()) {
                entries.add(new Entry(null, 0));
                continue;
            }
            if (UnmappedTypes.rewardSkipped(reward.getAsJsonObject())) {
                // it would pay nothing, so it must not take a roll from the entries that do; the recipe viewers leave
                // it out of the odds for the same reason (2026-11-01)
                entries.add(new Entry(null, 0));
                continue;
            }
            JsonElement weight = o.get("weight");
            if (weight == null) {
                entries.add(new Entry(reward.getAsJsonObject(), 1.0));
            } else if (weight.isJsonPrimitive() && weight.getAsJsonPrimitive().isNumber()) {
                entries.add(new Entry(reward.getAsJsonObject(), weight.getAsDouble()));
            } else {
                entries.add(new Entry(null, 0));
            }
        }
        return entries;
    }

    /** Whether at least one entry has a reward that can be paid; false for a table of only broken entries. */
    public static boolean hasPayable(JsonObject table) {
        for (Entry entry : entries(table)) {
            if (entry.reward() != null) {
                return true;
            }
        }
        return false;
    }

    /** A table is empty when it has no entries at all; an entry with weight 0 still counts, as in FTB Quests. */
    public static boolean isEmpty(JsonObject table) {
        JsonElement entries = table.get("entries");
        return entries == null || !entries.isJsonArray() || entries.getAsJsonArray().isEmpty();
    }

    /** The item rewards of a table, in order. Other reward kinds are left out, as FTB Quests' export does. */
    public static List<Item> items(JsonObject table) {
        List<Item> items = new ArrayList<>();
        JsonElement entries = table.get("entries");
        if (entries == null || !entries.isJsonArray()) {
            return items;
        }
        for (JsonElement e : entries.getAsJsonArray()) {
            if (!e.isJsonObject()) {
                continue;
            }
            JsonElement reward = e.getAsJsonObject().get("reward");
            if (reward == null || !reward.isJsonObject()) {
                continue;
            }
            JsonObject rw = reward.getAsJsonObject();
            if (!"item".equals(str(rw, "type"))) {
                continue;
            }
            JsonElement it = rw.get("item");
            String id = "";
            int count = 1;
            if (it != null && it.isJsonPrimitive() && it.getAsJsonPrimitive().isString()) {
                id = it.getAsString();
            } else if (it != null && it.isJsonObject()) {
                JsonObject o = it.getAsJsonObject();
                id = str(o, "id");
                count = intOf(o, "count", 1);
            }
            if (!id.isEmpty() && count > 0) {
                items.add(new Item(id, count));
            }
        }
        return items;
    }

    /** A table whose entries are the items, each with weight 1.0 and the usual single roll. */
    public static JsonObject table(List<Item> items) {
        JsonObject table = new JsonObject();
        table.addProperty("rolls", 1);
        table.addProperty("empty_weight", 0);
        JsonArray entries = new JsonArray();
        for (Item item : items) {
            JsonObject entry = new JsonObject();
            entry.addProperty("weight", 1.0);
            JsonObject reward = new JsonObject();
            reward.addProperty("type", "item");
            JsonObject stack = new JsonObject();
            stack.addProperty("id", item.id());
            stack.addProperty("count", Math.max(1, item.count()));
            reward.add("item", stack);
            entry.add("reward", reward);
            entries.add(entry);
        }
        table.add("entries", entries);
        table.add("loot_crate", com.google.gson.JsonNull.INSTANCE);
        return table;
    }

    /** The ids of the empty tables in a bundle's {@code reward_tables}. */
    public static List<String> emptyIds(JsonObject tables) {
        List<String> ids = new ArrayList<>();
        for (String id : tables.keySet()) {
            if (tables.get(id).isJsonObject() && isEmpty(tables.getAsJsonObject(id))) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : "";
    }

    private static int intOf(JsonObject o, String key, int fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : fallback;
    }
}
