package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: a player action on the screen. The server re-checks everything (state, inventory, points).
 * <ul>
 *   <li>{@code claim} node — take the rewards of a completed node ({@code index} = chosen option for choice rewards)</li>
 *   <li>{@code claim_reward} node, index — take one reward of a completed node ({@code choice} = chosen option)</li>
 *   <li>{@code claim_all} — claim every completed node except the ones excluded from "claim all"</li>
 *   <li>{@code take} node — spend points on a skill node</li>
 *   <li>{@code submit} node, index — hand in items for an item task that consumes them</li>
 *   <li>{@code check} node, index — tick a checkmark task</li>
 *   <li>{@code exchange} chapter — buy one point with vanilla levels ({@code points.exchange})</li>
 *   <li>{@code respec} chapter — give back the chapter's spent points, paying {@code points.respec.cost}</li>
 * </ul>
 */
public record ActionPayload(String action, String node, int index, int choice) implements GuidePayload {


    /** A payload without a choice option (most actions). */
    public ActionPayload(String action, String node, int index) {
        this(action, node, index, -1);
    }
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "action");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(action() == null ? "" : action(), 32);
        buf.writeUtf(node() == null ? "" : node(), 512);
        buf.writeVarInt(index());
        buf.writeVarInt(choice());
    }

    public static ActionPayload decode(FriendlyByteBuf buf) {
        String action = buf.readUtf(32);
        String node = buf.readUtf(512);
        int index = buf.readVarInt();
        int choice = buf.readVarInt();
        return new ActionPayload(action, node, index, choice);
    }

}
