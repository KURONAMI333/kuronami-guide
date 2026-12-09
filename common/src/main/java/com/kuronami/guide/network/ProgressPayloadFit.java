package com.kuronami.guide.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

/**
 * Fits the progress JSON into one progress packet by cutting the oldest entries of its {@code recent} list (2026-10-24).
 * {@code recent} is the display-only history of finished quests, so it is the one part that can go without losing
 * progress; {@code completed}, {@code tasks}, {@code xp}, claims and stages stay as they are. Restriction hints are
 * cut first by {@link com.kuronami.guide.progress.HintLimits}, and when the data alone is already over the limit no
 * hint fits anyway, so cutting {@code recent} is the next step.
 * <p>
 * Minecraft-free so the size rules can be tested without the game.
 */
public final class ProgressPayloadFit {

    /**
     * What to send, and what was cut to get there.
     *
     * @param json          the progress JSON to send; {@code recent} is shortened when the fit needed it
     * @param data          gzip of {@code json}
     * @param droppedRecent how many of the oldest {@code recent} entries were left out
     */
    public record Result(JsonObject json, byte[] data, int droppedRecent) {

        /** Whether the data still does not fit: the caller must not send it and keeps its retry instead. */
        public boolean tooLarge(int payloadMax) {
            return data.length > payloadMax;
        }
    }

    private ProgressPayloadFit() {
    }

    /**
     * Returns {@code progress} as it is when its gzip already fits. Otherwise returns a copy with the oldest
     * {@code recent} entries removed one by one until the gzip fits; every other key is copied through untouched. If
     * even an empty {@code recent} list does not fit, the result is marked {@link Result#tooLarge(int)} and the caller
     * falls back to its usual "do not send" path.
     */
    public static Result fit(JsonObject progress, int payloadMax) {
        byte[] data = compress(progress.toString());
        if (data.length <= payloadMax) {
            return new Result(progress, data, 0);
        }
        JsonArray recent = recent(progress);
        if (recent == null || recent.isEmpty()) {
            return new Result(progress, data, 0);
        }
        // the list is newest first, so the oldest entry is the last one. Keeping fewer entries can only shrink
        // the text, so the kept count is found by binary search: a few compressions of the whole book, not one
        // per dropped entry on the tick that retries (2026-12-09 review A4).
        JsonObject fitted = progress.deepCopy();
        JsonArray fittedRecent = recent(fitted);
        java.util.List<JsonElement> all = new java.util.ArrayList<>();
        for (JsonElement entry : fittedRecent) {
            all.add(entry);
        }
        int total = all.size();
        byte[] smallest = compress(withRecent(fitted, fittedRecent, all, 0));
        if (smallest.length > payloadMax) {
            return new Result(fitted, smallest, total);
        }
        int keepLo = -1; // known not to fit (the full list, just measured)
        int keepHi = 0; // known to fit (the empty list, just measured)
        byte[] best = smallest;
        while (keepHi - keepLo > 1) {
            int keep = (keepLo + keepHi) / 2;
            byte[] probe = compress(withRecent(fitted, fittedRecent, all, keep));
            if (probe.length <= payloadMax) {
                keepHi = keep;
                best = probe;
            } else {
                keepLo = keep;
            }
        }
        withRecent(fitted, fittedRecent, all, keepHi);
        return new Result(fitted, best, total - keepHi);
    }

    /** Reshapes {@code fitted}'s recent list to its first {@code keep} entries and returns the JSON text. */
    private static String withRecent(JsonObject fitted, JsonArray fittedRecent, java.util.List<JsonElement> all,
                                     int keep) {
        while (fittedRecent.size() > keep) {
            fittedRecent.remove(fittedRecent.size() - 1);
        }
        while (fittedRecent.size() < keep) {
            fittedRecent.add(all.get(fittedRecent.size()));
        }
        return fitted.toString();
    }

    private static JsonArray recent(JsonObject progress) {
        JsonElement recent = progress.get("recent");
        return recent != null && recent.isJsonArray() ? recent.getAsJsonArray() : null;
    }

    /** Gzip of the progress JSON; the node keys repeat a lot, so this is far smaller than the text. */
    public static byte[] compress(String json) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return out.toByteArray();
    }
}
