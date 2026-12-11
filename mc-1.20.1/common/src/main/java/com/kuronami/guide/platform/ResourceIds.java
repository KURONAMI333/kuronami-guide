package com.kuronami.guide.platform;

import net.minecraft.ResourceLocationException;
import net.minecraft.resources.ResourceLocation;

/**
 * The {@code ResourceLocation} factories 1.21.1 calls directly ({@code fromNamespaceAndPath}, {@code parse},
 * {@code tryParse}), which do not exist on 1.20.1. {@link #parse(String)} throws like the original;
 * {@link #tryParse(String)} returns null on bad input.
 */
public final class ResourceIds {

    private ResourceIds() {
    }

    public static ResourceLocation fromNamespaceAndPath(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    public static ResourceLocation parse(String id) {
        ResourceLocation parsed = tryParse(id);
        if (parsed == null) {
            throw new ResourceLocationException("Non [a-z0-9_.-] character in namespace/path of location: " + id);
        }
        return parsed;
    }

    public static ResourceLocation tryParse(String id) {
        if (id == null) {
            return null;
        }
        try {
            return new ResourceLocation(id);
        } catch (ResourceLocationException ex) {
            return null;
        }
    }
}
