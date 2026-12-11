package com.kuronami.guide.server;

import com.kuronami.guide.Constants;
import com.kuronami.guide.api.ProgressEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Dispatches progression moments to the listeners other mods registered. {@link com.kuronami.guide.api.GuideApi}
 * is the front door ({@code onProgress}); this class is Guide's own wiring. A throwing listener is logged and
 * skipped: it never stops the moment reaching the others.
 */
public final class ProgressNotifier {

    /** One task reaching its target, for Guide's own loader integrations (the KubeJS {@code taskCompleted} event). */
    public record LegacyTask(ServerPlayer player, ResourceLocation itemId, int task) {
    }

    private static final List<Consumer<ProgressEvent>> PROGRESS = new CopyOnWriteArrayList<>();
    private static final List<Consumer<LegacyTask>> LEGACY_TASKS = new CopyOnWriteArrayList<>();

    private ProgressNotifier() {
    }

    /** Adds a progress listener; closing the returned handle removes it again. */
    public static AutoCloseable onProgress(Consumer<ProgressEvent> listener) {
        if (listener == null) {
            return () -> {
            };
        }
        PROGRESS.add(listener);
        return () -> PROGRESS.remove(listener);
    }

    /** Removes a progress listener. Returns whether one was registered. */
    public static boolean removeProgress(Consumer<ProgressEvent> listener) {
        return listener != null && PROGRESS.remove(listener);
    }

    /** Adds a task-completion listener for Guide's own loader integrations. */
    public static void addLegacyTaskListener(Consumer<LegacyTask> listener) {
        if (listener != null) {
            LEGACY_TASKS.add(listener);
        }
    }

    /** Removes a task-completion listener. Returns whether one was registered. */
    public static boolean removeLegacyTaskListener(Consumer<LegacyTask> listener) {
        return listener != null && LEGACY_TASKS.remove(listener);
    }

    /** Tells every progress listener about one moment. */
    public static void fireProgress(ProgressEvent event) {
        if (event == null) {
            return;
        }
        for (Consumer<ProgressEvent> listener : PROGRESS) {
            try {
                listener.accept(event);
            } catch (RuntimeException | LinkageError ex) {
                Constants.LOG.error("Guide progress listener failed: {}", ex.toString());
            }
        }
        // the one place the item_stage advancement trigger fires for a stage advance: every STAGE_ADVANCED
        // moment passes through here exactly once, so the trigger cannot fire twice for one advance
        ProgressAdvancements.onStageAdvanced(event);
    }

    /** Tells Guide's own integrations that one task reached its target. */
    public static void fireTask(ServerPlayer player, ResourceLocation itemId, int task) {
        if (LEGACY_TASKS.isEmpty()) {
            return;
        }
        LegacyTask event = new LegacyTask(player, itemId, task);
        for (Consumer<LegacyTask> listener : LEGACY_TASKS) {
            try {
                listener.accept(event);
            } catch (RuntimeException | LinkageError ex) {
                Constants.LOG.error("Guide task listener failed: {}", ex.toString());
            }
        }
    }
}
