package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: an accepted edit by another operator, for the map's changelog (2026-10-22, p6-editor).
 * <p>
 * Only the values travel: the op, the chapter (or table or locale) it names, the node it is about and how many nodes a
 * batch touched. The client already holds the book, so it turns the op into a word and the id into a title itself; a
 * client on another language reads the same change in its own words. {@code undoOp}/{@code redoOp} are the next
 * history steps in the same chapter ("" when that stack is empty), which is the hint the map shows under the line.
 * <p>
 * The author of the edit does not receive this for its own op: its reply already carries the revision and any refusal.
 *
 * @param op       the op name the server applied ({@code update_node}, {@code undo}, {@code update_table}, ...)
 * @param chapterId the chapter, reward table id, or locale the change is about
 * @param node     the node id the change is about, or "" for a chapter, table or locale change
 * @param count    how many nodes a batch op touched, 1 for a single change
 * @param undoOp   the op undo would take back next, or "" when there is nothing to undo
 * @param redoOp   the op redo would apply next, or "" when there is nothing to redo
 */
public record EditorChangePayload(String op, String chapterId, String node, int count, String undoOp, String redoOp)
        implements GuidePayload {
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "editor_change");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(op() == null ? "" : op(), 32);
        buf.writeUtf(chapterId() == null ? "" : chapterId(), 128);
        buf.writeUtf(node() == null ? "" : node(), 128);
        buf.writeVarInt(count());
        buf.writeUtf(undoOp() == null ? "" : undoOp(), 32);
        buf.writeUtf(redoOp() == null ? "" : redoOp(), 32);
    }

    public static EditorChangePayload decode(FriendlyByteBuf buf) {
        String op = buf.readUtf(32);
        String chapterId = buf.readUtf(128);
        String node = buf.readUtf(128);
        int count = buf.readVarInt();
        String undoOp = buf.readUtf(32);
        String redoOp = buf.readUtf(32);
        return new EditorChangePayload(op, chapterId, node, count, undoOp, redoOp);
    }

}
