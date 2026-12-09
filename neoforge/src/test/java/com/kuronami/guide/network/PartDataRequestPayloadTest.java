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
    void nullOriginReadsAsEmpty() {
        assertEquals(Optional.empty(), new PartDataRequestPayload("guide:a", List.of(), null).origin());
    }
}
