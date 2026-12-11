package com.kuronami.guide.api;

import net.minecraft.nbt.CompoundTag;
import com.kuronami.guide.platform.ResourceIds;

/**
 * The server half of one page piece: when the client opens a page holding the piece, Guide asks this provider for
 * a snapshot and sends it to the client, where the piece reads it through
 * {@code com.kuronami.guide.api.client.PartContext#data()}. Register once with {@link GuideApi#registerPartData}:
 * <pre>{@code
 * ResourceLocation id = ResourceIds.fromNamespaceAndPath("example", "machine_slots");
 * GuideApi.registerPartData(id, context -> {
 *     CompoundTag tag = new CompoundTag();
 *     tag.putInt("level", machineLevel(context.player(), context.arg("machine")));
 *     return tag;
 * });
 * }</pre>
 * The provider runs on the server thread, once per page opening (and once per explicit client re-request), for the
 * player who opened the page. Return {@code null} for an empty snapshot. A snapshot over the size cap is dropped
 * to an empty one and logged once; a provider that throws answers an empty snapshot for that request, is logged
 * once per type, and is asked again next time — it is never stopped for good.
 * <p>
 * The tag is a vanilla {@link CompoundTag}: it crosses the wire as bytes and carries nothing Guide-private.
 */
@FunctionalInterface
public interface PartDataProvider {

    /** The snapshot for one page opening: {@code context} names the player who opened the page and the piece's
     *  page arguments. */
    CompoundTag data(PartDataContext context);
}
