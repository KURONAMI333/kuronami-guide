package com.kuronami.guide;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.loading.LoadingModList;

import java.util.List;
import java.util.Map;

/**
 * Plain JUnit has no mod list, but NeoForge's FeatureFlagLoader dereferences one while the vanilla registries
 * bootstrap (Blocks, FeatureFlags, MinecraftServer all reach it). An empty list is enough: no mod feature flags
 * get loaded, and the vanilla bootstrap then runs as it would on a dedicated server without mods.
 */
public final class McBootstrap {

    private static boolean done;

    private McBootstrap() {
    }

    public static synchronized void ensure() {
        if (done) {
            return;
        }
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        // Without FML's launch, no game version is set and entity registration fails on it.
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        done = true;
    }
}
