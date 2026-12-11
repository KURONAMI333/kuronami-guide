package com.kuronami.guide;

import com.kuronami.guide.block.TaskScreenBlockEntity;
import com.kuronami.guide.client.TaskScreenRenderer;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;

import java.util.Objects;

/**
 * The task screen renderer registration for 26.4, where renderer providers live in Minecraft's client
 * registry (keyed by the block entity type's own id) and Fabric's registry helper is gone.
 */
final class GuideFabricBer {

    private GuideFabricBer() {
    }

    static void register() {
        var type = GuideFabric.SCREEN_BE;
        var id = Objects.requireNonNull(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type),
                () -> "Unregistered block entity type: " + type);
        BlockEntityRendererProvider<TaskScreenBlockEntity, TaskScreenRenderer.State> provider = TaskScreenRenderer::new;
        Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                ResourceKey.create(ClientRegistries.BLOCK_ENTITY_RENDERER, id), provider);
    }
}
