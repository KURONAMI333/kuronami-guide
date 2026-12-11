package com.kuronami.guide.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/**
 * One packet on the guide channel (1.20.1 form). The 1.21.1 originals ride {@code CustomPacketPayload} and a
 * {@code StreamCodec}; 1.20.1 has neither, so each payload carries its channel id here and writes itself with
 * {@link #encode(FriendlyByteBuf)}, read back by its own {@code decode} factory. The loaders register every
 * payload on a {@code SimpleChannel} (Forge) or by id (Fabric) and dispatch on this interface.
 */
public interface GuidePayload {

    /** The channel id this payload travels on, {@code kuronami_guide:<name>}. */
    ResourceLocation id();

    /** Writes this payload's fields, in the order its {@code decode} reads them. */
    void encode(FriendlyByteBuf buf);
}
