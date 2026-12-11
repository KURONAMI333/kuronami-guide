package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import com.kuronami.guide.progress.HintLimits;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPInputStream;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: the player's own progress (ProgressJson, gzip-compressed: node keys repeat a lot, so a player who
 * finished thousands of quests stays far below the 1 MiB payload limit), plus the events that just happened so the
 * client can play the matching motion and sound ({@code kind|node key} per entry).
 *
 * @param data   gzip of the progress JSON
 * @param events events since the last send
 * @param hints  item and block ids the player's unmet restrictions cover, as {@code id|reason} (empty reason when
 *               the pack wrote none), so the client can put the requirement on the tooltip without guessing
 */
public record ProgressPayload(byte[] data, List<String> events, List<String> hints) implements GuidePayload {

    /** Vanilla's limit for a clientbound custom payload is 1 MiB; leave room for events and hints. */
    public static final int MAX = 1000 * 1024;


    public static ProgressPayload of(String json, List<String> events, List<String> hints) {
        byte[] data = compress(json);
        HintLimits.Result limited = HintLimits.limit(hints, data.length, HintLimits.eventBytes(events), MAX);
        return new ProgressPayload(data, events, limited.hints());
    }

    /** Gzip of the progress JSON, the part of the packet that repeats a lot of node keys. */
    public static byte[] compress(String json) {
        return ProgressPayloadFit.compress(json);
    }

    public String json() {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "progress");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeByteArray(data() == null ? new byte[0] : data());
        buf.writeVarInt(events().size());
        for (String s : events()) buf.writeUtf(s, 1024);
        buf.writeVarInt(hints().size());
        for (String s : hints()) buf.writeUtf(s, 512);
    }

    public static ProgressPayload decode(FriendlyByteBuf buf) {
        byte[] data = buf.readByteArray(MAX);
        java.util.List<String> events = new java.util.ArrayList<>();
        int eventsCount = buf.readVarInt();
        if (eventsCount < 0 || eventsCount > 64) throw new IllegalArgumentException("bad list size");
        for (int i = 0; i < eventsCount; i++) events.add(buf.readUtf(1024));
        java.util.List<String> hints = new java.util.ArrayList<>();
        int hintsCount = buf.readVarInt();
        if (hintsCount < 0 || hintsCount > 4096) throw new IllegalArgumentException("bad list size");
        for (int i = 0; i < hintsCount; i++) hints.add(buf.readUtf(512));
        return new ProgressPayload(data, events, hints);
    }

}
