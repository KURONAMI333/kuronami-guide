package com.kuronami.guide.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The part-data request survives the wire with and without the block the page was opened from. */
class PartDataRequestPayloadTest {

    private static PartDataRequestPayload roundTrip(PartDataRequestPayload payload) {
        ByteBuf buf = Unpooled.buffer();
        try {
            PartDataRequestPayload.STREAM_CODEC.encode(buf, payload);
            PartDataRequestPayload back = PartDataRequestPayload.STREAM_CODEC.decode(buf);
            assertEquals(0, buf.readableBytes(), "bytes left after decoding");
            return back;
        } finally {
            buf.release();
        }
    }

    @Test
    void keepsTheOriginBlock() {
        byte[] args = {1, 2, 3};
        PartDataRequestPayload back = roundTrip(new PartDataRequestPayload("guide:a",
                List.of(new PartDataRequestPayload.Entry("ns:part", args)), Optional.of(new BlockPos(12, -40, 300))));
        assertEquals("guide:a", back.page());
        assertEquals("ns:part", back.parts().get(0).id());
        assertArrayEquals(args, back.parts().get(0).args());
        assertEquals(Optional.of(new BlockPos(12, -40, 300)), back.origin());
    }

    @Test
    void keepsNoOrigin() {
        PartDataRequestPayload back = roundTrip(new PartDataRequestPayload("guide:a", List.of(), Optional.empty()));
        assertEquals(Optional.empty(), back.origin());
    }

    @Test
    void keepsTheGeneration() {
        PartDataRequestPayload back = roundTrip(new PartDataRequestPayload("guide:a", 9007199254740993L,
                List.of(new PartDataRequestPayload.Entry("ns:part", new byte[]{5})), Optional.empty()));
        assertEquals(9007199254740993L, back.generation(), "a generation past double precision survives the wire");
        assertEquals(0L, new PartDataRequestPayload("guide:a", List.of(), Optional.empty()).generation());
    }

    @Test
    void answerKeepsTheGeneration() {
        ByteBuf buf = Unpooled.buffer();
        try {
            PartDataPayload payload = new PartDataPayload("guide:a", 4242L,
                    List.of(new PartDataPayload.Entry("ns:part", new byte[]{1}, new byte[]{2, 3})));
            PartDataPayload.STREAM_CODEC.encode(buf, payload);
            PartDataPayload back = PartDataPayload.STREAM_CODEC.decode(buf);
            assertEquals(0, buf.readableBytes(), "bytes left after decoding");
            assertEquals("guide:a", back.page());
            assertEquals(4242L, back.generation());
            assertEquals("ns:part", back.parts().get(0).id());
            assertArrayEquals(new byte[]{2, 3}, back.parts().get(0).data());
        } finally {
            buf.release();
        }
        assertEquals(0L, new PartDataPayload("guide:a", List.of()).generation());
    }

    @Test
    void nullOriginReadsAsEmpty() {
        assertEquals(Optional.empty(), new PartDataRequestPayload("guide:a", List.of(), null).origin());
    }
}
