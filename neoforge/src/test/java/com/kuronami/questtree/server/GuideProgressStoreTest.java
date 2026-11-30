package com.kuronami.questtree.server;

import com.kuronami.guide.state.GuideState;
import com.kuronami.questtree.data.SavedDataFiles;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stage 1c-2: the new {@code kuronami_guide_state} file saves and reloads the GuideState record. */
class GuideProgressStoreTest {

    private static final GuideState.Actor ACTOR = new GuideState.Actor("player", "team", "world");

    @BeforeAll
    static void gameVersion() {
        SharedConstants.tryDetectVersion();
    }

    @TempDir
    Path dir;

    private static GuideProgressStore storeWith(String item) {
        GuideProgressStore store = new GuideProgressStore();
        GuideState state = store.state();
        state.setTask(ACTOR, item, GuideState.Scope.TEAM, 0, 0, 5);
        state.markStageDone(ACTOR, item, GuideState.Scope.TEAM, 0, new GuideState.Time(10, 20));
        state.setOwner("player", "team");
        store.setDirty();
        return store;
    }

    @Test
    void theNewFileRoundTripsWithoutTheOldV1Record() throws IOException {
        Path file = dir.resolve("kuronami_guide_state.dat");
        storeWith("test:p1/a").save(file.toFile(), null);

        CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        CompoundTag data = root.getCompound("data");
        assertTrue(data.contains("state"));
        assertTrue(data.contains("v1_mirror"), "the engine's working copy is kept until partition D");
        assertFalse(data.contains("teams"), "the old v1 file shape is not written");

        GuideProgressStore loaded = SavedDataFiles.read(file, GuideProgressStore::load, null);
        assertEquals(5, loaded.state().task(ACTOR, "test:p1/a", GuideState.Scope.TEAM, 0, 0));
        assertEquals(new GuideState.StepTime(10, 20),
                loaded.state().stageTime(ACTOR, "test:p1/a", GuideState.Scope.TEAM, 0));
        assertEquals("team", loaded.state().teamOf("player"));
    }
}
