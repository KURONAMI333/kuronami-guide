package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.state.GuideClaimMark;
import com.kuronami.guide.Constants;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.network.ActionPayload;
import com.kuronami.guide.network.EditorOpPayload;
import com.kuronami.guide.network.OpenPayload;
import com.kuronami.guide.network.ProgressPayload;
import com.kuronami.guide.network.SyncPayload;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.client.viewer.QuestViewerData;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/** Client entry points shared by both loaders: the synced data, the player's progress and the keys. */
public final class ClientProgress {

    public static final KeyMapping OPEN_KEY = new KeyMapping("key.kuronami_guide.open", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K, "key.categories.kuronami_guide");

    private static SyncState<ClientModel, ProgressRules> sync = SyncState.empty();
    /** Bumped whenever the synced book or the player's progress is replaced, so caches keyed on it can retry. */
    private static final java.util.concurrent.atomic.AtomicLong REVISION =
            new java.util.concurrent.atomic.AtomicLong();
    /** Everything the screens read, decoded from the server's progress packet. */
    private static GuideClientView view = GuideClientView.EMPTY;
    /** The JSON {@link #view} was decoded from: a packet carrying it again replaces nothing, so identity-keyed
     *  screen caches (the chapter rail) survive a resend that changed no progress (2026-12-09 review). */
    private static String viewJson;
    /** False until the first progress packet after joining, so joining does not replay every change as news. */
    private static boolean haveProgress;
    /** Set by the loader module: sends a payload to the server. */
    public static Consumer<ActionPayload> sender = a -> { };
    /** Set by the loader module: sends one editor op to the server. */
    public static Consumer<EditorOpPayload> editorSender = p -> { };
    /** The chapter JSON exactly as the server sent it, for copying nodes without a round trip. */

    /** Tombstones for the restore list: deleted chapters and each live chapter's deleted node ids. */

    private static int receivingGeneration = -1;
    private static ByteArrayOutputStream buffer;
    private static int nextPart;
    /** Quests "claim all" would take; read every frame, so it is worked out once per view/model pair. */
    private static final ProgressCountCache CLAIMABLE = new ProgressCountCache();
    /** The G hold: a page opens once the key has been down {@link GuideHold#HOLD_MS}, not on the press. */
    private static final GuideHold GUIDE_HOLD = new GuideHold();
    /** The screen active when the current hold began; a screen change mid-hold cancels it cleanly. */
    private static net.minecraft.client.gui.screens.Screen guideHoldScreen;
    /** The key was down last tick, so one press begins one hold and a kept-down key does not begin another. */
    private static boolean guideKeyWasDown;
    /** Item and block ids an unmet restriction covers, to their reason; replaced with each progress packet. */
    private static Map<String, String> lockedHints = Map.of();
    /** Times the finished-import sound and keeps the reload's toasts quiet until the new chapters are drawn. */
    private static final ImportSoundGate IMPORT_SOUND = new ImportSoundGate();

    private ClientProgress() {
    }

    static {
        com.kuronami.guide.scene.GuideScene.setPackTranslator(key -> {
            ClientModel cur = sync.model();
            return cur == null ? null : cur.translate(key);
        });
    }

    /** The server is about to reload an import: hold the toasts and wait for the finished sound. */
    public static void importStarted() {
        IMPORT_SOUND.begin(net.minecraft.Util.getMillis(), RecipeViewer.Holder.hasJei());
    }

    /** A recipe viewer (JEI) tore down its runtime for a datapack reload. */
    public static void onViewerReloadStart() {
        IMPORT_SOUND.onViewerReloadStart(net.minecraft.Util.getMillis());
    }

    /** A recipe viewer (JEI) finished rebuilding its runtime after a datapack reload. */
    public static void onViewerReloadEnd() {
        IMPORT_SOUND.onViewerReloadEnd();
    }

    /** Whether an import's reload is still on its way; the guide's toasts stay silent until it lands. */
    public static boolean importPending() {
        return IMPORT_SOUND.suppressing(net.minecraft.Util.getMillis());
    }

    /** Called on the client main thread for every slice of the bundle. */
    public static void onSync(SyncPayload p) {
        if (p.part() == 0 || p.generation() != receivingGeneration) {
            receivingGeneration = p.generation();
            buffer = new ByteArrayOutputStream();
            nextPart = 0;
        }
        if (p.part() != nextPart) {
            Constants.LOG.warn("Progression sync out of order (got {}, expected {}); waiting for the next full send", p.part(), nextPart);
            receivingGeneration = -1;
            return;
        }
        buffer.writeBytes(p.data());
        nextPart++;
        if (nextPart == p.total()) {
            boolean synced = false;
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(buffer.toByteArray()))) {
                JsonObject bundle = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                // build everything first: a throw halfway must not leave a new model next to the old rules
                ClientModel nextModel = new ClientModel(bundle);
                ProgressRules nextRules = new ProgressRules(ProgressModel.of(bundle));
                JsonObject nextChapters = bundle.has("chapters") && bundle.get("chapters").isJsonObject()
                        ? bundle.getAsJsonObject("chapters").deepCopy() : new JsonObject();
                JsonObject nextTables = bundle.has("reward_tables") && bundle.get("reward_tables").isJsonObject()
                        ? bundle.getAsJsonObject("reward_tables").deepCopy() : new JsonObject();
                JsonObject nextDeleted = bundle.has("deleted") && bundle.get("deleted").isJsonObject()
                        ? bundle.getAsJsonObject("deleted").deepCopy() : new JsonObject();
                com.google.gson.JsonArray nextRestrictions = bundle.has("restrictions")
                        && bundle.get("restrictions").isJsonArray()
                        ? bundle.getAsJsonArray("restrictions").deepCopy() : new com.google.gson.JsonArray();
                com.google.gson.JsonObject nextSettings = bundle.has("settings")
                        && bundle.get("settings").isJsonObject()
                        ? bundle.getAsJsonObject("settings").deepCopy() : new com.google.gson.JsonObject();
                // an editor's bundle carries every locale for the translation screen; a reader's carries two
                com.google.gson.JsonObject nextLangs = bundle.has("lang") && bundle.get("lang").isJsonObject()
                        ? bundle.getAsJsonObject("lang").deepCopy() : new com.google.gson.JsonObject();
                com.google.gson.JsonObject nextLangRevisions = bundle.has("lang_revisions")
                        && bundle.get("lang_revisions").isJsonObject()
                        ? bundle.getAsJsonObject("lang_revisions").deepCopy() : new com.google.gson.JsonObject();
                // a filter's items come from the tags this server sent, so items worked out for another world are dropped
                com.kuronami.guide.progress.ItemFilter.clearCache();
                sync = new SyncState<>(nextModel, nextRules, nextChapters, nextTables, nextDeleted);
                REVISION.incrementAndGet();
                // page answers measured from the old book must not carry over to this one by node key
                NodeQuickCard.clearPageContent();
                restrictions = nextRestrictions;
                settings = nextSettings;
                langs = nextLangs;
                langRevisions = nextLangRevisions;
                EditorSession.onBundle(bundle);
                Pins.load();
                Ui.loadPalette(net.minecraft.client.Minecraft.getInstance().getResourceManager());
                synced = true;
                Constants.LOG.info("Received {} progression chapters", sync.model().chapters.size());
            } catch (Exception ex) {
                Constants.LOG.error("Could not read progression data from server", ex);
            }
            // a viewer failure must not make a good sync look like a broken bundle
            if (synced) {
                try {
                    QuestViewerData.rebuildAll();
                } catch (RuntimeException ex) {
                    Constants.LOG.error("Could not rebuild the recipe-viewer index", ex);
                }
                reloadOpenScreens();
                IMPORT_SOUND.onSyncComplete(net.minecraft.Util.getMillis());
            } else {
                // a failed bundle decode must not leave the guide muted until the long reload timeout
                IMPORT_SOUND.clear();
            }
            buffer = null;
        }
    }

    /** Redraws the guide screens already open after a live bundle change, keeping what the player had open. */
    private static void reloadOpenScreens() {
        net.minecraft.client.gui.screens.Screen screen = Minecraft.getInstance().screen;
        if (screen instanceof GuidePageScreen page) {
            page.onHotReload();
        } else if (screen instanceof BookSpreadIndexScreen index) {
            index.onHotReload();
        } else if (screen instanceof ProgressScreen progress) {
            progress.onHotReload();
        } else if (screen instanceof CanvasBookScreen canvas) {
            canvas.onHotReload();
        }
    }

    /** A crate was opened: show its loot in the same kind of screen FTB Quests uses. */
    public static void onCrateLoot(com.kuronami.guide.network.CrateLootPayload p) {
        Minecraft.getInstance().setScreen(new CrateLootScreen(p.items(), p.tableId()));
    }

    /** A quest giver, a quest block or an addon asked the server to open the book on one target. */
    public static void onOpen(OpenPayload p) {
        String target = p.target() == null ? "" : p.target();
        if (target.isEmpty()) {
            // a server-driven open (an NPC or a command) never requires the book item in hand
            ProgressScreen.open(true);
        } else {
            ProgressScreen.openTarget(target);
        }
    }

    /** Whether the team's book is closed (FTB Quests' {@code locked}). */
    public static boolean bookLocked() {
        return view.progress().bookLocked();
    }

    /** The player's progress, decoded from the maps the server decided. */
    public static void onProgress(ProgressPayload p) {
        boolean same = p.json() != null && p.json().equals(viewJson);
        GuideClientView next;
        if (same) {
            next = view;
        } else {
            try {
                next = GuideClientView.read(JsonParser.parseString(p.json()).getAsJsonObject());
            } catch (RuntimeException ex) {
                Constants.LOG.error("Could not read progress from server", ex);
                return;
            }
            viewJson = p.json();
        }
        GuideClientView old = view;
        view = next;
        if (!same) {
            REVISION.incrementAndGet();
        }
        Map<String, String> hints = new HashMap<>();
        for (String raw : p.hints()) {
            int cut = raw.indexOf('|');
            if (cut > 0) {
                hints.putIfAbsent(raw.substring(0, cut), raw.substring(cut + 1));
            }
        }
        lockedHints = Map.copyOf(hints);
        if (haveProgress) {
            ProgressFeedback.onUpdate(old, next, p.events());
        }
        haveProgress = true;
        if (!same) {
            QuestViewerData.refreshVisibility();
        }
    }

    /** A plain snapshot of the values the server sent, for screens that still read fields directly. */
    public static PlayerProgress progress() {
        return view.progress();
    }

    /** The decoded progress packet, for helpers that need the sent states rather than a field snapshot. */
    public static GuideClientView view() {
        return view;
    }

    /** The reason an unmet restriction puts on this item's tooltip, or null when it is allowed. */
    public static String restrictionHint(ItemStack stack) {
        if (lockedHints.isEmpty() || stack == null || stack.isEmpty()) {
            return null;
        }
        String hint = lockedHints.get(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        if (hint == null && stack.getItem() instanceof BlockItem blockItem) {
            hint = lockedHints.get(BuiltInRegistries.BLOCK.getKey(blockItem.getBlock()).toString());
        }
        return hint;
    }

    /** The restrictions array of the last bundle; replaced whole, so no other sync state has to know about it. */
    private static com.google.gson.JsonArray restrictions = new com.google.gson.JsonArray();
    private static com.google.gson.JsonObject settings = new com.google.gson.JsonObject();
    /** Every locale the bundle carried (all of them for an editor), keyed by folder name. */
    private static com.google.gson.JsonObject langs = new com.google.gson.JsonObject();
    /** Locale to the overlay's revision; 0 for a locale the overlay never wrote. */
    private static com.google.gson.JsonObject langRevisions = new com.google.gson.JsonObject();

    public static ProgressRules rules() {
        return sync.rules();
    }

    public static ClientModel model() {
        return sync.model();
    }

    /** A value that changes whenever the synced book or the player's progress is replaced. */
    public static long revision() {
        return REVISION.get();
    }

    /** One node's raw chapter JSON, or null; editing copies this so a paste keeps fields the display model drops. */
    public static JsonObject rawNode(String chapterId, String nodeId) {
        if (sync.chapters() == null || !sync.chapters().has(chapterId)) {
            return null;
        }
        com.google.gson.JsonElement chapter = sync.chapters().get(chapterId);
        if (!chapter.isJsonObject()) {
            return null;
        }
        com.google.gson.JsonElement nodes = chapter.getAsJsonObject().get("nodes");
        if (nodes == null || !nodes.isJsonObject() || !nodes.getAsJsonObject().has(nodeId)) {
            return null;
        }
        com.google.gson.JsonElement node = nodes.getAsJsonObject().get(nodeId);
        return node != null && node.isJsonObject() ? node.getAsJsonObject().deepCopy() : null;
    }

    /** Every chapter's raw JSON, as the server last sent it; the table screen counts reward-table references here. */
    public static JsonObject rawChapters() {
        return sync.chapters() == null ? new JsonObject() : sync.chapters().deepCopy();
    }

    /** Every locale of the last bundle, keyed by folder name; a non-editor's bundle holds English and its own. */
    public static com.google.gson.JsonObject langs() {
        return langs.deepCopy();
    }

    /** The revision a translation save for {@code locale} must name. */
    public static long langRevision(String locale) {
        com.google.gson.JsonElement e = langRevisions.get(locale);
        return e == null || !e.isJsonPrimitive() ? 0 : e.getAsLong();
    }

    /** One chapter's raw JSON, or null; the chapter editor patches this so unknown fields survive. */
    public static JsonObject rawChapter(String chapterId) {
        if (sync.chapters() == null || !sync.chapters().has(chapterId) || !sync.chapters().get(chapterId).isJsonObject()) {
            return null;
        }
        return sync.chapters().getAsJsonObject(chapterId).deepCopy();
    }

    /** Every reward table as the server last sent it (pack plus the writable table overlay). */
    public static JsonObject rawTables() {
        return sync.tables().deepCopy();
    }

    /** The restriction rules as the server last sent them (pack plus the writable restrictions file). */
    public static com.google.gson.JsonObject rawSettings() {
        return settings.deepCopy();
    }

    public static com.google.gson.JsonArray rawRestrictions() {
        return restrictions.deepCopy();
    }

    /** The restore list: {@code chapters} (ids) and {@code nodes} (chapter id to node ids). */
    public static JsonObject rawDeleted() {
        return sync.deleted().deepCopy();
    }

    /** State of a node for this player; nodes the rules do not know (should not happen) count as open. */
    /**
     * Whether one of a node's tasks may move now (FTB Quests' {@code require_sequential_tasks}, 2026-10-20). Unknown
     * nodes and tasks count as open, so a data mismatch never hides a task for good.
     */
    /** Whether a task of the node's current stage may move; the server sent this per task. */
    public static boolean taskOpen(String key, int index) {
        return view.taskOpen(key, index);
    }

    /** How often the repeatable quest was completed, as counted by the server. */
    public static int completions(String key) {
        return view.completions(key);
    }

    /** Whether the server considers the node reachable. */
    public static boolean unlocked(String key) {
        return view.unlocked(key);
    }

    /** The client's copy of a quest barrier: the same rule the server uses, from the sent sets. */
    public static boolean barrierAllows(String mode, String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        java.util.Set<String> stages = view.stages();
        if ("stage".equals(mode) && !stages.contains(key)
                && com.kuronami.guide.progress.PackStagesClient.has(key)) {
            stages = new java.util.HashSet<>(stages);
            stages.add(key);
        }
        return com.kuronami.guide.progress.BarrierRule.allows(mode, key, view.completed(), stages);
    }

    public static ProgressRules.State state(String key) {
        return view.state(key);
    }

    /** Whether the server reads this quest's {@code reached_when} guidance condition as met. */
    public static boolean isGuideReached(String key) {
        return view.isGuideReached(key);
    }

    /** Whether the server reads this referenced Minecraft advancement as completed for the player. */
    public static boolean isAdvancementDone(String id) {
        return view.isAdvancementDone(id);
    }

    /** The server's answer for the respec button; the snapshot has no rules to decide it. */
    public static boolean canRespec(String chapterId) {
        return view.canRespec(chapterId);
    }

    /** Whether the player may see the node yet; the server sent the visible nodes. */
    public static boolean visible(String key) {
        if (!view.visible(key)) {
            return false;
        }
        return !(model() != null && model().file.hideExcludedQuests
                && view.state(key) == ProgressRules.State.EXCLUDED);
    }

    /** Chapters hidden from the list as a whole, as decided by the server. */
    public static boolean chapterHidden(String id) {
        return view.chapterHidden(id);
    }

    /** A chapter the pack marks {@code visibility.always_hidden}: read from the bundle, not from progress. */
    public static boolean chapterAlwaysHidden(String id) {
        ProgressModel.Chapter c = sync.rules() == null ? null : sync.rules().model().chapters.get(id);
        return c != null && c.alwaysHidden;
    }

    /** A chapter the player has not unlocked yet: shown greyed in the list, not opened. */
    public static boolean chapterLocked(String id) {
        return view.chapterLocked(id);
    }

    /** Exchange purchases already made on the chapter's pool. */
    public static int exchangeUsed(ClientModel.Chapter c) {
        return c == null ? 0 : view.exchange(ProgressRules.key(c.id, c.pool));
    }

    /**
     * How a node's tile looks. A quest's "claim" is done with a reward waiting (green + gold); a skill's is "can unlock"
     * (white). Locked nodes carry a lock only when they are the next step (every requirement started or done).
     */
    static Tiles.Look look(String key) {
        ProgressModel.Node n = sync.rules() == null ? null : sync.rules().model().nodes.get(key);
        ProgressRules.State s = state(key);
        boolean skill = n != null && n.chapter.isSkills() && n.tasks.isEmpty();
        return switch (s) {
            case DONE -> Tiles.Look.DONE;
            case CLAIM -> skill ? Tiles.Look.AFFORDABLE : Tiles.Look.DONE_REWARD;
            case PROGRESS -> Tiles.Look.PROGRESS;
            case OPEN -> Tiles.Look.OPEN;
            case EXCLUDED -> Tiles.Look.EXCLUDED;
            case LOCKED -> {
                if (n == null) {
                    yield Tiles.Look.LOCKED_NEAR;
                }
                // the next step: with "all", every requirement is reachable; with "any", one of them is
                boolean any = n.requireMode.startsWith("any");
                boolean someNear = false;
                boolean someFar = false;
                for (String r : n.requires) {
                    boolean far = state(r) == ProgressRules.State.LOCKED || state(r) == ProgressRules.State.EXCLUDED;
                    someFar |= far;
                    someNear |= !far;
                }
                yield (any ? someNear || n.requires.isEmpty() : !someFar) ? Tiles.Look.LOCKED_NEAR : Tiles.Look.LOCKED_FAR;
            }
        };
    }

    /** The icon a node's tile shows (its own; claiming is shown by the tile, not by swapping the icon). */
    static net.minecraft.world.item.ItemStack iconFor(ClientModel.Node n) {
        if (n.iconTask != null) {
            net.minecraft.world.item.ItemStack shown = n.iconTask.icon();
            if (!shown.isEmpty()) {
                return shown;
            }
        }
        return n.icon;
    }

    /** Computes the current soft-progress state for one book, or null when nothing is synced/visible. */
    @org.jetbrains.annotations.Nullable
    static BookIndexLogic.SoftGuideState softGuideState(@org.jetbrains.annotations.Nullable String bookId) {
        ClientModel m = model();
        if (bookId == null || bookId.isBlank() || m == null) {
            return null;
        }
        java.util.List<ClientModel.Chapter> chapters = BookIndexLogic.chaptersOf(m, bookId, null);
        if (chapters.isEmpty()) {
            return null;
        }
        return BookIndexLogic.softGuideOf(chapters, c -> {
            java.util.List<ClientModel.Node> out = new java.util.ArrayList<>();
            for (ClientModel.Node n : c.nodes.values()) {
                if (visible(n.key)) {
                    out.add(n);
                }
            }
            return BookIndexLogic.orderChapterNodes(out);
        }, ClientProgress::isGuideReached);
    }

    /** The current soft-progress entry key for {@code bookId}, or null when none is active/unreached. */
    @org.jetbrains.annotations.Nullable
    public static String softGuideCurrent(@org.jetbrains.annotations.Nullable String bookId) {
        BookIndexLogic.SoftGuideState s = softGuideState(bookId);
        return s == null ? null : s.currentKey();
    }

    /** Whether the node's B-3 {@code unknown_icon} / {@code unknown_title} placeholder is currently active. */
    public static boolean isUnknownActive(ClientModel.Node n) {
        if (n == null) {
            return false;
        }
        boolean hasUnknown = !n.unknownIcon.isEmpty() || n.unknownIconTexture != null
                || n.unknownIconEntity != null || n.unknownTitle != null;
        if (!hasUnknown) {
            return false;
        }
        String ch = n.key.lastIndexOf('/') >= 0 ? n.key.substring(0, n.key.lastIndexOf('/')) : "";
        return EntryCodex.isUnknownActive(true, n.unknownWhen, ch, n.key, PageTargets.conditionState());
    }

    /** The node's visible title right now: {@code unknown_title} while unknown is active, else its normal title. */
    public static net.minecraft.network.chat.Component displayTitle(ClientModel.Node n) {
        if (n == null) {
            return net.minecraft.network.chat.Component.empty();
        }
        if (n.unknownTitle != null && isUnknownActive(n)) {
            return n.unknownTitle;
        }
        return n.title == null ? net.minecraft.network.chat.Component.literal(n.id) : n.title;
    }

    /** The active B-3 stamp on {@code n} right now, or null when none match. */
    @org.jetbrains.annotations.Nullable
    public static EntryCodex.StampSpec activeStamp(ClientModel.Node n) {
        if (n == null || n.stamps == null || n.stamps.isEmpty()) {
            return null;
        }
        String ch = n.key.lastIndexOf('/') >= 0 ? n.key.substring(0, n.key.lastIndexOf('/')) : "";
        return EntryCodex.activeStamp(n.stamps, ch, n.key, PageTargets.conditionState());
    }

    /** Draws an entry's active stamp badge (if any) in one corner of {@code x, y, w, h}. */
    static void drawEntryStamp(net.minecraft.client.gui.GuiGraphics g, ClientModel.Node n,
                               int x, int y, int w, int h, int pad) {
        EntryCodex.StampSpec stamp = activeStamp(n);
        if (stamp == null) {
            return;
        }
        net.minecraft.resources.ResourceLocation tex = net.minecraft.resources.ResourceLocation.tryParse(stamp.texture());
        if (tex == null) {
            return;
        }
        int[] pos = EntryCodex.cornerPosition(x, y, w, h, stamp.size(), stamp.position(), pad);
        Tiles.textureIcon(g, tex, pos[0], pos[1], stamp.size());
    }

    /** Draws an entry's active stamp in the corner of its page area when {@code page_size > 0}. */
    /** Timestamp (System.nanoTime) when each entry's stamp slam started in this session. */
    private static final Map<String, Long> STAMP_SLAM_START = new java.util.concurrent.ConcurrentHashMap<>();

    static void drawPageCornerStamp(net.minecraft.client.gui.GuiGraphics g, ClientModel.Node n,
                                    int x, int y, int w, int h, int pad) {
        ClientModel m = model();
        ClientModel.Chapter ch = (m == null || n == null) ? null : m.chapterOf.get(n.key);
        ClientModel.BookMeta meta = (m == null || ch == null || ch.bookId == null) ? null : m.bookMeta(ch.bookId);
        drawPageCornerStamp(g, n, meta, x, y, w, h, pad, true);
    }

    static void drawPageCornerStamp(net.minecraft.client.gui.GuiGraphics g, ClientModel.Node n,
                                    @org.jetbrains.annotations.Nullable ClientModel.BookMeta meta,
                                    int x, int y, int w, int h, int pad, boolean shellOpened) {
        if (n == null) {
            return;
        }
        EntryCodex.StampSpec stamp = activeStamp(n);
        GuideStampEffect.syncReached(n.key, stamp != null);
        if (stamp == null || stamp.pageSize() <= 0) {
            STAMP_SLAM_START.remove(n.key);
            return;
        }
        net.minecraft.resources.ResourceLocation tex = net.minecraft.resources.ResourceLocation.tryParse(stamp.texture());
        if (tex == null) {
            return;
        }
        boolean animEnabled = meta == null || meta.shell().styleSpec().stampAnim();
        if (GuideStampEffect.shouldTrigger(n.key, true, shellOpened, animEnabled)) {
            GuideStampEffect.markPlayed(n.key);
            STAMP_SLAM_START.put(n.key, System.nanoTime());
            ProgressFeedback.stampSlam(meta == null ? null : meta.shell().sounds().stamp());
        }
        int sz = Math.min(stamp.pageSize(), Math.max(12, Math.min(w, h) - pad * 2));
        int[] pos = EntryCodex.cornerPosition(x, y, w, h, sz, stamp.position(), pad);
        Long started = STAMP_SLAM_START.get(n.key);
        GuideStampEffect.SlamPose pose = started == null
                ? GuideStampEffect.SlamPose.SETTLED
                : GuideStampEffect.pose((System.nanoTime() - started) / 1_000_000_000.0, ClientConfig.reduceMotion());
        if (pose.finished()) {
            STAMP_SLAM_START.remove(n.key);
            Tiles.textureIcon(g, tex, pos[0], pos[1], sz);
            return;
        }
        float cx = pos[0] + sz / 2f;
        float cy = pos[1] + sz / 2f;
        if (pose.dustAlpha() > 0.02f) {
            int ring = Math.round(sz * (0.62f + (1f - pose.dustAlpha()) * 0.35f));
            int dustColor = Tiles.withAlpha(Ui.ACCENT, pose.dustAlpha() * 0.45f);
            Ui.outline(g, Math.round(cx - ring / 2f), Math.round(cy - ring / 2f), ring, ring, Ui.R2, dustColor);
        }
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        if (pose.rotationDeg() != 0f) {
            g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(pose.rotationDeg()));
        }
        g.pose().scale(pose.scale(), pose.scale(), 1f);
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, pose.alpha());
        Tiles.textureIcon(g, tex, -sz / 2f, -sz / 2f, sz);
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        g.pose().popPose();
    }

    /** What a node's tile shows: its icon item, or the drawn/entity icon the importer kept (respecting B-3 unknown). */
    static Tiles.Glyph glyphFor(ClientModel.Node n) {
        if (n != null && isUnknownActive(n)) {
            if (n.unknownIconTexture != null || n.unknownIconEntity != null) {
                return new Tiles.Glyph(net.minecraft.world.item.ItemStack.EMPTY, n.unknownIconTexture, n.unknownIconEntity);
            }
            if (!n.unknownIcon.isEmpty()) {
                return Tiles.Glyph.item(n.unknownIcon);
            }
        }
        if (n.iconTexture != null || n.iconEntity != null) {
            return new Tiles.Glyph(net.minecraft.world.item.ItemStack.EMPTY, n.iconTexture, n.iconEntity);
        }
        net.minecraft.world.item.ItemStack stack = iconFor(n);
        if (stack.isEmpty()) {
            // no icon of its own and nothing to show for the first task: its kind's picture, never an empty frame
            return Tiles.Glyph.symbol(NodeIconFallback.symbol(false, false, n.tasks.isEmpty() ? null : n.tasks.get(0).type));
        }
        return Tiles.Glyph.item(stack);
    }

    public static double fraction(String key) {
        return view.fraction(key);
    }

    /** Points that can be spent now in a skill chapter, as counted by the server. */
    public static int points(String chapterId) {
        ClientModel.Chapter c = model() == null ? null : model().chapters.stream()
                .filter(ch -> ch.id.equals(chapterId)).findFirst().orElse(null);
        return c == null || !c.skills ? 0 : view.points(ProgressRules.key(c.id, c.pool));
    }

    public static void send(String action, String node, int index) {
        sender.accept(new ActionPayload(action, node == null ? "" : node, index));
    }

    /** An action that also carries a choice option (one reward of a choice table). */
    public static void send(String action, String node, int index, int choice) {
        sender.accept(new ActionPayload(action, node == null ? "" : node, index, choice));
    }

    /** Whether one reward of a node was taken, from the server's claim marks (v2 items carry their stage). */
    public static boolean rewardClaimed(String node, int index) {
        return GuideClaimMark.claimed(view.progress().claimedRewards, node, index, view.guideStage(node) >= 0);
    }

    /**
     * Quests "claim all" would take right now (2026-10-20): completed, not excluded from claim all, and with no
     * choice left to make. Used by the chapter list's collect row and the buttons outside the screen.
     */
    public static int claimableCount() {
        ClientModel m = sync.model();
        if (m == null) {
            return 0;
        }
        if (CLAIMABLE.valid(view, m)) {
            return CLAIMABLE.value();
        }
        int n = 0;
        for (ClientModel.Node node : m.nodesByKey.values()) {
            ClientModel.Chapter chapter = m.chapterOf.get(node.key);
            if ((chapter != null && chapter.skills) || node.needsChoice() || node.excludeFromClaimAll) {
                continue;
            }
            if (view.state(node.key) == ProgressRules.State.CLAIM) {
                n++;
            }
        }
        CLAIMABLE.store(view, m, n);
        return n;
    }

    /**
     * A key pressed in any other screen. The open key over an item (in an inventory, or in the recipe viewer's lists)
     * opens the quest that wants that item; with no such quest the key is left alone. The guide key is not here: it is
     * a hold ({@link #tickGuideHold}), polled every tick, so the screen does not see it acted on.
     */
    public static boolean onScreenKey(net.minecraft.client.gui.screens.Screen screen, int key, int scan) {
        if (screen instanceof ProgressScreen || screen instanceof GuidePageScreen
                || screen instanceof BookSpreadIndexScreen || screen instanceof GuideSceneScreen
                || !OPEN_KEY.matches(key, scan) || sync.model() == null) {
            return false;
        }
        // a key typed into a text field is a letter, not a shortcut (the creative search, an anvil, the viewer's search)
        if (screen.getFocused() instanceof net.minecraft.client.gui.components.EditBox
                || screen.getFocused() instanceof net.minecraft.client.gui.components.MultiLineEditBox) {
            return false;
        }
        net.minecraft.world.item.ItemStack stack = net.minecraft.world.item.ItemStack.EMPTY;
        RecipeViewer viewer = RecipeViewer.Holder.get();
        if (viewer != null && viewer.typing()) {
            return false;
        }
        if (viewer != null) {
            stack = viewer.underMouse();
        }
        if (stack.isEmpty() && screen instanceof com.kuronami.guide.mixin.AbstractContainerScreenAccessor a) {
            var slot = a.kGuide$hoveredSlot();
            if (slot != null && slot.hasItem()) {
                stack = slot.getItem();
            }
        }
        String quest = ItemTooltips.questFor(stack);
        if (quest == null) {
            return false;
        }
        ProgressScreen.openAt(quest);
        return true;
    }

    /** Leaving a server: forget its data so another server never shows it. */
    public static void onLogout() {
        sync = SyncState.empty();
        view = GuideClientView.EMPTY;
        REVISION.incrementAndGet();
        viewJson = null;
        lockedHints = Map.of();
        haveProgress = false;
        receivingGeneration = -1;
        buffer = null;
        CLAIMABLE.clear();
        GUIDE_HOLD.cancel();
        guideHoldScreen = null;
        guideKeyWasDown = false;
        EditorSession.onLogout();
        ClientTeam.onLogout();
        PartClient.clear();
        NodeQuickCard.clearPageContent();
        ClientCues.clear();
        ProgressScreen.clearViews();
        BookSpreadIndexScreen.clearSoftChapterMemory();
        OverviewConfig.clearHistory();
        GuideStampEffect.resetAll();
        STAMP_SLAM_START.clear();
        ProgressHud.clear();
        Motion.clear();
        QuestViewerData.clear();
        IMPORT_SOUND.clear();
        Ui.applyBookLook(null, null);
    }

    /** A client resource reload finished: masks, pictures and open scenes are measured again from the new pack contents. */
    public static void onResourceReload() {
        ClientModel m = model();
        if (m != null) {
            m.refreshLocale();
        }
        BookShell.onResourceReload();
        FrameDraw.onResourceReload();
        Ui.invalidatePalette();
        Tiles.reload();
        RecipePanelStyle.onResourceReload();
        TemplateFiles.clear();
        GuideEntityPreview.clear();
        reloadOpenScreens();
    }

    /** Called every client tick by the loader module. The same key opens and closes the screen. */
    public static void onClientTick() {
        QuestViewerData.onClientTick();
        EditorChangelog.tick(net.minecraft.Util.getMillis());
        if (IMPORT_SOUND.tick(net.minecraft.Util.getMillis())) {
            ProgressFeedback.importDone();
        }
        Minecraft mc = Minecraft.getInstance();
        if (DevTour.ENABLED) {
            DevTour.tick();
        }
        while (OPEN_KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null) {
                ProgressScreen.open();
            }
        }
        tickGuideHold(mc);
    }

    /**
     * The guide key is a hold: the page opens once the key has been down long enough, and letting go first cancels
     * it. The key is polled rather than taken from the mapping, because a mapping only updates while no screen is
     * open, and the hold has to work over an inventory too.
     */
    private static void tickGuideHold(Minecraft mc) {
        boolean down = BookKeys.down(BookKeys.GUIDE_FROM_VIEWER);
        if (!down) {
            GUIDE_HOLD.cancel();
            guideHoldScreen = null;
            guideKeyWasDown = false;
            return;
        }
        if (guideKeyWasDown) {
            // a key kept down does not begin a second hold; the one running follows its target and screen
            if (!GUIDE_HOLD.active()) {
                return;
            }
            if (mc.screen != guideHoldScreen) {
                GUIDE_HOLD.cancel();
                guideHoldScreen = null;
                return;
            }
            String target = guideTarget(mc);
            if (target == null || !target.equals(GUIDE_HOLD.target())) {
                GUIDE_HOLD.cancel();
                guideHoldScreen = null;
                return;
            }
            if (GUIDE_HOLD.due(net.minecraft.Util.getMillis())) {
                net.minecraft.client.gui.screens.Screen origin = guideHoldScreen;
                GUIDE_HOLD.finished();
                guideHoldScreen = null;
                GuidePageScreen.open(origin, target, aimedBlock(mc));
            }
            return;
        }
        guideKeyWasDown = true;
        if (!guideAllowed()) {
            return;
        }
        String target = guideTarget(mc);
        if (target != null) {
            guideHoldScreen = mc.screen;
            GUIDE_HOLD.begin(net.minecraft.Util.getMillis(), target);
        }
    }

    /** Whether the guide key may open a page at all: the option is on and the book is neither off nor locked. */
    private static boolean guideAllowed() {
        if (!ClientConfig.guideFromViewer()) {
            return false;
        }
        ClientModel m = model();
        if (m != null && m.file.disableGui) {
            return false;
        }
        // the refusal itself is checked before the hold begins, so the player never gets a toast for a key they held
        return !bookLocked();
    }

    /**
     * Whether the guide key may open a page right now: the same rule as the hold itself. The tooltip's hold hint asks
     * this, so the hint never offers a key that would do nothing (2026-12-06, ATM10).
     */
    public static boolean guideHoldAllowed() {
        return guideAllowed();
    }

    /** The page the guide key points at right now, or null when nothing is aimed at; the tooltip's hint uses this. */
    public static String holdTarget() {
        return guideTarget(Minecraft.getInstance());
    }

    /**
     * The block under the pointer in the world, or null inside a screen or when the pointer is not on a block. A page
     * the guide key opens from a block carries it to the server for its pieces' data.
     */
    private static net.minecraft.core.BlockPos aimedBlock(Minecraft mc) {
        if (mc.screen != null || mc.level == null || mc.hitResult == null
                || mc.hitResult.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
            return null;
        }
        net.minecraft.core.BlockPos pos = ((net.minecraft.world.phys.BlockHitResult) mc.hitResult).getBlockPos();
        return mc.level.getBlockState(pos).isAir() ? null : pos.immutable();
    }

    /**
     * The page the guide key points at: over an item in another screen, or at the block or entity under the pointer
     * in the world. Null when there is nothing to open.
     */
    private static String guideTarget(Minecraft mc) {
        if (mc.player == null) {
            return null;
        }
        ItemStack stack = ItemStack.EMPTY;
        if (mc.screen != null) {
            if (mc.screen instanceof ProgressScreen || mc.screen instanceof GuidePageScreen
                    || mc.screen instanceof BookSpreadIndexScreen || mc.screen instanceof GuideSceneScreen) {
                return null;
            }
            if (mc.screen.getFocused() instanceof net.minecraft.client.gui.components.EditBox
                    || mc.screen.getFocused() instanceof net.minecraft.client.gui.components.MultiLineEditBox) {
                return null;
            }
            RecipeViewer viewer = RecipeViewer.Holder.get();
            if (viewer != null) {
                if (viewer.typing()) {
                    return null;
                }
                stack = viewer.underMouse();
            }
            if (stack.isEmpty() && mc.screen instanceof com.kuronami.guide.mixin.AbstractContainerScreenAccessor a) {
                var slot = a.kGuide$hoveredSlot();
                if (slot != null && slot.hasItem()) {
                    stack = slot.getItem();
                }
            }
        } else {
            if (mc.level != null && mc.hitResult != null) {
                if (mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                    var block = (net.minecraft.world.phys.BlockHitResult) mc.hitResult;
                    var state = mc.level.getBlockState(block.getBlockPos());
                    if (!state.isAir()) {
                        stack = new ItemStack(state.getBlock().asItem());
                    }
                } else if (mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.ENTITY) {
                    var entity = (net.minecraft.world.phys.EntityHitResult) mc.hitResult;
                    stack = entity.getEntity().getPickResult();
                    if (stack == null) {
                        stack = ItemStack.EMPTY;
                    }
                }
            }
            String aimed = resolveGuideKey(stack);
            if (aimed != null) {
                return aimed;
            }
            // aiming at air or an unguided block falls back to what the player is holding
            return resolveGuideKey(mc.player.getMainHandItem());
        }
        return resolveGuideKey(stack);
    }

    private static String resolveGuideKey(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String key = ItemTooltips.guideFor(stack);
        ClientModel m = model();
        if (key == null || m == null || !m.nodesByKey.containsKey(key) || !visible(key)) {
            return null;
        }
        return key;
    }

    /** Whether a hold towards a page is running; the ring reads this. */
    public static boolean holdActive() {
        return GUIDE_HOLD.active();
    }

    /** How far the hold has run, 0 to 1; the ring reads this. */
    public static float holdProgress(long now) {
        return GUIDE_HOLD.progress(now);
    }
}
