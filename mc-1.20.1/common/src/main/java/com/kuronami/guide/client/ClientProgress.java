package com.kuronami.guide.client;

import com.kuronami.guide.progress.BarrierRule;

import java.util.Set;

/**
 * Wave 1 (1.20.1) placeholder for the client progress seam. The real {@code ClientProgress} holds the client's
 * copy of the server-sent progress view and the bundle model, and lands with the loader port in Wave 2; until
 * then the two pure readers the index and the barrier copy consult answer from empty sets: nothing is completed,
 * no stage is granted, and no chapter is marked always-hidden. Wave 2 restores the sent sets, so those answers
 * then match the server's exactly.
 */
public final class ClientProgress {

    private ClientProgress() {
    }

    /** The client's copy of a quest barrier, judged against the (here empty) sent sets. */
    public static boolean barrierAllows(String mode, String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        return BarrierRule.allows(mode, key, Set.of(), Set.of());
    }

    /** A chapter the pack marks {@code visibility.always_hidden}: read from the bundle, not from progress. */
    public static boolean chapterAlwaysHidden(String id) {
        return false;
    }
}
