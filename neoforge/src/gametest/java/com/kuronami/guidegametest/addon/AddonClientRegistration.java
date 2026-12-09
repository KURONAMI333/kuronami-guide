package com.kuronami.guidegametest.addon;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Client-only entry for the trial parts. The subscriber is limited to the client dist, so a dedicated server
 * never loads the drawing half of the addon.
 */
public final class AddonClientRegistration {

    private AddonClientRegistration() {
    }

    @EventBusSubscriber(modid = "kuronami_guide_gametest", value = Dist.CLIENT,
            bus = EventBusSubscriber.Bus.MOD)
    public static final class ClientEvents {

        private ClientEvents() {
        }

        @SubscribeEvent
        public static void clientSetup(FMLClientSetupEvent event) {
            AddonParts.registerAll();
        }
    }
}
