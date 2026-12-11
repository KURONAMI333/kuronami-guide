package com.kuronami.guide.platform;

import com.kuronami.guide.GuideForge;
import com.kuronami.guide.network.GuidePayload;
import com.kuronami.guide.platform.services.IPlatformHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.PacketDistributor;

import java.nio.file.Path;
import java.util.Map;

public class ForgePlatformHelper implements IPlatformHelper {

    @Override
    public String getPlatformName() {
        return "Forge";
    }

    @Override
    public boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return !FMLLoader.isProduction();
    }

    @Override
    public Path getGameDir() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public void sendToPlayer(ServerPlayer player, GuidePayload payload) {
        GuideForge.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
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
