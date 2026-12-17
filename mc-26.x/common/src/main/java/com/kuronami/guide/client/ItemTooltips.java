package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "Needed for" on item tooltips (EXTERNAL_REFERENCES 1-4; Stardew Valley's bundle hint, WoW's quest progress on
 * items): when an item is wanted by a pinned or open quest, its tooltip gets the quest title and the count, at most two
 * quests plus "+n". Values and labels only, no explanation. Off with item_tooltips in the client settings.
 */
public final class ItemTooltips {

    private record Want(String node, int task, com.kuronami.guide.progress.ItemRequirement requirement) {
    }

    private static final Map<String, List<Want>> BY_ITEM = new HashMap<>();
    private static final List<Want> BY_TAG = new ArrayList<>();
    private record GuideTag(String node, ClientModel.Task task) {
    }

    /** Items named in a description ({@code {item:}} or {@code {embed:}}) or owned by a node's icon/tasks. */
    private static final Map<String, List<GuideIndex.Ref>> GUIDE_BY_ITEM = new HashMap<>();
    /** Tag/filter item requirements across every node regardless of completion state, for the guide key. */
    private static final List<GuideTag> GUIDE_BY_TAG = new ArrayList<>();
    private static Object builtFor;
    private static Object builtRules;
    private static int builtPins = -1;
    /** The page index follows the model and the recipe manager, not the player's progress. */
    private static Object guideModel;
    private static Object guideRecipes;
    /** While a guide scene draws its own tooltip, the quest lines stay out of it. */
    private static boolean suppressInScene;
    /** Identity sentinel: 26.x clients expose no recipe collection to key the index generation on. */
    private static final Object NO_RECIPES = new Object();

    private ItemTooltips() {
    }

    /** Whether the guide key may look a book up ({@code features.lookup_key}); no features means the old behaviour. */
    static boolean lookupAllowed(ClientModel.BookFeatures features) {
        return features == null || features.lookupKey();
    }

    /** Runs {@code action} with the quest tooltip lines suppressed (a scene's own clean tooltip is drawn instead). */
    public static void withoutTooltips(Runnable action) {
        boolean previous = suppressInScene;
        suppressInScene = true;
        try {
            action.run();
        } finally {
            suppressInScene = previous;
        }
    }

    /** Called by the loader's tooltip event. */
    public static void append(ItemStack stack, List<Component> lines) {
        if (suppressInScene) {
            return;
        }
        // creative and recipe search build their indexes on worker threads and ask for tooltips there: never answer those
        if (!net.minecraft.client.Minecraft.getInstance().isSameThread()) {
            return;
        }
        ClientConfig.ensureLoaded();
        if (stack.isEmpty()) {
            return;
        }
        appendRestriction(stack, lines);
        appendHoldHint(stack, lines);
        ProgressRules rules = ClientProgress.rules();
        ClientModel model = ClientProgress.model();
        if (!ClientConfig.itemTooltips || rules == null || model == null) {
            return;
        }
        PlayerProgress p = ClientProgress.progress();
        ensureIndex(rules, p);
        var registries = net.minecraft.client.Minecraft.getInstance().level == null ? null
                : net.minecraft.client.Minecraft.getInstance().level.registryAccess();
        List<Want> wants = new ArrayList<>();
        for (Want w : BY_ITEM.getOrDefault(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), List.of())) {
            if (w.requirement.matches(stack, registries)) {
                wants.add(w);
            }
        }
        for (Want w : BY_TAG) {
            if (w.requirement.matches(stack, registries)) {
                wants.add(w);
            }
        }
        int shown = 0;
        for (Want w : wants) {
            if (shown == 2) {
                lines.add(Component.literal("+" + (wants.size() - 2)).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
                break;
            }
            ClientModel.Node n = model.nodesByKey.get(w.node);
            if (n == null || w.task < 0 || w.task >= n.tasks.size()) {
                continue;
            }
            long need = n.tasks.get(w.task).count;
            long have = Math.min(p.task(w.node, w.task), need);
            lines.add(Component.empty()
                    .append(Component.literal(n.title.getString()).withColor(Ui.BADGE & 0xFFFFFF))
                    .append(Component.literal(" " + have + "/" + need).withStyle(net.minecraft.ChatFormatting.GRAY)));
            shown++;
        }
    }

    /**
     * The line that says the guide key is a hold, and the bar that fills while it is held (2026-12-06, ATM10: nothing
     * on screen said a page opens from an item). The hint belongs to the item the hold would open, and it does not
     * follow the item tooltip setting: it is about the guide key, not about the quest list.
     */
    private static void appendHoldHint(ItemStack stack, List<Component> lines) {
        if (!ClientProgress.guideHoldAllowed() || BookKeys.GUIDE_FROM_VIEWER.isUnbound()) {
            return;
        }
        String target = ClientProgress.holdTarget();
        if (target == null || !target.equals(guideFor(stack))) {
            return;
        }
        boolean holding = ClientProgress.holdActive();
        float progress = holding ? ClientProgress.holdProgress(net.minecraft.util.Util.getMillis()) : 0f;
        lines.addAll(holdHintLines(BookKeys.GUIDE_FROM_VIEWER.getTranslatedKeyMessage(), progress, holding));
    }

    /**
     * The single line the hold hint adds. While the key is down it replaces the hint in place with the key and the
     * bar, so the tooltip never grows a second line under the pointer.
     */
    static List<Component> holdHintLines(Component key, float progress, boolean holding) {
        if (holding) {
            return List.of(Component.empty()
                    .append(key.copy())
                    .append(Component.literal(" "))
                    .append(holdBar(progress)));
        }
        return List.of(Component.translatable("tooltip.kuronami_guide.hold_guide", key)
                .withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /** The hold bar in the tooltip: short bars that fill as the key is held down. */
    private static Component holdBar(float progress) {
        int filled = HoldBar.filledSegments(progress, HoldBar.CELLS);
        String cells = HoldBar.bar(progress);
        // Vanilla item tooltips always draw on a dark background even under Tome, so use dark-ground safe colours.
        return Component.empty()
                .append(Component.literal(cells.substring(0, filled)).withStyle(net.minecraft.ChatFormatting.WHITE))
                .append(Component.literal(cells.substring(filled)).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    }

    /** The reason an unmet restriction gives this item, or the generic line when the pack wrote none. */
    private static void appendRestriction(ItemStack stack, List<Component> lines) {
        String hint = ClientProgress.restrictionHint(stack);
        if (hint == null) {
            return;
        }
        lines.add(hint.isBlank()
                ? Component.translatable("message.kuronami_guide.restricted")
                        .withStyle(net.minecraft.ChatFormatting.GRAY)
                : Component.literal(hint).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /**
     * The quest that wants this item most (pinned first, then open ones), or null: the open key over an item opens it.
     * Uses the same index as the tooltips.
     */
    public static String questFor(ItemStack stack) {
        return forStack(stack, false);
    }

    /** The page that explains this item first, falling back to the quests that want it: the guide key's order. */
    public static String guideFor(ItemStack stack) {
        return forStack(stack, true);
    }

    private static String forStack(ItemStack stack, boolean preferGuide) {
        ProgressRules rules = ClientProgress.rules();
        if (rules == null || ClientProgress.model() == null || stack.isEmpty()) {
            return null;
        }
        PlayerProgress p = ClientProgress.progress();
        ensureIndex(rules, p);
        ensureGuideIndex();
        var registries = net.minecraft.client.Minecraft.getInstance().level == null ? null
                : net.minecraft.client.Minecraft.getInstance().level.registryAccess();
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        List<String> wants = new ArrayList<>();
        for (Want w : BY_ITEM.getOrDefault(id, List.of())) {
            if (w.requirement.matches(stack, registries)) {
                wants.add(w.node);
            }
        }
        List<String> tags = new ArrayList<>();
        for (Want w : BY_TAG) {
            if (w.requirement.matches(stack, registries)) {
                tags.add(w.node);
            }
        }
        if (preferGuide && tags.isEmpty()) {
            ClientModel model = ClientProgress.model();
            for (GuideTag w : GUIDE_BY_TAG) {
                ClientModel.Chapter ch = model == null ? null : model.chapterOf.get(w.node);
                if (ch != null && !ClientProgress.chapterHidden(ch.id) && ClientProgress.visible(w.node)
                        && w.task.matches(stack)) {
                    tags.add(w.node);
                }
            }
        }
        ClientModel model = ClientProgress.model();
        // the guide key stays out of books that turned it off ({@code features.lookup_key})
        return GuideIndex.pickFor(id, wants, tags, GUIDE_BY_ITEM,
                ref -> !ClientProgress.chapterHidden(ref.chapter()) && ClientProgress.visible(ref.key()), preferGuide,
                key -> model == null || lookupAllowed(model.featuresForNode(key)));
    }

    /**
     * Rebuilds the explanation index only when the model or the recipes change. The client keeps one RecipeManager and
     * replaces its map on every recipe sync (1.21.1 {@code RecipeManager.replaceRecipes}), so the generation is the
     * recipe collection, not the manager. With no level the index is dropped; with no recipes yet it is built without
     * them and not kept, so a pack with no recipes still finds {@code {item:}} pages and a later sync adds the rest.
     */
    private static void ensureGuideIndex() {
        ClientModel model = ClientProgress.model();
        var level = net.minecraft.client.Minecraft.getInstance().level;
        var recipes = level == null ? null : NO_RECIPES;
        if (GuideIndex.fresh(guideModel, guideRecipes, model, recipes)) {
            return;
        }
        if (level == null) {
            GUIDE_BY_ITEM.clear();
            GUIDE_BY_TAG.clear();
            guideModel = null;
            guideRecipes = null;
            return;
        }
        List<GuideIndex.Page> pages = new ArrayList<>();
        List<GuideTag> guideTags = new ArrayList<>();
        if (model != null) {
            for (ClientModel.Chapter chapter : model.chapters) {
                boolean reading = !chapter.nodes.isEmpty() && chapter.nodes.values().stream()
                        .allMatch(n -> n.tasks.isEmpty() && n.rewards.isEmpty());
                for (ClientModel.Node n : chapter.nodes.values()) {
                    List<String> taskSubjects = new ArrayList<>();
                    List<String> primarySubjects = new ArrayList<>();
                    if (!n.icon.isEmpty() && !genericBookIcon(n.icon)) {
                        primarySubjects.add(BuiltInRegistries.ITEM.getKey(n.icon.getItem()).toString());
                    }
                    for (int s = 0; s < n.stageCount(); s++) {
                        collectTaskSubjects(n.key, n.tasksForStage(s), taskSubjects, guideTags);
                    }
                    pages.add(new GuideIndex.Page(n.key, chapter.id, n.description, reading, taskSubjects,
                            primarySubjects));
                }
            }
        }
        GUIDE_BY_ITEM.clear();
        GUIDE_BY_ITEM.putAll(GuideIndex.byItem(pages, RecipeItems::recipeItems));
        GUIDE_BY_TAG.clear();
        GUIDE_BY_TAG.addAll(guideTags);
        guideModel = model;
        guideRecipes = recipes;
    }

    /** A plain book icon is the page's fallback, not its subject: it must not outrank the page explaining an item. */
    private static boolean genericBookIcon(ItemStack stack) {
        var item = stack.getItem();
        return item == net.minecraft.world.item.Items.BOOK || item == net.minecraft.world.item.Items.WRITABLE_BOOK
                || item == net.minecraft.world.item.Items.WRITTEN_BOOK
                || item == net.minecraft.world.item.Items.KNOWLEDGE_BOOK;
    }

    private static void collectTaskSubjects(String nodeKey, List<ClientModel.Task> tasks, List<String> subjects,
                                            List<GuideTag> guideTags) {
        for (ClientModel.Task t : tasks) {
            if (t.skipped || !"item".equals(t.type)) {
                continue;
            }
            if (!t.item.isEmpty()) {
                subjects.add(BuiltInRegistries.ITEM.getKey(t.item.getItem()).toString());
            } else {
                String spec = t.itemSpec();
                if (spec.startsWith("#") || spec.startsWith("~")) {
                    guideTags.add(new GuideTag(nodeKey, t));
                } else if (!spec.isEmpty()) {
                    subjects.add(spec);
                }
            }
        }
    }

    /**
     * Rebuilds the index only when the progress, the rules or the pins changed. The rules are a new object on every
     * editor resync, so a replaced model (deleted or renumbered tasks) must not be read through an old index.
     */
    private static void ensureIndex(ProgressRules rules, PlayerProgress p) {
        int pins = Pins.version();
        if (IndexFreshness.same(builtFor, builtRules, builtPins, p, rules, pins)) {
            return;
        }
        build(rules, p);
        builtFor = p;
        builtRules = rules;
        builtPins = pins;
    }

    /** Index of the items that pinned quests and quests open right now still need. */
    private static void build(ProgressRules rules, PlayerProgress p) {
        BY_ITEM.clear();
        BY_TAG.clear();
        Map<String, Boolean> seen = new HashMap<>();
        for (ProgressModel.Node n : rules.model().nodes.values()) {
            State s = ClientProgress.state(n.key);
            boolean wanted = Pins.has(n.key) ? s != State.DONE && s != State.CLAIM
                    : (s == State.OPEN || s == State.PROGRESS);
            if (!wanted || !ClientProgress.visible(n.key)) {
                continue;
            }
            // a book that turned its item tooltips off contributes no "needed for" lines ({@code features.item_tooltips})
            if (!rules.model().featuresForNode(n).itemTooltips()) {
                continue;
            }
            for (int i = 0; i < n.tasks.size(); i++) {
                JsonObject t = n.tasks.get(i);
                if (!"item".equals(t.has("type") ? t.get("type").getAsString() : "") || p.task(n.key, i) >= ProgressRules.target(t)) {
                    continue;
                }
                var requirement = com.kuronami.guide.progress.ItemRequirement.of(t);
                String spec = requirement.spec();
                if (spec.startsWith("#") || spec.startsWith("~")) {
                    BY_TAG.add(new Want(n.key, i, requirement));
                } else if (!spec.isEmpty()) {
                    BY_ITEM.computeIfAbsent(spec, k -> new ArrayList<>()).add(new Want(n.key, i, requirement));
                }
            }
        }
        // pinned quests first
        BY_ITEM.values().forEach(l -> l.sort((a, b) -> Boolean.compare(Pins.has(b.node), Pins.has(a.node))));
    }
}
