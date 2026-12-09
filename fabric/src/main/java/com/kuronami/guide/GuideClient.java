package com.kuronami.guide;

import com.kuronami.guide.client.ClientCues;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.ClientTaskScreens;
import com.kuronami.guide.client.TaskScreenRenderer;
import com.kuronami.guide.client.ClientTeam;
import com.kuronami.guide.client.EditorSession;
import com.kuronami.guide.network.CrateLootPayload;
import com.kuronami.guide.network.CuePayload;
import com.kuronami.guide.network.EditorReplyPayload;
import com.kuronami.guide.network.EditorStatePayload;
import com.kuronami.guide.network.OpenPayload;
import com.kuronami.guide.network.ProgressPayload;
import com.kuronami.guide.network.ScreenBindOpenPayload;
import com.kuronami.guide.network.SyncPayload;
import com.kuronami.guide.network.TeamPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public class GuideClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        KeyBindingHelper.registerKeyBinding(ClientProgress.OPEN_KEY);
        KeyBindingHelper.registerKeyBinding(ClientProgress.TRACK_KEY);
        for (net.minecraft.client.KeyMapping mapping : new net.minecraft.client.KeyMapping[]{
                com.kuronami.guide.client.BookKeys.SEARCH,
                com.kuronami.guide.client.BookKeys.FULL_SEARCH,
                com.kuronami.guide.client.BookKeys.PREFS,
                com.kuronami.guide.client.BookKeys.RECENTER,
                com.kuronami.guide.client.BookKeys.ZOOM_IN,
                com.kuronami.guide.client.BookKeys.ZOOM_OUT,
                com.kuronami.guide.client.BookKeys.ZOOM_RESET,
                com.kuronami.guide.client.BookKeys.INFO,
                com.kuronami.guide.client.BookKeys.GUIDE_FROM_VIEWER,
                com.kuronami.guide.client.BookKeys.NEXT_CHAPTER,
                com.kuronami.guide.client.BookKeys.PREV_CHAPTER,
                com.kuronami.guide.client.BookKeys.UNDO,
                com.kuronami.guide.client.BookKeys.REDO,
                com.kuronami.guide.client.BookKeys.SELECT_ALL,
                com.kuronami.guide.client.BookKeys.COPY,
                com.kuronami.guide.client.BookKeys.PASTE,
                com.kuronami.guide.client.BookKeys.DELETE,
                com.kuronami.guide.client.BookKeys.LINK}) {
            KeyBindingHelper.registerKeyBinding(mapping);
        }
        net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.ITEM.register(
                (stack, tint) -> com.kuronami.guide.client.ClientLootCrates.color(stack), Guide.LOOT_CRATE);
        net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register((g, delta) -> com.kuronami.guide.client.ProgressHud.render(g));
        net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register((g, delta) -> com.kuronami.guide.client.RestrictionCue.render(g));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> ClientProgress.onClientTick());
        ClientPlayNetworking.registerGlobalReceiver(SyncPayload.TYPE, (payload, context) -> ClientProgress.onSync(payload));
        ClientPlayNetworking.registerGlobalReceiver(ProgressPayload.TYPE, (payload, context) -> ClientProgress.onProgress(payload));
        ClientPlayNetworking.registerGlobalReceiver(OpenPayload.TYPE, (payload, context) -> ClientProgress.onOpen(payload));
        ClientPlayNetworking.registerGlobalReceiver(CrateLootPayload.TYPE,
                (payload, context) -> ClientProgress.onCrateLoot(payload));
        ClientPlayNetworking.registerGlobalReceiver(TeamPayload.TYPE, (payload, context) -> ClientTeam.onTeam(payload));
        ClientPlayNetworking.registerGlobalReceiver(CuePayload.TYPE, (payload, context) -> ClientCues.onCue(payload));
        ClientPlayNetworking.registerGlobalReceiver(EditorReplyPayload.TYPE,
                (payload, context) -> EditorSession.onReply(payload));
        ClientPlayNetworking.registerGlobalReceiver(EditorStatePayload.TYPE,
                (payload, context) -> EditorSession.setAllowed(payload.canEdit()));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.EditorChangePayload.TYPE,
                (payload, context) -> com.kuronami.guide.client.EditorChangelog.on(payload));
        ClientPlayNetworking.registerGlobalReceiver(ScreenBindOpenPayload.TYPE,
                (payload, context) -> ClientTaskScreens.onOpen(payload));
        ClientPlayNetworking.registerGlobalReceiver(com.kuronami.guide.network.PartDataPayload.TYPE,
                (payload, context) -> com.kuronami.guide.client.PartClient.onData(payload));
        ClientProgress.sender = a -> {
            if (ClientPlayNetworking.canSend(a.type())) {
                ClientPlayNetworking.send(a);
            }
        };
        ClientProgress.editorSender = p -> {
            if (ClientPlayNetworking.canSend(p.type())) {
                ClientPlayNetworking.send(p);
            }
        };
        ClientTaskScreens.sender = p -> {
            if (ClientPlayNetworking.canSend(p.type())) {
                ClientPlayNetworking.send(p);
            }
        };
        com.kuronami.guide.client.PartClient.eventSender = p -> {
            if (ClientPlayNetworking.canSend(p.type())) {
                ClientPlayNetworking.send(p);
            }
        };
        com.kuronami.guide.client.PartClient.requestSender = p -> {
            if (ClientPlayNetworking.canSend(p.type())) {
                ClientPlayNetworking.send(p);
            }
        };
        net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry.register(
                com.kuronami.guide.Guide.SCREEN_BE, TaskScreenRenderer::new);
        net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            if (net.minecraft.client.Minecraft.getInstance().player != null) {
                com.kuronami.guide.client.ItemTooltips.append(stack, lines);
            }
        });
        // F3+T keeps the pack ids unchanged; the listener catches the reload itself and re-measures shapes and pictures
        net.fabricmc.fabric.api.resource.ResourceManagerHelper.get(net.minecraft.server.packs.PackType.CLIENT_RESOURCES)
                .registerReloadListener(new net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener() {
                    @Override
                    public net.minecraft.resources.ResourceLocation getFabricId() {
                        return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "client_resources");
                    }

                    @Override
                    public void onResourceManagerReload(net.minecraft.server.packs.resources.ResourceManager rm) {
                        // releasing textures belongs on the client thread, so the caches are dropped there
                        net.minecraft.client.Minecraft.getInstance().execute(ClientProgress::onResourceReload);
                    }
                });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientProgress.onLogout());
        // the guide book beside the inventory (2026-10-20)
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) ->
                com.kuronami.guide.client.InventoryQuestButton.add(screen,
                        widget -> net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(widget)));
        // the hold ring beside the pointer while a screen is open (the HUD layers do not draw under a screen)
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) ->
                net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterRender(screen).register(
                        (s, g, mouseX, mouseY, tickDelta) ->
                                com.kuronami.guide.client.GuideHoldHud.renderScreen(g, mouseX, mouseY)));
        // the open key over an item in another screen opens the quest that wants it
        // Fabric makes a screen's key events anew on every init (resize, coming back from another screen), so the
        // listener is added on every init, not once per screen
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.BEFORE_INIT.register((client, screen, w, h) ->
                net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scan, mods) ->
                        !ClientProgress.onScreenKey(s, key, scan)));
    }
}
