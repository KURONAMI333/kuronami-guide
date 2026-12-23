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
    public String modDisplayName(String modId) {
        return FabricLoader.getInstance().getModContainer(modId)
                .map(container -> container.getMetadata().getName())
                .orElse(null);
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
    public String boundBookTitle(String bookId) {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
            return bookId;
        }
        return ClientOnly.boundTitle(bookId);
    }

    @Override
    public Map<String, String> readClientAssets(String folder, String suffix) {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
            return Map.of();
        }
        return ClientOnly.readAssets(folder, suffix);
    }

    /** Kept in its own class so a dedicated server never loads a client screen. */
    private static final class ClientOnly {
        static void open(String node) {
            if (node == null || node.isEmpty()) {
                com.kuronami.guide.client.ProgressScreen.open();
            } else {
                com.kuronami.guide.client.ProgressScreen.openAt(node);
            }
        }

        static void openBook(String bookId) {
            com.kuronami.guide.client.ProgressScreen.openBook(bookId);
        }

        static String boundTitle(String bookId) {
            com.kuronami.guide.client.ClientModel m = com.kuronami.guide.client.ClientProgress.model();
            com.kuronami.guide.client.ClientModel.BookMeta meta = m == null ? null : m.bookMeta(bookId);
            return meta != null && meta.title() != null && !meta.title().isBlank() ? meta.title() : bookId;
        }

        /** The books a client mod ships live in the client's resource manager, not in the server's data packs. */
        static Map<String, String> readAssets(String folder, String suffix) {
            Map<String, String> files = new TreeMap<>();
            net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
            if (client == null) {
                return files;
            }
            net.minecraft.server.packs.resources.ResourceManager manager = client.getResourceManager();
            for (Map.Entry<net.minecraft.resources.Identifier, net.minecraft.server.packs.resources.Resource> e
                    : manager.listResources(folder, id -> id.getPath().endsWith(suffix)).entrySet()) {
                net.minecraft.resources.Identifier id = e.getKey();
                try (java.io.Reader reader = e.getValue().openAsReader()) {
                    StringBuilder text = new StringBuilder();
                    char[] buffer = new char[8192];
                    int read;
                    while ((read = reader.read(buffer)) >= 0) {
                        text.append(buffer, 0, read);
                    }
                    files.put("assets/" + id.getNamespace() + "/" + id.getPath(), text.toString());
                } catch (Exception ex) {
                    com.kuronami.guide.Constants.LOG.warn("Skipping unreadable client asset {}: {}", id, ex.getMessage());
                }
            }
            return files;
        }
    }
}
