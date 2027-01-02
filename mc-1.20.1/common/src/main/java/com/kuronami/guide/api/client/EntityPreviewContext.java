package com.kuronami.guide.api.client;

import org.jetbrains.annotations.Nullable;

/**
 * Context passed to customizers registered via
 * {@link GuideClientApi#registerEntityPreviewCustomizer(net.minecraft.resources.ResourceLocation, java.util.function.BiConsumer)}.
 * Lets mods dynamically configure client-only preview entities (for example switching a two-form mob's
 * {@code SynchedEntityData} pose or appearance once its codex entry is unlocked or reached).
 * <p>
 * Client only.
 */
public record EntityPreviewContext(@Nullable String bookId,
                                   @Nullable String chapterId,
                                   @Nullable String nodeKey,
                                   String style,
                                   boolean unlocked) {

    public static final EntityPreviewContext EMPTY = new EntityPreviewContext(null, null, null, "normal", true);

    public EntityPreviewContext {
        style = style == null || style.isBlank() ? "normal" : style;
    }
}
