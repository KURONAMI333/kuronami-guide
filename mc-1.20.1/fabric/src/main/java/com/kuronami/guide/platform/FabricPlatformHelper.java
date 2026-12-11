package com.kuronami.guide.platform;

import com.kuronami.guide.network.GuidePayload;
import com.kuronami.guide.platform.services.IPlatformHelper;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.util.Map;

public class FabricPlatformHelper implements IPlatformHelper {

    @Override
    public String getPlatformName() {
        return "Fabric";
    }

    @Override
    public boolean isModLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return FabricLoader.getInstance().isDevelopmentEnvironment();
    }

    @Override
    public Path getGameDir() {
        return FabricLoader.getInstance().getGameDir();
    }

    @Override
    public void sendToPlayer(ServerPlayer player, GuidePayload payload) {
        if (ServerPlayNetworking.canSend(player, payload.id())) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            payload.encode(buf);
            ServerPlayNetworking.send(player, payload.id(), buf);
        }
    }

    @Override
    public void openProgressionScreen() {
        // Wave 3 owns the client screens in this cell; until then the book item is inert on the client.
    }

    @Override
    public void openProgressionScreen(String node) {
        // Wave 3 owns the client screens in this cell; until then the book item is inert on the client.
    }

    @Override
    public void openBookScreen(String bookId) {
        // Wave 3 owns the client screens in this cell; until then the book item is inert on the client.
    }

    @Override
    public Map<String, String> readClientAssets(String folder, String suffix) {
        return Map.of();
    }
}
