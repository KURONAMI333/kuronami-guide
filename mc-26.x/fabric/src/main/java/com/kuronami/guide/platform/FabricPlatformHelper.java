package com.kuronami.guide.platform;

import com.kuronami.guide.platform.services.IPlatformHelper;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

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
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        if (ServerPlayNetworking.canSend(player, payload.type())) {
            ServerPlayNetworking.send(player, payload);
        }
    }

    @Override
    public void openProgressionScreen() {
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            ClientOnly.open("");
        }
    }

    @Override
    public void openProgressionScreen(String node) {
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            ClientOnly.open(node);
        }
    }

    @Override
    public void openBookScreen(String bookId) {
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            ClientOnly.openBook(bookId);
        }
    }

    @Override
    public Map<String, String> readClientAssets(String folder, String suffix) {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
            return Map.of();
        }
        return ClientOnly.readAssets(folder, suffix);
    }

    /** Kept in its own class so a dedicated server never loads a client screen. Wave X2: client screens are X3. */
    private static final class ClientOnly {
        static void open(String node) {
        }

        static void openBook(String bookId) {
        }

        static Map<String, String> readAssets(String folder, String suffix) {
            return Map.of();
        }
    }
}
