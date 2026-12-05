package com.kuronami.questtree;

import com.kuronami.questtree.client.ClientProgress;
import com.kuronami.questtree.client.ClientTaskScreens;
import com.kuronami.questtree.client.TaskScreenRenderer;
import com.kuronami.questtree.client.EditorSession;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/** Client-only hooks: the open key and its polling. */
public final class QuestTreeClient {

    private QuestTreeClient() {
    }

    @EventBusSubscriber(modid = Constants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        @SubscribeEvent
        public static void colors(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item event) {
            event.register((stack, tint) -> com.kuronami.questtree.client.ClientLootCrates.color(stack),
                    QuestTree.LOOT_CRATE.get());
        }

        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent event) {
            event.register(ClientProgress.OPEN_KEY);
            event.register(ClientProgress.TRACK_KEY);
            event.register(com.kuronami.questtree.client.BookKeys.SEARCH);
            event.register(com.kuronami.questtree.client.BookKeys.FULL_SEARCH);
            event.register(com.kuronami.questtree.client.BookKeys.PREFS);
            event.register(com.kuronami.questtree.client.BookKeys.RECENTER);
            event.register(com.kuronami.questtree.client.BookKeys.ZOOM_IN);
            event.register(com.kuronami.questtree.client.BookKeys.ZOOM_OUT);
            event.register(com.kuronami.questtree.client.BookKeys.ZOOM_RESET);
            event.register(com.kuronami.questtree.client.BookKeys.INFO);
            event.register(com.kuronami.questtree.client.BookKeys.GUIDE_FROM_VIEWER);
            event.register(com.kuronami.questtree.client.BookKeys.NEXT_CHAPTER);
            event.register(com.kuronami.questtree.client.BookKeys.PREV_CHAPTER);
            event.register(com.kuronami.questtree.client.BookKeys.UNDO);
            event.register(com.kuronami.questtree.client.BookKeys.REDO);
            event.register(com.kuronami.questtree.client.BookKeys.SELECT_ALL);
            event.register(com.kuronami.questtree.client.BookKeys.COPY);
            event.register(com.kuronami.questtree.client.BookKeys.PASTE);
            event.register(com.kuronami.questtree.client.BookKeys.DELETE);
            event.register(com.kuronami.questtree.client.BookKeys.LINK);
            ClientProgress.sender = a -> {
                var conn = net.minecraft.client.Minecraft.getInstance().getConnection();
                if (conn != null && conn.hasChannel(a.type())) {
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(a);
                }
            };
            ClientProgress.editorSender = p -> {
                var conn = net.minecraft.client.Minecraft.getInstance().getConnection();
                if (conn != null && conn.hasChannel(p.type())) {
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(p);
                }
            };
            ClientTaskScreens.sender = p -> {
                var conn = net.minecraft.client.Minecraft.getInstance().getConnection();
                if (conn != null && conn.hasChannel(p.type())) {
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(p);
                }
            };
        }

        @SubscribeEvent
        public static void renderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(QuestTree.TASK_SCREEN_BE.get(), TaskScreenRenderer::new);
        }

        /** F3+T keeps the pack ids unchanged; the listener catches the reload itself and re-measures shapes and pictures. */
        @SubscribeEvent
        public static void reloadListeners(net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) {
            event.registerReloadListener(new net.minecraft.server.packs.resources.SimplePreparableReloadListener<Void>() {
                @Override
                protected Void prepare(net.minecraft.server.packs.resources.ResourceManager rm,
                                       net.minecraft.util.profiling.ProfilerFiller profiler) {
                    return null;
                }

                @Override
                protected void apply(Void nothing, net.minecraft.server.packs.resources.ResourceManager rm,
                                     net.minecraft.util.profiling.ProfilerFiller profiler) {
                    // releasing textures belongs on the client thread, so the caches are dropped there
                    net.minecraft.client.Minecraft.getInstance().execute(ClientProgress::onResourceReload);
                }
            });
        }
    }

    @EventBusSubscriber(modid = Constants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class HudEvents {
        @SubscribeEvent
        public static void layers(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) {
            event.registerAboveAll(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "hud"),
                    (g, delta) -> com.kuronami.questtree.client.ProgressHud.render(g));
            event.registerAboveAll(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "restriction"),
                    (g, delta) -> com.kuronami.questtree.client.RestrictionCue.render(g));
        }
    }

    @EventBusSubscriber(modid = Constants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
    public static final class GameEvents {
        @SubscribeEvent
        public static void tick(ClientTickEvent.Post event) {
            ClientProgress.onClientTick();
        }

        @SubscribeEvent
        public static void tooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
            if (event.getEntity() != null) {
                com.kuronami.questtree.client.ItemTooltips.append(event.getItemStack(), event.getToolTip());
            }
        }

        /** The quest book beside the inventory (2026-10-20). */
        @SubscribeEvent
        public static void screenInit(net.neoforged.neoforge.client.event.ScreenEvent.Init.Post event) {
            com.kuronami.questtree.client.InventoryQuestButton.add(event.getScreen(), event::addListener);
        }

        /** The open key over an item in another screen opens the quest that wants it. */
        @SubscribeEvent
        public static void screenKey(net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre event) {
            if (ClientProgress.onScreenKey(event.getScreen(), event.getKeyCode(), event.getScanCode())) {
                event.setCanceled(true);
            }
        }

        /** The hold ring beside the pointer while a screen is open (the HUD layers do not draw under a screen). */
        @SubscribeEvent
        public static void screenRender(net.neoforged.neoforge.client.event.ScreenEvent.Render.Post event) {
            com.kuronami.questtree.client.GuideHoldHud.renderScreen(event.getGuiGraphics(), event.getMouseX(),
                    event.getMouseY());
        }

        @SubscribeEvent
        public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
            ClientProgress.onLogout();
        }
    }
}
