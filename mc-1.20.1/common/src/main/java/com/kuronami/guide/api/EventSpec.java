package com.kuronami.guide.api;
import com.kuronami.guide.platform.ResourceIds;

/**
 * How one named event is counted and owned, declared beside its registration:
 * <pre>{@code
 * GuideApi.registerEvent(ResourceIds.fromNamespaceAndPath("example", "ritual"),
 *         new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.TEAM, false));
 * }</pre>
 * The spec is the event's default: an {@code kuronami_guide:event} task that omits its {@code mode} follows the spec,
 * and a task whose event was never registered counts live. An event with no spec at all is still fired and accumulated
 * (see {@link GuideApi#event}); the spec only tunes it.
 *
 * @param mode          how an event (or a task that does not name its own mode) counts: {@link Mode#LIVE} counts only
 *                      firings after the task's stage opened; {@link Mode#TOTAL} reads the accumulated counter
 * @param owner         who the accumulated counter belongs to: one player, or the player's whole team
 * @param clientAllowed whether a client origin (a page part firing an event) may fire this event: the server
 *                      accepts such an event only when this is true, always counts it as 1, and caps how many one
 *                      player may fire per tick; the server-side {@link GuideApi#event} never consults it
 */
public record EventSpec(Mode mode, Owner owner, boolean clientAllowed) {

    /** How an event task counts. */
    public enum Mode {
        /** Only firings while the task's stage is open move the task. */
        LIVE,
        /** The task's progress is the accumulated counter, including firings before the stage opened. */
        TOTAL
    }

    /** Who an event's accumulated counter belongs to. */
    public enum Owner {
        /** The counter is the acting player's own. */
        PLAYER,
        /** The counter is shared by the player's team. */
        TEAM
    }

    public EventSpec {
        mode = mode == null ? Mode.LIVE : mode;
        owner = owner == null ? Owner.TEAM : owner;
    }

    /** The defaults: live counting, team-owned, not client-fireable. */
    public EventSpec() {
        this(Mode.LIVE, Owner.TEAM, false);
    }

    /** Live counting, team-owned, not client-fireable, with the counting mode and owner given. */
    public EventSpec(Mode mode, Owner owner) {
        this(mode, owner, false);
    }

    /** The spec an unregistered event behaves as. */
    public static EventSpec defaults() {
        return new EventSpec();
    }
}
