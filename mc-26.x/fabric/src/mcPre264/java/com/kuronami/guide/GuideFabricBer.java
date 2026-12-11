package com.kuronami.guide;

import com.kuronami.guide.client.TaskScreenRenderer;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;

/**
 * The task screen renderer registration up to 26.3. Fabric's 26.4 dropped this registry class along with
 * Minecraft's own move to registry-based renderer providers; the 26.4 copy registers into that registry.
 */
final class GuideFabricBer {

    private GuideFabricBer() {
    }

    static void register() {
        BlockEntityRendererRegistry.register(GuideFabric.SCREEN_BE, TaskScreenRenderer::new);
    }
}
