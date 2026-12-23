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
    public void sendToPlayer(ServerPlayer player, GuidePayload payload) {
        if (ServerPlayNetworking.canSend(player, payload.id())) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            payload.encode(buf);
            ServerPlayNetworking.send(player, payload.id(), buf);
        }
    }

    @Override
    public void openProgressionScreen() {
        if (FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.CLIENT) {
            ClientOnly.open("");
        }
    }

    @Override
    public void openProgressionScreen(String node) {
        if (FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.CLIENT) {
            ClientOnly.open(node);
        }
    }

    @Override
    public void openBookScreen(String bookId) {
        if (FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.CLIENT) {
            ClientOnly.openBook(bookId);
        }
    }

    @Override
    public String boundBookTitle(String bookId) {
        if (FabricLoader.getInstance().getEnvironmentType() != net.fabricmc.api.EnvType.CLIENT) {
            return bookId;
        }
        return ClientOnly.boundTitle(bookId);
    }

    @Override
    public boolean allowsBookItemOpen(String boundBookId) {
        if (FabricLoader.getInstance().getEnvironmentType() != net.fabricmc.api.EnvType.CLIENT) {
            return true;
        }
        return ClientOnly.allowsItemOpen(boundBookId);
    }

    @Override
    public Map<String, String> readClientAssets(String folder, String suffix) {
        if (FabricLoader.getInstance().getEnvironmentType() != net.fabricmc.api.EnvType.CLIENT) {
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

        static boolean allowsItemOpen(String boundBookId) {
            com.kuronami.guide.client.ClientModel model = com.kuronami.guide.client.ClientProgress.model();
            if (model == null) {
                return true;
            }
            if (boundBookId != null) {
                com.kuronami.guide.client.ClientModel.BookMeta meta = model.bookMeta(boundBookId);
                return meta == null || meta.bookItem();
            }
            boolean seen = false;
            for (com.kuronami.guide.client.ClientModel.Chapter chapter : model.chapters) {
                if (chapter.bookId == null) {
                    continue;
                }
                seen = true;
                com.kuronami.guide.client.ClientModel.BookMeta meta = model.bookMeta(chapter.bookId);
                if (meta == null || meta.bookItem()) {
                    return true;
                }
            }
            return !seen;
        }

        /** The books a client mod ships live in the client's resource manager, not in the server's data packs. */
        static Map<String, String> readAssets(String folder, String suffix) {
            Map<String, String> files = new java.util.TreeMap<>();
            net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
            if (client == null) {
                return files;
            }
            net.minecraft.server.packs.resources.ResourceManager manager = client.getResourceManager();
            for (Map.Entry<net.minecraft.resources.ResourceLocation, net.minecraft.server.packs.resources.Resource> e
                    : manager.listResources(folder, id -> id.getPath().endsWith(suffix)).entrySet()) {
                net.minecraft.resources.ResourceLocation id = e.getKey();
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
