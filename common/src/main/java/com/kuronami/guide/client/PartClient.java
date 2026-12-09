package com.kuronami.guide.client;

import com.kuronami.guide.api.client.PartContext;
import com.kuronami.guide.network.PartDataPayload;
import com.kuronami.guide.network.PartDataRequestPayload;
import com.kuronami.guide.network.PartEventPayload;
import com.kuronami.guide.network.PartTagBytes;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The client half of page pieces: the data snapshots the server answered, and the wire out. The snapshots are
 * filed by page, piece and the arguments the page line wrote, so two occurrences of one piece with different
 * arguments keep different data. Opening a page asks once for every piece on it ({@link #requestPage}); a piece
 * that needs fresher data asks again itself ({@link #requestRefresh}). Until an answer lands an occurrence reads
 * an empty tag — unarrived data is not a failure, and the piece is drawn with it.
 * <p>
 * The two senders are set by the loader's client setup, next to the screen-action senders they resemble; until
 * then they drop their payload, so a piece on a screen with no connection simply never reaches the server.
 */
public final class PartClient {

    /** Sends one client-fired event, or drops it. Set by the loader's client setup. */
    public static volatile Consumer<PartEventPayload> eventSender = payload -> {
    };

    /** Sends one piece-data request, or drops it. Set by the loader's client setup. */
    public static volatile Consumer<PartDataRequestPayload> requestSender = payload -> {
    };

    private static final Map<String, CompoundTag> DATA = new ConcurrentHashMap<>();

    /** The block each page's current snapshots were asked for (absent when they were asked with none). */
    private static final Map<String, BlockPos> ORIGINS = new ConcurrentHashMap<>();

    private PartClient() {
    }

    /** Fires one named event at the server (the gate on the other side decides whether it counts). */
    public static void sendEvent(String eventId) {
        if (eventId == null || eventId.isEmpty()) {
            return;
        }
        eventSender.accept(new PartEventPayload(eventId));
    }

    /**
     * Asks for every piece on the page that just opened, one entry per distinct id-and-arguments.
     *
     * @param origin the block the guide key opened the page from, or null. A page opened at a different block than
     *               last time drops that page's snapshots first, so the old machine's data is never drawn for the new
     *               one while the answer is on its way
     */
    public static void requestPage(String pageId, List<PageDoc.PartRow> rows, @Nullable BlockPos origin) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        String page = pageId == null ? "" : pageId;
        BlockPos before = ORIGINS.get(page);
        if (!Objects.equals(before, origin)) {
            String prefix = page + '\u0000';
            DATA.keySet().removeIf(k -> k.startsWith(prefix));
        }
        if (origin == null) {
            ORIGINS.remove(page);
        } else {
            ORIGINS.put(page, origin.immutable());
        }
        Map<String, PartDataRequestPayload.Entry> byOccurrence = new LinkedHashMap<>();
        for (PageDoc.PartRow row : rows) {
            if (row == null || row.target() == null || row.target().isEmpty()) {
                continue;
            }
            byOccurrence.putIfAbsent(key(pageId, row.target(), row.args()),
                    new PartDataRequestPayload.Entry(row.target(), PartTagBytes.toBytes(PartTagBytes.tagOf(row.args()))));
        }
        if (!byOccurrence.isEmpty()) {
            requestSender.accept(new PartDataRequestPayload(page, new ArrayList<>(byOccurrence.values()),
                    Optional.ofNullable(origin)));
        }
    }

    /** Asks again for one piece's data (a piece refreshing itself, not the page opening). */
    public static void requestRefresh(PartContext context) {
        if (context == null) {
            return;
        }
        requestSender.accept(new PartDataRequestPayload(context.pageId(), List.of(
                new PartDataRequestPayload.Entry(context.partId().toString(),
                        PartTagBytes.toBytes(PartTagBytes.tagOf(context.args())))),
                Optional.ofNullable(context.pos())));
    }

    /** The snapshot filed for this occurrence, as a copy; an empty tag until the server answers. */
    public static CompoundTag dataFor(String pageId, String partId, Map<String, String> args) {
        CompoundTag tag = DATA.get(key(pageId, partId, args));
        return tag == null ? new CompoundTag() : tag.copy();
    }

    /** One server answer landed: file every snapshot under the occurrence that asked for it. */
    public static void onData(PartDataPayload payload) {
        if (payload == null || payload.parts() == null) {
            return;
        }
        for (PartDataPayload.Entry entry : payload.parts()) {
            if (entry == null || entry.id() == null) {
                continue;
            }
            Map<String, String> args = PartTagBytes.stringMap(PartTagBytes.fromBytes(entry.args()));
            DATA.put(key(payload.page(), entry.id(), args), PartTagBytes.fromBytes(entry.data()));
        }
    }

    /** The player left: no snapshot outlives the session it was asked in. */
    public static void clear() {
        DATA.clear();
        ORIGINS.clear();
    }

    /** The filing key of one occurrence: page, piece and arguments in a canonical (sorted) form. */
    static String key(String pageId, String partId, Map<String, String> args) {
        StringBuilder out = new StringBuilder();
        out.append(pageId == null ? "" : pageId).append('\u0000').append(partId == null ? "" : partId);
        if (args != null && !args.isEmpty()) {
            for (Map.Entry<String, String> arg : new TreeMap<>(args).entrySet()) {
                out.append('\u0000').append(arg.getKey()).append('\u0001')
                        .append(arg.getValue() == null ? "" : arg.getValue());
            }
        }
        return out.toString();
    }
}
