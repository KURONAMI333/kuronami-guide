package com.kuronami.guide.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.kuronami.guide.Constants;
import com.kuronami.guide.platform.Services;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Server settings ({@code config/kuronami_guide-server.json}), read once and rewritten nowhere (2026-10-20).
 * {@code give_book_on_first_join} defaults to {@code false} so first-join book delivery is opt-in; packs that want a
 * starter book handed out automatically set {@code "give_book_on_first_join": true} explicitly.
 */
public final class ServerConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Boolean giveBook;
    private static Boolean dropBook;
    /** The highest permission level a reward's command may run with; a data pack cannot raise it (2026-10-22). */
    private static Integer rewardCommandPermission;
    /** Write the grouped validation report into the world folder at load (2026-10-22). */
    private static Boolean validationReport;

    private ServerConfig() {
    }

    public static boolean giveBookOnFirstJoin() {
        load();
        return giveBook;
    }

    /** Drop a guide book at the death spot, so a player who lost theirs can pick it up again (2026-10-22). */
    public static boolean dropBookOnDeath() {
        load();
        return dropBook;
    }

    /**
     * The cap on a reward command's {@code permission_level} (2026-10-22 release review). Default 2: a data pack or an
     * editor cannot hand out level-4 commands unless the server owner raises this.
     */
    public static int rewardCommandPermission() {
        load();
        return rewardCommandPermission;
    }

    /**
     * Whether loading the pack writes {@code kguide_validation.txt} into the world folder. Default on: the chat
     * and log only carry the first lines of each chapter, and a pack author needs the whole list.
     */
    public static boolean validationReport() {
        load();
        return validationReport;
    }

    private static void load() {
        if (giveBook != null && dropBook != null && rewardCommandPermission != null && validationReport != null) {
            return;
        }
        Path file = Services.PLATFORM.getGameDir().resolve("config").resolve("kuronami_guide-server.json");
        boolean give = false;
        boolean drop = false;
        boolean report = true;
        int rewardPermission = com.kuronami.guide.progress.RewardPermission.DEFAULT;
        List<String> reset = new ArrayList<>();
        try {
            if (Files.isRegularFile(file)) {
                JsonObject o = GSON.fromJson(Files.readString(file), JsonObject.class);
                if (o != null) {
                    Values values = valuesOf(o, reset);
                    give = values.giveBook();
                    drop = values.dropBook();
                    rewardPermission = values.rewardPermission();
                    report = values.validationReport();
                }
            } else {
                // write the defaults so every option is discoverable
                JsonObject o = new JsonObject();
                o.addProperty("give_book_on_first_join", give);
                o.addProperty("drop_book_on_death", drop);
                o.addProperty("reward_command_permission_level", rewardPermission);
                o.addProperty("validation_report", report);
                Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(o));
            }
        } catch (IOException | RuntimeException e) {
            Constants.LOG.warn("Could not read {}; using the defaults", file, e);
        }
        if (!reset.isEmpty()) {
            // one line for the whole file: which keys fell back, not one warning per key
            Constants.LOG.warn("Ignored {} unreadable key(s) in {}; using the default for: {}",
                    reset.size(), file, String.join(", ", reset));
        }
        giveBook = give;
        dropBook = drop;
        rewardCommandPermission = rewardPermission;
        validationReport = report;
    }

    /** The settings in one parsed file; a broken value leaves its key at the default and is named in {@code reset}. */
    static Values valuesOf(JsonObject o, List<String> reset) {
        boolean give = false;
        boolean drop = false;
        boolean report = true;
        int permission = com.kuronami.guide.progress.RewardPermission.DEFAULT;
        if (o.has("give_book_on_first_join")) {
            try {
                give = o.get("give_book_on_first_join").getAsBoolean();
            } catch (RuntimeException e) {
                reset.add("give_book_on_first_join");
            }
        }
        if (o.has("drop_book_on_death")) {
            try {
                drop = o.get("drop_book_on_death").getAsBoolean();
            } catch (RuntimeException e) {
                reset.add("drop_book_on_death");
            }
        }
        if (o.has("reward_command_permission_level")) {
            try {
                permission = com.kuronami.guide.progress.RewardPermission.cap(
                        o.get("reward_command_permission_level").getAsInt(),
                        com.kuronami.guide.progress.RewardPermission.MAX);
            } catch (RuntimeException e) {
                reset.add("reward_command_permission_level");
            }
        }
        if (o.has("validation_report")) {
            try {
                report = o.get("validation_report").getAsBoolean();
            } catch (RuntimeException e) {
                reset.add("validation_report");
            }
        }
        return new Values(give, drop, permission, report);
    }

    record Values(boolean giveBook, boolean dropBook, int rewardPermission, boolean validationReport) {
    }

    /** Data packs or a new world are not a reason to re-read; only the next game start is. */
    public static void reload() {
        giveBook = null;
        dropBook = null;
        rewardCommandPermission = null;
        validationReport = null;
    }
}
