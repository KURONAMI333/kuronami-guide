package com.kuronami.guide;

import com.kuronami.guide.client.ProgressHud;
import com.kuronami.guide.client.RestrictionCue;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;

/**
 * The HUD layer registration up to 26.3, whose {@code HudElement} still receives a delta tracker.
 * The 26.4 shape lives in the mc264 copy.
 */
final class GuideFabricHud {

    private GuideFabricHud() {
    }

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "hud"),
                (graphics, delta) -> ProgressHud.render(graphics));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "restriction"),
                (graphics, delta) -> RestrictionCue.render(graphics));
    }
}
