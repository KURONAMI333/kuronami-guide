package com.kuronami.guide.server;

import net.minecraft.server.permissions.Permissions;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.Constants;
import com.kuronami.guide.network.EditorChangePayload;
import com.kuronami.guide.network.EditorOpAssembler;
import com.kuronami.guide.network.EditorOpPayload;
import com.kuronami.guide.network.EditorReplyPayload;
import com.kuronami.guide.network.EditorStatePayload;
import com.kuronami.guide.platform.Services;
import com.kuronami.guide.team.TeamResolver;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side entry point for the editor (2026-10-20).
 * <p>
 * Owns the two pieces of state that are not data: who has editing mode on, and whether a save still has to be
 * published. An op writes its chapter immediately (so a refusal costs nothing and an accepted one is not lost when the
 * server stops), then marks the book dirty. The actual rebuild and resync are collected for a few ticks, so a drag or
 * a multi-node delete does not rebuild the model and re-send the whole bundle for every op.
 * <p>
 * Editing mode is a session convenience, not a permission: the command already requires permission level 2, and every
 * payload is checked against this set as well, so a client cannot keep editing after {@code /kguide edit off} or
 * after its player logged out.
 */
public final class EditorService {

    private static final Set<UUID> editing = new HashSet<>();
    private static final Map<UUID, EditorOpAssembler> assemblers = new HashMap<>();
    private static Path worldRoot;
    private static ProgressionEditor editor;
    private static boolean dirty;
    /** Tick at which a pending rebuild is published; -1 when nothing is waiting. */
    private static long publishAt = -1;
    /** Collect editor writes for this many ticks before rebuilding and resyncing (half a second). */
    private static final int PUBLISH_INTERVAL_TICKS = 10;

    private EditorService() {
    }

    /** The server started: point the overlay at this world and drop the previous world's editing state. */
    public static void onServerStarted(MinecraftServer server) {
        worldRoot = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        editor = new ProgressionEditor(worldRoot, GameRegistry.INSTANCE);
        editing.clear();
        assemblers.clear();
        dirty = false;
        publishAt = -1;
        ProgressData.setOverlayRoot(worldRoot);
    }

    /** The server stopped: the next world must not write into this one. */
    public static void onServerStopped() {
        editing.clear();
        assemblers.clear();
        dirty = false;
        publishAt = -1;
        editor = null;
        worldRoot = null;
        ProgressData.clearOverlayRoot();
    }

    public static boolean isEditing(ServerPlayer player) {
        return editing.contains(player.getUUID());
    }

    public static boolean setEditing(ServerPlayer player, boolean on) {
        if (on) {
            editing.add(player.getUUID());
        } else {
            editing.remove(player.getUUID());
        }
        sendState(player);
        return isEditing(player);
    }

    /** Tell one client whether the map should offer editing (permission level 2 and {@code /kguide edit on}). */
    public static void sendState(ServerPlayer player) {
        if (player != null) {
            Services.PLATFORM.sendToPlayer(player, new EditorStatePayload(player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) && isEditing(player)));
        }
    }

    public static void onLogout(ServerPlayer player) {
        editing.remove(player.getUUID());
        assemblers.remove(player.getUUID());
    }

    /** One edit request, on the server thread. Every request gets a reply, including a refusal. */
    public static void onAction(ServerPlayer player, EditorOpPayload payload) {
        String chapterId = payload.chapterId() == null ? "" : payload.chapterId();
        if (!player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            sendState(player);
            reply(player, payload, chapterId, false, "", List.of("you do not have permission to edit quests"),
                    payload.chapterRevision());
            return;
        }
        if (!isEditing(player)) {
            sendState(player);
            reply(player, payload, chapterId, false, "", List.of("editing mode is off; use /kguide edit on"),
                    payload.chapterRevision());
            return;
        }
        if (editor == null || worldRoot == null) {
            reply(player, payload, chapterId, false, "", List.of("the server has no world loaded"),
                    payload.chapterRevision());
            return;
        }
        try {
            payload = assemblers.computeIfAbsent(player.getUUID(), k -> new EditorOpAssembler()).accept(payload);
        } catch (IllegalArgumentException ex) {
            reply(player, payload, chapterId, false, "", List.of(ex.getMessage()), payload.chapterRevision());
            return;
        }
        if (payload == null) {
            // more parts are still on the way; the reply comes when the last one is applied or refused
            return;
        }
        chapterId = payload.chapterId() == null ? "" : payload.chapterId();

        JsonObject args;
        try {
            args = payload.args() == null || payload.args().isBlank()
                    ? new JsonObject() : JsonParser.parseString(payload.args()).getAsJsonObject();
        } catch (RuntimeException ex) {
            reply(player, payload, chapterId, false, "", List.of("the arguments are not a JSON object: " + ex.getMessage()),
                    payload.chapterRevision());
            return;
        }

        if (payload.op().equals("export") || payload.op().equals("test_chapter")) {
            control(player, payload, chapterId, args);
            return;
        }

        // Chapters and items that came from a v2 book are owned by those data files, not by the overlay editor.
        // Refuse the write with a reason the editor shows, instead of saving a change the server will not load.
        String v2 = guideOwned(chapterId, args);
        if (v2 != null) {
            Constants.LOG.warn("Refused an editor write to the v2 {} from {}", v2, player.getGameProfile().name());
            reply(player, payload, chapterId, false, "", List.of(v2 + " comes from a v2 book and cannot be edited here"),
                    payload.chapterRevision());
            return;
        }

        ProgressionEditor.Outcome outcome;
        try {
            outcome = editor.apply(ProgressData.packChapters(), ProgressData.packTables(), ProgressData.packSources(),
                    chapterId, payload.chapterRevision(), payload.op(), args, ProgressData.packUnreadable(),
                    permissionLevel(player));
        } catch (RuntimeException ex) {
            // a bug in one op must not take the tick or the server down; the file is written last, so nothing changed
            Constants.LOG.error("Progression edit {} on {} failed", payload.op(), chapterId, ex);
            reply(player, payload, chapterId, false, "", List.of("the edit failed: " + ex.getMessage()),
                    payload.chapterRevision());
            return;
        }

        if (outcome.changed()) {
            dirty = true;
            if (publishAt < 0) {
                publishAt = player.level().getServer().getTickCount() + PUBLISH_INTERVAL_TICKS;
            }
        }
        String replyChapter = chapterId;
        if (!outcome.createdId().isEmpty()
                && (payload.op().equals("create_chapter") || payload.op().equals("update_table"))) {
            replyChapter = outcome.createdId();
        }
        reply(player, payload, replyChapter, outcome.ok(), outcome.createdId(), outcome.messages(), outcome.revision());
        if (outcome.changed()) {
            broadcastChange(player.level().getServer(), player, editor.lastActivity(), false);
        }
        if (outcome.stale() && !dirty) {
            // another operator wrote this chapter first: give the client the new bundle now, so its next op is not
            // refused against a revision it can no longer see; with a rebuild already pending the tick-end sync sends the
            // fresh bundle, and this one would be the outdated cached copy
            ProgressData.sync(player);
        }
    }

    /**
     * Tells the other operators what one edit did, for the map's changelog (2026-10-22, p6-editor). Only the values
     * travel: the receiver turns the op into a word and the id into a title. The author is skipped, because its own
     * reply already carries the revision and a refusal; a player who has no editing mode has no changelog to feed.
     */
    private static void broadcastChange(MinecraftServer server, ServerPlayer author, ProgressionEditor.Activity activity,
                                        boolean includeAuthor) {
        if (activity == null || activity.change() == null || server == null) {
            return;
        }
        ProgressionEditor.Change change = activity.change();
        EditorChangePayload payload = new EditorChangePayload(change.op(), change.chapterId(), change.node(),
                change.count(), activity.undo() == null ? "" : activity.undo().op(),
                activity.redo() == null ? "" : activity.redo().op());
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (!includeAuthor && other == author || !editing.contains(other.getUUID()) || !other.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                continue;
            }
            Services.PLATFORM.sendToPlayer(other, payload);
        }
    }

    /** The level a writer holds, 0-4; command rewards need level 4 to be written (2026-10-22 release review). */
    private static int permissionLevel(ServerPlayer player) {
        var perms = player.permissions();
        if (perms.hasPermission(Permissions.COMMANDS_OWNER)) {
            return 4;
        }
        if (perms.hasPermission(Permissions.COMMANDS_ADMIN)) {
            return 3;
        }
        if (perms.hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            return 2;
        }
        if (perms.hasPermission(Permissions.COMMANDS_MODERATOR)) {
            return 1;
        }
        return 0;
    }

    /** End of a server tick: publish one rebuild for every edit made in the last {@link #PUBLISH_INTERVAL_TICKS}. */
    public static void onServerTick(MinecraftServer server) {
        // /reload can move a reward index outside an editor publish: apply what moved before anything is sent.
        applyRewardRemap(GuideProgressStore.get(server), ProgressData.takeRewardRemap());
        if (!dirty || server.getTickCount() < publishAt) {
            return;
        }
        publish(server);
    }

    /** Rebuilds and resends the book after one or more accepted writes. */
    private static void publish(MinecraftServer server) {
        dirty = false;
        publishAt = -1;
        try {
            ProgressData.rebuildOverlay();
        } catch (RuntimeException ex) {
            Constants.LOG.error("Could not publish the progression overlay", ex);
            return;
        }
        // The publish may have moved reward indices (a reorder, insert or delete). Apply that before the new book is
        // sent, and resend the progress with it: the client reads a claim's reward through the new index, so a client
        // still holding the old progress could take the same reward twice in the tick between (2026-10-22 review).
        boolean moved = applyRewardRemap(GuideProgressStore.get(server), ProgressData.takeRewardRemap());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ProgressData.sync(player);
            if (moved) {
                ProgressService.markDirty(player);
                ProgressService.flush(player);
            }
        }
    }

    /**
     * An operator command's write, through the same op engine and publish path as the editor (2026-10-22). Commands
     * do not need editing mode: their literal already carries permission level 2, and {@code writerPermissionLevel}
     * keeps the same rule about writing command rewards. The change is published at once, so a command that reports
     * "created X" is followed by a book that contains X.
     */
    public static ProgressionEditor.Outcome applyCommand(MinecraftServer server, int writerPermissionLevel,
                                                         String chapterId, long revision, String op, JsonObject args) {
        if (editor == null || worldRoot == null) {
            return new ProgressionEditor.Outcome(false, false, false, "", revision,
                    List.of("the server has no world loaded"));
        }
        ProgressionEditor.Outcome outcome = editor.apply(ProgressData.packChapters(), ProgressData.packTables(),
                ProgressData.packSources(), chapterId, revision, op, args, ProgressData.packUnreadable(),
                writerPermissionLevel);
        if (outcome.changed()) {
            dirty = true;
            publishAt = server.getTickCount();
            publish(server);
            broadcastChange(server, null, editor.lastActivity(), true);
        }
        return outcome;
    }

    /** The revision a table's next write must name, or 0 when it was never edited. */
    public static long tableRevision(String id) {
        if (editor == null) {
            return 0;
        }
        return ProgressionOverlay.read(editor.overlayRoot()).tableRevision(id);
    }

    /**
     * Moves the saved claim records for a reward remap, and tells the caller whether anything moved so that it can
     * resend the progress the new indices belong to.
     */
    static boolean applyRewardRemap(GuideProgressStore store,
                                    java.util.Map<String, java.util.Map<Integer, Integer>> remap) {
        return store.remapRewardIndices(remap);
    }

    /**
     * Export and test drive the commands rather than reimplementing them. Both echo the request's revision: they do
     * not write a chapter, and a control reply must not move the client's revision for the one it named.
     */
    private static void control(ServerPlayer player, EditorOpPayload request, String chapterId, JsonObject args) {
        long revision = request.chapterRevision();
        if (request.op().equals("export")) {
            String namespace = EditorOps.exportNamespace(args, chapterId);
            String command = EditorOps.exportCommand(namespace == null ? "" : namespace);
            if (command == null) {
                reply(player, request, chapterId, false, "", List.of("no namespace to export"), revision);
                return;
            }
            boolean force = EditorOps.forceRequested(args);
            Path folder = player.level().getServer().getWorldPath(LevelResource.DATAPACK_DIR)
                    .resolve(ProgressExport.packFolder(namespace));
            String refusal = EditorOps.exportRefusal(namespace, force, Files.exists(folder));
            if (refusal != null) {
                reply(player, request, chapterId, false, "", List.of(refusal), revision);
                return;
            }
            command = EditorOps.exportCommand(namespace, force);
            int result = ServerCommands.run(player, command, 2, false);
            // the reply carries the pack folder's name, not a path on the server: the author already knows their world
            EditorOps.ControlOutcome outcome = EditorOps.controlOutcome("export", result,
                    ProgressExport.packFolder(namespace));
            reply(player, request, chapterId, outcome.ok(), "", messages(outcome), revision);
            return;
        }
        String command = EditorOps.testCommand(chapterId);
        JsonObject chapters = ProgressData.mergedBundle().getAsJsonObject("chapters");
        if (command == null || chapters == null || !chapters.has(chapterId)) {
            reply(player, request, chapterId, false, "", List.of("this chapter is not in the book"), revision);
            return;
        }
        String partyRefusal = EditorOps.testRefusal(
                TeamResolver.members(player.level().getServer(), TeamResolver.teamId(player.level().getServer(), player.getUUID())));
        if (partyRefusal != null) {
            reply(player, request, chapterId, false, "", List.of(partyRefusal), revision);
            return;
        }
        int result = ServerCommands.run(player, command, 2, false);
        EditorOps.ControlOutcome outcome = EditorOps.controlOutcome("test_chapter", result, "");
        if (outcome.leaveEditing()) {
            // the point of the button is to see the chapter as a player: the map must stop offering editing at once
            setEditing(player, false);
        }
        reply(player, request, chapterId, outcome.ok(), "", messages(outcome), revision);
    }

    private static List<String> messages(EditorOps.ControlOutcome outcome) {
        return outcome.message().isEmpty() ? List.of() : List.of(outcome.message());
    }

    /** Null when the write is a plain v1 edit; otherwise the v2 chapter or item the edit would have changed. */
    static String guideOwned(String chapterId, JsonObject args) {
        if (!chapterId.isEmpty() && ProgressData.guide().chapters().containsKey(chapterId)) {
            return "chapter " + chapterId;
        }
        for (String key : new String[]{"id", "node", "item", "target"}) {
            com.google.gson.JsonElement e = args.get(key);
            if (e != null && e.isJsonPrimitive()) {
                String id = e.getAsString();
                if (ProgressData.guide().items().containsKey(id)) {
                    return "item " + id;
                }
            }
        }
        return null;
    }

    private static void reply(ServerPlayer player, EditorOpPayload request, String chapterId, boolean ok,
                              String createdId, List<String> messages, long revision) {
        StringBuilder joined = new StringBuilder();
        for (String m : messages) {
            if (m == null || m.isEmpty()) {
                continue;
            }
            if (!joined.isEmpty()) {
                joined.append('\n');
            }
            joined.append(m);
            if (joined.length() >= 4000) {
                // the codec allows 4096; one validator line more is not worth losing the whole reply
                break;
            }
        }
        String text = joined.length() > 4000 ? joined.substring(0, 4000) : joined.toString();
        Services.PLATFORM.sendToPlayer(player, new EditorReplyPayload(request.requestId(), chapterId, ok,
                createdId == null ? "" : createdId, text, revision));
    }
}
