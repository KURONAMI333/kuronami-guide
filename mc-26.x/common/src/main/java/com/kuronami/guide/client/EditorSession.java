package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.kuronami.guide.client.edit.EditorClipboard;
import com.kuronami.guide.network.EditorReplyPayload;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Wave X3A stand-in for the editor session: the editor screens that drive it land in a later wave, so every
 * entry point here only keeps the state the ported screens read (allowed/active, revisions, notices) and
 * never sends an op. {@code whenIdle} runs its task at once, since nothing is ever in flight.
 */
public final class EditorSession {

    public record Notice(String text, boolean error, long at) {
    }

    public static final String RESTRICTIONS = "restrictions";
    public static final String SETTINGS = "settings";

    private static boolean allowed;
    private static boolean active;
    private static final Map<String, Long> revisions = new java.util.HashMap<>();
    private static final Map<String, Long> tableRevisions = new java.util.HashMap<>();
    private static final Map<String, double[]> optimistic = new LinkedHashMap<>();
    private static final List<Notice> notices = new ArrayList<>();
    private static EditorClipboard clipboard;

    private EditorSession() {
    }

    public static boolean allowed() {
        return allowed;
    }

    public static void setAllowed(boolean on) {
        allowed = on;
        if (!on) {
            active = false;
        }
    }

    public static boolean active() {
        return active;
    }

    public static void toggle() {
        if (allowed) {
            active = !active;
        }
    }

    public static void setActive(boolean on) {
        active = on && allowed;
    }

    public static long revision(String chapterId) {
        return revisions.getOrDefault(chapterId, 0L);
    }

    public static long tableRevision(String tableId) {
        return tableRevisions.getOrDefault(tableId, 0L);
    }

    public static void onBundle(JsonObject bundle) {
        if (bundle == null) {
            return;
        }
        if (bundle.has("allowed") && bundle.get("allowed").isJsonPrimitive()) {
            setAllowed(bundle.get("allowed").getAsBoolean());
        }
        readRevisions(bundle, "revisions", revisions);
        readRevisions(bundle, "tableRevisions", tableRevisions);
    }

    private static void readRevisions(JsonObject bundle, String key, Map<String, Long> into) {
        if (!bundle.has(key) || !bundle.get(key).isJsonObject()) {
            return;
        }
        bundle.getAsJsonObject(key).entrySet().forEach(e -> {
            if (e.getValue().isJsonPrimitive()) {
                into.put(e.getKey(), e.getValue().getAsLong());
            }
        });
    }

    public static Map<String, double[]> optimistic() {
        return optimistic;
    }

    public static void pruneOptimistic(ClientModel model, Set<String> held) {
        optimistic.keySet().removeIf(k -> held == null || !held.contains(k));
    }

    public static EditorClipboard clipboard() {
        return clipboard;
    }

    public static void setClipboard(EditorClipboard copy) {
        clipboard = copy;
    }

    public static List<Notice> notices() {
        return Collections.unmodifiableList(notices);
    }

    public static void clearNotices() {
        notices.clear();
    }

    public static void note(String text) {
        notices.add(new Notice(text, false, System.currentTimeMillis()));
    }

    public static void clearOptimistic() {
        optimistic.clear();
    }

    public static long send(String chapterId, String op, JsonObject args) {
        return -1;
    }

    public static long send(String chapterId, String op, JsonObject args, Consumer<EditorReplyPayload> then) {
        return -1;
    }

    public static long send(String chapterId, String op, JsonObject args, long revision,
                            Consumer<EditorReplyPayload> then) {
        return -1;
    }

    public static long sendTable(String tableId, String op, JsonObject args, Consumer<EditorReplyPayload> then) {
        return -1;
    }

    public static long sendTable(String tableId, String op, JsonObject args, long revision,
                                 Consumer<EditorReplyPayload> then) {
        return -1;
    }

    public static void whenIdle(Runnable task) {
        if (task != null) {
            task.run();
        }
    }

    public static void paste(String chapterId, EditorClipboard copy, double atX, double atY, boolean snap) {
    }

    public static void onReply(EditorReplyPayload reply) {
    }

    public static void onLogout() {
        allowed = false;
        active = false;
        revisions.clear();
        tableRevisions.clear();
        optimistic.clear();
        notices.clear();
        clipboard = null;
    }
}
