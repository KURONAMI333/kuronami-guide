package com.kuronami.guide.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * What one {@link PartDataProvider} call may look at: the player who opened the page, the block the page was opened
 * from, and the arguments the pack wrote on the piece's line.
 *
 * @param player the player opening the page (never null in play; a test may pass null)
 * @param pos    the block the player was looking at when the guide key opened this page, in the player's own level;
 *               null when the page was opened from the book, an item, an entity, or the block is no longer near the
 *               player or loaded. A provider that shows one machine reads this rather than asking the pack for
 *               coordinates
 * @param args   the page line's {@code key=value} pairs, as an immutable map; empty when the line named none.
 *               The client declares these values, so a provider may display them but must never decide anything
 *               security-relevant (granting, unlocking) from them: the server cannot trust what the client sent
 */
public record PartDataContext(ServerPlayer player, @Nullable BlockPos pos, Map<String, String> args) {

    public PartDataContext {
        pos = pos == null ? null : pos.immutable();
        args = args == null ? Map.of() : Map.copyOf(args);
    }

    /** A context with no block: the page was not opened from one. */
    public PartDataContext(ServerPlayer player, Map<String, String> args) {
        this(player, null, args);
    }

    /** One page argument, or an empty string when the line did not write it. */
    public String arg(String key) {
        return key == null ? "" : args.getOrDefault(key, "");
    }
}
