package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.api.client.PartContext;
import com.kuronami.guide.network.PartDataPayload;
import com.kuronami.guide.network.PartDataRequestPayload;
import com.kuronami.guide.network.PartEventPayload;
import com.kuronami.guide.network.PartTagBytes;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;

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

    /** Each page's current opening generation: bumped on every {@link #requestPage}, echoed by the server, and
     *  only an answer carrying the current generation is filed — a slow answer to an earlier opening (the page
     *  reopened at another block meanwhile) must not overwrite the fresh snapshots. Absent reads as 0. */
    private static final Map<String, Long> GENERATIONS = new ConcurrentHashMap<>();

    /** Bumped whenever the filed snapshots change, so a reader that measures from them (the page layout) can tell
     *  one frame's inputs from the next without comparing tags. */
    private static final java.util.concurrent.atomic.AtomicLong DATA_GENERATION =
            new java.util.concurrent.atomic.AtomicLong();

    private PartClient() {
    }

    /** How many times the filed snapshots have changed since the client started. */
    public static long dataGeneration() {
        return DATA_GENERATION.get();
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
        // the wire caps the page id (512 bytes); an over-long one is never sent, so encoding cannot throw on the
        // screen-open path (GuidePageScreen.init calls this synchronously)
        if (utf8Length(page) > 512) {
            Constants.LOG.debug("Page-part data not asked for page '{}': its id is past the wire cap", pageId);
            return;
        }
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
        long generation = GENERATIONS.merge(page, 1L, Long::sum);
        Map<String, PartDataRequestPayload.Entry> byOccurrence = new LinkedHashMap<>();
        int skipped = 0;
        for (PageDoc.PartRow row : rows) {
            if (row == null || row.target() == null || row.target().isEmpty()) {
                continue;
            }
            String id = normalize(row.target());
            if (id == null) {
                continue;
            }
            byte[] args = PartTagBytes.toBytes(PartTagBytes.tagOf(row.args()));
            // the wire caps one id at 256 bytes and one args blob at 4 KiB; over-long entries are dropped here,
            // before encoding, so a malformed page line can never throw EncoderException into screen creation
            if (utf8Length(id) > 256 || args.length > PartTagBytes.MAX_ARGS_BYTES) {
                Constants.LOG.debug("Page-part data not asked for '{}' on page '{}': past the wire cap", id, pageId);
                continue;
            }
            String key = key(pageId, id, row.args());
            if (byOccurrence.containsKey(key)) {
                continue;
            }
            if (byOccurrence.size() >= PartTagBytes.MAX_PARTS) {
                skipped++;
                continue;
            }
            byOccurrence.put(key, new PartDataRequestPayload.Entry(id, args));
        }
        if (skipped > 0) {
            Constants.LOG.debug("Page '{}' names more than {} pieces; {} were not asked for",
                    pageId, PartTagBytes.MAX_PARTS, skipped);
        }
        if (!byOccurrence.isEmpty()) {
            requestSender.accept(new PartDataRequestPayload(page, generation, new ArrayList<>(byOccurrence.values()),
                    Optional.ofNullable(origin)));
        }
    }

    /** Asks again for one piece's data (a piece refreshing itself, not the page opening). Carries the page's
     *  current generation, so its answer lands like the opening's answers do. */
    public static void requestRefresh(PartContext context) {
        if (context == null || context.partId() == null) {
            return;
        }
        String page = context.pageId() == null ? "" : context.pageId();
        if (utf8Length(page) > 512) {
            return;
        }
        String id = context.partId().toString();
        byte[] args = PartTagBytes.toBytes(PartTagBytes.tagOf(context.args()));
        if (utf8Length(id) > 256 || args.length > PartTagBytes.MAX_ARGS_BYTES) {
            Constants.LOG.debug("Page-part refresh not asked for '{}': past the wire cap", id);
            return;
        }
        requestSender.accept(new PartDataRequestPayload(page,
                GENERATIONS.getOrDefault(page, 0L), List.of(
                new PartDataRequestPayload.Entry(id, args)),
                Optional.ofNullable(context.pos())));
    }

    /** The snapshot filed for this occurrence, as a copy; an empty tag until the server answers. */
    public static CompoundTag dataFor(String pageId, String partId, Map<String, String> args) {
        CompoundTag tag = DATA.get(key(pageId, partId, args));
        return tag == null ? new CompoundTag() : tag.copy();
    }

    /** One server answer landed: file every snapshot under the occurrence that asked for it. An answer whose
     *  generation is not the page's current one (it answers an earlier opening) is dropped whole. */
    public static void onData(PartDataPayload payload) {
        if (payload == null || payload.parts() == null) {
            return;
        }
        String page = payload.page() == null ? "" : payload.page();
        if (payload.generation() != GENERATIONS.getOrDefault(page, 0L)) {
            return;
        }
        for (PartDataPayload.Entry entry : payload.parts()) {
            if (entry == null || entry.id() == null) {
                continue;
            }
            Map<String, String> args = PartTagBytes.stringMap(PartTagBytes.fromBytes(entry.args()));
            DATA.put(key(payload.page(), entry.id(), args), PartTagBytes.fromBytes(entry.data()));
        }
        DATA_GENERATION.incrementAndGet();
    }

    /**
     * Drops everything filed for one page (2026-12-09 review C3): the page screen calls this when it closes, so a
     * session does not keep the snapshots of every page it ever opened. The page's generation is bumped rather
     * than removed, so a late answer to the closed opening still does not match and is dropped whole.
     */
    public static void forgetPage(String pageId) {
        String page = pageId == null ? "" : pageId;
        String prefix = page + '\u0000';
        DATA.keySet().removeIf(k -> k.startsWith(prefix));
        ORIGINS.remove(page);
        GENERATIONS.merge(page, 1L, Long::sum);
        DATA_GENERATION.incrementAndGet();
    }

    /** The player left: no snapshot outlives the session it was asked in. */
    public static void clear() {
        DATA.clear();
        ORIGINS.clear();
        GENERATIONS.clear();
        DATA_GENERATION.incrementAndGet();
    }

    /** The id as the registry knows it ({@code foo} is {@code minecraft:foo}), or null when it cannot be read as
     *  one: the first ask, a refresh and the filing key all use this one form, so the answer to a bare id lands
     *  under the key the page reads. */
    static @Nullable String normalize(String partId) {
        if (partId == null || partId.isEmpty()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(partId);
        return id == null ? null : id.toString();
    }

    static int utf8Length(String text) {
        return text == null ? 0 : text.getBytes(StandardCharsets.UTF_8).length;
    }

    /** The filing key of one occurrence: page, piece and arguments in a canonical (sorted) form. The piece id is
     *  normalized, so {@code foo} and {@code minecraft:foo} file (and read) under one key. */
    static String key(String pageId, String partId, Map<String, String> args) {
        String normalized = normalize(partId);
        StringBuilder out = new StringBuilder();
        out.append(pageId == null ? "" : pageId).append('\u0000')
                .append(normalized == null ? (partId == null ? "" : partId) : normalized);
        if (args != null && !args.isEmpty()) {
            for (Map.Entry<String, String> arg : new TreeMap<>(args).entrySet()) {
                out.append('\u0000').append(arg.getKey()).append('\u0001')
                        .append(arg.getValue() == null ? "" : arg.getValue());
            }
        }
        return out.toString();
    }
}
