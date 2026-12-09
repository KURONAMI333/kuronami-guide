package com.kuronami.guide.state;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Stage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The tasks a game event can move, indexed from every stage of the guide data rather than the stage-0-only v1 bundle.
 * A task is handed to the caller only when it belongs to the item's current stage, so a later stage starts moving as
 * soon as {@link GuideRules#view} advances. Game independent so the selection can be tested in JUnit.
 */
public final class GuideTaskIndex {

    /** One task of one stage of one item. {@code task} is the raw stage task, never the v1 mirror's stage-0 copy. */
    public record Ref(String itemKey, int stage, int index, JsonObject task) {
    }

    private final GuideData data;
    private final Map<String, List<Ref>> byType = new LinkedHashMap<>();

    public GuideTaskIndex(GuideData data) {
        this.data = data;
        for (Item item : data.items().values()) {
            for (Stage stage : item.stages()) {
                for (int i = 0; i < stage.tasks().size(); i++) {
                    JsonObject task = stage.tasks().get(i);
                    String type = task.has("type") && task.get("type").isJsonPrimitive()
                            ? task.get("type").getAsString() : "";
                    byType.computeIfAbsent(type, k -> new ArrayList<>())
                            .add(new Ref(item.key(), stage.index(), i, task));
                }
            }
        }
    }

    public List<Ref> ofType(String type) {
        return byType.getOrDefault(type, List.of());
    }

    /**
     * The refs of one event type that may move right now. An item whose view is DONE, LOCKED or EXCLUDED contributes
     * nothing, and a task from a stage other than the view's current one is held back. Sequential tasks and the
     * unlock gates are judged here by {@link GuideRules}, never by the client.
     */
    public List<Ref> current(GuideRules rules, GuideState state, GuideState.Actor actor, GuideState.Time now,
                             String type, Predicate<JsonObject> match) {
        return select(ofType(type), rules, state, actor, now, match, new LinkedHashMap<>());
    }

    /** The same selection across every task type, for the periodic scans that judge all kinds at once. */
    public List<Ref> currentAll(GuideRules rules, GuideState state, GuideState.Actor actor, GuideState.Time now,
                                Predicate<JsonObject> match) {
        List<Ref> out = new ArrayList<>();
        // one view memo for the whole selection: an item with k task refs is judged once, not k times
        Map<String, GuideRules.View> views = new LinkedHashMap<>();
        for (List<Ref> refs : byType.values()) {
            out.addAll(select(refs, rules, state, actor, now, match, views));
        }
        return out;
    }

    /** Every task type present in the data, in first-seen order. */
    public java.util.Set<String> types() {
        return byType.keySet();
    }

    /**
     * The selection restricted to {@code types} first (2026-12-09 review A3): a periodic scan that only moves a few
     * kinds must not judge the conditions of every other kind on every pass. Index order is kept.
     */
    public List<Ref> currentTypes(GuideRules rules, GuideState state, GuideState.Actor actor, GuideState.Time now,
                                  java.util.Collection<String> types, Predicate<JsonObject> match) {
        List<Ref> out = new ArrayList<>();
        Map<String, GuideRules.View> views = new LinkedHashMap<>();
        for (Map.Entry<String, List<Ref>> entry : byType.entrySet()) {
            if (types.contains(entry.getKey())) {
                out.addAll(select(entry.getValue(), rules, state, actor, now, match, views));
            }
        }
        return out;
    }

    private List<Ref> select(List<Ref> candidates, GuideRules rules, GuideState state, GuideState.Actor actor,
                             GuideState.Time now, Predicate<JsonObject> match, Map<String, GuideRules.View> views) {
        List<Ref> out = new ArrayList<>();
        for (Ref ref : candidates) {
            Item item = data.item(ref.itemKey());
            if (item == null) {
                continue;
            }
            // the same (state, actor, now) judges every ref of this selection, so one view per item is enough
            GuideRules.View view = views.computeIfAbsent(ref.itemKey(), k -> rules.view(state, actor, now, item));
            if (view.stageIndex() != ref.stage()
                    || view.state() == GuideRules.State.DONE
                    || view.state() == GuideRules.State.CLAIM
                    || view.state() == GuideRules.State.LOCKED
                    || view.state() == GuideRules.State.EXCLUDED) {
                continue;
            }
            Chapter chapter = data.chapters().get(item.chapterId());
            if (!rules.chapterUnlocked(state, actor, chapter)
                    || state.bookLocked(actor, GuideState.Scope.TEAM)
                    || !rules.taskOpen(state, actor, item, ref.stage(), ref.index())
                    || !match.test(ref.task())) {
                continue;
            }
            out.add(ref);
        }
        return out;
    }
}
