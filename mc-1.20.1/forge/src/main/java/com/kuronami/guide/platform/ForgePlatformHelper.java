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
    public String modDisplayName(String modId) {
        return ModList.get().getModContainerById(modId)
                .map(container -> container.getModInfo().getDisplayName())
                .orElse(null);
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
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist == net.minecraftforge.api.distmarker.Dist.CLIENT) {
            ClientOnly.open("");
        }
    }

    @Override
    public void openProgressionScreen(String node) {
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist == net.minecraftforge.api.distmarker.Dist.CLIENT) {
            ClientOnly.open(node);
        }
    }

    @Override
    public void openBookScreen(String bookId) {
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist == net.minecraftforge.api.distmarker.Dist.CLIENT) {
            ClientOnly.openBook(bookId);
        }
    }

    @Override
    public String boundBookTitle(String bookId) {
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist != net.minecraftforge.api.distmarker.Dist.CLIENT) {
            return bookId;
        }
        return ClientOnly.boundTitle(bookId);
    }

    @Override
    public boolean allowsBookItemOpen(String boundBookId) {
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist != net.minecraftforge.api.distmarker.Dist.CLIENT) {
            return true;
        }
        return ClientOnly.allowsItemOpen(boundBookId);
    }

    @Override
    public Map<String, String> readClientAssets(String folder, String suffix) {
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist != net.minecraftforge.api.distmarker.Dist.CLIENT) {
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
