package com.kuronami.guide.api.client;

import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.GuideUiScale;
import com.kuronami.guide.client.PageTargets;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/**
 * Frameless universal 3D exhibition widget symmetric with {@link GuideEntityWidget} and {@link GuideSceneWidget}:
 * renders any 3D item (including custom BEWLR / GeckoLib weapons), full 3D armor set mannequin, single 3D block
 * (with optional {@code block_state} and {@code BlockEntityRenderer}), or AABB auto-fitted 3D entity into any
 * rectangle, with drag-to-rotate and automatic rotation resuming 3 seconds after release.
 * <p>
 * Client only: nothing on a dedicated server refers to this class.
 */
public final class GuideModelWidget {

    private static final long RESUME_DELAY_MS = 3000L;
    private static final float SPIN_DEG_PER_SEC = 30f;

    private final Supplier<PageTargets.ModelSpec> source;
    private long loadedRevision = Long.MIN_VALUE;
    private @Nullable PageTargets.ModelSpec resolved;

    private @Nullable String modeOverride;
    private @Nullable String styleOverride;
    private @Nullable Integer tintOverride;
    private @Nullable Float scaleOverride;
    private @Nullable Boolean autoRotateOverride;
    private @Nullable Float yawOverride;
    private @Nullable Float pitchOverride;
    private @Nullable String blockStateOverride;
    private @Nullable String nbtOverride;
    private @Nullable String headOverride;
    private @Nullable String chestOverride;
    private @Nullable String legsOverride;
    private @Nullable String feetOverride;
    private @Nullable String mainhandOverride;
    private @Nullable String offhandOverride;
    private @Nullable EntityPreviewContext contextOverride;
    private float uiScaleRatio = 1f;

    private int x;
    private int y;
    private int w;
    private int h;
    private boolean dragging;
    private double dragLastX;
    private boolean hasUserYaw;
    private float yaw;
    private long releasedAtMs;

    private GuideModelWidget(Supplier<PageTargets.ModelSpec> source) {
        this.source = source;
    }

    /** A 3D rotating item widget (including custom 3D / GeckoLib item renderers). */
    public static GuideModelWidget forItem(@Nullable String itemId) {
        String id = itemId == null ? "" : itemId.strip();
        PageTargets.ModelSpec fixed = id.isEmpty() ? null
                : new PageTargets.ModelSpec(id, "item", true, 1.0f, true, -35f, 18f, "normal", null,
                "", "", "", "", "", "", "", "");
        return new GuideModelWidget(() -> fixed);
    }

    /** A 3D armor-set mannequin widget wearing up to four armor pieces. */
    public static GuideModelWidget forArmorSet(@Nullable String head, @Nullable String chest,
                                               @Nullable String legs, @Nullable String feet) {
        PageTargets.ModelSpec fixed = new PageTargets.ModelSpec("", "armor_set", true, 1.0f, true, -35f, 12f,
                "normal", null, safe(head), safe(chest), safe(legs), safe(feet), "", "", "", "");
        return new GuideModelWidget(() -> fixed);
    }

    /** A 3D single-block widget (with optional block-state property string such as {@code facing=south}). */
    public static GuideModelWidget forBlock(@Nullable String blockId, @Nullable String blockState) {
        String id = safe(blockId);
        PageTargets.ModelSpec fixed = id.isEmpty() ? null
                : new PageTargets.ModelSpec(id, "block", true, 1.0f, true, -35f, 22f, "normal", null,
                "", "", "", "", "", "", safe(blockState), "");
        return new GuideModelWidget(() -> fixed);
    }

    /** A 3D AABB auto-fitted entity widget. */
    public static GuideModelWidget forEntity(@Nullable String entityId) {
        String id = safe(entityId);
        PageTargets.ModelSpec fixed = id.isEmpty() ? null
                : new PageTargets.ModelSpec(id, "entity", true, 1.0f, true, -45f, 12f, "normal", null,
                "", "", "", "", "", "", "", "");
        return new GuideModelWidget(() -> fixed);
    }

    /** A widget parsed from a {@code {model_view:...}} spec string. */
    public static GuideModelWidget forTarget(@Nullable String spec) {
        PageTargets.ModelSpec fixed = PageTargets.parseModelSpec(spec);
        return new GuideModelWidget(() -> fixed);
    }

    /** A widget for the {@code index}-th active {@code {model_view}} of an entry's page. */
    public static GuideModelWidget forEntry(@Nullable String nodeKey, int index) {
        int wanted = Math.max(0, index);
        return new GuideModelWidget(() -> {
            List<PageTargets.ModelSpec> specs = PageTargets.modelSpecs(nodeKey);
            return wanted < specs.size() ? specs.get(wanted) : null;
        });
    }

    private static String safe(@Nullable String s) {
        return s == null ? "" : s.strip();
    }

    @Nullable
    private PageTargets.ModelSpec spec() {
        long rev = ClientProgress.revision();
        if (rev != loadedRevision) {
            loadedRevision = rev;
            resolved = source.get();
        }
        return resolved;
    }

    @Nullable
    private PageTargets.ModelSpec effectiveSpec() {
        PageTargets.ModelSpec s = spec();
        if (s == null) {
            return null;
        }
        return new PageTargets.ModelSpec(
                s.target(),
                modeOverride != null ? modeOverride : s.mode(),
                scaleOverride == null && s.autoScale(),
                scaleOverride != null ? scaleOverride : s.scale(),
                autoRotateOverride != null ? autoRotateOverride : s.rotate(),
                yawOverride != null ? yawOverride : s.yaw(),
                pitchOverride != null ? pitchOverride : s.pitch(),
                styleOverride != null ? styleOverride : s.style(),
                tintOverride != null ? tintOverride : s.tint(),
                headOverride != null ? headOverride : s.head(),
                chestOverride != null ? chestOverride : s.chest(),
                legsOverride != null ? legsOverride : s.legs(),
                feetOverride != null ? feetOverride : s.feet(),
                mainhandOverride != null ? mainhandOverride : s.mainhand(),
                offhandOverride != null ? offhandOverride : s.offhand(),
                blockStateOverride != null ? blockStateOverride : s.blockState(),
                nbtOverride != null ? nbtOverride : s.nbt());
    }

    /** Whether a renderable target is available under the current spec. */
    public boolean isAvailable() {
        return PageTargets.modelAvailable(effectiveSpec());
    }

    public GuideModelWidget setMode(@Nullable String mode) {
        this.modeOverride = mode == null || mode.isBlank() ? null
                : com.kuronami.guide.client.PageTargets.normalizeModelMode(mode);
        return this;
    }

    public GuideModelWidget setStyle(@Nullable String style) {
        this.styleOverride = style == null || style.isBlank() ? null
                : PageTargets.normalizeEntityStyle(style, false);
        return this;
    }

    public GuideModelWidget setTint(@Nullable Integer argb) {
        this.tintOverride = argb;
        return this;
    }

    public GuideModelWidget setScale(float scale) {
        if (Float.isFinite(scale) && scale > 0f) {
            this.scaleOverride = Math.max(0.1f, Math.min(4.0f, scale));
        }
        return this;
    }

    public GuideModelWidget setAutoRotate(boolean autoRotate) {
        this.autoRotateOverride = autoRotate;
        return this;
    }

    public GuideModelWidget setYaw(float yaw) {
        if (Float.isFinite(yaw)) {
            this.yawOverride = yaw;
        }
        return this;
    }

    public GuideModelWidget setPitch(float pitch) {
        if (Float.isFinite(pitch)) {
            this.pitchOverride = Math.max(-85f, Math.min(85f, pitch));
        }
        return this;
    }

    public GuideModelWidget setBlockState(@Nullable String blockState) {
        this.blockStateOverride = blockState;
        return this;
    }

    public GuideModelWidget setNbt(@Nullable String nbt) {
        this.nbtOverride = nbt;
        return this;
    }

    public GuideModelWidget setEquipment(@Nullable String head, @Nullable String chest, @Nullable String legs,
                                         @Nullable String feet, @Nullable String mainhand, @Nullable String offhand) {
        if (head != null) this.headOverride = head;
        if (chest != null) this.chestOverride = chest;
        if (legs != null) this.legsOverride = legs;
        if (feet != null) this.feetOverride = feet;
        if (mainhand != null) this.mainhandOverride = mainhand;
        if (offhand != null) this.offhandOverride = offhand;
        return this;
    }

    public GuideModelWidget setContext(@Nullable EntityPreviewContext context) {
        this.contextOverride = context;
        return this;
    }

    /** Aligns internal scissor with a parent screen's active {@code GuideUiScale} ratio. */
    public GuideModelWidget setUiScaleRatio(float ratio) {
        this.uiScaleRatio = (Float.isFinite(ratio) && ratio > 0f) ? ratio : 1f;
        return this;
    }

    /** Draws the 3D stage into {@code x, y, w, h}. */
    public void render(GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        if (w <= 0 || h <= 0) {
            return;
        }
        PageTargets.ModelSpec s = effectiveSpec();
        if (s == null) {
            return;
        }
        float rotation = currentYaw(s.yaw(), s.rotate());
        int[] sc = uiScaleRatio != 1f ? GuideUiScale.toMcScissor(x, y, x + w, y + h, uiScaleRatio) : null;
        PageTargets.renderModel(g, s, x, y, w, h, rotation, s.pitch(), sc, contextOverride);
    }

    private float currentYaw(float defaultYaw, boolean autoRotate) {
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
        return autoRotate ? defaultYaw + (now % 12000L) / 1000f * SPIN_DEG_PER_SEC : defaultYaw;
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || w <= 0 || h <= 0) {
            return false;
        }
        if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) {
            return false;
        }
        PageTargets.ModelSpec s = effectiveSpec();
        if (s == null || !isAvailable()) {
            return false;
        }
        yaw = currentYaw(s.yaw(), s.rotate());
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
