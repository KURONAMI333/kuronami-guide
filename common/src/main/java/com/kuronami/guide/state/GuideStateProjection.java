package com.kuronami.guide.state;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.data.ValueDecl;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Temporary bridge for partition B: writes the shape {@code ProgressJson.read} accepts on the client, but sources
 * every value it can from {@link GuideState} through {@link GuideRules}. It is game independent so the client contract
 * can be checked in JUnit. Fields the pure state does not model yet (pack stages, the recent list, emergency timing)
 * are carried in {@code extras}, which the store fills from the retained v1 working record; partition C replaces the
 * whole payload with the v2 schema and this class goes away.
 */
public final class GuideStateProjection {

    private GuideStateProjection() {
    }

    /**
     * @param extras optional v1 fields not modelled by GuideState: stages, team_stages, recent, emergency_*, taken, pity
     */
    public static JsonObject project(GuideState state, GuideRules rules, GuideState.Actor actor,
                                     GuideState.Time now, JsonObject extras) {
        JsonObject out = new JsonObject();
        JsonObject tasks = new JsonObject();
        JsonArray completed = new JsonArray();
        JsonObject repeats = new JsonObject();
        JsonObject cooldown = new JsonObject();
        JsonObject resetAt = new JsonObject();
        Set<String> claimedAll = new LinkedHashSet<>();

        for (Item item : rules.data().items().values()) {
            String key = item.key();
            GuideState.Scope scope = rules.itemScope(item);
            int done = rules.doneStages(item, state, actor, now);
            int count = item.stages().size();
            // An item closed by a v2-only condition is never written as started: its rules view is LOCKED/EXCLUDED,
            // so it has no task counts and no completion. The mapper already gates it in the v1 bundle as well.
            GuideRules.View view = rules.view(state, actor, now, item);
            boolean closed = view.state() == GuideRules.State.LOCKED || view.state() == GuideRules.State.EXCLUDED;
            if (!closed && done >= count && count > 0) {
                completed.add(key);
            }
            for (int s = 0; s < count; s++) {
                Stage stage = item.stages().get(s);
                if (closed) {
                    continue;
                }
                for (int t = 0; t < stage.tasks().size(); t++) {
                    long value = state.task(actor, key, scope, s, t);
                    if (value != 0) {
                        tasks.addProperty(key + "#" + t, value);
                    }
                }
                long until = state.cooldown(actor, key, scope, s);
                if (until != 0) {
                    cooldown.addProperty(key, until);
                }
                Long day = state.resetAt(actor, key, scope, s);
                if (day != null) {
                    resetAt.addProperty(key, day);
                }
            }
            int rep = state.repeats(actor, key, scope);
            if (rep != 0) {
                repeats.addProperty(key, rep);
            }
            claimedAll.addAll(state.progress(actor, key, scope).claimedRewards());
        }
        out.add("completed", completed);
        out.add("completed_at", new JsonObject());
        out.add("claimed", new JsonArray());
        out.add("claimed_rewards", array(claimedAll));
        out.add("own_claimed_rewards", array(claimedAll));
        out.add("team_claimed_rewards", new JsonArray());
        out.add("tasks", tasks);
        out.add("taken", new JsonObject());
        JsonObject xp = new JsonObject();
        JsonObject level = new JsonObject();
        JsonObject spent = new JsonObject();
        JsonObject bonus = new JsonObject();
        JsonObject exchange = new JsonObject();
        for (ValueDecl decl : allValues(rules)) {
            GuideState.Scope scope = GuideRules.scope(decl.owner());
            GuideState.PointProgress p = state.pointProgress(actor, decl.name(), scope);
            if (decl.isPoints()) {
                level.addProperty(decl.name(), p.level);
                spent.addProperty(decl.name(), p.spent);
                bonus.addProperty(decl.name(), p.bonus);
                exchange.addProperty(decl.name(), p.exchanges);
            } else {
                xp.addProperty(decl.name(), state.value(actor, decl.name(), scope, decl.start()));
            }
        }
        out.add("xp", xp);
        out.add("level", level);
        out.add("spent", spent);
        out.add("bonus", bonus);
        out.add("exchange", exchange);
        JsonObject chapterOpen = new JsonObject();
        for (Chapter chapter : rules.data().chapters().values()) {
            Boolean open = state.chapterOpen(actor, GuideState.Scope.TEAM, chapter.id());
            if (open != null) {
                chapterOpen.addProperty(chapter.id(), open);
            }
        }
        out.add("chapter_open", chapterOpen);
        out.add("repeats", repeats);
        out.add("cooldown", cooldown);
        out.add("reset_at", resetAt);
        out.addProperty("book_given", state.bookGiven(actor, GuideState.Scope.PLAYER));
        out.addProperty("rewards_blocked", state.rewardsBlocked(actor, GuideState.Scope.PLAYER));
        out.addProperty("book_locked", state.bookLocked(actor, GuideState.Scope.TEAM));

        // Fields GuideState does not carry yet come straight from the retained v1 view. Missing keys get the same
        // defaults ProgressJson.read would use, so the client never sees a null shape.
        out.add("recent", extras == null || !extras.has("recent") ? new JsonArray() : extras.get("recent").deepCopy());
        out.add("stages", extras == null || !extras.has("stages") ? new JsonArray() : extras.get("stages").deepCopy());
        out.add("team_stages", extras == null || !extras.has("team_stages") ? new JsonArray() : extras.get("team_stages").deepCopy());
        out.add("taken", extras == null || !extras.has("taken") ? new JsonObject() : extras.get("taken").deepCopy());
        out.add("pity", extras == null || !extras.has("pity") ? new JsonObject() : extras.get("pity").deepCopy());
        out.addProperty("emergency_ready_at", longOf(extras, "emergency_ready_at"));
        out.addProperty("emergency_wait_notice", boolOf(extras, "emergency_wait_notice"));
        return out;
    }

    private static Iterable<ValueDecl> allValues(GuideRules rules) {
        Set<ValueDecl> out = new LinkedHashSet<>();
        rules.data().books().values().forEach(book -> out.addAll(book.values().values()));
        return out;
    }

    private static JsonArray array(Set<String> values) {
        JsonArray a = new JsonArray();
        values.forEach(a::add);
        return a;
    }

    private static long longOf(JsonObject extras, String key) {
        if (extras == null || !extras.has(key) || !extras.get(key).isJsonPrimitive()) {
            return 0L;
        }
        try {
            return extras.get(key).getAsLong();
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    private static boolean boolOf(JsonObject extras, String key) {
        return extras != null && extras.has(key) && extras.get(key).isJsonPrimitive()
                && extras.get(key).getAsBoolean();
    }
}
