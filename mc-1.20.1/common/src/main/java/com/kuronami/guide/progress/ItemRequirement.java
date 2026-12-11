package com.kuronami.guide.progress;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import com.kuronami.guide.platform.ResourceIds;

/**
 * What one item task accepts: an item id, an item tag, an FTB Filter System smart filter, plus the optional component
 * check from FTB Quests' {@code match_components}. The importer wrote that field since the first port but nothing read
 * it, so a hand-in of the right item with the wrong NBT still counted (2026-10-20).
 * <p>
 * FTB Quests' three modes are kept as they are: {@code none} ignores components, {@code fuzzy} requires every component
 * written in the task to be present and equal, and {@code strict} requires the stack's whole component map to be equal
 * (it also ignores the count, as {@link ItemStack#isSameItemSameTags} does).
 */
public final class ItemRequirement {

    public enum Match {
        NONE, FUZZY, STRICT;

        static Match of(JsonObject task) {
            JsonElement v = task.get("match_components");
            if (v == null || !v.isJsonPrimitive()) {
                // 1.20.1 and older wrote two booleans instead of the enum
                v = task.get("match_nbt");
            }
            if (v == null || !v.isJsonPrimitive()) {
                return NONE;
            }
            JsonPrimitive p = v.getAsJsonPrimitive();
            if (p.isBoolean()) {
                if (!p.getAsBoolean()) {
                    return NONE;
                }
                return task.has("weak_nbt_match") && task.get("weak_nbt_match").getAsBoolean() ? FUZZY : STRICT;
            }
            return switch (p.getAsString().toLowerCase(Locale.ROOT)) {
                case "fuzzy" -> FUZZY;
                case "strict" -> STRICT;
                default -> NONE;
            };
        }
    }

    private final String spec;
    private final Match match;
    private final JsonObject components;
    private final JsonObject itemJson;

    private ItemRequirement(String spec, Match match, JsonObject components, JsonObject itemJson) {
        this.spec = spec;
        this.match = match;
        this.components = components;
        this.itemJson = itemJson;
    }

    /** The requirement of an item task. */
    public static ItemRequirement of(JsonObject task) {
        JsonElement it = task.get("item");
        if (it == null || it.isJsonNull()) {
            return new ItemRequirement("", Match.NONE, null, null);
        }
        if (it.isJsonPrimitive()) {
            return new ItemRequirement(it.getAsString(), Match.NONE, null, null);
        }
        if (!it.isJsonObject()) {
            return new ItemRequirement("", Match.NONE, null, null);
        }
        return ofItem(it.getAsJsonObject(), Match.of(task));
    }

    /** The requirement of an item JSON the viewer already holds (a task or a reward). */
    private static ItemRequirement ofItem(JsonObject o, Match match) {
        String filter = ItemFilter.filterExpression(o);
        String spec = filter != null ? "~" + filter
                : o.has("tag") ? "#" + o.get("tag").getAsString()
                : o.has("id") ? o.get("id").getAsString() : "";
        JsonObject comps = o.has("components") && o.get("components").isJsonObject()
                ? o.getAsJsonObject("components") : null;
        return new ItemRequirement(spec, match, comps, o);
    }

    /**
     * Whether a stack satisfies an item JSON with the given component mode ({@code NONE}, {@code FUZZY} or
     * {@code STRICT}), for the viewer's live lookup. Unreadable JSON or an unknown mode matches nothing.
     */
    public static boolean matches(ItemStack stack, JsonObject itemJson, String matchMode,
                                  HolderLookup.Provider registries) {
        if (itemJson == null) {
            return false;
        }
        Match match;
        try {
            match = matchMode == null || matchMode.isEmpty() ? Match.NONE : Match.valueOf(matchMode);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return ofItem(itemJson, match).matches(stack, registries);
    }

    /** The item JSON (components included) this requirement was read from, or empty for a plain id. */
    public String itemJson() {
        return itemJson == null ? "" : itemJson.toString();
    }

    /** The component mode as a stable name ({@code NONE}, {@code FUZZY}, {@code STRICT}). */
    public String matchMode() {
        return match.name();
    }

    /** The matcher as it was before components were considered (an id, {@code #tag}, or {@code ~filter}). */
    public String spec() {
        return spec;
    }

    public Match match() {
        return match;
    }

    /** A stable key for caches: two tasks with different components must not share a counted amount. */
    public String key() {
        if (components == null || components.entrySet().isEmpty() || match == Match.NONE) {
            return spec;
        }
        return spec + "|" + match.name() + "|" + components;
    }

    public boolean matches(ItemStack stack, HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty() || spec.isEmpty()) {
            return false;
        }
        if (!baseMatches(stack, registries)) {
            return false;
        }
        // FTB Filter System owns the matching of its filter item; its components are the expression, not a requirement
        if (spec.startsWith("~") || match == Match.NONE) {
            return true;
        }
        // A task with no components still means "the vanilla item", defaults included: strict and fuzzy both compare
        // the expected stack's components, so skipping that check let a damaged or renamed item through (2026-10-20).
        ItemStack expected = expectedStack(registries);
        if (expected.isEmpty()) {
            // a tag or an unreadable item has no stack to build; treat it as "no components"
            return stack.getTag() == null;
        }
        if (match == Match.STRICT) {
            return ItemStack.isSameItemSameTags(expected, stack);
        }
        CompoundTag wanted = expected.getTag();
        if (wanted == null) {
            return true;
        }
        CompoundTag actual = stack.getTag();
        if (actual == null) {
            return false;
        }
        for (String key : wanted.getAllKeys()) {
            Tag want = wanted.get(key);
            Tag have = actual.get(key);
            if (have == null || !NbtUtils.compareNbt(want, have, true)) {
                return false;
            }
        }
        return true;
    }

    private boolean baseMatches(ItemStack stack, HolderLookup.Provider registries) {
        if (spec.startsWith("~")) {
            return ItemFilter.parse(spec.substring(1)).test(stack, registries);
        }
        if (spec.startsWith("#")) {
            ResourceLocation id = ResourceIds.tryParse(spec.substring(1));
            return id != null && stack.is(TagKey.create(Registries.ITEM, id));
        }
        ResourceLocation id = ResourceIds.tryParse(spec);
        if (id == null) {
            return false;
        }
        Item item = BuiltInRegistries.ITEM.get(id);
        return item != net.minecraft.world.item.Items.AIR && stack.is(item);
    }

    /**
     * The task's item with its components, built as an NBT tag (1.20.1 has no item codec): the {@code id}, an
     * optional {@code tag} (a JSON object, or an SNBT string) and the {@code components} mapped to tag keys by
     * {@link #componentTagToNbt}. Empty when the pack named no readable item; such a task then only passes if it
     * asks for no components.
     */
    private ItemStack expectedStack(HolderLookup.Provider registries) {
        if (itemJson == null || !itemJson.has("id")) {
            return ItemStack.EMPTY;
        }
        try {
            ResourceLocation id = ResourceIds.tryParse(itemJson.get("id").getAsString());
            Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                return ItemStack.EMPTY;
            }
            ItemStack expected = new ItemStack(item);
            CompoundTag tag = new CompoundTag();
            if (itemJson.has("tag")) {
                JsonElement raw = itemJson.get("tag");
                if (raw.isJsonObject()) {
                    Tag converted = JsonTags.toTag(raw);
                    if (converted instanceof CompoundTag compound) {
                        for (String key : compound.getAllKeys()) {
                            tag.put(key, compound.get(key));
                        }
                    }
                } else if (raw.isJsonPrimitive() && raw.getAsJsonPrimitive().isString()) {
                    Tag parsed = null;
                    try {
                        parsed = TagParser.parseTag(raw.getAsString());
                    } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ignored) {
                        parsed = null;
                    }
                    if (parsed instanceof CompoundTag compound) {
                        for (String key : compound.getAllKeys()) {
                            tag.put(key, compound.get(key));
                        }
                    }
                }
            }
            if (components != null) {
                CompoundTag fromComponents = new CompoundTag();
                for (java.util.Map.Entry<String, JsonElement> e : components.entrySet()) {
                    fromComponents.put(e.getKey(), JsonTags.toTag(e.getValue()));
                }
                CompoundTag mapped = componentTagToNbt(fromComponents);
                for (String key : mapped.getAllKeys()) {
                    tag.put(key, mapped.get(key));
                }
            }
            if (!tag.isEmpty()) {
                expected.setTag(tag);
            }
            return expected;
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * Maps component ids ({@code minecraft:custom_name}, {@code minecraft:damage}, ...) to the tag keys a 1.20.1
     * stack carries them under; plain NBT keys pass through, and an unknown component keeps its id as the key so
     * it simply never matches a real stack. Shared with {@code ItemFilter}'s component check.
     */
    static CompoundTag componentTagToNbt(CompoundTag in) {
        CompoundTag out = new CompoundTag();
        if (in == null) {
            return out;
        }
        for (String key : in.getAllKeys()) {
            Tag value = in.get(key);
            String bare = key.startsWith("minecraft:") ? key.substring("minecraft:".length()) : key;
            switch (key.contains(":") ? bare : key) {
                case "custom_name" -> out.put("display", displayWithName(value));
                case "lore" -> out.put("display", displayWithLore(value));
                case "custom_model_data" -> {
                    if (value instanceof NumericTag n) {
                        out.putInt("CustomModelData", n.getAsInt());
                    } else {
                        out.put(key, value);
                    }
                }
                case "damage" -> {
                    if (value instanceof NumericTag n) {
                        out.putInt("Damage", n.getAsInt());
                    } else {
                        out.put(key, value);
                    }
                }
                case "unbreakable" -> out.putByte("Unbreakable", (byte) 1);
                case "enchantments" -> out.put("Enchantments", enchantmentsTag(value, false));
                case "stored_enchantments" -> out.put("StoredEnchantments", enchantmentsTag(value, true));
                default -> out.put(key, value);
            }
        }
        return out;
    }

    private static CompoundTag displayWithName(Tag value) {
        CompoundTag display = new CompoundTag();
        display.putString("Name", componentJson(value));
        return display;
    }

    private static CompoundTag displayWithLore(Tag value) {
        CompoundTag display = new CompoundTag();
        ListTag lore = new ListTag();
        lore.add(StringTag.valueOf(componentJson(value)));
        display.put("Lore", lore);
        return display;
    }

    /** A component value as the JSON text a stack tag carries: a string is plain text, a compound is the component JSON. */
    private static String componentJson(Tag value) {
        if (value instanceof CompoundTag compound) {
            return JsonTags.fromTag(compound).toString();
        }
        if (value instanceof ListTag) {
            java.util.List<String> lines = new java.util.ArrayList<>();
            for (Tag entry : (ListTag) value) {
                lines.add(componentJson(entry));
            }
            return lines.toString();
        }
        String text = value == null ? "" : value.getAsString();
        return "{\"text\":\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}";
    }

    /** {@code {levels:{id:lvl}}} or a flat {@code {id:lvl}} map as an {@code Enchantments} list tag of {@code {id,lvl}}. */
    private static Tag enchantmentsTag(Tag value, boolean stored) {
        ListTag list = new ListTag();
        if (value instanceof CompoundTag compound) {
            CompoundTag levels = compound.contains("levels") && compound.get("levels") instanceof CompoundTag c
                    ? c : compound;
            for (String id : levels.getAllKeys()) {
                Tag lvl = levels.get(id);
                if (lvl instanceof NumericTag n) {
                    CompoundTag entry = new CompoundTag();
                    entry.putString("id", id);
                    entry.putShort("lvl", (short) n.getAsInt());
                    list.add(entry);
                }
            }
        }
        return list;
    }
}
