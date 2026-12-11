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
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;

/**
 * Client-only wiring for NeoForge 26.4 (the pre-26.4 shape lives in the mcPre264 copy): the open keys and their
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
        renderers(modBus);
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
            var keyEvent = event.getKeyEvent();
            if (ClientProgress.onScreenKey(event.getScreen(), keyEvent.input(), keyEvent.shortcutKey())) {
                event.setCanceled(true);
            }
        });
        gameBus.addListener((ScreenEvent.Render.Post event) -> {
            // 26.4's render event carries no mouse position; the handler still tracks it.
            var client = Minecraft.getInstance();
            GuideHoldHud.renderScreen(event.getGuiGraphics(),
                    (int) client.mouseHandler.getScaledXPos(client.getWindow()),
                    (int) client.mouseHandler.getScaledYPos(client.getWindow()));
        });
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

    private static void renderers(IEventBus modBus) {
        var renderers = DependentDeferredRegister.createBlockEntityRenderers(Constants.MOD_ID);
        renderers.registerRenderer(GuideNeoForge.TASK_SCREEN_BE, TaskScreenRenderer::new);
        renderers.register(modBus);
    }

    private static void hudLayers(RegisterHudLayersEvent event) {
        event.registerAboveAll(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "hud"),
                graphics -> com.kuronami.guide.client.ProgressHud.render(graphics));
        event.registerAboveAll(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "restriction"),
                graphics -> com.kuronami.guide.client.RestrictionCue.render(graphics));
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
