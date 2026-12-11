package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: whether this player may edit right now (2026-10-20, phase 2).
 * <p>
 * Editing needs both permission level 2 and {@code /kguide edit on}. Repeating the pair on join and on every
 * toggle keeps a screen that is already open in step with the server; the ops themselves are still checked one by one,
 * so this payload only decides whether the map offers its edit affordances.
 */
public record EditorStatePayload(boolean canEdit) implements GuidePayload {
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "editor_state");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(canEdit());
    }

    public static EditorStatePayload decode(FriendlyByteBuf buf) {
        boolean canEdit = buf.readBoolean();
        return new EditorStatePayload(canEdit);
    }

}
