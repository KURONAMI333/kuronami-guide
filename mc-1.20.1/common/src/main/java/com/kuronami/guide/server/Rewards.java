package com.kuronami.guide.server;

/**
 * Wave 1 (1.20.1) placeholder for the reward bounds seam. The real {@code Rewards} pays rewards out against a
 * live player ({@code ServerPlayer}, {@code ItemStack}) and lands with the loader port in Wave 2; the pure
 * validators here read only its two bounds, kept at the real values so the warnings they emit match 1.21.1.
 */
public final class Rewards {

    /** The most items one {@code item} reward hands out (extra is clamped). */
    public static final int MAX_ITEM_COUNT = 4096;

    /** The most a {@code random_bonus} adds on top of an item reward's count. */
    public static final int MAX_RANDOM_BONUS = 4096;

    private Rewards() {
    }
}
