package com.kuronami.guide.api.client;

import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.PageTargets;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/**
 * A headless 3D entity preview widget symmetric with {@link GuideSceneWidget}: renders any entity (or the
 * {@code index}-th {@code {entity_view}} of an entry's page) without a chrome frame into any rectangle, supports
 * drag-to-rotate with automatic rotation resuming 3 seconds after release, and supports {@code normal},
 * {@code silhouette} and {@code ink} rendering styles with optional ARGB tinting.
 * <p>
 * Client only: nothing on a dedicated server refers to this class.
 */
public final class GuideEntityWidget {

    private static final long RESUME_DELAY_MS = 3000L;
    private static final float SPIN_DEG_PER_SEC = 30f;

    private final Supplier<PageTargets.EntitySpec> source;
    private long loadedRevision = Long.MIN_VALUE;
    private @Nullable PageTargets.EntitySpec resolved;

    private @Nullable String styleOverride;
    private @Nullable Integer tintOverride;
    private @Nullable Float scaleOverride;
    private @Nullable Float offsetOverride;
    private @Nullable Boolean autoRotateOverride;
    private @Nullable String nbtOverride;

    private int x;
    private int y;
    private int w;
    private int h;
    private boolean dragging;
    private double dragLastX;
    private boolean hasUserYaw;
    private float yaw;
    private long releasedAtMs;

    private GuideEntityWidget(Supplier<PageTargets.EntitySpec> source) {
        this.source = source;
    }

    /** A widget for one entity id ({@code ns:path}). */
    public static GuideEntityWidget forEntity(@Nullable String entityId) {
        String id = entityId == null ? "" : entityId.strip();
        PageTargets.EntitySpec fixed = id.isEmpty() ? null
                : new PageTargets.EntitySpec(id, 1.0f, 0.0f, true, -45.0f, "", "normal", null);
        return new GuideEntityWidget(() -> fixed);
    }

    /** A widget parsed from an entity spec ({@code id [style=silhouette] [tint=#1A1715] [scale=1.2] ...}). */
    public static GuideEntityWidget forTarget(@Nullable String entitySpec) {
        PageTargets.EntitySpec fixed = PageTargets.parseEntitySpec(entitySpec);
        return new GuideEntityWidget(() -> fixed);
    }

    /** A widget for the {@code index}-th active {@code {entity_view}} of an entry's page. */
    public static GuideEntityWidget forEntry(@Nullable String nodeKey, int index) {
        int wanted = Math.max(0, index);
        return new GuideEntityWidget(() -> {
            List<PageTargets.EntitySpec> specs = PageTargets.entitySpecs(nodeKey);
            return wanted < specs.size() ? specs.get(wanted) : null;
        });
    }

    @Nullable
    private PageTargets.EntitySpec spec() {
        long rev = ClientProgress.revision();
        if (rev != loadedRevision) {
            loadedRevision = rev;
            resolved = source.get();
        }
        return resolved;
    }

    /** Whether a renderable client entity is available under the current target. */
    public boolean isAvailable() {
        PageTargets.EntitySpec s = spec();
        if (s == null || s.entityId().isBlank()) {
            return false;
        }
        String nbt = nbtOverride != null ? nbtOverride : s.nbt();
        return PageTargets.entityAvailable(s.entityId(), nbt);
    }

    /** Overrides the visual style ({@code "normal"}, {@code "silhouette"}, {@code "ink"}); null clears override. */
    public GuideEntityWidget setStyle(@Nullable String style) {
        this.styleOverride = style == null || style.isBlank() ? null
                : PageTargets.normalizeEntityStyle(style, false);
        return this;
    }

    /** Overrides the ARGB tint colour; null clears override. */
    public GuideEntityWidget setTint(@Nullable Integer argb) {
        this.tintOverride = argb;
        return this;
    }

    /** Overrides the preview scale (clamped to {@code 0.1..4.0}). */
    public GuideEntityWidget setScale(float scale) {
        if (Float.isFinite(scale) && scale > 0f) {
            this.scaleOverride = Math.max(0.1f, Math.min(4.0f, scale));
        }
        return this;
    }

    /** Overrides the vertical offset in entity heights. */
    public GuideEntityWidget setOffset(float offset) {
        if (Float.isFinite(offset)) {
            this.offsetOverride = offset;
        }
        return this;
    }

    /** Enables or disables automatic slow turning. */
    public GuideEntityWidget setAutoRotate(boolean autoRotate) {
        this.autoRotateOverride = autoRotate;
        return this;
    }

    /** Overrides the entity dressing NBT; null clears override. */
    public GuideEntityWidget setNbt(@Nullable String nbt) {
        this.nbtOverride = nbt;
        return this;
    }

    /** Draws the entity into {@code x, y, w, h}. */
    public void render(GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        if (w <= 0 || h <= 0) {
            return;
        }
        PageTargets.EntitySpec s = spec();
        if (s == null || s.entityId().isBlank()) {
            return;
        }
        String style = styleOverride != null ? styleOverride : s.style();
        Integer tint = tintOverride != null ? tintOverride : s.tint();
        float scale = scaleOverride != null ? scaleOverride : s.scale();
        float offset = offsetOverride != null ? offsetOverride : s.offset();
        boolean rotate = autoRotateOverride != null ? autoRotateOverride : s.rotate();
        String nbt = nbtOverride != null ? nbtOverride : s.nbt();
        float rotation = currentYaw(s.defaultRotation(), rotate);
        PageTargets.renderEntity(g, s.entityId(), nbt, x, y, w, h, scale, rotation, offset, style, tint);
    }

    private float currentYaw(float defaultRotation, boolean autoRotate) {
        long now = System.currentTimeMillis();
        if (hasUserYaw) {
            if (dragging || !autoRotate || releasedAtMs == 0L) {
                return yaw;
            }
            long idle = now - releasedAtMs;
            if (idle <= RESUME_DELAY_MS) {
                return yaw;
            }
            return yaw + (idle - RESUME_DELAY_MS) / 1000f * SPIN_DEG_PER_SEC;
        }
        float rotation = defaultRotation;
        if (autoRotate) {
            rotation += (now % 12000L) / 1000f * SPIN_DEG_PER_SEC;
        }
        return rotation;
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || w <= 0 || h <= 0) {
            return false;
        }
        if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) {
            return false;
        }
        PageTargets.EntitySpec s = spec();
        if (s == null || s.entityId().isBlank()) {
            return false;
        }
        boolean rotate = autoRotateOverride != null ? autoRotateOverride : s.rotate();
        yaw = currentYaw(s.defaultRotation(), rotate);
        hasUserYaw = true;
        dragging = true;
        releasedAtMs = 0L;
        dragLastX = mouseX;
        return true;
    }

    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!dragging || button != 0) {
            return false;
        }
        double dx = mouseX - dragLastX;
        dragLastX = mouseX;
        yaw += (float) (dx * 1.4);
        return true;
    }

    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!dragging || button != 0) {
            return false;
        }
        dragging = false;
        releasedAtMs = System.currentTimeMillis();
        return true;
    }

    /** Resets drag rotation back to the opening angle. */
    public void resetView() {
        dragging = false;
        hasUserYaw = false;
        releasedAtMs = 0L;
    }
}
