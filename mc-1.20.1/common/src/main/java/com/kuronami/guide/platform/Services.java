package com.kuronami.guide.platform;

import com.kuronami.guide.Constants;
import com.kuronami.guide.network.GuidePayload;
import com.kuronami.guide.platform.services.IItemStorageHelper;
import com.kuronami.guide.platform.services.IPlatformHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Path;
import java.util.Map;
import java.util.ServiceLoader;

// Service loaders are a built-in Java feature that allow us to locate implementations of an interface that vary from one
// environment to another. In the context of MultiLoader we use this feature to access a mock API in the common code that
// is swapped out for the platform specific implementation at runtime.
public class Services {

    // In this example we provide a platform helper which provides information about what platform the mod is running on.
    // For example this can be used to check if the code is running on Forge vs Fabric, or to ask the modloader if another
    // mod is loaded.
    public static final IPlatformHelper PLATFORM = loadOr(IPlatformHelper.class, new NoopPlatform());

    // Fluid and energy held in an item stack (FTB Quests "fluid" and "forge_energy" tasks)
    public static final IItemStorageHelper ITEM_STORAGE = loadOr(IItemStorageHelper.class, new NoopItemStorage());

    // This code is used to load a service for the current environment. Your implementation of the service must be defined
    // manually by including a text file in META-INF/services named with the fully qualified class name of the service.
    // Inside the file you should write the fully qualified class name of the implementation to load for the platform. For
    // example our file on Forge points to ForgePlatformHelper while Fabric points to FabricPlatformHelper.
    public static <T> T load(Class<T> clazz) {

        final T loadedService = ServiceLoader.load(clazz)
                .findFirst()
                .orElseThrow(() -> new NullPointerException("Failed to load service for " + clazz.getName()));
        Constants.LOG.debug("Loaded {} for service {}", loadedService, clazz);
        return loadedService;
    }

    /**
     * Like {@link #load(Class)} but falls back instead of throwing when no implementation is on the classpath.
     * The unit tests run the common code with no loader service files and no game, so the platform seam answers
     * with the no-op values below there; a real Forge or Fabric jar always ships its service files.
     */
    static <T> T loadOr(Class<T> clazz, T fallback) {
        try {
            return load(clazz);
        } catch (RuntimeException | LinkageError ex) {
            Constants.LOG.debug("No {} implementation on the classpath; using the no-op fallback", clazz.getName());
            return fallback;
        }
    }

    /** The pre-loader-port answers the pure layer reads where no platform implementation exists (unit tests). */
    private static final class NoopPlatform implements IPlatformHelper {

        @Override
        public String getPlatformName() {
            return "none";
        }

        @Override
        public boolean isModLoaded(String modId) {
            return false;
        }

        @Override
        public boolean isDevelopmentEnvironment() {
            return false;
        }

        @Override
        public Path getGameDir() {
            return Path.of(".");
        }

        @Override
        public void sendToPlayer(ServerPlayer player, GuidePayload payload) {
        }

        @Override
        public void openProgressionScreen() {
        }

        @Override
        public Map<String, String> readClientAssets(String folder, String suffix) {
            return Map.of();
        }
    }

    private static final class NoopItemStorage implements IItemStorageHelper {

        @Override
        public long fluidAmount(ItemStack stack, String spec) {
            return 0;
        }

        @Override
        public boolean supportsEnergy() {
            return false;
        }

        @Override
        public long energyStored(ItemStack stack) {
            return 0;
        }
    }
}
