package com.kuronami.guide.client.viewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.Constants;
import com.kuronami.guide.client.ClientModel;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.viewer.QuestViewerIndex.Index;
import com.kuronami.guide.client.viewer.QuestViewerIndex.Kind;
import com.kuronami.guide.client.viewer.QuestViewerIndex.Need;
import com.kuronami.guide.client.viewer.QuestViewerIndex.Query;
import com.kuronami.guide.client.viewer.QuestViewerIndex.Quest;
import com.kuronami.guide.client.viewer.QuestViewerIndex.Spec;
import com.kuronami.guide.client.viewer.QuestViewerIndex.Visibility;
import com.google.gson.JsonParser;
import com.kuronami.guide.progress.ItemFilter;
import com.kuronami.guide.progress.ItemRequirement;
import com.kuronami.guide.progress.PackNumbers;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the synced quest bundle into the item index the viewers read. The expensive part (walking every node and
 * its raw reward JSON) runs only when the bundle changes; a progress packet only re-applies visibility, because a
 * hidden quest can become visible without any quest data changing.
 */
public final class QuestViewerData {

    private static volatile List<Quest> all = List.of();
    private static volatile Index index = Index.empty();
    private static final ViewerVisibility VISIBLE = new ViewerVisibility();
    /** Bumped by every rebuild of {@code all}, so a same-keys apply after new data still rebuilds the index. */
    private static int generation;
    /** Set by the EMI plugin: EMI is the one viewer that cannot answer a lookup from a live source. */
    private static volatile java.util.function.BooleanSupplier refreshHook;
    /** EMI reloads are expensive, so a burst of changes becomes one reload after a quiet window. */
    private static final ViewerRefresh REFRESH = new ViewerRefresh();

    private QuestViewerData() {
    }

    public static Index index() {
        return index;
    }

    public static Query query(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return new Query() {
            @Override
            public String itemId() {
                return id;
            }

            @Override
            public boolean inTag(String tagId) {
                Identifier tag = Identifier.tryParse(tagId);
                return tag != null && stack.is(TagKey.create(Registries.ITEM, tag));
            }

            @Override
            public boolean inFilter(String expression) {
                var level = net.minecraft.client.Minecraft.getInstance().level;
                return ItemFilter.parse(expression).test(stack, level == null ? null : level.registryAccess());
            }

            @Override
            public boolean accepts(String itemJson, String matchMode) {
                try {
                    var level = net.minecraft.client.Minecraft.getInstance().level;
                    return ItemRequirement.matches(stack, JsonParser.parseString(itemJson).getAsJsonObject(),
                            matchMode, level == null ? null : level.registryAccess());
                } catch (RuntimeException ex) {
                    return false;
                }
            }
        };
    }

    /** True when a book with these switches may appear in recipe-viewer tabs; null keeps every switch on. */
    public static boolean viewerTabsAllowed(ClientModel.BookFeatures features) {
        return features == null || features.viewerTabs();
    }

    /** Rebuilds from the bundle. Called after a sync (and on logout, with no model). */
    public static void rebuildAll() {
        ClientModel model = ClientProgress.model();
        if (model == null) {
            clear();
            return;
        }
        JsonObject tables = ClientProgress.rawTables();
        List<Quest> quests = new ArrayList<>();
        for (ClientModel.Chapter chapter : model.chapters) {
            for (ClientModel.Node node : chapter.nodes.values()) {
                // row 8: the quest's own switch wins, else the file's default (FTB Quests' recipe-viewer hide)
                boolean hidden = node.hideFromRecipeViewer != null
                        ? node.hideFromRecipeViewer : model.file.hidesFromRecipeViewers();
                if (hidden) {
                    continue;
                }
                // viewer_tabs=false books keep their quests out of every recipe viewer (JEI/EMI/REI)
                if (!viewerTabsAllowed(model.featuresForNode(node.key))) {
                    continue;
                }
                Quest quest = questOf(chapter, node, tables);
                if (quest != null) {
                    quests.add(quest);
                }
            }
        }
        all = List.copyOf(quests);
        generation++;
        apply();
        // a table can gain or lose crate settings without changing a quest's item list, so EMI must reload anyway
        notifyViewers();
    }

    /** Re-applies hidden/secret rules after progress moved, without walking the bundle again. */
    public static void refreshVisibility() {
        apply();
    }

    public static void clear() {
        all = List.of();
        generation++;
        VISIBLE.reset();
        index = Index.empty();
        notifyViewers();
    }

    /**
     * EMI calls this from its plugin; JEI and REI read {@link #index()} at lookup time and need no hook. The hook
     * returns {@code false} while EMI is still reloading, so the request stays pending instead of piling up.
     */
    public static void setRefreshHook(java.util.function.BooleanSupplier hook) {
        refreshHook = hook;
        if (hook != null) {
            REFRESH.reset();
        }
    }

    /** Called every client tick: reloads EMI once the index has been quiet for a while. */
    public static void onClientTick() {
        if (refreshHook == null) {
            REFRESH.reset();
            return;
        }
        long now = System.currentTimeMillis();
        if (!REFRESH.due(now)) {
            return;
        }
        boolean accepted;
        try {
            accepted = refreshHook.getAsBoolean();
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Could not refresh the quest entries in EMI", ex);
            accepted = true;
        }
        if (accepted) {
            REFRESH.done();
        }
    }

    private static void apply() {
        Visibility visibility = visibility();
        // a progress packet usually leaves the visible set alone: skip the whole rebuild when nothing can change
        if (!VISIBLE.changed(generation, all, visibility)) {
            return;
        }
        Index previous = index;
        index = QuestViewerIndex.build(all, visibility);
        VISIBLE.accept(generation, all, visibility);
        if (!previous.signature().equals(index.signature())) {
            notifyViewers();
        }
    }

    private static Visibility visibility() {
        return quest -> !ClientProgress.chapterHidden(quest.chapterId()) && ClientProgress.visible(quest.key());
    }

    private static void notifyViewers() {
        if (refreshHook != null) {
            REFRESH.mark(System.currentTimeMillis());
        }
    }

    private static Quest questOf(ClientModel.Chapter chapter, ClientModel.Node node, JsonObject tables) {
        List<Need> needs = new ArrayList<>();
        for (int i = 0; i < node.tasks.size(); i++) {
            ClientModel.Task task = node.tasks.get(i);
            if (task.skipped) {
                // kept for a mod that is not here: it is neither counted nor shown
                continue;
            }
            if (task.filter != null) {
                // one row per task, not one per example: the filter itself answers whether a stack counts
                needs.add(new Need(Kind.TASK, Spec.filter(task.filter.expression()), task.count,
                        task.name().getString(), componentJson(task.name()), i, false, false, "", ""));
            } else {
                addSpec(needs, Kind.TASK, task.itemSpec(), task.count, task.name().getString(),
                        componentJson(task.name()), i, false, false, task.viewerItemJson(), task.viewerMatchMode());
            }
        }
        JsonObject raw = ClientProgress.rawNode(chapter.id, node.id);
        JsonArray rewards = arr(raw, "rewards");
        for (int i = 0; i < rewards.size(); i++) {
            if (!rewards.get(i).isJsonObject()) {
                continue;
            }
            JsonObject reward = rewards.get(i).getAsJsonObject();
            String type = string(reward, "type");
            if (type.equals("table")) {
                String mode = string(reward, "mode");
                boolean choice = mode.equals("choice");
                boolean random = mode.isEmpty() || mode.equals("random");
                JsonElement table = tables.get(string(reward, "table"));
                JsonArray entries = table != null && table.isJsonObject()
                        ? arr(table.getAsJsonObject(), "entries") : new JsonArray();
                for (JsonElement entry : entries) {
                    if (!entry.isJsonObject()) {
                        continue;
                    }
                    JsonObject row = entry.getAsJsonObject();
                    JsonObject inner = row.has("reward") && row.get("reward").isJsonObject()
                            ? row.getAsJsonObject("reward") : row;
                    addReward(needs, inner, i, choice, random);
                }
            } else {
                addReward(needs, reward, i, false, false);
            }
        }
        if (needs.isEmpty()) {
            return null;
        }
        ItemStack icon = !node.icon.isEmpty() ? node.icon
                : node.iconTask != null ? node.iconTask.shown() : ItemStack.EMPTY;
        return new Quest(node.key, chapter.id, componentJson(node.title), componentJson(chapter.title),
                icon.isEmpty() ? "" : itemId(icon), needs);
    }

    private static void addReward(List<Need> needs, JsonObject reward, int index, boolean choice, boolean random) {
        String type = string(reward, "type");
        if (!type.isEmpty() && !type.equals("item")) {
            return;
        }
        JsonElement item = reward.get("item");
        if (item == null || item.isJsonNull()) {
            return;
        }
        Spec parsed = specOf(item);
        addSpec(needs, Kind.REWARD, parsed, countOf(item), labelOf(parsed, item), "", index, choice, random,
                item.isJsonObject() ? item.toString() : "", "");
    }

    private static void addSpec(List<Need> needs, Kind kind, String spec, long count, String label,
                                String labelJson, int index, boolean choice, boolean random, String itemJson,
                                String matchMode) {
        if (spec == null || spec.isEmpty()) {
            return;
        }
        Spec parsed = spec.startsWith("#") ? Spec.tag(spec.substring(1))
                : spec.startsWith("~") ? Spec.filter(spec.substring(1)) : Spec.item(spec);
        addSpec(needs, kind, parsed, count, label, labelJson, index, choice, random, itemJson, matchMode);
    }

    private static void addSpec(List<Need> needs, Kind kind, Spec parsed, long count, String label,
                                String labelJson, int index, boolean choice, boolean random, String itemJson,
                                String matchMode) {
        if (parsed == null || parsed.id().isEmpty()) {
            return;
        }
        needs.add(new Need(kind, parsed, Math.max(1, count), label, labelJson, index, choice, random, itemJson,
                matchMode));
    }

    public static Spec specOf(JsonElement item) {
        if (item == null || item.isJsonNull()) {
            return Spec.item("");
        }
        if (item.isJsonPrimitive()) {
            String value = item.getAsString();
            return value.startsWith("#") ? Spec.tag(value.substring(1)) : Spec.item(value);
        }
        if (!item.isJsonObject()) {
            return Spec.item("");
        }
        JsonObject object = item.getAsJsonObject();
        if (object.has("tag") && object.get("tag").isJsonPrimitive()) {
            return Spec.tag(object.get("tag").getAsString());
        }
        return object.has("id") && object.get("id").isJsonPrimitive()
                ? Spec.item(object.get("id").getAsString()) : Spec.item("");
    }

    public static long countOf(JsonElement item) {
        return item != null && item.isJsonObject()
                ? Math.max(1, PackNumbers.intOr(item.getAsJsonObject().get("count"), 1)) : 1;
    }

    private static String labelOf(Spec spec, JsonElement item) {
        if (spec.tag()) {
            return spec.id();
        }
        ItemStack stack = stackOf(spec.id());
        if (!stack.isEmpty()) {
            return stack.getHoverName().getString();
        }
        int colon = spec.id().indexOf(':');
        return colon >= 0 ? spec.id().substring(colon + 1) : spec.id();
    }

    private static ItemStack stackOf(String id) {
        Identifier location = Identifier.tryParse(id);
        if (location == null) {
            return ItemStack.EMPTY;
        }
        var item = BuiltInRegistries.ITEM.getValue(location);
        return item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    /** The text of a Component as JSON, so the viewer can apply the language when it draws the row. */
    private static String componentJson(net.minecraft.network.chat.Component component) {
        try {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            var provider = level == null ? RegistryAccess.EMPTY : level.registryAccess();
            var encoded = net.minecraft.network.chat.ComponentSerialization.CODEC
                    .encodeStart(provider.createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE), component)
                    .result().orElse(null);
            return encoded != null ? encoded.toString() : component.getString();
        } catch (RuntimeException ex) {
            return component.getString();
        }
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    public static String string(JsonObject object, String key) {
        return object != null && object.has(key) && object.get(key).isJsonPrimitive()
                ? object.get(key).getAsString() : "";
    }

    private static JsonArray arr(JsonObject object, String key) {
        return object != null && object.has(key) && object.get(key).isJsonArray()
                ? object.getAsJsonArray(key) : new JsonArray();
    }
}
