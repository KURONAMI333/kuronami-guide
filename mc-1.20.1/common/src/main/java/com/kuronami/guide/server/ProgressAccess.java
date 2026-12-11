package com.kuronami.guide.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.Constants;
import com.kuronami.guide.api.EventSpec;
import com.kuronami.guide.api.GuideApi;
import com.kuronami.guide.api.GuideProgress;
import com.kuronami.guide.api.StageView;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.state.GuideState;
import com.kuronami.guide.state.GuideTaskIndex;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import com.kuronami.guide.platform.ResourceIds;

/**
 * The server side of the outward read ({@link GuideProgress}) and of named events: where an item stands, what a
 * named value reads, and how one event firing moves the event tasks that are open for it. The overloads that take
 * no player are the pure core the common tests drive; {@code ProgressService} writes through the same plan with
 * its own bump, so a task reached by an event is announced exactly like one reached any other way.
 */
public final class ProgressAccess {

    /** The one task type an event firing counts on (STAGE4_API_DESIGN section 1). */
    public static final String EVENT_TASK_TYPE = "kuronami_guide:event";

    private ProgressAccess() {
    }

    /** The stored name of an event's accumulated counter: {@code kuronami_guide:event/<ns>/<path>}. */
    public static String eventValueName(ResourceLocation eventId) {
        return Constants.MOD_ID + ":event/" + eventId.getNamespace() + "/" + eventId.getPath();
    }

    /** The event counter's id as a {@link ResourceLocation}: namespace {@code kuronami_guide}, path {@code event/<ns>/<path>}. */
    public static ResourceLocation eventValueId(ResourceLocation eventId) {
        return ResourceIds.fromNamespaceAndPath(Constants.MOD_ID,
                "event/" + eventId.getNamespace() + "/" + eventId.getPath());
    }

    /** The event a value id names, when it is an event counter id; null for any other id. */
    public static @Nullable ResourceLocation eventOf(ResourceLocation valueId) {
        if (valueId == null || !Constants.MOD_ID.equals(valueId.getNamespace())) {
            return null;
        }
        String path = valueId.getPath();
        if (!path.startsWith("event/")) {
            return null;
        }
        String rest = path.substring("event/".length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash >= rest.length() - 1) {
            return null;
        }
        return ResourceIds.tryParse(rest.substring(0, slash) + ":" + rest.substring(slash + 1));
    }

    /** The event a task's {@code "event"} member names, or null when it names none that parses. */
    public static @Nullable ResourceLocation eventIdOf(JsonObject task) {
        if (task == null) {
            return null;
        }
        JsonElement el = task.get("event");
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            return null;
        }
        return ResourceIds.tryParse(el.getAsString());
    }

    /** Whether this task counts the given event. */
    public static boolean eventMatches(JsonObject task, ResourceLocation eventId) {
        return eventId.equals(eventIdOf(task));
    }

    /** How a task counts: its own {@code "mode"} when it writes one, else its event's spec, else live. */
    public static EventSpec.Mode modeOf(JsonObject task, @Nullable EventSpec spec) {
        JsonElement m = task == null ? null : task.get("mode");
        if (m != null && m.isJsonPrimitive() && m.getAsJsonPrimitive().isString()) {
            if ("total".equals(m.getAsString())) {
                return EventSpec.Mode.TOTAL;
            }
            if ("live".equals(m.getAsString())) {
                return EventSpec.Mode.LIVE;
            }
        }
        return spec == null ? EventSpec.Mode.LIVE : spec.mode();
    }

    /** The bucket an event counter lives in: the owner the event was first registered with this session
     *  ({@link GuideApi#eventOwner}), team when it never was. The bucket never moves within a session, so a
     *  re-registration or an unregister cannot strand an accumulated counter. */
    static GuideState.Scope ownerScope(ResourceLocation eventId) {
        return GuideApi.eventOwner(eventId) == EventSpec.Owner.PLAYER
                ? GuideState.Scope.PLAYER : GuideState.Scope.TEAM;
    }

    /** Player entry point for the item read. */
    public static StageView itemForPlayer(ServerPlayer player, ResourceLocation id) {
        return itemView(ProgressData.guideRules(), id, ProgressService.guideState(player),
                ProgressService.guideActor(player), ProgressService.guideNow(player));
    }

    /** Pure item read: the six-state tile view, mapped 1:1. An id that names no item reads LOCKED at stage -1. */
    public static StageView itemView(GuideRules rules, ResourceLocation id, GuideState state, GuideState.Actor actor,
                                     GuideState.Time now) {
        Item item = id == null ? null : rules.data().item(id.toString());
        if (item == null) {
            return new StageView(GuideApi.State.LOCKED, -1, 0);
        }
        GuideRules.View view = rules.view(state, actor, now, item);
        return new StageView(mapState(view.state()), view.stageIndex(),
                rules.doneStages(item, state, actor, now));
    }

    /** Player entry point for value reads. */
    public static double valueForPlayer(ServerPlayer player, ResourceLocation id, boolean raw) {
        return value(ProgressData.guideRules(), id, raw, ProgressService.guideState(player),
                ProgressService.guideActor(player));
    }

    /**
     * Pure value read. A declared value reads under the owner its declaration names: points read as the points
     * that can be spent now ({@code raw} reads the pool behind them: start + level + bonus, before the cap and
     * before what was spent). An event counter id reads the accumulated counter in the owner scope the event was
     * first registered with this session. Any
     * other id reads {@link Double#NaN}.
     */
    public static double value(GuideRules rules, ResourceLocation id, boolean raw, GuideState state,
                                 GuideState.Actor actor) {
        if (id == null) {
            return Double.NaN;
        }
        var decl = rules.declaration(id.toString());
        if (decl != null) {
            GuideState.Scope scope = GuideRules.scope(decl.owner());
            if (decl.isPoints()) {
                return raw ? decl.start() + state.level(actor, decl.name(), scope)
                        + state.bonus(actor, decl.name(), scope)
                        : rules.availablePoints(state, actor, decl);
            }
            return state.value(actor, decl.name(), scope, decl.start());
        }
        ResourceLocation event = eventOf(id);
        if (event != null) {
            return state.value(actor, eventValueName(event), ownerScope(event), 0);
        }
        return Double.NaN;
    }

    /** Adds to an event's accumulated counter and returns the new total. Unregistered events accumulate team-wide;
     *  a non-positive {@code delta} adds nothing (an event firing never lowers a counter) and returns the total. */
    public static double addEventValue(GuideState state, GuideState.Actor actor, ResourceLocation eventId, long delta) {
        if (delta <= 0) {
            Constants.LOG.debug("Event '{}' ignored: amount {} is not positive", eventId, delta);
            return eventTotal(state, actor, eventId);
        }
        String name = eventValueName(eventId);
        GuideState.Scope scope = ownerScope(eventId);
        double next = state.value(actor, name, scope, 0) + delta;
        state.setValue(actor, name, scope, next);
        return next;
    }

    /** The accumulated counter of one event for this actor, in the session owner scope. */
    public static double eventTotal(GuideState state, GuideState.Actor actor, ResourceLocation eventId) {
        return state.value(actor, eventValueName(eventId), ownerScope(eventId), 0);
    }

    /** One planned write: this ref moves to this count. */
    public record Planned(GuideTaskIndex.Ref ref, long value) {
    }

    /**
     * What one event firing writes, over refs the caller already selected. Total tasks take the accumulated
     * counter; live tasks take the delta, clamped so a firing never lowers a task. Selection happens before any
     * write (the caller's snapshot), so one firing cannot finish two sequential steps.
     */
    public static List<Planned> planEvent(GuideRules rules, GuideState state, GuideState.Actor actor,
                                          @Nullable EventSpec spec, double cumulative, long delta,
                                          List<GuideTaskIndex.Ref> refs) {
        List<Planned> out = new ArrayList<>();
        for (GuideTaskIndex.Ref ref : refs) {
            long target = GuideRules.target(ref.task());
            Item item = rules.data().item(ref.itemKey());
            if (item == null) {
                continue;
            }
            long cur = rules.task(state, actor, item, ref.stage(), ref.index());
            long next = modeOf(ref.task(), spec) == EventSpec.Mode.TOTAL
                    ? Math.min(target, (long) cumulative)
                    : Math.min(target, Math.max(cur, cur + delta));
            if (next != cur) {
                out.add(new Planned(ref, next));
            }
        }
        return out;
    }

    /**
     * Selects, plans and writes one firing through {@link GuideState} directly. The server path plans the same
     * way but writes through {@code ProgressService}'s bump, which also announces the task.
     *
     * @return whether any task moved
     */
    public static boolean applyEvent(GuideRules rules, GuideState state, GuideState.Actor actor, GuideState.Time now,
                                     GuideTaskIndex index, ResourceLocation eventId, long delta) {
        List<GuideTaskIndex.Ref> refs = index.current(rules, state, actor, now, EVENT_TASK_TYPE,
                t -> eventMatches(t, eventId));
        boolean changed = false;
        for (Planned planned : planEvent(rules, state, actor, GuideApi.eventSpec(eventId),
                eventTotal(state, actor, eventId), delta, refs)) {
            Item item = rules.data().item(planned.ref().itemKey());
            if (item != null) {
                state.setTask(actor, planned.ref().itemKey(), rules.itemScope(item),
                        planned.ref().stage(), planned.ref().index(), planned.value());
                changed = true;
            }
        }
        return changed;
    }

    /** Maps the internal six-state tile view to the outward state enum, 1:1. */
    public static GuideApi.State mapState(GuideRules.State state) {
        return switch (state) {
            case DONE -> GuideApi.State.DONE;
            case CLAIM -> GuideApi.State.CLAIM;
            case PROGRESS -> GuideApi.State.PROGRESS;
            case OPEN -> GuideApi.State.OPEN;
            case LOCKED -> GuideApi.State.LOCKED;
            case EXCLUDED -> GuideApi.State.EXCLUDED;
        };
    }
}
