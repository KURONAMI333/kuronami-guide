package com.kuronami.guide.server;

import com.google.gson.JsonObject;

/**
 * The two editor buttons that are not data edits (2026-10-21, phase 4): export a namespace, and reset one chapter so
 * the author can play it as a player. Both run the commands the pack already has, so there is one implementation of
 * each. The namespace is checked here before it becomes part of a command line.
 */
final class EditorOps {

    private EditorOps() {
    }

    /** The namespace a chapter id belongs to, or null when the id is not {@code <namespace>:<chapter>}. */
    static String namespaceOf(String chapterId) {
        if (!ProgressionEditor.validChapterId(chapterId)) {
            return null;
        }
        String namespace = chapterId.substring(0, chapterId.indexOf(':'));
        // the export command lower-cases what it is given; an uppercase chapter id would then match no file
        return namespace.equals(namespace.toLowerCase(java.util.Locale.ROOT))
                ? ProgressExport.validNamespace(namespace) : null;
    }

    /** {@code /kguide export <namespace>}, or null when the namespace is not a resource namespace. */
    static String exportCommand(String namespace) {
        String valid = ProgressExport.validNamespace(namespace);
        return valid == null ? null : "kguide export " + valid;
    }

    /** The same command with {@code force}, which replaces a folder that is already there. */
    static String exportCommand(String namespace, boolean force) {
        String command = exportCommand(namespace);
        return command != null && force ? command + " force" : command;
    }

    /** Whether the request asked to replace the folder. */
    static boolean forceRequested(JsonObject args) {
        return args != null && args.has("force") && args.get("force").isJsonPrimitive()
                && args.getAsJsonPrimitive("force").isBoolean() && args.get("force").getAsBoolean();
    }

    /**
     * Why an export must ask before running, or null when it may run. The client shows a confirmation for this reason
     * and sends the same request again with {@code force}, so a second press of the button is not a silent replace.
     */
    static String exportRefusal(String namespace, boolean force, boolean folderExists) {
        if (namespace == null || force || !folderExists) {
            return null;
        }
        return com.kuronami.guide.network.EditorReplies.EXPORT_FOLDER_EXISTS + ": "
                + ProgressExport.packFolder(namespace);
    }

    /** {@code /kguide reset @s <chapter>}, or null when the chapter id is not one the commands accept. */
    static String testCommand(String chapterId) {
        return ProgressionEditor.validChapterId(chapterId) ? "kguide reset @s " + chapterId : null;
    }

    /**
     * Why testing a chapter must be refused, or null when it may run. Progress is shared by the team, so the reset
     * behind the button would take the chapter away from every party member, not just from the author trying it.
     */
    static String testRefusal(java.util.Collection<java.util.UUID> teamMembers) {
        return teamMembers != null && teamMembers.size() == 1
                ? null : "leave your party before testing a chapter";
    }

    /** The namespace an export request names: the argument, or the one its chapter belongs to. */
    static String exportNamespace(JsonObject args, String chapterId) {
        String named = args != null && args.has("namespace") && args.get("namespace").isJsonPrimitive()
                && args.getAsJsonPrimitive("namespace").isString() ? args.get("namespace").getAsString() : "";
        return ProgressExport.validNamespace(named) != null ? ProgressExport.validNamespace(named) : namespaceOf(chapterId);
    }

    /**
     * What a control button answers once its command ran. A command that returned 0 did nothing (the command itself
     * said why in chat), so the reply is a refusal and the editing mode stays on; testing a chapter ends the mode only
     * when the reset happened.
     */
    static ControlOutcome controlOutcome(String op, int commandResult, String folder) {
        boolean ok = commandResult > 0;
        if (op.equals("export")) {
            return new ControlOutcome(ok, false, ok ? folder : "the export command failed");
        }
        return new ControlOutcome(ok, ok, ok ? "" : "the test command failed");
    }

    record ControlOutcome(boolean ok, boolean leaveEditing, String message) {
    }
}
