package com.kuronami.guide;

import com.kuronami.guide.client.BookKeys;
import com.kuronami.guide.client.ClientCues;
import com.kuronami.guide.client.ClientLootCrates;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.ClientTaskScreens;
import com.kuronami.guide.client.ClientTeam;
import com.kuronami.guide.client.EditorChangelog;
import com.kuronami.guide.client.EditorSession;
import com.kuronami.guide.client.GuideHoldHud;
import com.kuronami.guide.client.InventoryQuestButton;
import com.kuronami.guide.client.ItemTooltips;
import com.kuronami.guide.client.PartClient;
import com.kuronami.guide.client.ProgressHud;
import com.kuronami.guide.client.RestrictionCue;
import com.kuronami.guide.client.TaskScreenRenderer;
import com.kuronami.guide.network.CrateLootPayload;
import com.kuronami.guide.network.CuePayload;
import com.kuronami.guide.network.EditorChangePayload;
import com.kuronami.guide.network.EditorReplyPayload;
import com.kuronami.guide.network.EditorStatePayload;
import com.kuronami.guide.network.GuidePayload;
import com.kuronami.guide.network.OpenPayload;
import com.kuronami.guide.network.PartDataPayload;
import com.kuronami.guide.network.ProgressPayload;
import com.kuronami.guide.network.ScreenBindOpenPayload;
import com.kuronami.guide.network.SyncPayload;
import com.kuronami.guide.network.TeamPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Client-only hooks for the Forge 1.20.1 cell: keys, tick, HUD, screens, reload and logout.
 * Registered from {@link GuideForge} only when the dist is CLIENT, so a dedicated server never
 * loads this class; the S2C dispatch below likewise only runs after a client packet arrives.
 */
public final class GuideForgeClient {

    private GuideForgeClient() {
    }

    static void register(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> registerKeys(event));
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerBlockEntityRenderer(GuideForge.TASK_SCREEN_BE.get(), TaskScreenRenderer::new));
        modBus.addListener((RegisterColorHandlersEvent.Item event) ->
                event.register((stack, tint) -> ClientLootCrates.color(stack), GuideForge.LOOT_CRATE.get()));
        modBus.addListener((RegisterGuiOverlaysEvent event) -> {
            event.registerAboveAll("hud", (gui, graphics, partialTick, width, height) -> ProgressHud.render(graphics));
            event.registerAboveAll("restriction",
                    (gui, graphics, partialTick, width, height) -> RestrictionCue.render(graphics));
        });
        // F3+T keeps the pack ids unchanged; the listener catches the reload itself and re-measures shapes and pictures
        modBus.addListener((RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener(new SimplePreparableReloadListener<Void>() {
                    @Override
                    protected Void prepare(ResourceManager manager, ProfilerFiller profiler) {
                        return null;
                    }

                    @Override
                    protected void apply(Void nothing, ResourceManager manager, ProfilerFiller profiler) {
                        // releasing textures belongs on the client thread, so the caches are dropped there
                        Minecraft.getInstance().execute(ClientProgress::onResourceReload);
                    }
                }));
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                ClientProgress.onClientTick();
            }
        });
        MinecraftForge.EVENT_BUS.addListener((ItemTooltipEvent event) -> {
            if (event.getEntity() != null) {
                ItemTooltips.append(event.getItemStack(), event.getToolTip());
            }
        });
        // the guide book beside the inventory
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Init.Post event) ->
                InventoryQuestButton.add(event.getScreen(), widget -> event.addListener(widget)));
        // the open key over an item in another screen opens the quest that wants it
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.KeyPressed.Pre event) -> {
            if (ClientProgress.onScreenKey(event.getScreen(), event.getKeyCode(), event.getScanCode())) {
                event.setCanceled(true);
            }
        });
        // the hold ring beside the pointer while a screen is open (the HUD overlays do not draw under a screen)
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Render.Post event) ->
                GuideHoldHud.renderScreen(event.getGuiGraphics(), event.getMouseX(), event.getMouseY()));
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) ->
                ClientProgress.onLogout());
    }

    private static void registerKeys(RegisterKeyMappingsEvent event) {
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
        ClientProgress.sender = a -> {
            if (Minecraft.getInstance().getConnection() != null) {
                GuideForge.CHANNEL.sendToServer(a);
            }
        };
        ClientProgress.editorSender = p -> {
            if (Minecraft.getInstance().getConnection() != null) {
                GuideForge.CHANNEL.sendToServer(p);
            }
        };
        ClientTaskScreens.sender = p -> {
            if (Minecraft.getInstance().getConnection() != null) {
                GuideForge.CHANNEL.sendToServer(p);
            }
        };
        PartClient.eventSender = p -> {
            if (Minecraft.getInstance().getConnection() != null) {
                GuideForge.CHANNEL.sendToServer(p);
            }
        };
        PartClient.requestSender = p -> {
            if (Minecraft.getInstance().getConnection() != null) {
                GuideForge.CHANNEL.sendToServer(p);
            }
        };
    }

    /** Runs on the client main thread (the channel handler enqueues it); one branch per S2C payload. */
    static void dispatch(GuidePayload payload) {
        if (payload instanceof SyncPayload p) {
            ClientProgress.onSync(p);
        } else if (payload instanceof CrateLootPayload p) {
            ClientProgress.onCrateLoot(p);
        } else if (payload instanceof ProgressPayload p) {
            ClientProgress.onProgress(p);
        } else if (payload instanceof OpenPayload p) {
            ClientProgress.onOpen(p);
        } else if (payload instanceof TeamPayload p) {
            ClientTeam.onTeam(p);
        } else if (payload instanceof CuePayload p) {
            ClientCues.onCue(p);
        } else if (payload instanceof EditorReplyPayload p) {
            EditorSession.onReply(p);
        } else if (payload instanceof EditorStatePayload p) {
            EditorSession.setAllowed(p.canEdit());
        } else if (payload instanceof EditorChangePayload p) {
            EditorChangelog.on(p);
        } else if (payload instanceof ScreenBindOpenPayload p) {
            ClientTaskScreens.onOpen(p);
        } else if (payload instanceof PartDataPayload p) {
            PartClient.onData(p);
        }
    }
}
