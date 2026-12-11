package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: what happened to one edit (2026-10-20).
 * <p>
 * An edit has more than one interesting outcome, and two of them are things only the server knows: a new id it minted,
 * and the validator's own words for a refusal. The chapter still arrives separately through the normal bundle sync;
 * this payload deliberately carries none of it, so there is only one description of the book.
 * <p>
 * {@code revision} is the chapter's revision after the attempt. On a stale request it is the revision the client should
 * reload, which is why a refusal still answers with a number rather than only a sentence.
 *
 * @param requestId echoed from the request, or 0 when there was none
 * @param chapterId the chapter the reply is about, so a client with two open can tell them apart
 * @param ok        whether the op was validated and written
 * @param createdId the node or chapter id the server minted, or "" when the op created none
 * @param messages  the validator's messages or the refusal reason, one per line, or "" when there are none
 * @param revision  the chapter's revision after the attempt
 */
public record EditorReplyPayload(long requestId, String chapterId, boolean ok, String createdId, String messages,
                                 long revision) implements GuidePayload {


    /** The messages as a list, which is how a screen or chat shows them. */
    public List<String> lines() {
        return messages == null || messages.isEmpty() ? List.of() : List.of(messages.split("\n"));
    }
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "editor_reply");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarLong(requestId());
        buf.writeUtf(chapterId() == null ? "" : chapterId(), 128);
        buf.writeBoolean(ok());
        buf.writeUtf(createdId() == null ? "" : createdId(), 64);
        buf.writeUtf(messages() == null ? "" : messages(), 4096);
        buf.writeVarLong(revision());
    }

    public static EditorReplyPayload decode(FriendlyByteBuf buf) {
        long requestId = buf.readVarLong();
        String chapterId = buf.readUtf(128);
        boolean ok = buf.readBoolean();
        String createdId = buf.readUtf(64);
        String messages = buf.readUtf(4096);
        long revision = buf.readVarLong();
        return new EditorReplyPayload(requestId, chapterId, ok, createdId, messages, revision);
    }

}
