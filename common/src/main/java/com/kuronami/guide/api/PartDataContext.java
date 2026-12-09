package com.kuronami.guide.api;

import net.minecraft.server.level.ServerPlayer;

import java.util.Map;

/**
 * What one {@link PartDataProvider} call may look at: the player who opened the page and the arguments the pack
 * wrote on the piece's line.
 *
 * @param player the player opening the page (never null in play; a test may pass null)
 * @param args   the page line's {@code key=value} pairs, as an immutable map; empty when the line named none
 */
public record PartDataContext(ServerPlayer player, Map<String, String> args) {

    public PartDataContext {
        args = args == null ? Map.of() : Map.copyOf(args);
    }

    /** One page argument, or an empty string when the line did not write it. */
    public String arg(String key) {
        return key == null ? "" : args.getOrDefault(key, "");
    }
}
