package com.kuronami.guide.network;

import net.minecraft.nbt.StringTag;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The bytes one page-part tag travels as: a {@link CompoundTag} written with {@link NbtIo}, so a payload carries
 * plain NBT and nothing Guide-private. Unreadable bytes read as an empty tag — a broken snapshot is an empty
 * snapshot, never an exception on the wire path.
 */
public final class PartTagBytes {

    /** The most bytes one part's data snapshot may occupy on the wire; larger snapshots answer empty. */
    public static final int MAX_DATA_BYTES = 32 * 1024;

    /** The most bytes one part request's arguments may occupy. */
    public static final int MAX_ARGS_BYTES = 4 * 1024;

    /** The most pieces one page request (or one answer) may carry. */
    public static final int MAX_PARTS = 16;

    private PartTagBytes() {
    }

    /** The bytes of one tag (an empty tag for null). */
    public static byte[] toBytes(CompoundTag tag) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            NbtIo.writeAnyTag(tag == null ? new CompoundTag() : tag, new DataOutputStream(bytes));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return bytes.toByteArray();
    }

    /** The tag in {@code bytes}, or an empty tag when there are no bytes or they are not a readable tag. The
     *  accounter is bounded (never {@link NbtAccounter#unlimitedHeap()}): bytes past the data cap plus headroom
     *  read as empty, and the parse quota is twice the cap, so a crafted tag cannot spend unbounded heap. */
    public static CompoundTag fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_DATA_BYTES + 8 * 1024) {
            return new CompoundTag();
        }
        try {
            Tag tag = NbtIo.readAnyTag(new DataInputStream(new ByteArrayInputStream(bytes)),
                    NbtAccounter.create(2L * MAX_DATA_BYTES + 8 * 1024));
            return tag instanceof CompoundTag compound ? compound : new CompoundTag();
        } catch (IOException | RuntimeException unreadable) {
            return new CompoundTag();
        }
    }

    /** The string entries of {@code tag} as a map (non-string entries are left out). */
    public static Map<String, String> stringMap(CompoundTag tag) {
        Map<String, String> out = new LinkedHashMap<>();
        if (tag != null) {
            for (String key : tag.keySet()) {
                if (tag.get(key) instanceof StringTag) {
                    out.put(key, tag.getStringOr(key, ""));
                }
            }
        }
        return out;
    }

    /** {@code args} as a tag of string entries. */
    public static CompoundTag tagOf(Map<String, String> args) {
        CompoundTag tag = new CompoundTag();
        if (args != null) {
            args.forEach((key, value) -> {
                if (key != null) {
                    tag.putString(key, value == null ? "" : value);
                }
            });
        }
        return tag;
    }
}
