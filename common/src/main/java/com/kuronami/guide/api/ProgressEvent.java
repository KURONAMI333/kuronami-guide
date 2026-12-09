package com.kuronami.guide.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * One progression moment, delivered to listeners registered with {@link GuideApi#onProgress}:
 * <pre>{@code
 * GuideApi.onProgress(event -> {
 *     if (event.kind() == ProgressEvent.Kind.STAGE_ADVANCED) { ... }
 * });
 * }</pre>
 * Listeners run on the server thread once per moment; {@code player} is the member whose action caused it.
 *
 * @param kind     what happened
 * @param player   the player whose action caused it
 * @param itemId   the item's id ({@code <ns>:<chapter>/<item>}) for {@link Kind#STAGE_ADVANCED} and
 *                 {@link Kind#CLAIMED}; null for {@link Kind#EVENT_COUNTED}
 * @param valueId  the event counter's id for {@link Kind#EVENT_COUNTED} (an event counter's id is
 *                 {@code kuronami_guide:event/<ns>/<path>}); null otherwise
 * @param stage    the stage index the event is about, or -1 for {@link Kind#EVENT_COUNTED}
 */
public record ProgressEvent(Kind kind, ServerPlayer player, @Nullable ResourceLocation itemId,
                            @Nullable ResourceLocation valueId, int stage) {

    /** What a {@link ProgressEvent} reports. */
    public enum Kind {
        /** A stage was completed and the item advanced (or finished). Fired once, from the one place that completes stages. */
        STAGE_ADVANCED,
        /** A stage's rewards were claimed. */
        CLAIMED,
        /** A named event was counted: its accumulated counter grew. Fired only from {@link GuideApi#event}, not from
         *  every value write (points, exchanges and task progress change values without a moment). */
        EVENT_COUNTED
    }
}
