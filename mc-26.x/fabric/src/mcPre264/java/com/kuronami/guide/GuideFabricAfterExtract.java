package com.kuronami.guide;

import com.kuronami.guide.client.GuideHoldHud;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screens.Screen;

/**
 * The hold-ring hook up to 26.3, whose after-extract event still carries the mouse position.
 * The 26.4 shape lives in the mc264 copy.
 */
final class GuideFabricAfterExtract {

    private GuideFabricAfterExtract() {
    }

    static void register(Screen screen) {
        // the hold ring beside the pointer while a screen is open (the HUD layers do not draw under a screen)
        ScreenEvents.afterExtract(screen).register((opened, graphics, mouseX, mouseY, tickDelta) ->
                GuideHoldHud.renderScreen(graphics, mouseX, mouseY));
    }
}
