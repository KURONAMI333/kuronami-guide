package com.kuronami.guide.platform;

import com.kuronami.guide.platform.services.IPlatformHelper;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

public class NeoForgePlatformHelper implements IPlatformHelper {

    @Override
    public String getPlatformName() {
        return "NeoForge";
    }

    @Override
    public boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return !FMLEnvironment.isProduction();
    }

    @Override
    public Path getGameDir() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        // the channel is required on both sides; the check only keeps a player already leaving from throwing
        if (player.connection.hasChannel(payload.type())) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    @Override
    public void openProgressionScreen() {
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            ClientOnly.open("");
        }
    }

    @Override
    public void openProgressionScreen(String node) {
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            ClientOnly.open(node);
        }
    }

    @Override
    public void openBookScreen(String bookId) {
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            ClientOnly.openBook(bookId);
        }
    }

    @Override
    public Map<String, String> readClientAssets(String folder, String suffix) {
        if (FMLEnvironment.getDist() != Dist.CLIENT) {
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
