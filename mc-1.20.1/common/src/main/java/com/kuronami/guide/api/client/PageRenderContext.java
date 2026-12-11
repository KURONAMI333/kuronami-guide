package com.kuronami.guide.api.client;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;

/**
 * What one {@link GuidePageRenderer} call may look at: which page this is, the arguments the pack wrote on it
 * (its {@code page_type} line or the node's {@code page_data} fields, as written), where on screen the page body
 * sits, and the block the guide key opened the page from.
 *
 * @param pageId    the page's own id (its quest key, {@code <ns>:<chapter>/<item>})
 * @param pageType  the renderer id this page was routed to
 * @param args      the page arguments ({@code key=value} pairs), as an immutable map; empty when the page named
 *                  none. {@link #arg(String)} reads one with an empty-string default
 * @param spreadMode whether the book opened on spreads
 * @param x         left edge of the page body rectangle, in screen (drawn) coordinates
 * @param y         top edge of the page body rectangle
 * @param width     width of the page body rectangle
 * @param height    height of the page body rectangle
 * @param rightX    left edge of the right-hand page, in spread mode (the same as {@code x} in a single column)
 * @param pageWidth width of one page column
 * @param pos       the block the guide key opened this page from, or null when opened another way
 * @param data      the page's data ({@code page_data}), or an empty tag when the node carried none. Every read
 *                  returns a copy, so a renderer cannot change the data other calls see
 */
public record PageRenderContext(ResourceLocation pageId, ResourceLocation pageType, Map<String, String> args,
                                boolean spreadMode, int x, int y, int width, int height, int rightX, int pageWidth,
                                @Nullable BlockPos pos, CompoundTag data) {

    public PageRenderContext {
        Objects.requireNonNull(pageId, "pageId");
        Objects.requireNonNull(pageType, "pageType");
        args = args == null ? Map.of() : Map.copyOf(args);
        data = data == null ? new CompoundTag() : data.copy();
        pos = pos == null ? null : pos.immutable();
    }

    /** The page data, as a copy: changing the returned tag changes nothing. */
    @Override
    public CompoundTag data() {
        return data.copy();
    }

    /** One page argument, or an empty string when the page did not write it. */
    public String arg(String key) {
        return key == null ? "" : args.getOrDefault(key, "");
    }
}
