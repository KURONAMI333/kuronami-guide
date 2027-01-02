package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure session-scoped stamp slam state and easing math shared across every book shell ({@code book}, {@code scroll},
 * {@code sidebar}, {@code board}). Tracks which entries have already played their first-view stamp slam animation
 * during this session, resets automatically when progress is revoked or the player logs out, and computes the
 * crisp overshoot-and-settle transform without requiring Minecraft on the classpath.
 */
public final class GuideStampEffect {

    /** Total slam duration in seconds: impact at ~0.16s, crisp settle by 0.36s. */
    public static final double DURATION_SEC = 0.36;

    private static final Set<String> PLAYED = ConcurrentHashMap.newKeySet();

    private GuideStampEffect() {
    }

    /** Interpolated visual state of a stamp during its slam animation. */
    public record SlamPose(float scale, float alpha, float rotationDeg, float dustAlpha, boolean finished) {
        public static final SlamPose SETTLED = new SlamPose(1.0f, 1.0f, 0.0f, 0.0f, true);
    }

    /** Drops an entry from the played set if its reached status was revoked, so re-earning replays the slam. */
    public static void syncReached(@Nullable String entryKey, boolean currentlyReached) {
        if (entryKey == null || entryKey.isBlank()) {
            return;
        }
        if (!currentlyReached) {
            PLAYED.remove(entryKey);
        }
    }

    /** Returns true once per session when an entry is reached, shell opening is settled, and stamp animation is on. */
    public static boolean shouldTrigger(@Nullable String entryKey, boolean currentlyReached,
                                        boolean shellOpened, boolean animEnabled) {
        if (!animEnabled || !currentlyReached || !shellOpened || entryKey == null || entryKey.isBlank()) {
            return false;
        }
        return !PLAYED.contains(entryKey);
    }

    /** Records that the stamp slam has been triggered for {@code entryKey} in this session. */
    public static void markPlayed(@Nullable String entryKey) {
        if (entryKey != null && !entryKey.isBlank()) {
            PLAYED.add(entryKey);
        }
    }

    public static boolean isPlayed(@Nullable String entryKey) {
        return entryKey != null && PLAYED.contains(entryKey);
    }

    /** Clears all played stamp keys (called on client logout / disconnect). */
    public static void resetAll() {
        PLAYED.clear();
    }

    /**
     * Evaluates the stamp slam curve at {@code elapsedSec}. When {@code reduceMotion} is true or the duration has
     * elapsed, returns {@link SlamPose#SETTLED}.
     */
    public static SlamPose pose(double elapsedSec, boolean reduceMotion) {
        if (reduceMotion || elapsedSec < 0.0 || elapsedSec >= DURATION_SEC) {
            return SlamPose.SETTLED;
        }
        double t = elapsedSec / DURATION_SEC;
        if (t < 0.45) {
            // Descending strike from 2.25x -> 0.92x with quadratic acceleration
            double p = t / 0.45;
            double easeIn = p * p;
            float scale = (float) (2.25 - (2.25 - 0.92) * easeIn);
            float alpha = (float) Math.min(1.0, 0.35 + 0.65 * p);
            float rot = (float) (-14.0 * (1.0 - easeIn));
            return new SlamPose(scale, alpha, rot, 0.0f, false);
        }
        // Impact rebound 0.92x -> 1.00x with subtle dust ring fade
        double p = (t - 0.45) / 0.55;
        double easeOut = 1.0 - Math.pow(1.0 - p, 3.0);
        float scale = (float) (0.92 + 0.08 * easeOut);
        float dust = (float) ((1.0 - p) * 0.55);
        return new SlamPose(scale, 1.0f, 0.0f, dust, false);
    }
}
