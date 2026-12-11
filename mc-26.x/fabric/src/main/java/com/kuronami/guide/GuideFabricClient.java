package com.kuronami.guide;

import com.kuronami.guide.client.BookKeys;
import com.kuronami.guide.client.ClientCues;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.ClientTaskScreens;
import com.kuronami.guide.client.ClientTeam;
import com.kuronami.guide.client.EditorChangelog;
import com.kuronami.guide.client.EditorSession;
import com.kuronami.guide.client.GuideHoldHud;
import com.kuronami.guide.client.InventoryQuestButton;
import com.kuronami.guide.client.ItemTooltips;
import com.kuronami.guide.client.PartClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.function.Consumer;

/**
 * Client-only wiring for Fabric: the open keys and their polling, the payload senders and receivers, the HUD
 * elements, the task screen renderer and the reload hook. The block entity renderer registration and the
 * screen-key probe differ by Minecraft version and live in small adapter classes next to this one.
 */
public class GuideFabricClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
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
            KeyMappingHelper.registerKeyMapping(mapping);
        }

        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.SyncPayload.TYPE,
                (payload, context) -> ClientProgress.onSync(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.ProgressPayload.TYPE,
                (payload, context) -> ClientProgress.onProgress(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.OpenPayload.TYPE,
                (payload, context) -> ClientProgress.onOpen(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.CrateLootPayload.TYPE,
                (payload, context) -> ClientProgress.onCrateLoot(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.TeamPayload.TYPE,
                (payload, context) -> ClientTeam.onTeam(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.CuePayload.TYPE,
                (payload, context) -> ClientCues.onCue(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.EditorReplyPayload.TYPE,
                (payload, context) -> EditorSession.onReply(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.EditorStatePayload.TYPE,
                (payload, context) -> EditorSession.setAllowed(payload.canEdit()));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.EditorChangePayload.TYPE,
                (payload, context) -> EditorChangelog.on(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.ScreenBindOpenPayload.TYPE,
                (payload, context) -> ClientTaskScreens.onOpen(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.PartDataPayload.TYPE,
                (payload, context) -> PartClient.onData(payload));

        ClientProgress.sender = sender(ClientProgress.sender);
        ClientProgress.editorSender = sender(ClientProgress.editorSender);
        ClientTaskScreens.sender = sender(ClientTaskScreens.sender);
        PartClient.eventSender = sender(PartClient.eventSender);
        PartClient.requestSender = sender(PartClient.requestSender);

        GuideFabricHud.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> ClientProgress.onClientTick());

        GuideFabricBer.register();

        net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (Minecraft.getInstance().player != null) {
                ItemTooltips.append(stack, lines);
            }
        });

        // F3+T keeps the pack ids unchanged; the listener catches the reload itself and re-measures shapes and pictures
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES)
                .registerReloadListener(new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public Identifier getFabricId() {
                        return Identifier.fromNamespaceAndPath(Constants.MOD_ID, "client_resources");
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager manager) {
                        // releasing textures belongs on the client thread, so the caches are dropped there
                        Minecraft.getInstance().execute(ClientProgress::onResourceReload);
                    }
                });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientProgress.onLogout());

        // the guide book beside the inventory (2026-10-20)
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
                InventoryQuestButton.add(screen, widget -> Screens.getWidgets(screen).add(widget)));
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
                GuideFabricAfterExtract.register(screen));
        // the open key over an item in another screen opens the quest that wants it
        // Fabric makes a screen's key events anew on every init (resize, coming back from another screen), so the
        // listener is added on every init, not once per screen
        ScreenEvents.BEFORE_INIT.register((client, screen, width, height) ->
                ScreenKeyboardEvents.allowKeyPress(screen).register((opened, keyEvent) ->
                        !GuideFabricKeys.handle(opened, keyEvent)));
    }

    private static <T extends CustomPacketPayload> Consumer<T> sender(Consumer<T> ignored) {
        return payload -> {
            if (ClientPlayNetworking.canSend(payload.type())) {
                ClientPlayNetworking.send(payload);
            }
        };
    }
}
