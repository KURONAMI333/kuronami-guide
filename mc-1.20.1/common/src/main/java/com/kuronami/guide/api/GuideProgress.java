package com.kuronami.guide.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import com.kuronami.guide.platform.ResourceIds;

/**
 * One player's standing in the loaded book, as another mod reads it:
 * <pre>{@code
 * GuideProgress progress = GuideApi.progress(player);
 * StageView view = progress.item(ResourceIds.fromNamespaceAndPath("example", "basics/start"));
 * double points = progress.value(ResourceIds.fromNamespaceAndPath("example", "insight"));
 * }</pre>
 * A view is a live handle, not a snapshot: each call re-reads the player's current state, so one obtained at login
 * stays correct. Reading is server-side only (see {@link GuideApi#progress}).
 */
public final class GuideProgress {

    private final ServerPlayer player;

    GuideProgress(ServerPlayer player) {
        this.player = player;
    }

    /**
     * Where the item named by {@code itemId} ({@code <ns>:<chapter>/<item>}) stands for this player. An id that names
     * no item in the loaded book reads as {@link GuideApi.State#LOCKED} at stage -1 with nothing done.
     */
    public StageView item(ResourceLocation itemId) {
        return itemId == null ? new StageView(GuideApi.State.LOCKED, -1, 0)
                : com.kuronami.guide.server.ProgressAccess.itemForPlayer(player, itemId);
    }

    /**
     * The named value as its conditions read it, filed under the owner its declaration names. A points value reads
     * as the points that can be spent now; {@link #rawValue} reads the pool behind them. An event counter reads
     * under its accumulation id, {@code kuronami_guide:event/<ns>/<path>}, in its spec's owner scope. An id that is
     * neither a declared value nor an event counter reads {@link Double#NaN}.
     */
    public double value(ResourceLocation valueId) {
        return valueId == null ? Double.NaN
                : com.kuronami.guide.server.ProgressAccess.valueForPlayer(player, valueId, false);
    }

    /**
     * The named value's stored pool: for points, the total earned (start, levels and bonus) before what was spent is
     * taken off and before the pool cap; for a plain value, the same number {@link #value} returns.
     */
    public double rawValue(ResourceLocation valueId) {
        return valueId == null ? Double.NaN
                : com.kuronami.guide.server.ProgressAccess.valueForPlayer(player, valueId, true);
    }
}
