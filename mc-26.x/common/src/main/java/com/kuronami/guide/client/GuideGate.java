package com.kuronami.guide.client;

import java.util.function.BooleanSupplier;

/** The decision that keeps the book closed, shared by every route in so the gate cannot drift apart. */
final class GuideGate {

    private GuideGate() {
    }

    /** Short-circuits: a pack that disabled the book must not also play the locked toast. */
    static boolean refuse(BooleanSupplier disabled, BooleanSupplier locked) {
        return disabled.getAsBoolean() || locked.getAsBoolean();
    }
}
