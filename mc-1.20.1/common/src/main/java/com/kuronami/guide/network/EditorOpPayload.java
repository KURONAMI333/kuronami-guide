package com.kuronami.guide.network;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave 1 (1.20.1) pure half of the real {@code EditorOpPayload}: same record shape and chunk packing, without the
 * 1.21 packet codec ({@code CustomPacketPayload}/{@code StreamCodec} and the {@code TYPE}). The loader port in
 * Wave 2 adds the 1.20.1 networking back; the chunk helpers below are unchanged behaviour the assembler and the
 * editor tests already rely on.
 *
 * @param requestId       echoed in the reply; the client's ids start at 1, so 0 means "no id"
 * @param chapterId       {@code <namespace>:<chapter>}, as the bundle names it
 * @param chapterRevision the revision the client edited against (0 for a chapter with no overlay yet)
 * @param op              {@code create_node}, {@code update_node}, {@code move_node}, ... (see {@code ProgressionEditor})
 * @param args            a JSON object with the op's arguments, or one chunk of it
 * @param chunk           the chunk position packed into one varint: 0 for an un-split request, otherwise
 *                        {@code (parts << 8) | (part + 1)} ({@link #part()} and {@link #parts()} unpack it)
 */
public record EditorOpPayload(long requestId, String chapterId, long chapterRevision, String op, String args,
                              int chunk) {

    /** Characters per chunk: see {@link EditorOpChunks#MAX_PART_CHARS}. */
    public static final int MAX_PART_CHARS = EditorOpChunks.MAX_PART_CHARS;

    /** See {@link EditorOpChunks#MAX_PARTS}. */
    public static final int MAX_PARTS = EditorOpChunks.MAX_PARTS;

    /** See {@link EditorOpChunks#MAX_ARGS_CHARS}. */
    public static final int MAX_ARGS_CHARS = EditorOpChunks.MAX_ARGS_CHARS;

    /** One un-split request. */
    public EditorOpPayload(long requestId, String chapterId, long chapterRevision, String op, String args) {
        this(requestId, chapterId, chapterRevision, op, args, 0);
    }

    /** One chunk of a split request. */
    public EditorOpPayload(long requestId, String chapterId, long chapterRevision, String op, String args,
                           int part, int parts) {
        this(requestId, chapterId, chapterRevision, op, args, parts <= 1 ? 0 : (parts << 8) | (part + 1));
    }

    /** This chunk's index, from 0; 0 for an un-split request. */
    public int part() {
        return chunk == 0 ? 0 : (chunk & 0xff) - 1;
    }

    /** How many chunks the request has; 1 for an un-split request. */
    public int parts() {
        return chunk == 0 ? 1 : chunk >>> 8;
    }

    /**
     * Splits one op into payloads that each fit a packet. A request that fits stays one payload. Throws
     * {@link IllegalArgumentException} with a sentence a UI can show when the args are too large for any packet, or
     * when a chunked request has no request id to key reassembly on.
     */
    public static List<EditorOpPayload> split(long requestId, String chapterId, long chapterRevision, String op,
                                              String args) {
        List<EditorOpChunks.Part> parts = EditorOpChunks.split(requestId, chapterId, chapterRevision, op, args);
        List<EditorOpPayload> out = new ArrayList<>(parts.size());
        for (EditorOpChunks.Part part : parts) {
            out.add(new EditorOpPayload(part.requestId(), part.chapterId(), part.chapterRevision(), part.op(),
                    part.args(), part.chunk()));
        }
        return out;
    }
}
