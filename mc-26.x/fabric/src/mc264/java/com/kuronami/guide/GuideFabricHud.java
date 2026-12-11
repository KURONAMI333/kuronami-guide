package com.kuronami.guide;

import com.kuronami.guide.client.ProgressHud;
import com.kuronami.guide.client.RestrictionCue;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;

/**
 * The HUD layer registration for 26.4, whose {@code HudElement} no longer receives a delta tracker.
 * The up-to-26.3 shape lives in the mcPre264 copy.
 */
final class GuideFabricHud {

    private GuideFabricHud() {
    }

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "hud"),
                graphics -> ProgressHud.render(graphics));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "restriction"),
                graphics -> RestrictionCue.render(graphics));
    }
}
