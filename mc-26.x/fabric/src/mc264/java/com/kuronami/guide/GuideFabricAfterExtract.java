package com.kuronami.guide;

import com.kuronami.guide.client.GuideHoldHud;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * The hold-ring hook for 26.4, whose after-extract event carries neither the mouse position nor the tick
 * delta; the handler still tracks the scaled mouse position. The up-to-26.3 shape lives in the mcPre264 copy.
 */
final class GuideFabricAfterExtract {

    private GuideFabricAfterExtract() {
    }

    static void register(Screen screen) {
        // the hold ring beside the pointer while a screen is open (the HUD layers do not draw under a screen)
        ScreenEvents.afterExtract(screen).register((opened, graphics) -> {
            Minecraft client = Minecraft.getInstance();
            int mouseX = (int) client.mouseHandler.getScaledXPos(client.getWindow());
            int mouseY = (int) client.mouseHandler.getScaledYPos(client.getWindow());
            GuideHoldHud.renderScreen(graphics, mouseX, mouseY);
        });
    }
}
