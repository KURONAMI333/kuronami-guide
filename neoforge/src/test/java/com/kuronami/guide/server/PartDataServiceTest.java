package com.kuronami.guide.server;

import com.kuronami.guide.network.PartTagBytes;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The data caps: oversize data is replaced by an empty tag, never sent. */
class PartDataServiceTest {

    @AfterEach
    void cleanUp() {
        PartDataService.OVERSIZE_LOGGED.clear();
    }

    private static CompoundTag bigTag() {
        CompoundTag tag = new CompoundTag();
        byte[] blob = new byte[PartTagBytes.MAX_DATA_BYTES];
        Arrays.fill(blob, (byte) 7);
        tag.put("blob", new ByteArrayTag(blob));
        return tag;
    }

    @Test
    void smallTagPassesThrough() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("n", 3);
        assertEquals(3, PartDataService.sanitize("test:small", tag).getInt("n"));
    }

    @Test
    void oversizeTagBecomesEmpty() {
        CompoundTag clean = PartDataService.sanitize("test:big", bigTag());
        assertTrue(clean.isEmpty());
        assertTrue(PartDataService.OVERSIZE_LOGGED.contains("test:big"));
    }
}
