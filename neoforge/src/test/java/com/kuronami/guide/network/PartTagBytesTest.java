package com.kuronami.guide.network;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bounded tag reader behind both part wires: oversized or unreadable bytes read as an empty tag. */
class PartTagBytesTest {

    @Test
    void aSmallTagRoundTrips() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("count", 7);
        tag.putString("label", "rings");
        CompoundTag back = PartTagBytes.fromBytes(PartTagBytes.toBytes(tag));
        assertEquals(7, back.getInt("count"));
        assertEquals("rings", back.getString("label"));
    }

    @Test
    void nullAndEmptyReadAsEmpty() {
        assertTrue(PartTagBytes.fromBytes(null).isEmpty());
        assertTrue(PartTagBytes.fromBytes(new byte[0]).isEmpty());
    }

    @Test
    void unreadableBytesReadAsEmpty() {
        assertTrue(PartTagBytes.fromBytes(new byte[]{1, 2, 3, 4}).isEmpty());
    }

    @Test
    void bytesPastTheDataCapReadAsEmpty() {
        byte[] oversized = new byte[PartTagBytes.MAX_DATA_BYTES + 8 * 1024 + 1];
        Arrays.fill(oversized, (byte) 1);
        assertTrue(PartTagBytes.fromBytes(oversized).isEmpty(),
                "bytes past the cap plus headroom are refused before any parse");
    }

    @Test
    void aTooDeeplyNestedTagReadsAsEmpty() {
        // A compound holding one list nested 600 deep (the accounter's depth bound is 512): a few KiB of
        // crafted bytes the parser must refuse by counting depth, not by size.
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        bytes.write(0x0A);
        bytes.write(0x00);
        bytes.write(0x00); // root compound, empty name
        bytes.write(0x00);
        bytes.write(0x01);
        bytes.write('a'); // one entry named "a"
        int levels = 600;
        for (int i = 0; i < levels; i++) {
            bytes.write(0x09); // a list of lists...
            bytes.write(0x00);
            bytes.write(0x00);
            bytes.write(0x00);
            bytes.write(0x01); // ...with one element
        }
        bytes.write(0x00); // the innermost list holds no element type...
        bytes.write(0x00);
        bytes.write(0x00);
        bytes.write(0x00);
        bytes.write(0x00); // ...and no elements
        bytes.write(0x00); // end of the root compound
        byte[] crafted = bytes.toByteArray();
        assertTrue(crafted.length <= PartTagBytes.MAX_DATA_BYTES + 8 * 1024,
                "the fixture itself stays under the refuse-before-parse bound: " + crafted.length);
        assertTrue(PartTagBytes.fromBytes(crafted).isEmpty(),
                "a tag nested past the accounter's depth bound reads empty");
    }
}
