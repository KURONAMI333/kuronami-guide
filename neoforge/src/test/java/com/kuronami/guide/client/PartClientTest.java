package com.kuronami.guide.client;

import com.kuronami.guide.api.client.PartContext;
import com.kuronami.guide.network.PartDataPayload;
import com.kuronami.guide.network.PartDataRequestPayload;
import com.kuronami.guide.network.PartTagBytes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The client's page-open asking: the wire caps are honoured before anything is sent, a bare piece id files
 *  under its full form, and an answer to an older opening never lands. */
class PartClientTest {

    private final List<PartDataRequestPayload> sent = new ArrayList<>();
    private Consumer<PartDataRequestPayload> previous;

    @BeforeEach
    void capture() {
        PartClient.clear();
        previous = PartClient.requestSender;
        PartClient.requestSender = sent::add;
    }

    @AfterEach
    void restore() {
        PartClient.requestSender = previous;
        PartClient.clear();
    }

    private static PageDoc.PartRow row(String target) {
        return new PageDoc.PartRow(target, Map.of());
    }

    @Test
    void asksForAtMostSixteenPieces() {
        List<PageDoc.PartRow> rows = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            rows.add(row("test:p" + i));
        }
        PartClient.requestPage("guide:a", rows, null);
        assertEquals(1, sent.size());
        assertEquals(16, sent.get(0).parts().size(), "the rest are not asked for, not failed");
        assertEquals("test:p0", sent.get(0).parts().get(0).id());
        assertEquals("test:p15", sent.get(0).parts().get(15).id());
    }

    @Test
    void skipsEntriesPastTheWireCaps() {
        List<PageDoc.PartRow> rows = List.of(
                row("test:" + "x".repeat(260)),
                new PageDoc.PartRow("test:big", Map.of("k", "x".repeat(5000))),
                row("test:ok"));
        PartClient.requestPage("guide:a", rows, null);
        assertEquals(1, sent.size());
        assertEquals(1, sent.get(0).parts().size(), "only the entry under both caps is sent");
        assertEquals("test:ok", sent.get(0).parts().get(0).id());
    }

    @Test
    void aPagePastTheWireCapIsNotAskedForAtAll() {
        PartClient.requestPage("p".repeat(600), List.of(row("test:ok")), null);
        assertTrue(sent.isEmpty());
    }

    @Test
    void aBareIdIsAskedAndFiledAsItsFullForm() {
        Map<String, String> args = Map.of("k", "v");
        PartClient.requestPage("guide:a", List.of(new PageDoc.PartRow("foo", args)), null);
        assertEquals(1, sent.size());
        PartDataRequestPayload asked = sent.get(0);
        assertEquals("minecraft:foo", asked.parts().get(0).id());

        CompoundTag data = new CompoundTag();
        data.putInt("count", 9);
        PartClient.onData(new PartDataPayload("guide:a", asked.generation(), List.of(
                new PartDataPayload.Entry("minecraft:foo",
                        PartTagBytes.toBytes(PartTagBytes.tagOf(args)),
                        PartTagBytes.toBytes(data)))));
        assertEquals(9, PartClient.dataFor("guide:a", "foo", args).getInt("count"),
                "the page reads the answer under the bare id it wrote");
        assertEquals(9, PartClient.dataFor("guide:a", "minecraft:foo", args).getInt("count"));

        sent.clear();
        PartClient.requestRefresh(new PartContext("guide:a", ResourceLocation.parse("minecraft:foo"),
                args, new CompoundTag()));
        assertEquals(1, sent.size());
        assertEquals("minecraft:foo", sent.get(0).parts().get(0).id());
        assertEquals(asked.generation(), sent.get(0).generation(), "a refresh rides the opening's generation");
    }

    @Test
    void anAnswerToAnOlderOpeningIsDropped() {
        PartClient.requestPage("guide:a", List.of(row("test:p")), null);
        long firstGeneration = sent.get(0).generation();
        PartClient.requestPage("guide:a", List.of(row("test:p")), null);
        long secondGeneration = sent.get(1).generation();

        CompoundTag stale = new CompoundTag();
        stale.putInt("count", 1);
        PartClient.onData(new PartDataPayload("guide:a", firstGeneration, List.of(
                new PartDataPayload.Entry("test:p", new byte[0], PartTagBytes.toBytes(stale)))));
        assertTrue(PartClient.dataFor("guide:a", "test:p", Map.of()).isEmpty(),
                "the slow answer to the first opening does not land");

        CompoundTag fresh = new CompoundTag();
        fresh.putInt("count", 2);
        PartClient.onData(new PartDataPayload("guide:a", secondGeneration, List.of(
                new PartDataPayload.Entry("test:p", new byte[0], PartTagBytes.toBytes(fresh)))));
        assertEquals(2, PartClient.dataFor("guide:a", "test:p", Map.of()).getInt("count"));
    }

    @Test
    void forgetPageDropsSnapshotsAndStaleAnswers() {
        CompoundTag data = new CompoundTag();
        data.putInt("k", 7);
        long before = PartClient.dataGeneration();
        // no opening was asked, so the current generation is 0 and this answer lands
        PartClient.onData(new PartDataPayload("guide:closed", List.of(new PartDataPayload.Entry(
                "minecraft:x", PartTagBytes.toBytes(PartTagBytes.tagOf(Map.of())),
                PartTagBytes.toBytes(data)))));
        assertEquals(7, PartClient.dataFor("guide:closed", "minecraft:x", Map.of()).getInt("k"));
        assertTrue(PartClient.dataGeneration() > before, "filing an answer moves the data generation");

        PartClient.forgetPage("guide:closed");
        assertTrue(PartClient.dataFor("guide:closed", "minecraft:x", Map.of()).isEmpty(),
                "the closed page's snapshots are gone");
        assertTrue(PartClient.dataGeneration() > before, "forgetting a page moves the data generation");

        // an answer to the forgotten opening carries the old generation and is dropped whole
        PartClient.onData(new PartDataPayload("guide:closed", List.of(new PartDataPayload.Entry(
                "minecraft:x", PartTagBytes.toBytes(PartTagBytes.tagOf(Map.of())),
                PartTagBytes.toBytes(data)))));
        assertTrue(PartClient.dataFor("guide:closed", "minecraft:x", Map.of()).isEmpty(),
                "a late answer does not resurrect the closed page's data");
    }
}
