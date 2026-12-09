package com.kuronami.guide.server;

import com.kuronami.guide.McBootstrap;
import net.minecraft.server.dedicated.DedicatedServer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stopping the server drops the runtime state that must not outlive it into the next world. */
class ServerStoppingClearsStateTest {

    @SuppressWarnings("unchecked")
    @Test
    void onServerStoppingClearsStaticState() throws Exception {
        McBootstrap.ensure(); // loading MinecraftServer reaches the vanilla registries
        Field failedTasks = ProgressService.class.getDeclaredField("FAILED_ADDON_TASKS");
        failedTasks.setAccessible(true);
        Set<String> failed = (Set<String>) failedTasks.get(null);
        failed.add("test:type");

        Field filters = ProgressService.class.getDeclaredField("NBT_FILTERS");
        filters.setAccessible(true);
        Map<String, Optional<?>> nbtFilters = (Map<String, Optional<?>>) filters.get(null);
        nbtFilters.put("k", Optional.empty());

        Field rewarded = Rewards.class.getDeclaredField("FAILED");
        rewarded.setAccessible(true);
        RewardAttempts attempts = (RewardAttempts) rewarded.get(null);
        assertTrue(attempts.first("node#0"));
        assertFalse(attempts.first("node#0"));

        Field warned = Rewards.class.getDeclaredField("CURRENCY_WARNED");
        warned.setAccessible(true);
        ((AtomicBoolean) warned.get(null)).set(true);

        Field current = GuideProgressStore.class.getDeclaredField("currentServer");
        current.setAccessible(true);
        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        // MinecraftServer is abstract; a concrete subclass instance stands in (no constructor runs).
        current.set(null, unsafe.allocateInstance(DedicatedServer.class));

        ProgressService.onServerStopping();

        assertTrue(failed.isEmpty(), "failed addon tasks are forgotten");
        assertTrue(nbtFilters.isEmpty(), "nbt filters are forgotten");
        assertTrue(attempts.first("node#0"), "failed rewards are forgotten");
        assertFalse(((AtomicBoolean) warned.get(null)).get(), "the currency warning can fire again");
        assertNull(current.get(null), "the stopped server is no longer held");
    }
}
