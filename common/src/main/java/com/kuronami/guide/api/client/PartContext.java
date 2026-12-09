package com.kuronami.guide.api.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Objects;

/**
 * What one {@link PagePart} call may look at: which page holds the piece, the arguments the pack wrote on the
 * piece's line, and the piece's data snapshot.
 *
 * @param pageId  the page's id (its quest key, {@code <ns>:<chapter>/<item>}), or an empty string when Guide does
 *                not know one
 * @param partId  the id this piece was registered under
 * @param args    the arguments written on the page line ({@code key=value} pairs), as an immutable map; empty when
 *                the line named none. {@link #arg(String)} reads one with an empty-string default
 * @param data    the piece's server data snapshot, or an empty tag when no server data was asked for, the server
 *                has not answered yet, or the answering provider failed. Every read returns a copy, so a piece
 *                cannot change the snapshot other pieces see
 */
public record PartContext(String pageId, ResourceLocation partId, Map<String, String> args, CompoundTag data) {

    public PartContext {
        Objects.requireNonNull(partId, "partId");
        pageId = pageId == null ? "" : pageId;
        args = args == null ? Map.of() : Map.copyOf(args);
        data = data == null ? new CompoundTag() : data.copy();
    }

    /** The data snapshot, as a copy: changing the returned tag changes nothing. */
    @Override
    public CompoundTag data() {
        return data.copy();
    }

    /** One page argument, or an empty string when the line did not write it. */
    public String arg(String key) {
        return key == null ? "" : args.getOrDefault(key, "");
    }
}
