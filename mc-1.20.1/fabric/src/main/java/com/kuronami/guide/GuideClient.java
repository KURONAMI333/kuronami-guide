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
import io.netty.buffer.Unpooled;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.function.Consumer;
import java.util.function.Function;

/** Client-only hooks for the Fabric 1.20.1 cell: keys, tick, HUD, screens, reload and logout. */
public class GuideClient implements ClientModInitializer {

    private static ResourceLocation id(String path) {
        return new ResourceLocation(Constants.MOD_ID, path);
    }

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
            KeyBindingHelper.registerKeyBinding(mapping);
        }
        ColorProviderRegistry.ITEM.register(
                (stack, tint) -> ClientLootCrates.color(stack), GuideFabric.LOOT_CRATE);
        HudRenderCallback.EVENT.register((graphics, delta) -> ProgressHud.render(graphics));
        HudRenderCallback.EVENT.register((graphics, delta) -> RestrictionCue.render(graphics));
        ClientTickEvents.END_CLIENT_TICK.register(client -> ClientProgress.onClientTick());
        // legacy channel receivers (this Fabric API predates payload types): decode on the network
        // thread, then hand the payload to the client thread, where common code runs
        registerS2C(id("sync"), SyncPayload::decode, ClientProgress::onSync);
        registerS2C(id("crate_loot"), CrateLootPayload::decode, ClientProgress::onCrateLoot);
        registerS2C(id("progress"), ProgressPayload::decode, ClientProgress::onProgress);
        registerS2C(id("open"), OpenPayload::decode, ClientProgress::onOpen);
        registerS2C(id("team"), TeamPayload::decode, ClientTeam::onTeam);
        registerS2C(id("cue"), CuePayload::decode, ClientCues::onCue);
        registerS2C(id("editor_reply"), EditorReplyPayload::decode, EditorSession::onReply);
        registerS2C(id("editor_state"), EditorStatePayload::decode, p -> EditorSession.setAllowed(p.canEdit()));
        registerS2C(id("editor_change"), EditorChangePayload::decode, EditorChangelog::on);
        registerS2C(id("screen_bind_open"), ScreenBindOpenPayload::decode, ClientTaskScreens::onOpen);
        registerS2C(id("part_data"), PartDataPayload::decode, PartClient::onData);
        ClientProgress.sender = GuideClient::send;
        ClientProgress.editorSender = GuideClient::send;
        ClientTaskScreens.sender = GuideClient::send;
        PartClient.eventSender = GuideClient::send;
        PartClient.requestSender = GuideClient::send;
        BlockEntityRendererRegistry.register(GuideFabric.SCREEN_BE, TaskScreenRenderer::new);
        ItemTooltipCallback.EVENT.register((stack, flag, lines) -> {
            if (Minecraft.getInstance().player != null) {
                ItemTooltips.append(stack, lines);
            }
        });
        // F3+T keeps the pack ids unchanged; the listener catches the reload itself and re-measures shapes and pictures
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES)
                .registerReloadListener(new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public ResourceLocation getFabricId() {
                        return id("client_resources");
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager manager) {
                        // releasing textures belongs on the client thread, so the caches are dropped there
                        Minecraft.getInstance().execute(ClientProgress::onResourceReload);
                    }
                });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientProgress.onLogout());
        // the guide book beside the inventory
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
                InventoryQuestButton.add(screen, widget -> Screens.getButtons(screen).add(widget)));
        // the hold ring beside the pointer while a screen is open (the HUD layers do not draw under a screen)
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
                ScreenEvents.afterRender(screen).register((s, graphics, mouseX, mouseY, tickDelta) ->
                        GuideHoldHud.renderScreen(graphics, mouseX, mouseY)));
        // the open key over an item in another screen opens the quest that wants it
        // Fabric makes a screen's key events anew on every init (resize, coming back from another screen), so the
        // listener is added on every init, not once per screen
        ScreenEvents.BEFORE_INIT.register((client, screen, width, height) ->
                ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scan, mods) ->
                        !ClientProgress.onScreenKey(s, key, scan)));
    }

    private static <T extends GuidePayload> void registerS2C(ResourceLocation channel,
                                                               Function<FriendlyByteBuf, T> decode,
                                                               Consumer<T> handler) {
        ClientPlayNetworking.registerGlobalReceiver(channel, (client, listener, buf, responseSender) -> {
            T payload = decode.apply(buf);
            client.execute(() -> handler.accept(payload));
        });
    }

    private static void send(GuidePayload payload) {
        if (ClientPlayNetworking.canSend(payload.id())) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            payload.encode(buf);
            ClientPlayNetworking.send(payload.id(), buf);
        }
    }
}
