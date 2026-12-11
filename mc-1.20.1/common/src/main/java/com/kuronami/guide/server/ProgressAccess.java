package com.kuronami.guide.server;

/**
 * Wave 1 (1.20.1) placeholder for the progress-access seam. The real {@code ProgressAccess} reads a player's
 * live progress state ({@code ServerPlayer}) and lands with the loader port in Wave 2; the pure validators here
 * read only its event task type id, kept at the real value so a pack's {@code kuronami_guide:event} task is
 * recognised exactly as on 1.21.1.
 */
public final class ProgressAccess {

    /** The task type for quests completed by game events while Guide is loaded. */
    public static final String EVENT_TASK_TYPE = "kuronami_guide:event";

    private ProgressAccess() {
    }
}
