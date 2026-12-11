package com.kuronami.guide.server;

import com.kuronami.guide.Constants;
import com.kuronami.guide.api.EventSpec;
import com.kuronami.guide.api.GuideApi;
import com.kuronami.guide.api.PartDataContext;
import com.kuronami.guide.network.PartDataPayload;
import com.kuronami.guide.network.PartDataRequestPayload;
import com.kuronami.guide.network.PartEventPayload;
import com.kuronami.guide.network.PartTagBytes;
import com.kuronami.guide.platform.Services;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.kuronami.guide.platform.ResourceIds;

/**
 * The server side of page pieces, on the server thread: answering piece-data requests and receiving the events a
 * piece fired. Both wires trust nothing the client sent — ids are parsed fresh, the player is the connection's
 * own, amounts do not exist on the client wire (a client event counts exactly 1), and per-tick caps
 * ({@link PartRateLimiter}) drop a flooding client before any provider or event work runs.
 * <p>
 * A piece with no provider, a provider that failed, or a snapshot over the size cap answers an empty tag, so the
 * client always gets its answer and never has to retry to learn a piece is empty. Client events the spec does not
 * allow (unregistered, or {@code clientAllowed} false) are dropped the same way, at debug level.
 */
public final class PartDataService {

    static final Set<String> OVERSIZE_LOGGED = ConcurrentHashMap.newKeySet();

    private PartDataService() {
    }

    /** One page-opening (or refresh) request: evaluate each piece for this player and answer with snapshots. */
    public static void onRequest(ServerPlayer player, PartDataRequestPayload request) {
        if (player == null || request == null || request.parts() == null) {
            return;
        }
        int partCount = request.parts() == null ? 0 : request.parts().size();
        if (!PartRateLimiter.allowRequest(player.getUUID(), PartRateLimiter.wallTick(), partCount)) {
            Constants.LOG.debug("Dropped a page-part data request from {} over the per-tick cap", player.getName().getString());
            return;
        }
        BlockPos origin = checkedOrigin(player, request.origin().orElse(null));
        List<PartDataPayload.Entry> answers = new ArrayList<>();
        for (PartDataRequestPayload.Entry entry : request.parts()) {
            if (answers.size() >= PartTagBytes.MAX_PARTS) {
                break;
            }
            if (entry == null || entry.id() == null) {
                continue;
            }
            Map<String, String> args = entry.args() != null && entry.args().length <= PartTagBytes.MAX_ARGS_BYTES
                    ? PartTagBytes.stringMap(PartTagBytes.fromBytes(entry.args()))
                    : Map.of();
            ResourceLocation id = ResourceIds.tryParse(entry.id());
            CompoundTag data = id == null ? new CompoundTag()
                    : sanitize(entry.id(), GuideApi.evaluatePartData(id, new PartDataContext(player, origin, args)));
            answers.add(new PartDataPayload.Entry(entry.id(),
                    PartTagBytes.toBytes(PartTagBytes.tagOf(args)), PartTagBytes.toBytes(data)));
        }
        try {
            Services.PLATFORM.sendToPlayer(player,
                    new PartDataPayload(request.page() == null ? "" : request.page(), request.generation(), answers));
        } catch (RuntimeException sendFailed) {
            Constants.LOG.debug("Page-part data answer to {} could not be sent: {}", player.getName().getString(),
                    sendFailed.toString());
        }
    }

    /** How far (in blocks, from the player's eyes to the block's centre) the block a page was opened from may be. */
    public static final double MAX_ORIGIN_DISTANCE = 16.0;

    /**
     * The block a request names, kept only when it is loaded in the player's own level and within
     * {@link #MAX_ORIGIN_DISTANCE}: the client names it, so a provider must not be led to read a machine the player
     * could not have been looking at. The radius is wider than reach because the player may step back while the
     * page is open.
     */
    @Nullable
    public static BlockPos checkedOrigin(ServerPlayer player, @Nullable BlockPos pos) {
        if (pos == null || player == null) {
            return null;
        }
        if (!player.level().isLoaded(pos)) {
            return null;
        }
        if (pos.getCenter().distanceToSqr(player.getEyePosition()) > MAX_ORIGIN_DISTANCE * MAX_ORIGIN_DISTANCE) {
            return null;
        }
        return pos.immutable();
    }

    /** One client-fired event: accepted only when its spec allows a client origin, counted exactly once. */
    public static void onClientEvent(ServerPlayer player, PartEventPayload payload) {
        if (player == null || payload == null || payload.event() == null || payload.event().isBlank()) {
            return;
        }
        ResourceLocation id = ResourceIds.tryParse(payload.event().strip());
        if (id == null) {
            Constants.LOG.debug("Dropped a page-part event with an unparseable id: '{}'", payload.event());
            return;
        }
        EventSpec spec = GuideApi.eventSpec(id);
        if (spec == null || !spec.clientAllowed()) {
            Constants.LOG.debug("Dropped a client-fired event '{}' its spec does not allow", id);
            return;
        }
        if (!PartRateLimiter.allowEvent(player.getUUID(), PartRateLimiter.wallTick())) {
            Constants.LOG.debug("Dropped a client-fired event '{}' from {} over the per-tick cap", id,
                    player.getName().getString());
            return;
        }
        GuideApi.event(player, id, 1);
    }

    /**
     * The snapshot as it may travel: itself when it fits, an empty tag (logged once for the piece) when it does
     * not. A null tag is empty.
     */
    public static CompoundTag sanitize(String pieceId, CompoundTag data) {
        if (data == null) {
            return new CompoundTag();
        }
        if (PartTagBytes.toBytes(data).length <= PartTagBytes.MAX_DATA_BYTES) {
            return data;
        }
        if (pieceId != null && OVERSIZE_LOGGED.add(pieceId)) {
            Constants.LOG.warn("Page-part data for '{}' is over the {}-byte cap and answers empty",
                    pieceId, PartTagBytes.MAX_DATA_BYTES);
        }
        return new CompoundTag();
    }

    /** The player logged out: forget their rate windows. */
    public static void forget(UUID player) {
        PartRateLimiter.forget(player);
    }
}
