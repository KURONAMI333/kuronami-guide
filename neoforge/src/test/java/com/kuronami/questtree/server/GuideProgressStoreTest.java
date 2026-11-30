package com.kuronami.questtree.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.state.GuideState;
import com.kuronami.questtree.data.SavedDataFiles;
import com.kuronami.questtree.progress.PlayerProgress;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
        assertTrue(data.contains("buckets"), "each bucket is its own compound, not one capped string");
        assertFalse(data.contains("state"), "the single-string record is gone");
        assertFalse(data.contains("v1_mirror"), "no v1 working record is written any more");
        assertFalse(data.contains("teams"), "the old v1 file shape is not written");

        GuideProgressStore loaded = SavedDataFiles.read(file, GuideProgressStore::load, null);
        assertEquals(5, loaded.state().task(ACTOR, "test:p1/a", GuideState.Scope.TEAM, 0, 0));
        assertEquals(new GuideState.StepTime(10, 20),
                loaded.state().stageTime(ACTOR, "test:p1/a", GuideState.Scope.TEAM, 0));
        assertEquals("team", loaded.state().teamOf("player"));
    }

    @Test
    void aStateLargerThanOneWriteUtfStringSurvivesTheRoundTrip() throws IOException {
        GuideProgressStore store = new GuideProgressStore();
        GuideState state = store.state();
        for (int i = 0; i < 400; i++) {
            String item = "test:p1/item_" + String.format("%04d", i);
            for (int task = 0; task < 12; task++) {
                state.setTask(ACTOR, item, GuideState.Scope.TEAM, 0, task, 1234567L + i * 10 + task);
            }
            state.claimReward(ACTOR, item, GuideState.Scope.TEAM, item + "#0");
        }
        store.setDirty();
        Path file = dir.resolve("large.dat");
        store.save(file.toFile(), null);
        GuideProgressStore loaded = SavedDataFiles.read(file, GuideProgressStore::load, null);
        assertEquals(1234567L + 399 * 10 + 11,
                loaded.state().task(ACTOR, "test:p1/item_0399", GuideState.Scope.TEAM, 0, 11));
        assertTrue(loaded.state().rewardClaimed(ACTOR, "test:p1/item_0399", GuideState.Scope.TEAM,
                "test:p1/item_0399#0"));
    }

    @Test
    void anUnreadableMainFileRecoversTheBackup() throws IOException {
        Path file = dir.resolve("recover.dat");
        storeWith("test:p1/a").save(file.toFile(), null);
        java.nio.file.Files.copy(file, SavedDataFiles.backupPath(file));

        CompoundTag old = new CompoundTag();
        old.putString("state", "not json");
        CompoundTag root = new CompoundTag();
        root.put("data", old);
        NbtIo.writeCompressed(root, file);

        GuideProgressStore loaded = SavedDataFiles.read(file, GuideProgressStore::load, null);
        assertNotNull(loaded, "the backup is read when the main file cannot be decoded");
        assertEquals(5, loaded.state().task(ACTOR, "test:p1/a", GuideState.Scope.TEAM, 0, 0));
        assertTrue(java.nio.file.Files.isRegularFile(file), "the backup was copied back over the main file");
    }

    @Test
    void anUnreadableSaveIsKeptAsideBeforeANewOneIsWritten() throws IOException {
        Path file = dir.resolve("corrupt.dat");
        CompoundTag old = new CompoundTag();
        old.putString("state", "not json");
        CompoundTag root = new CompoundTag();
        root.put("data", old);
        NbtIo.writeCompressed(root, file);

        // load throws; SavedDataFiles keeps the broken bytes aside and leaves the caller to start empty
        assertNull(SavedDataFiles.read(file, GuideProgressStore::load, null));
        GuideProgressStore loaded = new GuideProgressStore();
        assertEquals(0, loaded.state().knownItems(ACTOR, GuideState.Scope.TEAM).size(),
                "an unreadable record starts empty instead of being trusted");
        loaded.setDirty();
        loaded.save(file.toFile(), null);
        assertTrue(java.nio.file.Files.list(dir).anyMatch(p -> p.getFileName().toString().contains(".corrupt-")),
                "the old bytes were renamed aside, not silently overwritten");
        assertTrue(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data").contains("buckets"));
    }

    @Test
    void readingAViewDoesNotCreateEmptyItemRecords() {
        GuideData data = GuideDataReader.read("t",
                Map.of("books/main.json", "{\"values\":{}}"),
                Map.of("chapters/p1.json", """
                        {"book":"t:main","items":{
                          "a":{"stages":[{"tasks":[{"type":"checkmark"}]}]},
                          "b":{"stages":[{"tasks":[{"type":"checkmark"}]}]}}}
                        """));
        ProgressData.installGuide(data, Set.of());
        JsonObject chapter = new JsonObject();
        JsonObject nodes = new JsonObject();
        nodes.add("a", new JsonObject());
        nodes.add("b", new JsonObject());
        chapter.add("nodes", nodes);
        JsonObject chapters = new JsonObject();
        chapters.add("t:p1", chapter);
        ProgressData.installPack(ProgressData.packOf(chapters, new JsonObject(), new JsonArray(),
                new JsonObject(), new JsonArray()), Map.of(), Set.of(), List.of(), Map.of());

        GuideProgressStore store = new GuideProgressStore();
        PlayerProgress view = GuideProgressView.of(store.state(), ACTOR);
        assertFalse(view.completed.contains("t:p1/a"));
        assertTrue(view.claimedRewards.isEmpty());
        assertEquals(0, store.state().knownItems(ACTOR, GuideState.Scope.TEAM).size(),
                "reading a tile must not write an empty progress record into the save");
    }

    @Test
    void theV1CopyCarriesTheRepeatAndChapterFields() {
        java.util.UUID player = java.util.UUID.fromString("11111111-1111-1111-1111-111111111111");
        java.util.UUID teamId = java.util.UUID.fromString("22222222-2222-2222-2222-222222222222");
        GuideState.Actor actor = new GuideState.Actor(player.toString(), teamId.toString(), "world");
        GuideProgressStore store = new GuideProgressStore();
        GuideState state = store.state();
        state.setOwner(player.toString(), teamId.toString());
        state.setOwner(teamId.toString(), teamId.toString());
        state.setRepeats(actor, "test:p1/a", GuideState.Scope.TEAM, 3);
        state.setCooldown(actor, "test:p1/a", GuideState.Scope.TEAM, 0, 1234L);
        state.setResetAt(actor, "test:p1/a", GuideState.Scope.TEAM, 0, 7L);
        state.setChapterOpen(actor, GuideState.Scope.TEAM, "test:p1/c", false);

        var copy = store.copyData();
        var team = copy.teams.get(teamId);
        assertNotNull(team);
        assertEquals(3, team.shared.repeats.get("test:p1/a"));
        assertEquals(1234L, team.shared.cooldown.get("test:p1/a"));
        assertEquals(7L, team.shared.resetAt.get("test:p1/a"));
        assertEquals(false, team.shared.chapterOpen.get("test:p1/c"));
    }
}
