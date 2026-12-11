package com.kuronami.guide.team;

import com.kuronami.guide.Constants;
import com.kuronami.guide.data.SavedDataFiles;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.io.File;

/**
 * KQT's built-in party, saved with the world ({@code data/kuronami_guide_party.dat}) as one JSON string. Only
 * used when FTB Teams is absent; membership from FTB Teams is read through its API instead.
 */
public final class PartyStore extends SavedData {

    private static final String NAME = Constants.MOD_ID + "_party";
    private PartyData data = new PartyData();

    public static PartyStore get(MinecraftServer server) {
        return SavedDataFiles.get(server, NAME, PartyStore::load, PartyStore::new, s -> s.flush(server));
    }

    public PartyData data() {
        return data;
    }

    static PartyStore load(CompoundTag tag, HolderLookup.Provider registries) {
        PartyStore store = new PartyStore();
        if (tag.contains("parties")) {
            try {
                // A compound is the current form; a string is the old whole-record writeUTF, still read for old saves
                // (2026-10-22 release review).
                Tag record = tag.get("parties");
                store.data = record instanceof CompoundTag compound
                        ? PartyData.fromJson(com.kuronami.guide.progress.JsonTags.fromTag(compound).getAsJsonObject())
                        : PartyData.parse(tag.getStringOr("parties", ""));
            } catch (RuntimeException ex) {
                Constants.LOG.error("Could not read parties: {}", ex.toString());
            }
        }
        return store;
    }

    /** Writes this store to its own file when dirty; driven by the server tick through SavedDataFiles. */
    public void flush(MinecraftServer server) {
        SavedDataFiles.saveAtomically(this, SavedDataFiles.path(server, NAME).toFile(), () -> write(new CompoundTag()));
    }

    public CompoundTag write(CompoundTag tag) {
        try {
            // One compound, not one writeUTF string: a long list of parties and invites can pass the 65,535-byte cap.
            tag.put("parties", com.kuronami.guide.progress.JsonTags.toTag(data.toJson()));
        } catch (RuntimeException ex) {
            Constants.LOG.error("Could not write parties: {}", ex.toString());
        }
        return tag;
    }
}
