package com.kuronami.guide;

import com.kuronami.guide.client.BookKeys;
import com.kuronami.guide.client.ClientCues;
import com.kuronami.guide.client.ClientPayloadHooks;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.ClientTaskScreens;
import com.kuronami.guide.client.ClientTeam;
import com.kuronami.guide.client.EditorChangelog;
import com.kuronami.guide.client.EditorSession;
import com.kuronami.guide.client.GuideHoldHud;
import com.kuronami.guide.client.InventoryQuestButton;
import com.kuronami.guide.client.ItemTooltips;
import com.kuronami.guide.client.PartClient;
import com.kuronami.guide.client.TaskScreenRenderer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;

/**
 * Client-only wiring for NeoForge up to 26.3 (the 26.4 shape lives in the mc264 copy): the open keys and their
 * polling, the payload senders and receivers, the HUD layers, the task screen renderer and the reload hook.
 * Registered from {@link GuideNeoForge} only on the client dist, so a dedicated server never loads this class.
 */
public final class GuideNeoForgeClient {

    private GuideNeoForgeClient() {
    }

    public static void register(IEventBus modBus) {
        ClientPayloadHooks.onSync = ClientProgress::onSync;
        ClientPayloadHooks.onProgress = ClientProgress::onProgress;
        ClientPayloadHooks.onOpen = ClientProgress::onOpen;
        ClientPayloadHooks.onCrateLoot = ClientProgress::onCrateLoot;
        ClientPayloadHooks.onTeam = ClientTeam::onTeam;
        ClientPayloadHooks.onCue = ClientCues::onCue;
        ClientPayloadHooks.onEditorReply = EditorSession::onReply;
        ClientPayloadHooks.onEditorState = payload -> EditorSession.setAllowed(payload.canEdit());
        ClientPayloadHooks.onEditorChange = EditorChangelog::on;
        ClientPayloadHooks.onScreenBindOpen = ClientTaskScreens::onOpen;
        ClientPayloadHooks.onPartData = PartClient::onData;

        modBus.addListener(GuideNeoForgeClient::keys);
        modBus.addListener(GuideNeoForgeClient::renderers);
        modBus.addListener(GuideNeoForgeClient::hudLayers);
        modBus.addListener(GuideNeoForgeClient::reloadListeners);

        IEventBus gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener((ClientTickEvent.Post event) -> ClientProgress.onClientTick());
        gameBus.addListener((ItemTooltipEvent event) -> {
            if (event.getEntity() != null) {
                ItemTooltips.append(event.getItemStack(), event.getToolTip());
            }
        });
        gameBus.addListener((ScreenEvent.Init.Post event) ->
                InventoryQuestButton.add(event.getScreen(), event::addListener));
        gameBus.addListener((ScreenEvent.KeyPressed.Pre event) -> {
            if (GuideNeoForgeKeys.handle(event)) {
                event.setCanceled(true);
            }
        });
        gameBus.addListener((ScreenEvent.Render.Post event) ->
                GuideHoldHud.renderScreen(event.getGuiGraphics(), event.getMouseX(), event.getMouseY()));
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ClientProgress.onLogout());
    }

    private static void keys(RegisterKeyMappingsEvent event) {
        for (KeyMapping mapping : new KeyMapping[]{
                ClientProgress.OPEN_KEY,
                ClientProgress.TRACK_KEY,
                BookKeys.SEARCH,
                BookKeys.FULL_SEARCH,
                BookKeys.PREFS,
                BookKeys.RECENTER,
                BookKeys.ZOOM_IN,
                BookKeys.ZOOM_OUT,
                BookKeys.ZOOM_RESET,
                BookKeys.INFO,
                BookKeys.GUIDE_FROM_VIEWER,
                BookKeys.NEXT_CHAPTER,
                BookKeys.PREV_CHAPTER,
                BookKeys.UNDO,
                BookKeys.REDO,
                BookKeys.SELECT_ALL,
                BookKeys.COPY,
                BookKeys.PASTE,
                BookKeys.DELETE,
                BookKeys.LINK}) {
            event.register(mapping);
        }
        ClientProgress.sender = payload -> {
            var conn = Minecraft.getInstance().getConnection();
            if (conn != null && conn.hasChannel(payload.type())) {
                conn.send(new ServerboundCustomPayloadPacket(payload));
            }
        };
        ClientProgress.editorSender = payload -> {
            var conn = Minecraft.getInstance().getConnection();
            if (conn != null && conn.hasChannel(payload.type())) {
                conn.send(new ServerboundCustomPayloadPacket(payload));
            }
        };
        ClientTaskScreens.sender = payload -> {
            var conn = Minecraft.getInstance().getConnection();
            if (conn != null && conn.hasChannel(payload.type())) {
                conn.send(new ServerboundCustomPayloadPacket(payload));
            }
        };
        PartClient.eventSender = payload -> {
            var conn = Minecraft.getInstance().getConnection();
            if (conn != null && conn.hasChannel(payload.type())) {
                conn.send(new ServerboundCustomPayloadPacket(payload));
            }
        };
        PartClient.requestSender = payload -> {
            var conn = Minecraft.getInstance().getConnection();
            if (conn != null && conn.hasChannel(payload.type())) {
                conn.send(new ServerboundCustomPayloadPacket(payload));
            }
        };
    }

    private static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(GuideNeoForge.TASK_SCREEN_BE.get(), TaskScreenRenderer::new);
    }

    private static void hudLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "hud"),
                (graphics, delta) -> com.kuronami.guide.client.ProgressHud.render(graphics));
        event.registerAboveAll(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "restriction"),
                (graphics, delta) -> com.kuronami.guide.client.RestrictionCue.render(graphics));
    }

    /** F3+T keeps the pack ids unchanged; the listener catches the reload itself and re-measures shapes and pictures. */
    private static void reloadListeners(AddClientReloadListenersEvent event) {
        event.addListener(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "client_resources"),
                new net.minecraft.server.packs.resources.SimplePreparableReloadListener<Void>() {
                    @Override
                    protected Void prepare(ResourceManager manager, ProfilerFiller profiler) {
                        return null;
                    }

                    @Override
                    protected void apply(Void nothing, ResourceManager manager, ProfilerFiller profiler) {
                        // releasing textures belongs on the client thread, so the caches are dropped there
                        Minecraft.getInstance().execute(ClientProgress::onResourceReload);
                    }
                });
    }
}
