package com.kuronami.guide;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/**
 * Plain JUnit has no game launch behind it, so the vanilla registries stay empty until the server bootstrap
 * runs. {@link #ensure()} runs it once (the same two calls {@code HeadlessApiTest} makes inline); in 1.20.1
 * there is no mod loader list to satisfy for the vanilla bootstrap.
 */
public final class McBootstrap {

    private static boolean done;

    private McBootstrap() {
    }

    public static synchronized void ensure() {
        if (done) {
            return;
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        done = true;
    }
}
