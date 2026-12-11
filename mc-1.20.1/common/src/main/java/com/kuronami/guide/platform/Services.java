package com.kuronami.guide.platform;

import java.nio.file.Path;

/**
 * Wave 1 (1.20.1) placeholder for the platform seam. The real {@code Services} loads loader implementations
 * ({@code IPlatformHelper} / {@code IItemStorageHelper}) that name Minecraft types and lands with the loader
 * port in Wave 2; until then the pure config and bookmark code reads only the game directory through this seam.
 */
public final class Services {

    /** The slice of the platform helper the pure layer reads in Wave 1. */
    public interface Platform {
        Path getGameDir();

        /** Whether {@code modId} is loaded on this loader. Wave 1 answers false until the loader port lands. */
        default boolean isModLoaded(String modId) {
            return false;
        }
    }

    public static final Platform PLATFORM = () -> Path.of(".");

    private Services() {
    }
}
