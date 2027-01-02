package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.api.client.BookScreenFactory;
import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.api.client.PartContext;
import com.kuronami.guide.api.client.PageRenderContext;
import com.kuronami.guide.scene.GuideScene;
import com.kuronami.guide.client.compat.PonderBridge;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The guidebook's page view (rebuilt 2026-12-05): one column of readable blocks with a fixed header and a scrolled body.
 * The positions come from {@link GuidePageLayout}, the body from {@link PageDoc}, and the quest band from
 * {@link QuestBand#renderStrip}. Nothing here measures a frame from the one before: the page is worked out whole from the
 * screen size, so a resize, a scroll and a click all read the same numbers.
 */
public final class GuidePageScreen extends Screen implements com.kuronami.guide.api.client.ExpandedSceneParent {

    private static final int BTN = GuidePageLayout.BTN;
    private static final int PILL_H = GuidePageLayout.PILL_H;
    private static final int PILL_PAD = GuidePageLayout.PILL_PAD;
    private static final int PILL_ICON = GuidePageLayout.PILL_ICON;
    private static final int PILL_CHEVRON = GuidePageLayout.PILL_CHEVRON;

    private String nodeKey;
    /** The block the guide key opened this page from; null when it was opened any other way. */
    @Nullable
    private final BlockPos origin;
    /** The dimension the page was opened in, beside {@link #origin}: a block position means nothing across
     *  dimensions, so when the player has since changed dimension the origin is no longer sent or handed to a
     *  piece (see {@link #effectiveOrigin()}). */
    @Nullable
    private final ResourceLocation originDimension;
    private final Screen parent;
    private ClientModel.Node node;
    private String chapterTitle = "";
    private String chapterId = "";
    /** A {@code #section} anchor from the link that opened this page, applied once the first layout stands. */
    private String pendingSection;
    private String nodeId = "";
    private List<PageDoc.Block> blocks = List.of();
    private int scroll;
    private final SmoothScroll smoothScroll = new SmoothScroll();
    private GuidePageLayout.Page page;
    /** The inputs the last layout was built from and its result (2026-12-09 review C2): an unchanged page is
     *  not re-measured every frame. Cleared when the page is re-read, so part answers, theme changes, resizes
     *  and hot reloads (all keyed below, and {@link #init()} itself) rebuild it. */
    private LayoutKey layoutKey;
    private GuidePageLayout.Page layoutPage;
    private final ScreenMeasurer measurer = new ScreenMeasurer();
    /** Part contexts of the current frame, by occurrence key: one {@code dataFor} copy per occurrence per frame. */
    private final Map<String, PartContext> partMemo = new LinkedHashMap<>();
    /** Last embed tick per carousel occurrence and candidate index, by wall clock: a viewer's {@code tick()} runs at tick rate, not frame rate. */
    private record EmbedTickKey(String target, int occurrence, int index) {
    }

    private final Map<EmbedTickKey, Long> embedTickedAt = new LinkedHashMap<>();
    private float partialTick;
    private ItemStack hoverStack = ItemStack.EMPTY;
    /** The block under the pointer in a 3D scene this frame, for the recipe/uses keys; cleared with hoverStack. */
    private ItemStack sceneHoverStack = ItemStack.EMPTY;
    private List<Component> hoverTip;
    private boolean draggingScroll;
    private int scrollThumbH;
    private GuideScene dragScene;
    private double scenePressX;
    private double scenePressY;
    /** Set for the hop to the full-screen scene viewer: that visit must not tear this page down. */
    private boolean openingExpandedScene;
    private final String backLabel = Component.translatable("screen.kuronami_guide.page_tree").getString();
    /** The full-text search over every page (Ctrl+K); a page picked there opens over the page we came from. */
    private GuideSearchOverlay search;

    /** The book this page belongs to and whether it opens on spreads; set by {@link #init()}. */
    private String bookId;
    private ClientModel.BookMeta bookMeta;
    /** A guidebook: it must be carried to open, or it opens on an index; its tree nav becomes the index. */
    private boolean guideBookType;
    /** A spread guidebook with no quest work in it: the tree switch gives way to the index alone. */
    private boolean pureGuideBookType;
    private BookAppearance.Resolved spreadAppearance;
    private boolean spreadMode;
    /** The book's frame layout is the split one: a navigation pane on the left, the page on the right. */
    private boolean splitMode;
    /** The book's frame, resolved from its shell; EMPTY when it writes none. */
    private BookShell.FrameSpec frameSpec = BookShell.FrameSpec.EMPTY;
    /** The sheet the page is laid out in when a frame decides it (split's right pane, a sized single page). */
    private GuidePageLayout.Rect forcedSheet;
    private BookShell.PaddingSpec forcedPadding = BookShell.PaddingSpec.EMPTY;
    /** True when the frame's own drawing replaced the screen's blur, ground and sheet. */
    private boolean suppressOwnBackdrop;
    /** When the screen opened, for decoration drift and pulse. */
    private long openedAtNanos;
    private boolean playedOpenSound;
    /** The split view's navigation: its scrolled offset, the chapters left open, its hits and its pane. */
    private int navScroll;
    private int maxNavScroll;
    /** Whether the navigation has been laid out once: after that its scroll and open chapters survive init(). */
    private boolean navInitialized;
    /** The chapter the page was in at the last init(), so only a move to a new chapter expands one. */
    private String navChapterId;
    private final java.util.Set<String> expandedChapters = new java.util.LinkedHashSet<>();
    private final List<NavHit> navHits = new ArrayList<>();
    private GuidePageLayout.Rect navPaneRect;
    private int spreadIndex;
    /** The bookmark tabs drawn this render, with their node keys, for the right-click removal. */
    private final List<GuidePageLayout.Rect> bookmarkHits = new ArrayList<>();
    private final List<String> bookmarkHitKeys = new ArrayList<>();
    /** The scale the last spread frame was drawn at (the screen fit, or 1 in compact mode): presses convert back through it. */
    private float spreadScale = 1f;
    private float uiScaleRatio = 1f;
    private int uiWidth;
    private int uiHeight;
    private final GuideAtmosphere atmosphere = new GuideAtmosphere();
    /** The responsive metrics the last spread frame was laid out at; null until the first spread render. */
    private BookAppearance.Metrics activeSpread;
    private SpreadPageLayout.Document spreadDoc;
    private SpreadKey spreadKey;

    private final List<Click> headerClicks = new ArrayList<>();
    private final List<Click> clicks = new ArrayList<>();
    private final List<SceneHit> sceneHits = new ArrayList<>();
    /** An entity preview's draggable frame on screen, registered while it draws like a scene's. */
    private final List<EntityHit> entityHits = new ArrayList<>();
    private final List<ModelHit> modelHits = new ArrayList<>();
    /** An album's identity by value: its picture paths and which block written with those paths this is. */
    private record ImageKey(List<String> targets, int occurrence) {
    }

    /** The picture an album block shows now, by value: a relayout keeps every album's place. */
    private final Map<ImageKey, Integer> imageIndices = new LinkedHashMap<>();
    /** The value key of the image block drawn this frame, so its step buttons turn the right album. */
    private final Map<GuidePageLayout.PlacedImage, ImageKey> imageKeys = new IdentityHashMap<>();
    /** How many blocks with each path list this frame has drawn so far; reset at every frame's start. */
    private final Map<List<String>, Integer> imageOccurrences = new LinkedHashMap<>();
    /** An embed row's identity by value: its token text and which block written with that text this is. */
    private record EmbedKey(String target, int occurrence) {
    }

    /** The candidate an embed carousel shows now, by value: a relayout keeps every carousel's place. */
    private final Map<EmbedKey, Integer> embedIndices = new LinkedHashMap<>();
    /** How many candidates each carousel had when it was last drawn, so its pager wraps at the current count. */
    private final Map<EmbedKey, Integer> embedCounts = new LinkedHashMap<>();
    /** The value key of the embed row drawn this frame, so its pager buttons turn the right carousel. */
    private final Map<GuidePageLayout.PlacedRecipeEmbed, EmbedKey> embedKeys = new IdentityHashMap<>();
    /** How many blocks with each embed target this frame has drawn so far; reset at every frame's start. */
    private final Map<String, Integer> embedOccurrences = new LinkedHashMap<>();
    /** The yaw and drag state a dragged entity view was left at, by the block's value: a rebuild keeps the angle. */
    private final Map<GuidePageLayout.PlacedEntityView, GuidePageLayout.EntitySpin> entitySpins = new LinkedHashMap<>();
    private GuidePageLayout.PlacedEntityView dragEntity;
    private double entityDragLastX;
    private final Map<GuidePageLayout.PlacedModelView, GuidePageLayout.EntitySpin> modelSpins = new LinkedHashMap<>();
    private GuidePageLayout.PlacedModelView dragModel;
    private double modelDragLastX;
    /** The enlarged picture over this page (the lightbox): its paths and the one showing; null when closed. */
    private List<String> lightboxTargets;
    private int lightboxIndex;
    private GuidePageLayout.Rect lightboxPrev;
    private GuidePageLayout.Rect lightboxNext;
    private final List<EmbedHit> embedHits = new ArrayList<>();
    /** This frame's embed overlays, drawn after the body scissor is lifted; cleared at every render. */
    private final List<PendingEmbedOverlay> pendingEmbedOverlays = new ArrayList<>();
    private final List<PartHit> partHits = new ArrayList<>();
    private final Map<String, Optional<GuideScene>> scenes = new LinkedHashMap<>();
    /** The registered whole-page renderer this page routes to, or null when it draws its ordinary body. */
    private ResourceLocation customPageType;
    private Map<String, String> customPageArgs = Map.of();
    /** The context of the last custom frame, for pointer and key dispatch; null until the renderer first draws. */
    private PageRenderContext customContext;
    private boolean customDrawnThisFrame;
    /** What this screen knows about one node, for {@code :::if} fences and button done states. */
    private final PageConditions.State screenState = new PageConditions.State() {
        @Override
        public boolean done(String key) {
            State state = ClientProgress.state(key);
            return state == State.DONE || state == State.CLAIM;
        }

        @Override
        public boolean claimed(String key) {
            return ClientProgress.state(key) == State.DONE;
        }

        @Override
        public boolean unlocked(String key) {
            State state = ClientProgress.state(key);
            return ClientProgress.visible(key) && state != State.LOCKED && state != State.EXCLUDED;
        }

        @Override
        public boolean read(String key) {
            ClientModel m = ClientProgress.model();
            ClientModel.Node n = m == null ? null : m.nodesByKey.get(key);
            return BookReadState.get().isRead(key, n != null && n.readByDefault);
        }

        @Override
        public int stage(String key) {
            return ClientProgress.view().stageIndex(key);
        }

        @Override
        public boolean reached(String key) {
            return ClientProgress.isGuideReached(key);
        }

        @Override
        public boolean advancement(String id) {
            return ClientProgress.isAdvancementDone(id);
        }
    };

    private record Click(int x, int y, int w, int h, Runnable action, ItemStack stack) {
    }

    private record SceneHit(GuideScene scene, GuidePageLayout.Rect rect) {
    }

    /** An entity preview's frame on screen; {@code rect} is the drawn (clipped) box the drag starts from. */
    private record EntityHit(GuidePageLayout.PlacedEntityView view, GuidePageLayout.Rect rect) {
    }

    private record ModelHit(GuidePageLayout.PlacedModelView view, GuidePageLayout.Rect rect) {
    }

    /** An embedded recipe's clickable rect on screen; {@code originY} is its unclipped top, for the inverse transform. */
    private record EmbedHit(EmbeddedRecipe recipe, int x, int hitY, int w, int h, int originY, float scale) {
    }

    /**
     * One embed overlay held back from the scissored body pass (the viewer's tooltip and slot highlight), with
     * where the recipe was drawn and the pointer in its own space, so it can be drawn once the page scissor is
     * lifted: a viewer draws its tooltip at the slot, and inside the scissor it was cut at the page edge.
     * {@code clipTop}/{@code clipBottom} are the visible part of the recipe, used to drop it under the footer.
     */
    private record PendingEmbedOverlay(EmbeddedRecipe recipe, int x, int y, int clipTop, int clipBottom,
                                       float scale, int localX, int localY) {
    }

    /** A page piece's clickable rect on screen; {@code originY} is its unclipped top, so a press converts to part-local coordinates. */
    private record PartHit(GuidePageLayout.PlacedPart row, int x, int hitY, int h, int originY) {
    }

    /** One pressable row of the split view's navigation: a chapter, an entry, or one of its buttons. */
    private record NavHit(GuidePageLayout.Rect rect, String kind, String key) {
    }

    /** Everything {@link GuidePageLayout#layout} reads for this page, as one comparable key (2026-12-09 review C2).
     *  {@code viewerId} and {@code fontId} are object identities: the measurer behind the layout reads the
     *  installed viewer and the screen font, so either being swapped must rebuild. {@code partGeneration} moves
     *  whenever part data lands or is dropped. */
    private static final int GOAL_BAR_H = 18;

    private record LayoutKey(int width, int height, boolean hasIcon, boolean hasViewer, String chapterTitle,
                             String title, String subtitle, String backLabel, List<PageDoc.Block> blocks,
                             int stripH, List<GuidePageLayout.Related> next,
                             List<GuidePageLayout.Related> requires, boolean hasPonder,
                             List<GuideClientView.Problem> pageProblems, String flavorText, String flavorByText,
                             float textScale, long partGeneration, int progressId, int viewerId, int fontId,
                             String chromeSig, boolean hasLibrary, int goalH) {
    }

    /** Everything {@link SpreadPageLayout#layout} reads for this page, as one comparable key: the column key's
     *  page facts plus the sheet it is drawn on, so a theme or pack change rebuilds the division too. */
    private record SpreadKey(int width, int height, BookAppearance.Metrics metrics, ResourceLocation texture,
                             boolean hasIcon, boolean hasViewer, boolean hasPonder, boolean hasQuest,
                             boolean hasTree, boolean hasIndex, String chapterTitle, String title, String subtitle,
                             int stripH, List<PageDoc.Block> blocks, List<GuidePageLayout.Related> next,
                             List<GuidePageLayout.Related> requires, String flavorText, String flavorByText,
                             float textScale, long partGeneration, int progressId, int viewerId, int fontId,
                             String chromeSig, boolean hasLibrary, int goalH) {
    }

    /** The quest band drawn under the header; clicks go into this page's click list. */
    private final QuestBand band = new QuestBand();
    private final QuestBand.Host bandHost = new QuestBand.Host() {
        @Override
        public void click(int x, int y, int w, int h, Runnable run) {
            bodyClick(x, y, w, h, run);
        }

        @Override
        public void hover(ItemStack stack) {
            hoverStack = stack;
        }

        @Override
        public void hoverTip(List<Component> tip) {
            hoverTip = tip;
        }

        @Override
        public void goTo(String key) {
            open(GuidePageScreen.this, key);
        }
    };

    private GuidePageScreen(Screen parent, String nodeKey, @Nullable BlockPos origin, @Nullable String section) {
        super(Component.literal(""));
        this.parent = parent;
        this.nodeKey = nodeKey;
        this.origin = origin == null ? null : origin.immutable();
        this.pendingSection = section;
        Minecraft mc = Minecraft.getInstance();
        this.originDimension = origin != null && mc != null && mc.level != null && mc.player != null
                ? mc.level.dimension().location() : null;
    }

    /** The origin block while the player is still in the dimension the page opened in; null once they have moved
     *  to another dimension (the coordinates would name a different block there). */
    @Nullable
    private BlockPos effectiveOrigin() {
        if (origin == null || originDimension == null) {
            return origin;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return origin;
        }
        return originDimension.equals(mc.level.dimension().location()) ? origin : null;
    }

    /** Opens a node as a page; an unknown or hidden node and every refusal of the book leave the screen alone. */
    public static void open(Screen parent, String nodeKey) {
        open(parent, nodeKey, null);
    }

    /**
     * Opens a node as a page the guide key reached through a block in the world. The block goes with the page's
     * part-data requests, so a piece describing one machine can read that machine; links followed from this page
     * open without it.
     */
    public static void open(Screen parent, String nodeKey, @Nullable BlockPos origin) {
        open(parent, nodeKey, origin, null);
    }

    /**
     * Opens a node as a page and, once its first layout stands, jumps to the heading a {@code #section} anchor
     * names; a null or unmatched anchor leaves the page at its top.
     */
    public static void open(Screen parent, String nodeKey, @Nullable BlockPos origin, @Nullable String section) {
        ClientModel m = ClientProgress.model();
        ClientModel.Node target = m == null ? null : m.nodesByKey.get(nodeKey);
        if (target == null || !ClientProgress.visible(nodeKey)) {
            return;
        }
        if (ProgressScreen.refused()) {
            return;
        }
        if (ProgressScreen.refusesDetails(target)) {
            ProgressFeedback.locked();
            return;
        }
        // moving between book screens is not closing the book: the page we leave must not flush the queued toasts
        PendingToasts.suspendOnce();
        String bid = BookIndexLogic.effectiveBookId(m.chapterOf.get(nodeKey));
        ClientModel.BookMeta meta = bid == null ? null : m.bookMeta(bid);
        ClientModel.Chapter chapter = m.chapterOf.get(nodeKey);
        // a book that names its own screen opens that instead of the standard page
        String screenId = meta == null ? null : meta.shell().screen();
        java.util.Optional<Screen> bookScreen = GuideClientApi.createBookScreen(
                screenId,
                new BookScreenFactory.Context(parent, bid, chapter == null ? null : chapter.id, nodeKey));
        if (bookScreen.isPresent()) {
            if (!GuideClientApi.bookScreenHandlesOpenSound(screenId)) {
                ProgressFeedback.bookOpening(meta == null ? null : meta.openSound());
            }
            Minecraft.getInstance().setScreen(bookScreen.get());
            return;
        }
        // a canvas book draws its own screen and plays its own opening sound there
        if (CanvasBookScreen.openIfCanvas(parent, bid, chapter == null ? null : chapter.id, nodeKey)) {
            return;
        }
        if (meta != null && "scroll".equals(meta.shell().style())) {
            ScrollBookScreen.open(parent, bid, chapter == null ? null : chapter.id, nodeKey);
            return;
        }
        if (meta != null && "sidebar".equals(meta.shell().style())) {
            SidebarBookScreen.open(parent, bid, chapter == null ? null : chapter.id, nodeKey);
            return;
        }
        ProgressFeedback.bookOpening(meta == null ? null : meta.openSound());
        GuidePageScreen nextScreen = new GuidePageScreen(parent, nodeKey, origin, section);
        nextScreen.playedOpenSound = true;
        Minecraft.getInstance().setScreen(nextScreen);
    }

    /**
     * Follows the book's {@code pause_game} setting like the progress screen. Left at the screen default, single
     * player froze the server while a page was open, so a task a page part completed stayed at 0/2 until the book was
     * closed (2026-12-09, trial addon wrench page).
     */
    @Override
    public boolean isPauseScreen() {
        ClientModel m = ClientProgress.model();
        if (bookMeta != null && bookMeta.pauseGameOverride() != null) {
            return bookMeta.pauseGameOverride();
        }
        return m != null && m.fileSettingsFor(bookId).pauseGame;
    }

    @Override
    protected void init() {
        // settle a suspension a refused hop left behind (see ProgressScreen.init)
        PendingToasts.clearSuspend();
        layoutKey = null;
        layoutPage = null;
        spreadDoc = null;
        spreadKey = null;
        customContext = null;
        partMemo.clear();
        ClientModel m = ClientProgress.model();
        node = m == null ? null : m.nodesByKey.get(nodeKey);
        if (node != null) {
            // opening the page is what "read" means, on the column and on a spread alike
            BookReadState.get().markRead(nodeKey);
            ClientModel.Chapter chapter = m.chapterOf.get(nodeKey);
            bookId = BookIndexLogic.effectiveBookId(chapter);
            bookMeta = bookId == null ? null : m.bookMeta(bookId);
            guideBookType = bookMeta != null
                    && (!bookMeta.openWithoutBook() || BookIndexLogic.indexLayoutOf(m, bookId) != null);
            pureGuideBookType = false;
            if (bookMeta != null && !bookMeta.openWithoutBook()) {
                boolean tasked = false;
                for (Map.Entry<String, ClientModel.Node> entry : m.nodesByKey.entrySet()) {
                    ClientModel.Node candidate = entry.getValue();
                    ClientModel.Chapter owner = m.chapterOf.get(entry.getKey());
                    if (candidate != null && owner != null
                            && bookId != null && bookId.equals(BookIndexLogic.effectiveBookId(owner))
                            && candidate.tasks != null && !candidate.tasks.isEmpty()) {
                        tasked = true;
                        break;
                    }
                }
                pureGuideBookType = !tasked;
            }
            Ui.applyBookLook(bookMeta);
            Minecraft frameMc = Minecraft.getInstance();
            BookShell shell = bookMeta == null ? BookShell.EMPTY
                    : bookMeta.shell().resolved(frameMc == null ? null : frameMc.getResourceManager());
            frameSpec = shell.frame();
            // a frame layout is the whole answer when one is written: single, column, spread and split alike
            String layout = frameSpec.layout() != null ? frameSpec.layout()
                    : (bookMeta == null ? null : bookMeta.pageLayout());
            splitMode = "split".equals(layout);
            spreadMode = "spread".equals(layout);
            spreadAppearance = spreadMode
                    ? BookAppearance.resolve(bookMeta == null ? null : bookMeta.bookTexture(),
                    BookIndexLogic.effectiveTheme(bookMeta))
                    : null;
            forcedSheet = null;
            forcedPadding = BookShell.PaddingSpec.EMPTY;
            suppressOwnBackdrop = false;
            navHits.clear();
            // the split navigation keeps its scroll and its open chapters across a resize or a switch to
            // another node; only the very first layout starts at the top, and only a node in a chapter not
            // shown yet opens that chapter
            if (!navInitialized) {
                navScroll = 0;
                navInitialized = true;
            }
            if (splitMode) {
                GuidePageLayout.Rect frameRect = FrameDraw.computeFrameRect(width, height, frameSpec, true);
                int navW = FrameDraw.splitNavWidth(frameRect.w(), frameSpec);
                forcedSheet = new GuidePageLayout.Rect(frameRect.x() + navW + 1, frameRect.y(),
                        Math.max(1, frameRect.w() - navW - 1), frameRect.h());
                forcedPadding = frameSpec.padding();
                suppressOwnBackdrop = true;
            } else if (!"spread".equals(layout) && frameConfigured(frameSpec)) {
                forcedSheet = FrameDraw.computeFrameRect(width, height, frameSpec, false);
                forcedPadding = frameSpec.padding();
                suppressOwnBackdrop = true;
            }
            if (openedAtNanos == 0) {
                openedAtNanos = System.nanoTime();
            }
            if (!playedOpenSound && bookMeta != null && bookMeta.openSound() != null) {
                ProgressFeedback.bookOpen(bookMeta.openSound());
                playedOpenSound = true;
            }
            chapterTitle = chapter == null ? "" : chapter.title.getString();
            chapterId = chapter == null ? "" : chapter.id;
            if (splitMode && !chapterId.isEmpty() && !chapterId.equals(navChapterId)) {
                expandedChapters.add(chapterId);
            }
            navChapterId = chapterId;
            if (bookId != null && !chapterId.isEmpty()) {
                ProgressScreen.rememberChapter(bookId, chapterId);
            }
            nodeId = node.id;
            blocks = PageDoc.parse(node.description);
            resolveCustomPage();
            // opening the page asks once for every piece on it; until the answer lands each piece reads empty data
            List<PageDoc.PartRow> parts = new ArrayList<>();
            collectParts(blocks, parts);
            PartClient.requestPage(nodeKey, parts, effectiveOrigin());
            // this book's own click sound, for every press on the page; cleared with the book
            ProgressFeedback.setClickSoundOverride(shell.sounds().click());
        } else {
            bookId = null;
            bookMeta = null;
            guideBookType = false;
            pureGuideBookType = false;
            spreadAppearance = null;
            spreadMode = false;
            ProgressFeedback.setClickSoundOverride(null);
            Ui.applyBookLook((ClientModel.BookMeta) null);
            chapterTitle = "";
            chapterId = "";
            nodeId = "";
            blocks = List.of();
            customPageType = null;
            customPageArgs = Map.of();
            customContext = null;
        }
    }

    /** Every {@code {part:...}} piece on the page, including those inside rows and conditionals. */
    private static void collectParts(List<PageDoc.Block> blocks, List<PageDoc.PartRow> out) {
        for (PageDoc.Block block : blocks) {
            if (block instanceof PageDoc.PartRow part) {
                out.add(part);
            } else if (block instanceof PageDoc.Row row) {
                for (List<PageDoc.Block> column : row.columns()) {
                    collectParts(column, out);
                }
            } else if (block instanceof PageDoc.Conditional conditional) {
                collectParts(conditional.thenBlocks(), out);
                collectParts(conditional.elseBlocks(), out);
            } else if (block instanceof PageDoc.Card card) {
                collectParts(card.blocks(), out);
            } else if (block instanceof PageDoc.SpreadSplit spread) {
                collectParts(spread.leftBlocks(), out);
                collectParts(spread.rightBlocks(), out);
            }
        }
    }

    /** A live bundle or resource change: re-read the node, drop cached 3D scenes, and keep scroll; close if removed. */
    void onHotReload() {
        scenes.clear();
        init();
        if (node == null) {
            back(false);
        }
    }

    /**
     * The tree button and Backspace both return the way the page was opened, keeping the tree's search word. The click is
     * played here for a screen hop; the no-parent route opens the tree, which plays its own click. Escape closes the
     * book to the game instead (see {@link #closeToGame()}).
     */
    private void back() {
        back(true);
    }

    private void back(boolean sound) {
        if (parent != null) {
            // a hop between book screens (page to page, or page to tree) is not closing the book
            if (parent instanceof ProgressScreen || parent instanceof GuidePageScreen
                    || parent instanceof BookSpreadIndexScreen) {
                PendingToasts.suspendOnce();
            }
            if (sound) {
                String close = bookMeta == null ? null : bookMeta.shell().sounds().close();
                if (close != null) {
                    ProgressFeedback.bookOpen(close);
                } else {
                    ProgressFeedback.click();
                }
            }
            Minecraft.getInstance().setScreen(parent);
        } else if (ProgressScreen.refused()) {
            // The book was locked while this page was open: leave instead of staying stuck on the page.
            if (sound) {
                ProgressFeedback.click();
            }
            Minecraft.getInstance().setScreen(null);
        } else if (bookId != null && (spreadMode || BookIndexLogic.indexLayoutOf(ClientProgress.model(), bookId) != null)) {
            // an indexed book opened with no parent goes back to its index, which keeps the way in
            BookSpreadIndexScreen.open(null, bookId, chapterId);
        } else {
            PendingToasts.suspendOnce();
            ProgressScreen.openAt(GuideLinks.pageTarget(nodeKey), sound);
        }
    }


    /** Escape on the page itself closes the book straight to the game; one level back is the back button (or Backspace). */
    private void closeToGame() {
        String close = bookMeta == null ? null : bookMeta.shell().sounds().close();
        if (close != null) {
            ProgressFeedback.bookOpen(close);
        } else {
            ProgressFeedback.click();
        }
        Minecraft.getInstance().setScreen(null);
    }

    // ------------------------------------------------------------------ book frame (BookShell)

    private BookShell resolvedShell() {
        return bookMeta == null ? BookShell.EMPTY : bookMeta.shell();
    }

    private boolean headerShown() {
        return frameSpec.chrome().header() == null || frameSpec.chrome().header();
    }

    private boolean backShown() {
        return frameSpec.chrome().backButton() == null || frameSpec.chrome().backButton();
    }

    private static boolean chromeOn(@Nullable Boolean value) {
        return value == null || value;
    }

    private boolean breadcrumbShown() {
        return chromeOn(frameSpec.chrome().breadcrumb());
    }

    /**
     * The chrome the page itself draws. A single-book guide keeps its item page to the chapter name (the crumb,
     * which opens the index) and the back button: the tree, settings and viewer buttons move off it unless the
     * book's chrome names them on. The index screen carries the settings gear instead.
     */
    private BookShell.ChromeSpec effectivePageChrome() {
        BookShell.ChromeSpec chrome = frameSpec.chrome();
        if (!pureGuideBookType) {
            return chrome;
        }
        return new BookShell.ChromeSpec(chrome.bookmarks(), chrome.pageNumbers(), chrome.arrows(),
                chrome.header(), chrome.search(), chrome.sizeToggle(), chrome.libraryButton(),
                chrome.backButton(), chrome.breadcrumb(),
                chrome.treeButton() != null ? chrome.treeButton() : Boolean.FALSE,
                chrome.settingsButton() != null ? chrome.settingsButton() : Boolean.FALSE,
                chrome.viewerButtons() != null ? chrome.viewerButtons() : Boolean.FALSE);
    }

    private boolean treeButtonShown() {
        return chromeOn(effectivePageChrome().treeButton());
    }

    private boolean settingsButtonShown() {
        return chromeOn(effectivePageChrome().settingsButton());
    }

    private boolean viewerButtonsShown() {
        return chromeOn(effectivePageChrome().viewerButtons());
    }

    private ClientModel.BookFeatures bookFeatures() {
        return bookMeta == null ? null : bookMeta.features();
    }

    private com.kuronami.guide.scene.SceneOptions sceneOptionsFor(com.kuronami.guide.scene.GuideScene scene) {
        return com.kuronami.guide.scene.SceneOptions.resolve(scene == null ? null : scene.spec(), bookFeatures());
    }

    @Override
    public void markOpeningExpandedScene() {
        openingExpandedScene = true;
    }

    private void openSceneExpanded(com.kuronami.guide.scene.GuideScene scene) {
        com.kuronami.guide.scene.SceneOptions options = sceneOptionsFor(scene);
        if (!options.expand()) {
            return;
        }
        String sceneTitle = scene.spec() == null || scene.spec().title() == null ? "" : scene.spec().title();
        String nodeTitle = node == null || node.title == null ? "" : node.title.getString();
        String heading = !sceneTitle.isBlank() ? sceneTitle : nodeTitle;
        openingExpandedScene = true;
        PendingToasts.suspendOnce();
        Minecraft.getInstance().setScreen(new GuideSceneScreen(this, scene, options, heading, bookMeta));
    }

    /** Whether the frame asks for anything beyond the layout name: a size, ratio, surface, padding, layers or renderer. */
    private static boolean frameConfigured(BookShell.FrameSpec f) {
        return f.width() != BookShell.SizeSpec.EMPTY || f.height() != BookShell.SizeSpec.EMPTY
                || f.aspect() != null || !f.surface().equals(BookShell.SurfaceSpec.EMPTY)
                || !f.padding().equals(BookShell.PaddingSpec.EMPTY) || !f.layers().isEmpty()
                || f.renderer() != null;
    }

    private double elapsedSeconds() {
        return openedAtNanos == 0 ? 0 : (System.nanoTime() - openedAtNanos) / 1e9;
    }

    /** The frame's geometry for this frame's draw or press; {@code g} is null on a press. */
    private FrameRenderContext frameContext(@Nullable GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int uw = uiWidth > 0 ? uiWidth : width;
        int uh = uiHeight > 0 ? uiHeight : height;
        GuidePageLayout.Rect frameRect = FrameDraw.computeFrameRect(uw, uh, frameSpec, splitMode);
        return new FrameRenderContext(g, bookId, splitMode ? "split" : "single", "page", uw, uh,
                frameRect.x(), frameRect.y(), frameRect.w(), frameRect.h(), mouseX, mouseY, partialTick,
                elapsedSeconds());
    }

    /**
     * The frame's geometry for a press: the rectangle the last draw used (the whole screen in the spread view,
     * the computed frame otherwise) and no drawing surface. A press never reuses the previous frame's
     * {@link GuiGraphics}, whose pose stack belongs to that frame.
     */
    private FrameRenderContext pressFrameContext(int mouseX, int mouseY) {
        if (spreadMode) {
            return new FrameRenderContext(null, bookId, "spread", "page", width, height,
                    0, 0, width, height, mouseX, mouseY, partialTick, elapsedSeconds());
        }
        int uw = uiWidth > 0 ? uiWidth : width;
        int uh = uiHeight > 0 ? uiHeight : height;
        GuidePageLayout.Rect frameRect = FrameDraw.computeFrameRect(uw, uh, frameSpec, splitMode);
        return new FrameRenderContext(null, bookId, splitMode ? "split" : "single",
                "page", uw, uh, frameRect.x(), frameRect.y(), frameRect.w(), frameRect.h(),
                mouseX, mouseY, partialTick, elapsedSeconds());
    }

    /** The frame's own drawing (surface, layers), then the split view's navigation pane, in scaled logical space. */
    private void renderFrameChrome(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        FrameRenderContext ctx = frameContext(g, mouseX, mouseY, partialTick);
        FrameDraw.drawFrame(g, frameSpec, ctx, () -> {
            Ui.surface(g, ctx.frameX(), ctx.frameY(), ctx.frameW(), ctx.frameH(), Ui.R4, Ui.PANEL);
            Ui.outline(g, ctx.frameX(), ctx.frameY(), ctx.frameW(), ctx.frameH(), Ui.R4, Ui.HAIRLINE);
        });
        if (splitMode) {
            drawSplitNav(g, ctx, mouseX, mouseY);
        }
    }

    /** The split view's left pane: the book's title and buttons, then the chapter and entry list, scrolled. */
    private void drawSplitNav(GuiGraphics g, FrameRenderContext ctx, int mouseX, int mouseY) {
        ClientModel m = ClientProgress.model();
        int x = ctx.frameX();
        int y = ctx.frameY();
        int w = Math.max(1, forcedSheet == null ? ctx.frameW() / 3 : forcedSheet.x() - x - 1);
        int h = ctx.frameH();
        navPaneRect = new GuidePageLayout.Rect(x, y, w, h);
        navHits.clear();
        g.fill(x + w, y, x + w + 1, y + h, Ui.HAIRLINE);

        int pad = 10;
        int top = y + 10;
        String title = bookMeta == null || bookMeta.title() == null ? "" : bookMeta.title();
        Ui.text(g, font, font.plainSubstrByWidth(title, Math.max(10, w - 2 * pad - 40)), x + pad, top, Ui.TEXT);
        if (chromeOn(frameSpec.chrome().search())) {
            GuidePageLayout.Rect searchRect = new GuidePageLayout.Rect(x + w - pad - 14, top - 4, 14, 14);
            drawNavButton(g, "search", searchRect, mouseX, mouseY);
            navHits.add(new NavHit(searchRect, "search", ""));
        }
        if (m != null && BookIndexLogic.visibleBooks(m).size() > 1
                && chromeOn(frameSpec.chrome().libraryButton())) {
            GuidePageLayout.Rect libRect = new GuidePageLayout.Rect(x + w - pad - 32, top - 4, 14, 14);
            drawNavButton(g, "library", libRect, mouseX, mouseY);
            navHits.add(new NavHit(libRect, "library", ""));
        }

        int listTop = top + 18;
        int listBottom = y + h - 6;
        int rowH = 18;
        int rowY = listTop - navScroll;
        int[] navSc = GuideUiScale.toMcScissor(x, listTop, x + w, listBottom, uiScaleRatio);
        g.enableScissor(navSc[0], navSc[1], navSc[2], navSc[3]);
        try {
            if (m != null) {
                for (ClientModel.Chapter c : BookIndexLogic.chaptersOf(m, bookId, chapterId)) {
                    boolean open = expandedChapters.contains(c.id);
                    GuidePageLayout.Rect row = new GuidePageLayout.Rect(x + 4, rowY, Math.max(1, w - 8), rowH);
                    // only the part inside the scrolled list answers (and lights up): a row under the title
                    // or below the frame must not take a press the player cannot see
                    GuidePageLayout.Rect rowHit = clipToNavList(row, listTop, listBottom);
                    if (rowHit != null) {
                        drawNavRow(g, row, c.title.getString(), open ? "fold" : "chevron_right", false,
                                rowHit.contains(mouseX, mouseY));
                        navHits.add(new NavHit(rowHit, "chapter", c.id));
                    }
                    rowY += rowH;
                    if (!open) {
                        continue;
                    }
                    for (ClientModel.Node n : c.nodes.values()) {
                        if (!ClientProgress.visible(n.key)) {
                            continue;
                        }
                        GuidePageLayout.Rect entry = new GuidePageLayout.Rect(x + 16, rowY,
                                Math.max(1, w - 20), rowH - 2);
                        GuidePageLayout.Rect entryHit = clipToNavList(entry, listTop, listBottom);
                        if (entryHit != null) {
                            drawNavRow(g, entry, n.title.getString(), null, n.key.equals(nodeKey),
                                    entryHit.contains(mouseX, mouseY));
                            navHits.add(new NavHit(entryHit, "entry", n.key));
                        }
                        rowY += rowH - 2;
                    }
                }
            }
        } finally {
            g.disableScissor();
        }
        maxNavScroll = Math.max(0, rowY - listTop - (listBottom - listTop));
        navScroll = Math.max(0, Math.min(navScroll, maxNavScroll));
    }

    private void drawNavButton(GuiGraphics g, String icon, GuidePageLayout.Rect rect, int mouseX, int mouseY) {
        boolean over = rect.contains(mouseX, mouseY);
        if (over) {
            Ui.surface(g, rect.x(), rect.y(), rect.w(), rect.h(), Ui.R2, Ui.OVERLAY_1);
        }
        Tiles.icon(g, icon, rect.x() + 2.5f, rect.y() + 2.5f, 9, over ? Ui.BRIGHT : Ui.MUTED);
    }

    /** The part of a navigation row inside the scrolled list, or null when none of it shows. */
    @Nullable
    private static GuidePageLayout.Rect clipToNavList(GuidePageLayout.Rect rect, int top, int bottom) {
        int y0 = Math.max(rect.y(), top);
        int y1 = Math.min(rect.bottom(), bottom);
        return y1 <= y0 ? null : new GuidePageLayout.Rect(rect.x(), y0, rect.w(), y1 - y0);
    }

    private void drawNavRow(GuiGraphics g, GuidePageLayout.Rect row, String label, @Nullable String icon,
                            boolean current, boolean over) {
        if (current || over) {
            Ui.surface(g, row.x(), row.y(), row.w(), row.h(), Ui.R2, Ui.OVERLAY_1);
        }
        if (current) {
            g.fill(row.x() - 3, row.y() + 2, row.x() - 1, row.bottom() - 2, Ui.ACCENT);
        }
        int textX = row.x() + 3;
        if (icon != null) {
            Tiles.icon(g, icon, row.x() + 1, row.y() + (row.h() - 9) / 2f, 9, current ? Ui.ACCENT : Ui.MUTED);
            textX += 11;
        }
        String shown = font.plainSubstrByWidth(label == null ? "" : label,
                Math.max(10, row.x() + row.w() - textX - 3));
        Ui.text(g, font, shown, textX, row.y() + (row.h() - 8) / 2,
                current ? Ui.BRIGHT : over ? Ui.TEXT : Ui.MUTED);
    }

    /** A press in the split view's navigation. */
    private void navClick(NavHit navHit) {
        switch (navHit.kind()) {
            case "chapter" -> {
                ProgressFeedback.click();
                if (!expandedChapters.remove(navHit.key())) {
                    expandedChapters.add(navHit.key());
                }
            }
            case "entry" -> switchNode(navHit.key());
            case "search" -> {
                ProgressFeedback.click();
                searchOverlay().open(this);
            }
            case "library" -> {
                ProgressFeedback.click();
                if (bookId != null) {
                    BookSpreadIndexScreen.open(parent, bookId, chapterId);
                }
            }
            default -> {
            }
        }
    }

    /** Shows another node in the same split screen, keeping the navigation where it is. */
    private void switchNode(String key) {
        ClientModel m = ClientProgress.model();
        if (m == null || m.nodesByKey.get(key) == null || !ClientProgress.visible(key)) {
            return;
        }
        ProgressFeedback.click();
        nodeKey = key;
        spreadIndex = 0;
        scenes.clear();
        dragScene = null;
        hoverStack = ItemStack.EMPTY;
        sceneHoverStack = ItemStack.EMPTY;
        scroll = 0;
        smoothScroll.jumpTo(0);
        init();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.partialTick = partialTick;
        partMemo.clear();
        hoverStack = ItemStack.EMPTY;
        sceneHoverStack = ItemStack.EMPTY;
        hoverTip = null;
        headerClicks.clear();
        clicks.clear();
        sceneHits.clear();
        entityHits.clear();
        modelHits.clear();
        embedHits.clear();
        pendingEmbedOverlays.clear();
        partHits.clear();
        imageOccurrences.clear();
        imageKeys.clear();
        embedOccurrences.clear();
        embedKeys.clear();
        customDrawnThisFrame = false;
        if (spreadMode && node != null && spreadAppearance != null) {
            renderSpread(g, mouseX, mouseY, partialTick);
            return;
        }
        uiScaleRatio = Ui.guideUiScaleRatio();
        uiWidth = GuideUiScale.logicalExtent(width, uiScaleRatio);
        uiHeight = GuideUiScale.logicalExtent(height, uiScaleRatio);
        int lmx = (int) Math.round(GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio));
        int lmy = (int) Math.round(GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio));
        if (splitMode) {
            GuidePageLayout.Rect frameRect = FrameDraw.computeFrameRect(uiWidth, uiHeight, frameSpec, true);
            int navW = FrameDraw.splitNavWidth(frameRect.w(), frameSpec);
            forcedSheet = new GuidePageLayout.Rect(frameRect.x() + navW + 1, frameRect.y(),
                    Math.max(1, frameRect.w() - navW - 1), frameRect.h());
        } else if (suppressOwnBackdrop && frameConfigured(frameSpec)) {
            forcedSheet = FrameDraw.computeFrameRect(uiWidth, uiHeight, frameSpec, false);
        }
        if (suppressOwnBackdrop) {
            FrameRenderContext bgCtx = new FrameRenderContext(g, bookId, splitMode ? "split" : "single", "page",
                    width, height, 0, 0, width, height, mouseX, mouseY, partialTick, elapsedSeconds());
            FrameDraw.drawBackdrop(g, width, height, resolvedShell(), bgCtx, () -> renderBackground(g));
        } else {
            renderBackground(g);
            Tiles.ground(g, width, height, Ui.GROUND_SCRIM);
        }
        atmosphere.setPreset(bookMeta == null ? "none" : bookMeta.shell().atmosphere());
        atmosphere.render(g, width, height, elapsedSeconds(), ClientConfig.reduceMotion());
        ClientModel m = ClientProgress.model();
        boolean hasIcon = node != null && !node.icon.isEmpty();
        // a plain book is the page's stand-in, not a thing with a recipe of its own: no viewer buttons for it
        boolean hasViewer = RecipeViewer.Holder.get() != null && !genericBook(node == null ? ItemStack.EMPTY : node.icon);
        String title = node == null ? nodeKey : ClientProgress.displayTitle(node).getString();
        String subtitle = node == null || node.subtitle == null ? "" : node.subtitle.getString();
        List<GuidePageLayout.Related> next = new ArrayList<>();
        List<GuidePageLayout.Related> requires = new ArrayList<>();
        int stripH = 0;
        boolean showRelated = bookFeatures() == null || bookFeatures().showRelatedLinks();
        if (m != null && node != null) {
            if (showRelated) {
                for (ClientModel.Node dep : m.dependants.getOrDefault(nodeKey, List.of())) {
                    if (ClientProgress.visible(dep.key)) {
                        next.add(new GuidePageLayout.Related(dep.key, ClientProgress.displayTitle(dep).getString(),
                                statusIcon(ClientProgress.state(dep.key)) != null));
                    }
                }
                if (ClientProgress.state(nodeKey) == State.LOCKED) {
                    for (String key : node.requireKeys) {
                        ClientModel.Node req = m.nodesByKey.get(key);
                        if (req != null && ClientProgress.visible(key)) {
                            requires.add(new GuidePageLayout.Related(key, ClientProgress.displayTitle(req).getString(),
                                    statusIcon(ClientProgress.state(key)) != null));
                        }
                    }
                }
            }
            if (QuestBand.has(m, node, m.chapterOf.get(nodeKey))) {
                stripH = QuestBand.measureStrip(m, node, forcedSheet != null
                        ? Math.max(100, forcedSheet.w() - 28) : GuidePageLayout.contentWidth(uiWidth));
            }
        }
        boolean hasPonder = node != null && PonderBridge.canOpen(node.icon);
        List<GuideClientView.Problem> pageProblems = node == null ? List.of()
                : GuideDiagnostics.forPage(ClientProgress.view().problems(), chapterId, nodeId);
        String flavorText = node == null || node.flavor == null ? null : node.flavor.getString();
        String flavorByText = node == null || node.flavorBy == null ? null : node.flavorBy.getString();
        RecipeViewer viewer = RecipeViewer.Holder.get();
        BookShell.ChromeSpec pageChrome = effectivePageChrome();
        boolean showLibrary = hasLibraryButton(m, pageChrome);
        String goalText = goalHintText();
        int goalH = goalText != null ? GOAL_BAR_H : 0;
        LayoutKey key = new LayoutKey(uiWidth, uiHeight, hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel,
                blocks, stripH, List.copyOf(next), List.copyOf(requires), hasPonder, List.copyOf(pageProblems),
                flavorText, flavorByText,
                ClientConfig.textScale(), PartClient.dataGeneration(),
                System.identityHashCode(ClientProgress.view()),
                viewer == null ? 0 : System.identityHashCode(viewer), System.identityHashCode(font),
                pageChrome.signature(), showLibrary, goalH);
        GuidePageLayout.Page current;
        if (key.equals(layoutKey)) {
            current = layoutPage;
        } else {
            current = forcedSheet != null
                    ? GuidePageLayout.layoutIn(forcedSheet, forcedPadding, hasIcon, hasViewer,
                            chapterTitle, title, subtitle, backLabel, blocks, stripH, next, requires,
                            measurer, hasPonder, pageProblems, flavorText, flavorByText, headerShown(),
                            pageChrome, showLibrary, goalH)
                    : GuidePageLayout.layout(uiWidth, uiHeight, hasIcon, hasViewer,
                            chapterTitle, title, subtitle, backLabel, blocks, stripH, next, requires,
                            measurer, hasPonder, pageProblems, flavorText, flavorByText, pageChrome,
                            showLibrary, goalH);
            layoutKey = key;
            layoutPage = current;
        }
        page = current;
        smoothScroll.setMax(current.maxScroll());
        scroll = smoothScroll.tick(System.nanoTime());
        applyPendingSection();

        g.pose().pushPose();
        if (uiScaleRatio != 1f) {
            g.pose().scale(uiScaleRatio, uiScaleRatio, 1f);
        }
        if (suppressOwnBackdrop) {
            renderFrameChrome(g, lmx, lmy, partialTick);
        }
        GuidePageLayout.Rect sheet = current.sheet();
        boolean glassSheet = !suppressOwnBackdrop && ClientConfig.glass() && GlassPanel.on();
        if (glassSheet) {
            GlassPanel.render(g, GlassPanel.SHEET, GlassPanel.Kind.REGULAR, sheet.x(), sheet.y(), sheet.w(),
                    sheet.h(), Ui.R4, lmx, lmy);
        } else if (!suppressOwnBackdrop) {
            Ui.surface(g, sheet.x(), sheet.y(), sheet.w(), sheet.h(), Ui.R4, Ui.PANEL);
        }

        // surface bands: on solid panels they run edge-to-edge under the final hairline outline; on Liquid Glass they
        // sit 1px inside the lit glass rim with translucent palette tones so all four tiers stay clear without cutting the rim
        int bx = glassSheet ? sheet.x() + 1 : sheet.x();
        int bw = glassSheet ? Math.max(0, sheet.w() - 2) : sheet.w();
        int bandR = glassSheet ? Math.max(0, Ui.R4 - 1) : Ui.R4;
        int headerBg = glassSheet ? Ui.GLASS_PAGE_HEADER : Ui.PAGE_HEADER;
        int headerTop = glassSheet ? sheet.y() + 1 : sheet.y();
        GuidePageLayout.Header head = current.header();
        if (headerShown() && head.dividerY() > headerTop && (headerBg >>> 24) > 0) {
            Ui.band(g, bx, headerTop, bw, head.dividerY() - headerTop, bandR, true, headerBg);
        }
        if (headerShown()) {
            drawHeader(g, current.header(), title, subtitle, hasIcon, hasViewer, lmx, lmy);
        }

        // the body scissor spans the band width so the strip runs flush edge to edge while text keeps the content column
        int[] bodySc = GuideUiScale.toMcScissor(bx, current.contentTop(), bx + bw, current.contentBottom(), uiScaleRatio);
        g.enableScissor(bodySc[0], bodySc[1], bodySc[2], bodySc[3]);
        int off = -scroll;
        if (current.problemCard() != null) {
            drawProblemCard(g, current.problemCard(), off);
        }
        if (current.goalRect() != null && goalText != null) {
            GuidePageLayout.Rect gr = current.goalRect();
            drawGoalHintBar(g, new GuidePageLayout.Rect(gr.x(), gr.y() + off, gr.w(), gr.h()),
                    goalText, ClientProgress.isGuideReached(nodeKey),
                    BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT), lmx, lmy);
        }
        if (current.questStrip() != null && m != null && node != null) {
            GuidePageLayout.Rect strip = current.questStrip();
            int by = strip.y() + off;
            State stripState = ClientProgress.state(nodeKey);
            int stripBg = stripState == State.DONE
                    ? glassSheet ? Ui.GLASS_PAGE_STRIP_DONE : Ui.PAGE_STRIP_DONE
                    : stripState == State.CLAIM
                    ? glassSheet ? Ui.GLASS_PAGE_STRIP_CLAIM : Ui.PAGE_STRIP_CLAIM
                    : glassSheet ? Ui.GLASS_PAGE_STRIP : Ui.PAGE_STRIP;
            if ((stripBg >>> 24) > 0) {
                Ui.surface(g, bx, by, bw, strip.h(), 0, stripBg);
            }
            band.renderStrip(g, bandHost, m, node, strip.x(), by, strip.w(), lmx, lmy,
                    current.contentTop(), current.contentBottom());
        }
        boolean customDrawn = false;
        if (customPageType != null) {
            int stripBottom = current.questStrip() != null
                    ? Math.max(current.contentTop(), current.questStrip().y() + off + current.questStrip().h())
                    : current.contentTop();
            int cy = Math.min(current.contentBottom(), Math.max(current.contentTop(), stripBottom));
            PageRenderContext ctx = buildCustomContext(current.contentX(), cy, current.contentW(),
                    Math.max(0, current.contentBottom() - cy), current.contentX(), current.contentW());
            customDrawn = GuideClientApi.renderPageRenderer(ctx, g, lmx, lmy, partialTick);
        }
        if (!customDrawn) {
            for (GuidePageLayout.Placed placed : current.blocks()) {
                drawBlock(g, placed, off, lmx, lmy, glassSheet);
            }
            if (current.flavor() != null) {
                drawFlavorSection(g, current.flavor(), off);
            }
        }
        g.disableScissor();

        if (current.footer() != null) {
            GuidePageLayout.Footer footer = current.footer();
            // The footer is the last of the scroll content. While it enters, pull it up so a pill is never left
            // half cut at the body's bottom edge, and draw nothing of it while it is still below the body: the
            // band runs to the sheet's bottom, so a peeked divider would otherwise paint a strip with no pills.
            int footerOff = off;
            if (footer.dividerY() + off <= current.contentBottom()) {
                // A footer taller than the body has no room to be pulled into: it scrolls like the rest.
                int viewH = current.contentBottom() - current.contentTop();
                if (footer.bottom() - footer.dividerY() <= viewH) {
                    footerOff += Math.min(0, current.contentBottom() - (footer.bottom() + off));
                    if (footer.dividerY() + footerOff < current.contentTop()) {
                        footerOff = current.contentTop() - footer.dividerY();
                    }
                }
                int fy = footer.dividerY() + footerOff;
                // The pulled-up footer covers the body's lower part: cut the body hits at its top and drop the
                // hover they set, so a press or tooltip in the footer's band belongs to the footer alone.
                if (fy < current.contentBottom()) {
                    trimHitsUnderFooter(fy);
                    if (lmy >= fy && lmy < current.contentBottom()) {
                        hoverStack = ItemStack.EMPTY;
                        sceneHoverStack = ItemStack.EMPTY;
                        hoverTip = null;
                        pendingEmbedOverlays.clear();
                    }
                }
                int sheetBottom = glassSheet ? sheet.y() + sheet.h() - 1 : sheet.y() + sheet.h();
                int footerBg = glassSheet ? Ui.GLASS_PAGE_FOOTER : Ui.PAGE_FOOTER;
                if (fy < sheetBottom && (footerBg >>> 24) > 0) {
                    // the recessed footer band runs flush to the sheet's bottom edge (1px inside on Liquid Glass)
                    int[] fbgSc = GuideUiScale.toMcScissor(bx, current.contentTop(), bx + bw, sheetBottom, uiScaleRatio);
                    g.enableScissor(fbgSc[0], fbgSc[1], fbgSc[2], fbgSc[3]);
                    Ui.band(g, bx, fy, bw, sheetBottom - fy, bandR, false, footerBg);
                    g.disableScissor();
                }
                g.enableScissor(bodySc[0], bodySc[1], bodySc[2], bodySc[3]);
                drawFooter(g, footer, footerOff, m, lmx, lmy);
                g.disableScissor();
            }
        }

        // the bands run edge to edge, so the sheet's own 1px edge is drawn after them to keep the page's outline whole
        if (node != null) {
            ClientProgress.drawPageCornerStamp(g, node, bx + 4, current.contentTop() + 2,
                    Math.max(16, bw - 8), Math.max(16, current.contentBottom() - current.contentTop() - 4), 4);
        }
        if (!glassSheet) {
            Ui.outline(g, sheet.x(), sheet.y(), sheet.w(), sheet.h(), Ui.R4, Ui.HAIRLINE);
        }

        drawScrollbar(g, current, lmx, lmy);
        if (!searchOverlay().isOpen()) {
            drawPendingEmbedOverlays(g);
        }
        if (suppressOwnBackdrop) {
            FrameDraw.drawForeground(g, frameSpec, frameContext(g, lmx, lmy, partialTick));
        }
        g.pose().popPose();
        if (!searchOverlay().isOpen()) {
            if (!hoverStack.isEmpty()) {
                g.renderTooltip(font, hoverStack, mouseX, mouseY);
            } else if (hoverTip != null) {
                Ui.tooltip(g, font, hoverTip, mouseX, mouseY);
            }
        }
        drawLightbox(g, mouseX, mouseY);
        searchOverlay().render(g, width, height, mouseX, mouseY);
    }

    /**
     * The pulled-up footer covers the body's lower part: body hits that start under it are dropped, and those that
     * cross its top are cut there, so a press in the footer's band cannot reach the body behind it.
     */
    private void trimHitsUnderFooter(int fy) {
        for (int i = clicks.size() - 1; i >= 0; i--) {
            Click c = clicks.get(i);
            if (c.y() >= fy) {
                clicks.remove(i);
            } else if (c.y() + c.h() > fy) {
                clicks.set(i, new Click(c.x(), c.y(), c.w(), fy - c.y(), c.action(), c.stack()));
            }
        }
        for (int i = embedHits.size() - 1; i >= 0; i--) {
            EmbedHit e = embedHits.get(i);
            if (e.hitY() >= fy) {
                embedHits.remove(i);
            } else if (e.hitY() + e.h() > fy) {
                embedHits.set(i,
                        new EmbedHit(e.recipe(), e.x(), e.hitY(), e.w(), fy - e.hitY(), e.originY(), e.scale()));
            }
        }
        for (int i = partHits.size() - 1; i >= 0; i--) {
            PartHit p = partHits.get(i);
            if (p.hitY() >= fy) {
                partHits.remove(i);
            } else if (p.hitY() + p.h() > fy) {
                partHits.set(i, new PartHit(p.row(), p.x(), p.hitY(), fy - p.hitY(), p.originY()));
            }
        }
        for (int i = sceneHits.size() - 1; i >= 0; i--) {
            SceneHit s = sceneHits.get(i);
            GuidePageLayout.Rect r = s.rect();
            if (r.y() >= fy) {
                sceneHits.remove(i);
            } else if (r.y() + r.h() > fy) {
                sceneHits.set(i, new SceneHit(s.scene(), new GuidePageLayout.Rect(r.x(), r.y(), r.w(), fy - r.y())));
            }
        }
        for (int i = entityHits.size() - 1; i >= 0; i--) {
            EntityHit e = entityHits.get(i);
            GuidePageLayout.Rect r = e.rect();
            if (r.y() >= fy) {
                entityHits.remove(i);
            } else if (r.y() + r.h() > fy) {
                entityHits.set(i,
                        new EntityHit(e.view(), new GuidePageLayout.Rect(r.x(), r.y(), r.w(), fy - r.y())));
            }
        }
        for (int i = modelHits.size() - 1; i >= 0; i--) {
            ModelHit mh = modelHits.get(i);
            GuidePageLayout.Rect r = mh.rect();
            if (r.y() >= fy) {
                modelHits.remove(i);
            } else if (r.y() + r.h() > fy) {
                modelHits.set(i,
                        new ModelHit(mh.view(), new GuidePageLayout.Rect(r.x(), r.y(), r.w(), fy - r.y())));
            }
        }
        pendingEmbedOverlays.removeIf(o -> o.clipTop() >= fy);
    }

    // ------------------------------------------------------------------ spread

    /**
     * A book opened on its spread: the sheet centred, the current spread's two pages drawn under their own
     * scissor with the block drawing the column uses, and the fore-edge its bookmarks. The layout is memoised
     * like the column's, so an unchanged page is not re-measured every frame; the standard sheet's pages grow
     * to the screen at natural text size (unless compact), other sheets keep the capped centre scale, and every
     * press converts back through {@link #spreadScale}.
     */
    private void renderSpread(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        customDrawnThisFrame = false;
        ClientModel m = ClientProgress.model();
        uiScaleRatio = Ui.guideUiScaleRatio();
        uiWidth = GuideUiScale.logicalExtent(width, uiScaleRatio);
        uiHeight = GuideUiScale.logicalExtent(height, uiScaleRatio);
        int lmx = (int) Math.round(GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio));
        int lmy = (int) Math.round(GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio));
        BookAppearance.Metrics baseMt = spreadAppearance.metrics();
        BookAppearance.Metrics mt = BookAppearance.responsive(uiWidth, uiHeight, baseMt, BookAppearance.compact(bookId));
        activeSpread = mt;
        boolean hasIcon = node != null && !node.icon.isEmpty();
        boolean hasViewer = RecipeViewer.Holder.get() != null
                && !genericBook(node == null ? ItemStack.EMPTY : node.icon);
        String title = node == null ? nodeKey : ClientProgress.displayTitle(node).getString();
        String subtitle = node == null || node.subtitle == null ? "" : node.subtitle.getString();
        List<GuidePageLayout.Related> next = new ArrayList<>();
        List<GuidePageLayout.Related> requires = new ArrayList<>();
        boolean showRelated = bookFeatures() == null || bookFeatures().showRelatedLinks();
        if (showRelated && m != null && node != null) {
            for (ClientModel.Node dep : m.dependants.getOrDefault(nodeKey, List.of())) {
                if (ClientProgress.visible(dep.key)) {
                    next.add(new GuidePageLayout.Related(dep.key, ClientProgress.displayTitle(dep).getString(),
                            statusIcon(ClientProgress.state(dep.key)) != null));
                }
            }
            if (ClientProgress.state(nodeKey) == State.LOCKED) {
                for (String key : node.requireKeys) {
                    ClientModel.Node req = m.nodesByKey.get(key);
                    if (req != null && ClientProgress.visible(key)) {
                        requires.add(new GuidePageLayout.Related(key, ClientProgress.displayTitle(req).getString(),
                                statusIcon(ClientProgress.state(key)) != null));
                    }
                }
            }
        }
        boolean hasQuest = m != null && node != null && QuestBand.has(m, node, m.chapterOf.get(nodeKey));
        int contentW = Math.max(1, mt.leftPage().w() - mt.padOuter() - mt.padInner());
        int stripH = hasQuest ? QuestBand.measureStrip(m, node, contentW) : 0;
        boolean hasPonder = node != null && PonderBridge.canOpen(node.icon);
        String flavorText = node == null || node.flavor == null ? null : node.flavor.getString();
        String flavorByText = node == null || node.flavorBy == null ? null : node.flavorBy.getString();
        RecipeViewer viewer = RecipeViewer.Holder.get();
        BookShell.ChromeSpec pageChrome = effectivePageChrome();
        boolean showTree = !pureGuideBookType && chromeOn(pageChrome.treeButton());
        boolean showLibrary = hasLibraryButton(m, pageChrome);
        // keep the index icon unless a breadcrumb already leads back to the chapter (and pure guidebook or library button is shown)
        boolean showIndex = (!pureGuideBookType && !(guideBookType && showLibrary))
                || !breadcrumbShown() || chapterTitle == null || chapterTitle.isBlank();
        String goalText = goalHintText();
        int goalH = goalText != null ? GOAL_BAR_H : 0;
        SpreadKey key = new SpreadKey(uiWidth, uiHeight, mt, spreadAppearance.texture(), hasIcon, hasViewer, hasPonder,
                hasQuest, showTree, showIndex, chapterTitle, title, subtitle, stripH, blocks, List.copyOf(next),
                List.copyOf(requires), flavorText, flavorByText, ClientConfig.textScale(), PartClient.dataGeneration(),
                System.identityHashCode(ClientProgress.view()),
                viewer == null ? 0 : System.identityHashCode(viewer), System.identityHashCode(font),
                pageChrome.signature(), showLibrary, goalH);
        if (!key.equals(spreadKey) || spreadDoc == null) {
            SpreadPageLayout.Input input = new SpreadPageLayout.Input(chapterTitle, title, subtitle, hasIcon,
                    hasViewer, hasPonder, showTree, showIndex, hasQuest, stripH, hasQuest ? 18 : 0, blocks,
                    flavorText, flavorByText, List.copyOf(next), List.copyOf(requires), 1f, pageChrome,
                    showLibrary, goalH);
            spreadDoc = SpreadPageLayout.layout(mt, measurer, uiWidth, uiHeight, input);
            spreadKey = key;
        }
        spreadIndex = Math.max(0, Math.min(spreadIndex, Math.max(0, spreadDoc.spreads().size() - 1)));
        applyPendingSection();
        spreadScale = BookAppearance.spreadScale(uiWidth, uiHeight, baseMt, BookAppearance.compact(bookId));
        int umx = spreadScale == 1f ? lmx
                : Math.round(uiWidth / 2f + (lmx - uiWidth / 2f) / spreadScale);
        int umy = spreadScale == 1f ? lmy
                : Math.round(uiHeight / 2f + (lmy - uiHeight / 2f) / spreadScale);

        FrameRenderContext frameCtx = new FrameRenderContext(g, bookId, "spread", "page", width, height,
                0, 0, width, height, mouseX, mouseY, partialTick, elapsedSeconds());
        FrameDraw.drawBackdrop(g, width, height, resolvedShell(), frameCtx,
                () -> renderBackground(g));
        atmosphere.setPreset(bookMeta == null ? "none" : bookMeta.shell().atmosphere());
        atmosphere.render(g, width, height, elapsedSeconds(), ClientConfig.reduceMotion());
        FrameDraw.drawFrame(g, frameSpec, frameCtx, () -> { });
        g.pose().pushPose();
        if (uiScaleRatio != 1f) {
            g.pose().scale(uiScaleRatio, uiScaleRatio, 1f);
        }
        if (spreadScale != 1f) {
            g.pose().translate(uiWidth / 2f, uiHeight / 2f, 0);
            g.pose().scale(spreadScale, spreadScale, 1f);
            g.pose().translate(-uiWidth / 2f, -uiHeight / 2f, 0);
        }
        BookAppearance.drawBook(g, spreadAppearance, spreadDoc.bookX(), spreadDoc.bookY(), mt);
        if (!spreadDoc.spreads().isEmpty()) {
            SpreadPageLayout.Spread spread = spreadDoc.spreads().get(spreadIndex);
            drawSpreadSide(g, spread.left(), true, m, title, subtitle, hasIcon, hasViewer, umx, umy);
            drawSpreadSide(g, spread.right(), false, m, title, subtitle, hasIcon, hasViewer, umx, umy);
        }
        if (chromeOn(frameSpec.chrome().bookmarks())) {
            drawSpreadBookmarks(g, m, umx, umy);
        }
        drawPendingEmbedOverlays(g);
        g.pose().popPose();
        FrameDraw.drawForeground(g, frameSpec, frameCtx);

        if (!searchOverlay().isOpen()) {
            if (!hoverStack.isEmpty()) {
                g.renderTooltip(font, hoverStack, mouseX, mouseY);
            } else if (hoverTip != null) {
                Ui.tooltip(g, font, hoverTip, mouseX, mouseY);
            }
        }
        drawLightbox(g, mouseX, mouseY);
        searchOverlay().render(g, width, height, mouseX, mouseY);
    }

    /** The metrics the spread on screen was laid out at (the responsive size), or the sheet's own before the first frame. */
    private BookAppearance.Metrics spreadMetrics() {
        if (activeSpread != null) {
            return activeSpread;
        }
        return spreadAppearance == null ? null : spreadAppearance.metrics();
    }

    /** One side of the current spread, under its own scissor. The shared block drawing reads {@link #page} for
     *  its clip, so the side's content rect goes in there while it draws; both pages share its top and bottom. */
    private void drawSpreadSide(GuiGraphics g, SpreadPageLayout.PageSide side, boolean left, ClientModel m,
                                String title, String subtitle, boolean hasIcon, boolean hasViewer,
                                int mouseX, int mouseY) {
        GuidePageLayout.Rect c = side.contentRect();
        GuidePageLayout.Rect book = new GuidePageLayout.Rect(spreadDoc.bookX(), spreadDoc.bookY(),
                spreadDoc.bookW(), spreadDoc.bookH());
        page = new GuidePageLayout.Page(book, 0, c.y() - spreadDoc.bookY(), c.x(), c.w(), c.y(),
                c.y() + c.h(), 0, null, null, List.of(), null, null, 0, 0, null);
        int clipX0 = c.x();
        int clipX1 = c.x() + c.w();
        for (GuidePageLayout.Placed placed : side.blocks()) {
            if (placed instanceof GuidePageLayout.PlacedScene ps) {
                clipX0 = Math.min(clipX0, Math.max(side.pageRect().x() + 1, ps.x()));
                clipX1 = Math.max(clipX1, Math.min(side.pageRect().right() - 1, ps.x() + ps.w()));
            }
        }
        int[] sc = SpreadPageLayout.scaledScissor(uiWidth, uiHeight, spreadScale, clipX0, c.y(), clipX1,
                c.y() + c.h());
        sc = GuideUiScale.toMcScissor(sc[0], sc[1], sc[2], sc[3], uiScaleRatio);
        g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
        if (side.header() != null) {
            drawSpreadHeader(g, side.header(), c, title, subtitle, hasIcon, hasViewer, mouseX, mouseY);
        }
        if (side.runningHeader() != null) {
            drawSpreadRunningHeader(g, side.runningHeader(), c, title, mouseX, mouseY);
        }
        String goalText = goalHintText();
        if (side.goalRect() != null && goalText != null) {
            drawGoalHintBar(g, side.goalRect(), goalText, ClientProgress.isGuideReached(nodeKey),
                    BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT), mouseX, mouseY);
        }
        if (side.stripRect() != null && m != null && node != null) {
            GuidePageLayout.Rect strip = side.stripRect();
            State stripState = ClientProgress.state(nodeKey);
            int stripBg = stripState == State.DONE ? Ui.PAGE_STRIP_DONE
                    : stripState == State.CLAIM ? Ui.PAGE_STRIP_CLAIM : Ui.PAGE_STRIP;
            if ((stripBg >>> 24) > 0) {
                Ui.surface(g, strip.x(), strip.y(), strip.w(), strip.h(), 0, stripBg);
            }
            band.renderStrip(g, bandHost, m, node, strip.x(), strip.y(), strip.w(), mouseX, mouseY, c.y(),
                    c.y() + c.h());
        }
        if (side.miniBand() != null) {
            drawSpreadMiniBand(g, side.miniBand(), mouseX, mouseY);
        }
        boolean customDrawn = false;
        if (customPageType != null && !customDrawnThisFrame) {
            int rightX = c.x();
            if (!spreadDoc.spreads().isEmpty()) {
                SpreadPageLayout.PageSide right = spreadDoc.spreads().get(spreadIndex).right();
                if (right != null && right.contentRect() != null) {
                    rightX = right.contentRect().x();
                }
            }
            PageRenderContext ctx = buildCustomContext(c.x(), c.y(), c.w(), c.h(), rightX, c.w());
            customDrawn = GuideClientApi.renderPageRenderer(ctx, g, mouseX, mouseY, partialTick);
            if (customDrawn) {
                customDrawnThisFrame = true;
            }
        }
        if (!customDrawn && !customDrawnThisFrame) {
            for (int blockIndex = 0; blockIndex < side.blocks().size(); blockIndex++) {
                GuidePageLayout.Placed placed = side.blocks().get(blockIndex);
                boolean drawDividerAbove = blockIndex > 0;
                drawBlock(g, placed, 0, mouseX, mouseY, false, drawDividerAbove);
            }
            if (side.related() != null) {
                drawSpreadRelated(g, side.related(), m, mouseX, mouseY);
            }
        }
        if (left && spreadIndex == 0 && node != null) {
            ClientProgress.drawPageCornerStamp(g, node, c.x(), c.y(), c.w(), c.h(), 2);
        }
        g.disableScissor();
        if (!left && side.blocks().isEmpty() && side.related() == null) {
            drawSpreadFiller(g, c);
        }
        drawSpreadFooter(g, side, left, mouseX, mouseY);
    }

    /** The first page's head: left back + chapter crumb, right search/view/settings, hero icon and title. */
    private void drawSpreadHeader(GuiGraphics g, SpreadPageLayout.Header h, GuidePageLayout.Rect content,
                                  String title, String subtitle, boolean hasIcon, boolean hasViewer,
                                  int mouseX, int mouseY) {
        GuidePageLayout.Rect crumb = h.breadcrumb();
        String crumbText = crumb == null || crumb.w() <= 0 || chapterTitle == null
                ? "" : QuestBand.trim(font, chapterTitle, crumb.w());
        if (breadcrumbShown() && crumb != null && crumb.w() > 0 && BookIndexLogic.crumbHasText(crumbText)) {
            boolean over = crumb.contains(mouseX, mouseY);
            Ui.text(g, font, crumbText, crumb.x(), crumb.y() + (crumb.h() - 8) / 2, over ? Ui.BRIGHT : Ui.MUTED);
            Runnable crumbAction = pureGuideBookType
                    ? () -> BookSpreadIndexScreen.open(this, bookId, chapterId)
                    : () -> ProgressScreen.openChapterAt(this, chapterId);
            headerClicks.add(new Click(crumb.x(), crumb.y(), crumb.w(), crumb.h(),
                    crumbAction, ItemStack.EMPTY));
        }
        if (h.search() != null) {
            spreadIconButton(g, "search", h.search(),
                    Component.translatable("screen.kuronami_guide.search"), mouseX, mouseY,
                    () -> {
                        ProgressFeedback.click();
                        searchOverlay().open(this);
                    });
        }
        if (treeButtonShown() && h.tree() != null && !pureGuideBookType) {
            boolean bookTree = bookMeta != null && BookIndexLogic.isBookTree(bookMeta.indexLayout());
            spreadIconButton(g, "tree", h.tree(),
                    Component.translatable(bookTree ? "screen.kuronami_guide.book_view_tree"
                            : "screen.kuronami_guide.page_tree"), mouseX, mouseY,
                    bookTree ? () -> BookSpreadIndexScreen.open(this, bookId, chapterId)
                            : () -> ProgressScreen.openTreeAt(nodeKey));
        }
        if (h.index() != null) {
            spreadIconButton(g, "book", h.index(),
                    Component.translatable("screen.kuronami_guide.book_index"), mouseX, mouseY,
                    () -> BookSpreadIndexScreen.open(this, bookId, chapterId));
        }
        if (h.library() != null) {
            spreadIconButton(g, "library", h.library(),
                    Component.translatable("screen.kuronami_guide.book_library"), mouseX, mouseY,
                    () -> {
                        ProgressFeedback.click();
                        Minecraft.getInstance().setScreen(new BookLibraryScreen(this));
                    });
        }
        if (settingsButtonShown() && h.settings() != null) {
            spreadIconButton(g, "gear", h.settings(),
                    Component.translatable("screen.kuronami_guide.settings"), mouseX, mouseY,
                    () -> {
                        ProgressFeedback.click();
                        Minecraft.getInstance().setScreen(new SettingsScreen(this, bookId));
                    });
        }
        GuidePageLayout.Rect backRect = h.back();
        boolean overBack = backShown() && backRect.contains(mouseX, mouseY);
        if (overBack) {
            Ui.surface(g, backRect.x(), backRect.y(), backRect.w(), backRect.h(), Ui.R2, Ui.OVERLAY_1);
            hoverTip = List.of(Component.translatable("screen.kuronami_guide.page.back_tip"));
        }
        if (backShown()) {
            Tiles.icon(g, "back", backRect.x() + (backRect.w() - 9) / 2f, backRect.y() + (backRect.h() - 9) / 2f,
                    9, overBack ? Ui.BRIGHT : Ui.MUTED);
            headerClicks.add(new Click(backRect.x(), backRect.y(), backRect.w(), backRect.h(), this::back,
                    ItemStack.EMPTY));
        }
        if (content.w() > 0) {
            BookAppearance.drawSeparator(g, spreadAppearance, content.x() + content.w() / 2, h.dividerY(), content.w());
        }
        if (hasIcon && h.heroIcon() != null) {
            GuidePageLayout.Rect hero = h.heroIcon();
            drawItem(g, node.icon, hero.x(), hero.y(), 24);
            if (hero.contains(mouseX, mouseY)) {
                hoverStack = node.icon;
            }
            if (!genericBook(node.icon)) {
                headerClicks.add(new Click(hero.x(), hero.y(), hero.w(), hero.h(), () -> {
                    ProgressFeedback.click();
                    showRecipes(node.icon);
                }, node.icon));
            }
        }
        drawWrapped(g, title == null ? "" : "§l" + title, h.titleX(), h.titleY(), h.titleW(), h.titleScale(), Ui.BRIGHT, 2);
        if (h.subtitleH() > 0) {
            drawWrapped(g, subtitle, h.subtitleX(), h.subtitleY(), h.subtitleW(), 1f, Ui.MUTED, 2);
        }
    }

    /** Persistent quiet running header on Page 3+ left pages: [<] + Chapter / Title + Search / Settings. */
    private void drawSpreadRunningHeader(GuiGraphics g, SpreadPageLayout.RunningHeader rh, GuidePageLayout.Rect content,
                                         String title, int mouseX, int mouseY) {
        GuidePageLayout.Rect backRect = rh.back();
        if (backShown() && backRect != null) {
            boolean overBack = backRect.contains(mouseX, mouseY);
            if (overBack) {
                Ui.surface(g, backRect.x(), backRect.y(), backRect.w(), backRect.h(), Ui.R2, Ui.OVERLAY_1);
                hoverTip = List.of(Component.translatable("screen.kuronami_guide.page.back_tip"));
            }
            Tiles.icon(g, "back", backRect.x() + (backRect.w() - 8) / 2f, backRect.y() + (backRect.h() - 8) / 2f,
                    8, overBack ? Ui.BRIGHT : Ui.MUTED);
            headerClicks.add(new Click(backRect.x(), backRect.y(), backRect.w(), backRect.h(), this::back,
                    ItemStack.EMPTY));
        }
        GuidePageLayout.Rect crumb = rh.crumb();
        if (crumb != null && crumb.w() > 8) {
            String label = (chapterTitle != null && !chapterTitle.isBlank())
                    ? (title != null && !title.isBlank() ? chapterTitle + " / " + title : chapterTitle)
                    : (title == null ? "" : title);
            String shown = QuestBand.trim(font, label, crumb.w());
            if (BookIndexLogic.crumbHasText(shown)) {
                boolean over = crumb.contains(mouseX, mouseY);
                Ui.text(g, font, shown, crumb.x(), crumb.y() + (crumb.h() - 8) / 2, over ? Ui.BRIGHT : Ui.MUTED);
                Runnable crumbAction = pureGuideBookType
                        ? () -> BookSpreadIndexScreen.open(this, bookId, chapterId)
                        : () -> ProgressScreen.openChapterAt(this, chapterId);
                headerClicks.add(new Click(crumb.x(), crumb.y(), crumb.w(), crumb.h(), crumbAction, ItemStack.EMPTY));
            }
        }
        if (rh.search() != null) {
            spreadIconButton(g, "search", rh.search(),
                    Component.translatable("screen.kuronami_guide.search"), mouseX, mouseY,
                    () -> {
                        ProgressFeedback.click();
                        searchOverlay().open(this);
                    });
        }
        if (settingsButtonShown() && rh.settings() != null) {
            spreadIconButton(g, "gear", rh.settings(),
                    Component.translatable("screen.kuronami_guide.settings"), mouseX, mouseY,
                    () -> {
                        ProgressFeedback.click();
                        Minecraft.getInstance().setScreen(new SettingsScreen(this, bookId));
                    });
        }
        Ui.divider(g, content.x(), rh.dividerY(), content.w());
    }

    /** A header switch whose action plays its own sound (the tree hop, the index): icon, hover shade, tooltip. */
    private void spreadIconButton(GuiGraphics g, String icon, GuidePageLayout.Rect rect, Component tip,
                                  int mouseX, int mouseY, Runnable action) {
        boolean over = rect.contains(mouseX, mouseY);
        if (over) {
            Ui.surface(g, rect.x(), rect.y(), rect.w(), rect.h(), Ui.R2, Ui.OVERLAY_1);
            hoverTip = List.of(tip);
        }
        Tiles.icon(g, icon, rect.x() + (rect.w() - 11) / 2f, rect.y() + (rect.h() - 11) / 2f, 11,
                over ? Ui.BRIGHT : Ui.MUTED);
        headerClicks.add(new Click(rect.x(), rect.y(), rect.w(), rect.h(), action, ItemStack.EMPTY));
    }

    /** A later spread's head: the item's title with its state at the right, and the claim button while it waits. */
    private void drawSpreadMiniBand(GuiGraphics g, SpreadPageLayout.MiniBand band, int mouseX, int mouseY) {
        GuidePageLayout.Rect r = band.rect();
        if (r == null || r.w() <= 0 || r.h() <= 0) {
            return;
        }
        State state = ClientProgress.state(nodeKey);
        boolean claim = state == State.CLAIM;
        int stripBg = state == State.CLAIM ? Ui.PAGE_STRIP_CLAIM
                : state == State.DONE ? Ui.PAGE_STRIP_DONE : Ui.PAGE_STRIP;
        Ui.surface(g, r.x(), r.y(), r.w(), r.h(), 0, stripBg);
        String claimLabel = claim ? Component.translatable("screen.kuronami_guide.book_claim").getString() : null;
        int claimW = claim ? Ui.textWidth(font, claimLabel) + 10 : 0;
        String countLabel = null;
        if (state == State.OPEN && node != null) {
            int done = 0;
            int total = 0;
            for (int i = 0; i < node.tasks.size(); i++) {
                ClientModel.Task t = node.tasks.get(i);
                if (t.skipped) {
                    continue;
                }
                total++;
                if (ClientProgress.progress().task(nodeKey, i) >= t.count) {
                    done++;
                }
            }
            if (total > 0) {
                countLabel = done + "/" + total;
            }
        }
        int markW = state == State.DONE || state == State.LOCKED ? 12 : claim ? 0
                : countLabel != null ? Ui.textWidth(font, countLabel) + 2 : 9;
        String title = QuestBand.trim(font, band.title(), Math.max(12, r.w() - claimW - markW - 6));
        Ui.text(g, font, title, r.x(), r.y() + (r.h() - 8) / 2, Ui.TEXT);
        int rightX = r.x() + r.w();
        if (claim) {
            int bx = rightX - claimW;
            int by = r.y() + Math.max(0, (r.h() - 14) / 2);
            boolean over = mouseX >= bx && mouseX < bx + claimW && mouseY >= by && mouseY < by + 14;
            Ui.surface(g, bx, by, claimW, 14, Ui.R2, over ? Ui.OVERLAY_1 : Ui.BADGE);
            Ui.text(g, font, claimLabel, bx + (claimW - Ui.textWidth(font, claimLabel)) / 2, by + 3,
                    over ? Ui.BRIGHT : Ui.BADGE_TEXT);
            headerClicks.add(new Click(bx, by, claimW, 14, () -> {
                ProgressFeedback.click();
                ClientProgress.send("claim", nodeKey, -1);
            }, ItemStack.EMPTY));
        } else if (state == State.DONE) {
            Tiles.icon(g, "tick", rightX - 10, r.y() + (r.h() - 10) / 2f, 10, Tiles.GREEN_TEXT);
        } else if (state == State.LOCKED) {
            Tiles.icon(g, "lock", rightX - 10, r.y() + (r.h() - 10) / 2f, 10, Ui.DIM);
        } else if (countLabel != null) {
            Ui.textRight(g, font, countLabel, rightX, r.y() + (r.h() - 8) / 2, Ui.MUTED);
        } else if ((bookFeatures() == null || bookFeatures().unreadMarks())
                && !BookReadState.get().isRead(nodeKey, node != null && node.readByDefault)) {
            BookSpreadIndexScreen.diamond(g, rightX - 4, r.y() + r.h() / 2, 5, Ui.ACCENT);
        }
    }

    /** The related items at a page's foot: a rule, the two section labels and their pills, as the column draws. */
    private void drawSpreadRelated(GuiGraphics g, SpreadPageLayout.RelatedBlock rel, ClientModel m, int mouseX,
                                   int mouseY) {
        GuidePageLayout.Rect r = rel.rect();
        Ui.divider(g, r.x(), r.y() + 2, r.w());
        if (!rel.next().isEmpty()) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.page.next"), r.x(), r.y() + 8, Ui.DIM);
            drawPills(g, rel.next(), 0, m, mouseX, mouseY);
        }
        if (!rel.requires().isEmpty()) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.page.requires"), r.x(),
                    rel.requires().get(0).y() - 11, Ui.DIM);
            drawPills(g, rel.requires(), 0, m, mouseX, mouseY);
        }
    }

    /** A page's foot: the turn arrow on its outer side and the {@code n / N} count beside it. */
    private void drawSpreadFooter(GuiGraphics g, SpreadPageLayout.PageSide side, boolean left, int mouseX,
                                  int mouseY) {
        GuidePageLayout.Rect f = side.footerRect();
        BookAppearance.Metrics mt = spreadMetrics();
        String number = side.pageNumber() + " / " + spreadDoc.totalPages();
        int textY = f.y() + (f.h() - 8) / 2;
        boolean arrows = chromeOn(frameSpec.chrome().arrows());
        boolean numbers = chromeOn(frameSpec.chrome().pageNumbers());
        if (left) {
            if (arrows && spreadIndex > 0) {
                drawTurnArrow(g, mt.arrowLeft(), f.x(), f.y(), true, -1, mouseX, mouseY);
            }
            if (numbers) {
                Ui.text(g, font, number, f.x() + mt.arrowLeft().w() + 6, textY, Ui.MUTED);
            }
        } else {
            if (arrows && spreadIndex + 1 < spreadDoc.spreads().size()) {
                drawTurnArrow(g, mt.arrowRight(), f.x() + f.w() - mt.arrowRight().w(), f.y(), true, 1,
                        mouseX, mouseY);
            }
            if (numbers) {
                Ui.textRight(g, font, number, f.x() + f.w() - mt.arrowRight().w() - 6, textY, Ui.MUTED);
            }
        }
    }

    /** One turn arrow of the sheet: dimmed by absence, bright UV under the pointer, a press turns the spread. */
    private void drawTurnArrow(GuiGraphics g, BookAppearance.Arrow arrow, int x, int y, boolean enabled, int dir,
                               int mouseX, int mouseY) {
        boolean over = enabled && mouseX >= x && mouseX < x + arrow.w() && mouseY >= y && mouseY < y + arrow.h();
        BookAppearance.Metrics mt = spreadMetrics();
        if (mt == null || !mt.arrowInSheet(arrow)) {
            String icon = mt != null && arrow == mt.arrowLeft() ? "back" : "chevron_right";
            Tiles.icon(g, icon, x + (arrow.w() - 11) / 2f, y + (arrow.h() - 11) / 2f, 11f,
                    over ? Ui.BRIGHT : Ui.MUTED);
        } else {
            int u = over ? arrow.hoverU() : arrow.u();
            int v = over ? arrow.hoverV() : arrow.v();
            g.blit(spreadAppearance.texture(), x, y, u, v, arrow.w(), arrow.h(), mt.sheetW(), mt.sheetH());
        }
        if (enabled) {
            headerClicks.add(new Click(x, y, arrow.w(), arrow.h(), () -> turnSpread(dir), ItemStack.EMPTY));
        }
    }

    /** Turns one spread, with the book's flip sound; at either end the press does nothing. */
    private void turnSpread(int dir) {
        if (spreadDoc == null) {
            return;
        }
        int next = spreadIndex + dir;
        if (next < 0 || next >= spreadDoc.spreads().size()) {
            return;
        }
        spreadIndex = next;
        ProgressFeedback.bookFlip(bookMeta == null ? null : bookMeta.flipSound());
    }

    /** The fore-edge tabs and their add/remove tail: the sheet's own ribbons, coloured by slot, the node icon
     *  centred, and the node's name under the pointer. */
    private void drawSpreadBookmarks(GuiGraphics g, ClientModel m, int mouseX, int mouseY) {
        if (m == null || bookId == null) {
            return;
        }
        BookAppearance.Metrics mt = spreadMetrics();
        if (mt == null || mt.bookmarks() == null) {
            return;
        }
        BookAppearance.BookmarkStrip strip = mt.bookmarks();
        int gap = mt.bookmarkGapFor(BookBookmarks.MAX_BOOKMARKS);
        List<String> marks = BookBookmarks.get().list(bookId);
        bookmarkHits.clear();
        bookmarkHitKeys.clear();
        int slot = 0;
        for (String key : marks) {
            ClientModel.Node marked = m.nodesByKey.get(key);
            if (marked == null) {
                continue;
            }
            int x = spreadDoc.bookX() + mt.bookmarkX();
            int y = spreadDoc.bookY() + mt.bookmarkY() + slot * (strip.h() + gap);
            bookmarkHits.add(new GuidePageLayout.Rect(x, y, strip.w(), strip.h()));
            bookmarkHitKeys.add(key);
            drawBookmarkTab(g, strip, slot, x, y, marked, mouseX, mouseY, () -> open(this, key));
            slot++;
        }
        boolean markedHere = marks.contains(nodeKey);
        if (node != null && (slot < BookBookmarks.MAX_BOOKMARKS || markedHere)) {
            int x = spreadDoc.bookX() + mt.bookmarkX();
            int y = spreadDoc.bookY() + mt.bookmarkY() + slot * (strip.h() + gap);
            boolean over = mouseX >= x && mouseX < x + strip.w() && mouseY >= y && mouseY < y + strip.h();
            if (mt.bookmarksInSheet()) {
                int u = over ? strip.hoverU() : strip.u();
                int v = strip.v() + strip.addIndex() * strip.stepV();
                g.blit(spreadAppearance.texture(), x, y, u, v, strip.w(), strip.h(), mt.sheetW(), mt.sheetH());
            } else {
                Ui.surface(g, x, y, strip.w(), strip.h(), 0, over ? Ui.OVERLAY_1 : Ui.BADGE);
            }
            Ui.textCenter(g, font, "+", x + strip.w() / 2, y + (strip.h() - 8) / 2, Ui.TEXT);
            if (over) {
                hoverTip = List.of(Component.translatable(markedHere
                        ? "screen.kuronami_guide.book_bookmark_remove"
                        : "screen.kuronami_guide.book_bookmark_add"));
            }
            headerClicks.add(new Click(x, y, strip.w(), strip.h(), () -> {
                boolean wasMarked = BookBookmarks.get().contains(bookId, nodeKey);
                boolean pinned = BookBookmarks.get().toggle(bookId, nodeKey);
                if (wasMarked || pinned) {
                    ProgressFeedback.click();
                } else {
                    ProgressFeedback.locked();
                }
            }, ItemStack.EMPTY));
        }
    }

    private void drawBookmarkTab(GuiGraphics g, BookAppearance.BookmarkStrip strip, int slot, int x, int y,
                                 ClientModel.Node marked, int mouseX, int mouseY, Runnable action) {
        boolean over = mouseX >= x && mouseX < x + strip.w() && mouseY >= y && mouseY < y + strip.h();
        BookAppearance.Metrics tm = spreadMetrics();
        if (tm != null && tm.bookmarksInSheet()) {
            int u = over ? strip.hoverU() : strip.u();
            int v = strip.v() + BookBookmarks.colorIndex(slot) * strip.stepV();
            g.blit(spreadAppearance.texture(), x, y, u, v, strip.w(), strip.h(),
                    tm.sheetW(), tm.sheetH());
        } else {
            int[] flat = {0xFFB0483E, 0xFF3E7CB0, 0xFFB08A3E, 0xFF5AA05A};
            Ui.surface(g, x, y, strip.w(), strip.h(), 0,
                    over ? Ui.OVERLAY_1 : flat[BookBookmarks.colorIndex(slot) % flat.length]);
        }
        if (marked.iconTexture != null) {
            Tiles.textureIcon(g, marked.iconTexture, x + (strip.w() - 12) / 2f, y + (strip.h() - 12) / 2f, 12);
        } else if (marked.iconEntity != null) {
            Tiles.textureIcon(g, marked.iconEntity, x + (strip.w() - 12) / 2f, y + (strip.h() - 12) / 2f, 12);
        } else if (!marked.icon.isEmpty()) {
            drawItem(g, marked.icon, x + (strip.w() - 12) / 2, y + (strip.h() - 12) / 2, 12);
        }
        if (over) {
            hoverTip = List.of(marked.title);
        }
        headerClicks.add(new Click(x, y, strip.w(), strip.h(), action, ItemStack.EMPTY));
    }

    /** The picture a book sets on its last page when nothing reached it, centred in the page's inside. */
    private void drawSpreadFiller(GuiGraphics g, GuidePageLayout.Rect c) {
        if (bookMeta == null || bookMeta.fillerTexture() == null || bookMeta.fillerTexture().isBlank()) {
            return;
        }
        ResourceLocation tex = fillerTextureId(bookMeta.fillerTexture().trim());
        if (tex == null) {
            return;
        }
        int[] size = Tiles.textureSize(tex);
        if (size[0] <= 0 || size[1] <= 0) {
            return;
        }
        double scale = Math.min(Math.max(1, c.w() - 16) / (double) size[0],
                Math.max(1, c.h() - 16) / (double) size[1]);
        scale = Math.min(1.0, scale);
        int w = Math.max(1, (int) Math.round(size[0] * scale));
        int h = Math.max(1, (int) Math.round(size[1] * scale));
        { g.pose().pushPose(); g.pose().translate(c.x() + (c.w() - w) / 2, c.y() + (c.h() - h) / 2, 0); g.pose().scale((float) (w) / (float) (size[0]), (float) (h) / (float) (size[1]), 1.0F); g.blit(tex, 0, 0, 0, 0, size[0], size[1], size[0], size[1]); g.pose().popPose(); };
    }

    /** A book's own picture by id: a full id keeps its namespace, a bare path is this mod's own picture. */
    private static ResourceLocation fillerTextureId(String text) {
        if (text.contains(":")) {
            ResourceLocation parsed = ResourceLocation.tryParse(text);
            if (parsed == null) {
                return null;
            }
            return parsed.getPath().endsWith(".png") ? parsed
                    : new ResourceLocation(parsed.getNamespace(), "textures/" + parsed.getPath()
                    + ".png");
        }
        String path = text.endsWith(".png") ? text : "textures/" + text + ".png";
        return new ResourceLocation(Constants.MOD_ID, path);
    }

    /** A press on the spread book, in the book's own (unscaled) coordinates: embeds and pieces first like the
     *  column, then the header row and the body, a scene drag to start, and the world outside for the way back. */
    private boolean mouseClickedSpread(int mx, int my, int button) {
        if (button == 1) {
            for (int i = 0; i < bookmarkHits.size(); i++) {
                if (bookmarkHits.get(i).contains(mx, my)) {
                    BookBookmarks.get().remove(bookId, bookmarkHitKeys.get(i));
                    ProgressFeedback.click();
                    return true;
                }
            }
        }
        if (customContext != null && customContext.x() <= mx && mx < customContext.x() + customContext.width()
                && customContext.y() <= my && my < customContext.y() + customContext.height()
                && GuideClientApi.clickPageRenderer(customContext, mx, my, button)) {
            return true;
        }
        int top = page == null ? 0 : page.contentTop();
        int bottom = page == null ? 0 : page.contentBottom();
        if (my >= top && my < bottom) {
            for (EmbedHit region : embedHits) {
                if (hit(mx, my, region.x(), region.hitY(), region.w(), region.h())) {
                    int localX = GuidePageLayout.embedLocal(mx, region.x(), region.scale());
                    int localY = GuidePageLayout.embedLocal(my, region.originY(), region.scale());
                    boolean handled;
                    RecipePanelStyle.pushBook(bookMeta);
                    try {
                        handled = region.recipe().mouseClicked(localX, localY, button);
                    } finally {
                        RecipePanelStyle.popBook();
                    }
                    if (handled) {
                        ProgressFeedback.click();
                        return true;
                    }
                }
            }
            for (PartHit region : partHits) {
                if (hit(mx, my, region.x(), region.hitY(), region.row().w(), region.h())) {
                    PartContext context = partContext(region.row().target(), region.row().args());
                    if (context != null && GuideClientApi.clickPart(context,
                            mx - region.x(), my - region.originY(), button)) {
                        return true;
                    }
                }
            }
        }
        if (button != 0) {
            return false;
        }
        for (Click click : headerClicks) {
            if (hit(mx, my, click.x(), click.y(), click.w(), click.h())) {
                click.action().run();
                return true;
            }
        }
        if (my >= top && my < bottom) {
            for (Click click : clicks) {
                if (hit(mx, my, click.x(), click.y(), click.w(), click.h())) {
                    click.action().run();
                    return true;
                }
            }
            for (SceneHit sceneHit : sceneHits) {
                if (sceneHit.rect().contains(mx, my)) {
                    dragScene = sceneHit.scene();
                    scenePressX = mx;
                    scenePressY = my;
                    return true;
                }
            }
            for (EntityHit hit : entityHits) {
                if (hit.rect().contains(mx, my)) {
                    startEntityDrag(hit.view(), mx);
                    return true;
                }
            }
            for (ModelHit hit : modelHits) {
                if (hit.rect().contains(mx, my)) {
                    startModelDrag(hit.view(), mx);
                    return true;
                }
            }
        }
        BookAppearance.Metrics mt = spreadMetrics();
        int bookW = mt == null ? spreadDoc.bookW() : mt.bookmarkX() + mt.bookmarks().w();
        GuidePageLayout.Rect book = new GuidePageLayout.Rect(spreadDoc.bookX(), spreadDoc.bookY(),
                bookW, spreadDoc.bookH());
        if (!book.contains(mx, my)) {
            back();
        }
        return true;
    }

    /** The pointer in the book's own coordinates: uiScale and the fit scale turned back around the screen centre. */
    private int spreadMouseX(double mouseX) {
        double lx = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
        int uw = uiWidth > 0 ? uiWidth : width;
        return spreadScale == 1f ? (int) Math.round(lx)
                : Math.round(uw / 2f + ((float) lx - uw / 2f) / spreadScale);
    }

    private int spreadMouseY(double mouseY) {
        double ly = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        int uh = uiHeight > 0 ? uiHeight : height;
        return spreadScale == 1f ? (int) Math.round(ly)
                : Math.round(uh / 2f + ((float) ly - uh / 2f) / spreadScale);
    }

    /** The full-text search, built on the first Ctrl+K; pages open over the original parent, quest-only nodes open on the tree. */
    private GuideSearchOverlay searchOverlay() {
        if (search == null) {
            search = new GuideSearchOverlay(font, key -> {
                ClientModel m = ClientProgress.model();
                ClientModel.Node n = m == null ? null : m.nodesByKey.get(key);
                if (n != null && NodeQuickCard.hasPageContent(n)) {
                    GuidePageScreen.open(parent, key);
                } else {
                    ProgressScreen.openAt(key);
                }
            });
        }
        return search;
    }

    void tourOpenSearch(String text) {
        searchOverlay().openWithQuery(this, text);
    }

    void tourCloseSearch() {
        searchOverlay().close();
    }

    void tourSceneLayer(int maxY) {
        for (Optional<GuideScene> opt : scenes.values()) {
            opt.ifPresent(s -> s.setVisibleMaxY(maxY));
        }
    }

    // ------------------------------------------------------------------ header

    private void drawHeader(GuiGraphics g, GuidePageLayout.Header h, String title, String subtitle, boolean hasIcon,
                            boolean hasViewer, int mouseX, int mouseY) {
        GuidePageLayout.Rect crumb = h.breadcrumb();
        if (breadcrumbShown() && crumb != null && crumb.w() > 0) {
            boolean over = crumb.contains(mouseX, mouseY);
            if (over) {
                Ui.surface(g, crumb.x(), crumb.y(), crumb.w(), crumb.h(), Ui.R2, Ui.OVERLAY_1);
                hoverTip = List.of(Component.translatable(guideBookType
                        ? "screen.kuronami_guide.book_index" : "screen.kuronami_guide.page_tree"));
            }
            Ui.text(g, font, chapterTitle, crumb.x(), crumb.y() + (crumb.h() - 8) / 2, over ? Ui.BRIGHT : Ui.MUTED);
            // openChapterAt suspends the toasts itself once the book is known not to refuse the hop; a guidebook
            // opens its index instead, which suspends its own toasts the same way
            Runnable crumbAction = guideBookType
                    ? () -> BookSpreadIndexScreen.open(this, bookId, chapterId)
                    : () -> ProgressScreen.openChapterAt(this, chapterId);
            headerClicks.add(new Click(crumb.x(), crumb.y(), crumb.w(), crumb.h(),
                    crumbAction, ItemStack.EMPTY));
        }
        RecipeViewer viewer = RecipeViewer.Holder.get();
        if (viewerButtonsShown() && hasViewer && hasIcon && h.recipe() != null && h.uses() != null) {
            String item = node.icon.getHoverName().getString();
            headerButton(g, "recipe", h.recipe(),
                    Component.translatable("screen.kuronami_guide.page.recipe_tip_item", item), mouseX, mouseY,
                    () -> viewer.showRecipes(node.icon.copy()));
            headerButton(g, "uses", h.uses(),
                    Component.translatable("screen.kuronami_guide.page.uses_tip_item", item), mouseX, mouseY,
                    () -> viewer.showUses(node.icon.copy()));
        }
        if (viewerButtonsShown() && h.ponder() != null && hasIcon) {
            headerButton(g, "scene_replay", h.ponder(),
                    Component.translatable("screen.kuronami_guide.page.ponder_tip"), mouseX, mouseY,
                    () -> PonderBridge.open(node.icon));
        }
        if (h.library() != null) {
            headerButton(g, "library", h.library(),
                    Component.translatable("screen.kuronami_guide.book_library"), mouseX, mouseY,
                    () -> {
                        ProgressFeedback.click();
                        Minecraft.getInstance().setScreen(new BookLibraryScreen(this));
                    });
        }
        if (treeButtonShown() && h.tree() != null) {
            if (guideBookType) {
                spreadIconButton(g, "book", h.tree(),
                        Component.translatable("screen.kuronami_guide.book_index"), mouseX, mouseY,
                        () -> BookSpreadIndexScreen.open(this, bookId, chapterId));
            } else {
                spreadIconButton(g, "tree", h.tree(),
                        Component.translatable("screen.kuronami_guide.page_tree"), mouseX, mouseY,
                        () -> ProgressScreen.openTreeAt(nodeKey));
            }
        }
        if (settingsButtonShown() && h.settings() != null) {
            headerButton(g, "gear", h.settings(),
                    Component.translatable("screen.kuronami_guide.settings"), mouseX, mouseY,
                    () -> Minecraft.getInstance().setScreen(new SettingsScreen(this, bookId)));
        }
        GuidePageLayout.Rect back = h.back();
        if (backShown()) {
            boolean overBack = back.contains(mouseX, mouseY);
            if (overBack) {
                Ui.surface(g, back.x(), back.y(), back.w(), back.h(), Ui.R2, Ui.OVERLAY_1);
            }
            Tiles.icon(g, "back", back.x() + 4, back.y() + (back.h() - 9) / 2f, 9, overBack ? Ui.BRIGHT : Ui.MUTED);
            Ui.text(g, font, backLabel, back.x() + 16, back.y() + (back.h() - 8) / 2, overBack ? Ui.BRIGHT : Ui.MUTED);
            if (overBack) {
                hoverTip = List.of(Component.translatable("screen.kuronami_guide.page.back_tip"));
            }
            headerClicks.add(new Click(back.x(), back.y(), back.w(), back.h(), this::back, ItemStack.EMPTY));
        }

        if (hasIcon && h.heroIcon() != null) {
            GuidePageLayout.Rect hero = h.heroIcon();
            drawItem(g, node.icon, hero.x(), hero.y(), GuidePageLayout.HERO_ICON);
            if (hero.contains(mouseX, mouseY)) {
                hoverStack = node.icon;
            }
            if (!genericBook(node.icon)) {
                headerClicks.add(new Click(hero.x(), hero.y(), hero.w(), hero.h(), () -> {
                    ProgressFeedback.click();
                    showRecipes(node.icon);
                }, node.icon));
            }
        }
        drawWrapped(g, title == null ? "" : "§l" + title, h.titleX(), h.titleY(), h.titleW(), h.titleScale(),
                Ui.BRIGHT, 2);
        if (h.subtitleH() > 0) {
            drawWrapped(g, subtitle, h.subtitleX(), h.subtitleY(), h.subtitleW(), 1f, Ui.MUTED, 2);
        }
    }

    private void headerButton(GuiGraphics g, String icon, GuidePageLayout.Rect rect, Component tip, int mouseX,
                              int mouseY, Runnable action) {
        boolean over = rect.contains(mouseX, mouseY);
        if (over) {
            Ui.surface(g, rect.x(), rect.y(), rect.w(), rect.h(), Ui.R2, Ui.OVERLAY_1);
        }
        Tiles.icon(g, icon, rect.x() + (rect.w() - 11) / 2f, rect.y() + (rect.h() - 11) / 2f, 11,
                over ? Ui.BRIGHT : Ui.MUTED);
        if (over) {
            hoverTip = List.of(tip);
        }
        headerClicks.add(new Click(rect.x(), rect.y(), rect.w(), rect.h(), () -> {
            ProgressFeedback.click();
            action.run();
        }, ItemStack.EMPTY));
    }

    /**
     * The R/U keys over an embed: the slot under the pointer opens its recipes ({@code uses} false) or its uses.
     * Only the embeds the pointer is inside this frame are tried, so a key press reaches what the player sees.
     */
    private boolean tryEmbedLookup(boolean uses) {
        if (pendingEmbedOverlays.isEmpty()) {
            return false;
        }
        RecipePanelStyle.pushBook(bookMeta);
        try {
            for (PendingEmbedOverlay o : pendingEmbedOverlays) {
                if (o.recipe().openSlotLookup(o.localX(), o.localY(), uses)) {
                    ProgressFeedback.click();
                    return true;
                }
            }
        } finally {
            RecipePanelStyle.popBook();
        }
        return false;
    }

    /** The stack the recipe/uses keys look up: what the pointer is over, then the scene block under it, then the
     *  entry's own icon. */
    private ItemStack recipeKeyStack() {
        if (!hoverStack.isEmpty()) {
            return hoverStack;
        }
        if (!sceneHoverStack.isEmpty()) {
            return sceneHoverStack;
        }
        return node != null && !genericBook(node.icon) ? node.icon : ItemStack.EMPTY;
    }

    /** A plain book is the icon the page falls back to when a quest has none; it has no recipe or uses to look up. */
    private static boolean genericBook(ItemStack stack) {
        if (stack.isEmpty()) {
            return true;
        }
        var item = stack.getItem();
        return item == Items.BOOK || item == Items.WRITABLE_BOOK || item == Items.WRITTEN_BOOK
                || item == Items.KNOWLEDGE_BOOK;
    }

    private void drawWrapped(GuiGraphics g, String text, int x, int y, int w, float scale, int color, int maxLines) {
        if (text == null || text.isBlank()) {
            return;
        }
        boolean bold = text.startsWith("§l");
        String body = bold ? text.substring(2) : text;
        List<String> lines = bold
                ? GuidePageLayout.wrapLines(body, w, w, s -> Ui.textWidthScaled(font, "§l" + s, scale))
                : wrapText(text, w, w, scale);
        int lineH = lineHeight(scale);
        int advance = lineH + 2;
        for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
            Ui.textScaled(g, font, bold ? "§l" + lines.get(i) : lines.get(i), x, y + i * advance, scale, color);
        }
    }

    // ------------------------------------------------------------------ body

    private void drawProblemCard(GuiGraphics g, GuidePageLayout.ProblemCard card, int off) {
        int y = card.y() + off;
        Ui.divider(g, card.x(), y, card.w());
        Ui.divider(g, card.x(), y + card.h() - 1, card.w());
        boolean error = false;
        for (GuidePageLayout.ProblemLine line : card.lines()) {
            error |= line.error();
        }
        Tiles.icon(g, "warn", card.x(), y + 8, 10, error ? Ui.TEXT_ERROR : Ui.CALLOUT_WARN);
        for (GuidePageLayout.ProblemLine line : card.lines()) {
            int color = line.source() ? Ui.DIM : line.error() ? Ui.TEXT_ERROR : Ui.CALLOUT_WARN;
            Ui.text(g, font, line.text(), line.x(), line.y() + off, color);
        }
    }

    private void drawBlock(GuiGraphics g, GuidePageLayout.Placed placed, int off, int mouseX, int mouseY,
                           boolean glassSheet) {
        drawBlock(g, placed, off, mouseX, mouseY, glassSheet, false);
    }

    private void drawBlock(GuiGraphics g, GuidePageLayout.Placed placed, int off, int mouseX, int mouseY,
                           boolean glassSheet, boolean drawDividerAbove) {
        if (placed instanceof GuidePageLayout.PlacedHeading h) {
            float headingScale = spreadMode ? 1f : (h.level() >= 3 ? 1f : 1.25f);
            if (spreadMode && h.level() <= 2) {
                g.fill(h.x(), h.y() + off, h.x() + 2, h.y() + off + h.h(), Ui.PAGE_HEADING);
                drawLines(g, boldShifted(h.lines(), 5), off, headingScale, Ui.PAGE_HEADING, mouseX, mouseY, false, false);
            } else if (spreadMode) {
                drawLines(g, boldShifted(h.lines(), 0), off, headingScale, Ui.PAGE_HEADING, mouseX, mouseY, false, false);
            } else {
                drawLines(g, h.lines(), off, headingScale, Ui.PAGE_HEADING, mouseX, mouseY, false, false);
            }
            if (spreadMode) {
                if (h.level() <= 2 && drawDividerAbove) {
                    int ruleY = h.y() + off - 7;
                    g.fill(h.x(), ruleY, h.x() + h.w(), ruleY + 1,
                            (Ui.PAGE_HEADING & 0x00FFFFFF) | 0x28000000);
                }
            } else if (h.level() <= 2) {
                int ruleY = h.y() + off + h.h() + 3;
                g.fill(h.x(), ruleY, h.x() + h.w(), ruleY + 1, (Ui.PAGE_HEADING & 0x00FFFFFF) | 0x38000000);
            }
        } else if (placed instanceof GuidePageLayout.PlacedParagraph p) {
                drawLines(g, p.lines(), off, 1f, Ui.TEXT, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedBullet b) {
            g.fill(b.dotX(), b.dotY() + off, b.dotX() + 2, b.dotY() + off + 2, Ui.PAGE_HEADING);
            drawLines(g, b.lines(), off, 1f, Ui.TEXT, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedCallout c) {
            int cy = c.y() + off;
            int bg = glassSheet ? (c.warning() ? Ui.GLASS_PAGE_CALLOUT_WARN : Ui.GLASS_PAGE_CALLOUT)
                    : (c.warning() ? Ui.PAGE_CALLOUT_WARN : Ui.PAGE_CALLOUT);
            if ((bg >>> 24) > 0) {
                Ui.surface(g, c.x(), cy, c.w(), c.h(), Ui.R2, bg);
            }
            if (c.warning()) {
                Tiles.icon(g, "warn", c.x() + 7, cy + 8, 10, Ui.CALLOUT_WARN);
            }
            drawLines(g, c.lines(), off, 1f, Ui.TEXT, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedRule r) {
            Ui.divider(g, r.x(), r.y() + off, r.w());
        } else if (placed instanceof GuidePageLayout.PlacedFlavor f) {
            int ruleColor = (Ui.ACCENT & 0x00FFFFFF) | 0x55000000;
            g.fill(f.ruleX(), f.topRuleY() + off, f.ruleX() + f.ruleW(), f.topRuleY() + off + 1, ruleColor);
            g.fill(f.ruleX(), f.bottomRuleY() + off, f.ruleX() + f.ruleW(), f.bottomRuleY() + off + 1, ruleColor);
            drawLines(g, f.lines(), off, 1f, Ui.FLAVOR_TEXT, mouseX, mouseY, true);
            drawLines(g, f.attributionLines(), off, 1f, Ui.DIM, mouseX, mouseY, true);
        } else if (placed instanceof GuidePageLayout.PlacedTable t) {
            drawTable(g, t, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedToc t) {
            drawToc(g, t, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedSubPages s) {
            drawSubPages(g, s, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedScene s) {
            drawScene(g, s, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedImage img) {
            drawImage(g, img, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedSpotlight s) {
            drawSpotlight(g, s, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedEntityView e) {
            drawEntityView(g, e, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedModelView mv) {
            drawModelView(g, mv, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedDrops dr) {
            drawDrops(g, dr, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedStamp st) {
            drawInlineStamp(g, st, off);
        } else if (placed instanceof GuidePageLayout.PlacedItemGrid grid) {
            drawItemGrid(g, grid, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedRow row) {
            for (GuidePageLayout.RowColumn column : row.columns()) {
                for (GuidePageLayout.Placed block : column.blocks()) {
                    drawBlock(g, block, off, mouseX, mouseY, glassSheet);
                }
            }
        } else if (placed instanceof GuidePageLayout.PlacedCard card) {
            drawCard(g, card, off, mouseX, mouseY, glassSheet);
        } else if (placed instanceof GuidePageLayout.PlacedRecipeEmbed row) {
            drawRecipeEmbed(g, row, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedPart row) {
            drawPart(g, row, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedQuestCard q) {
            drawQuestCard(g, q, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedActionButton b) {
            drawActionButton(g, b, off, mouseX, mouseY);
        } else {
            throw new IllegalStateException("unknown placed " + placed);
        }
    }

    /** Draws an atomic {@code :::card} block in {@code box} or {@code bar} style with clickable icon, title, tag and body. */
    private void drawCard(GuiGraphics g, GuidePageLayout.PlacedCard card, int off, int mouseX, int mouseY,
                          boolean glassSheet) {
        int cy = card.y() + off;
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        GuideDecorStyle.CardColors cc = GuideDecorStyle.cardColors(
                card.tone(), card.style(), light, glassSheet,
                Ui.PANEL, Ui.TEXT, Ui.HAIRLINE, Ui.DIVIDER,
                Ui.ACCENT, Ui.PAGE_HEADING, Ui.PAGE_CALLOUT_WARN, Ui.CALLOUT_WARN,
                Ui.OVERLAY_0, Ui.GLASS_PAGE_CALLOUT_WARN);
        boolean framed = PageDoc.isCardFramed(card.style());
        boolean leftStripe = PageDoc.hasCardLeftStripe(card.style(), card.tone());
        if (framed) {
            if ((cc.bg() >>> 24) > 0) {
                Ui.surface(g, card.x(), cy, card.w(), card.h(), Ui.R2, cc.bg());
            }
            if ((cc.border() >>> 24) > 0) {
                Ui.outline(g, card.x(), cy, card.w(), card.h(), Ui.R2, cc.border());
            }
            if (leftStripe) {
                g.fill(card.x() + 1, cy + 2, card.x() + 3, cy + card.h() - 2, cc.bar());
            }
        } else if (leftStripe) {
            g.fill(card.x(), cy + 1, card.x() + 2, cy + card.h() - 1, cc.bar());
        }
        if (card.iconRect() != null && !card.icon().isEmpty()) {
            GuidePageLayout.Rect ir = card.iconRect();
            int iy = ir.y() + off;
            FtbText.Token iconTok = FtbText.Token.item(card.icon(), 1);
            ItemStack stack = stackOf(iconTok);
            drawItem(g, stack, ir.x(), iy, ir.w());
            if (!stack.isEmpty()) {
                if (hit(mouseX, mouseY, ir.x(), iy, ir.w(), ir.h()) && inBody(iy, ir.h())) {
                    if (isTagToken(iconTok)) {
                        hoverTip = List.of(stack.getHoverName(), Component.literal(card.icon()));
                    } else {
                        hoverStack = stack;
                    }
                }
                bodyClick(ir.x(), iy, ir.w(), ir.h(), () -> {
                    ProgressFeedback.click();
                    showRecipes(stack);
                });
            }
        }
        if (!card.titleLines().isEmpty()) {
            drawLines(g, card.titleLines(), off, 1f, cc.headerText(), mouseX, mouseY, false, false);
        }
        if (card.tagRect() != null && !card.tag().isEmpty()) {
            GuidePageLayout.Rect tr = card.tagRect();
            int ty = tr.y() + off;
            int effBg = (cc.bg() >>> 24) > 0 ? GuideDecorStyle.compositeOver(cc.bg(), Ui.PANEL) : Ui.PANEL;
            int tagInk = GuideDecorStyle.cardTagColor(card.tone(), effBg, Ui.MUTED, Ui.PAGE_HEADING, Ui.CALLOUT_WARN);
            String drawn = Ui.trimStyled(font, card.tag(), Math.max(4, tr.w()), false, 1f);
            Ui.text(g, font, drawn, tr.x(), ty + Math.max(0, (tr.h() - lineHeight(1f)) / 2), tagInk);
        }
        if (card.headerRuleY() >= 0) {
            int padLeft = framed ? (leftStripe ? 10 : 8) : (leftStripe ? 8 : 2);
            int padRight = framed ? 8 : 2;
            int innerX = card.x() + padLeft;
            int innerRight = card.x() + card.w() - padRight;
            g.fill(innerX, card.headerRuleY() + off, innerRight, card.headerRuleY() + off + 1, cc.divider());
        }
        for (GuidePageLayout.Placed child : card.blocks()) {
            drawBlock(g, child, off, mouseX, mouseY, glassSheet);
        }
    }

    private static GuideDecorStyle.BadgeColors currentBadgeColors(String tone) {
        return GuideDecorStyle.badgeColors(tone, Ui.PANEL, Ui.PAGE_HEADER, Ui.HAIRLINE, Ui.TEXT,
                Ui.ACCENT, Ui.PAGE_HEADING, Ui.PAGE_CALLOUT_WARN, Ui.CALLOUT_WARN,
                Tiles.GREEN, Tiles.GREEN_TEXT);
    }

    /** A {@code {quest_card:...}} block: the other quest's own strip (state, tasks, rewards, claim) under a title
     *  row that opens that quest's page. The strip's own clicks (check, claim) stay live in the card. */
    private void drawQuestCard(GuiGraphics g, GuidePageLayout.PlacedQuestCard card, int off, int mouseX,
                               int mouseY) {
        ClientModel m = ClientProgress.model();
        if (m == null) {
            return;
        }
        String resolved = GuideLinks.resolveQuestTarget(card.target(), chapterId);
        if (resolved.equals(nodeKey)) {
            return;
        }
        ClientModel.Node target = m.nodesByKey.get(resolved);
        if (target == null) {
            return;
        }
        int y = card.y() + off;
        String shown = card.title() != null && !card.title().isBlank() ? translatedOrLiteral(card.title())
                : target.title == null ? target.id : target.title.getString();
        int titleH = lineHeight(1f);
        boolean over = hit(mouseX, mouseY, card.x(), y, card.w(), titleH) && inBody(y, titleH);
        Ui.text(g, font, shown, card.x(), y, over ? Ui.BRIGHT : Ui.PAGE_HEADING);
        bodyClick(card.x(), y, card.w(), titleH, () -> open(GuidePageScreen.this, resolved));
        int clipTop = page == null ? y : page.contentTop();
        int clipBottom = page == null ? y + card.h() : page.contentBottom();
        if (QuestBand.has(m, target, m.chapterOf.get(resolved))) {
            band.renderStrip(g, bandHost, m, target, card.x(), y + titleH + 4, card.w(), mouseX, mouseY,
                    clipTop, clipBottom);
        }
    }

    /** A {@code {button:...}} block: pressing it fires the named event; once its {@code when} holds it shows the
     *  done words in the quiet style and takes no press. */
    private void drawActionButton(GuiGraphics g, GuidePageLayout.PlacedActionButton b, int off, int mouseX,
                                  int mouseY) {
        int y = b.y() + off;
        String shown = translatedOrLiteral(b.shownLabel());
        boolean over = !b.done() && hit(mouseX, mouseY, b.x(), y, b.w(), b.h()) && inBody(y, b.h());
        Ui.surface(g, b.x(), y, b.w(), b.h(), Ui.R2, b.done() ? Ui.PANEL_TRANSLUCENT : Ui.ACCENT);
        Ui.outline(g, b.x(), y, b.w(), b.h(), Ui.R2, Ui.HAIRLINE);
        int buttonInk = TextContrast.contrast(0xFF141518, Ui.ACCENT) >= TextContrast.contrast(0xFFFFFFFF, Ui.ACCENT)
                ? 0xFF141518 : 0xFFFFFFFF;
        Ui.textCenter(g, font, shown, b.x() + b.w() / 2, y + (b.h() - 8) / 2,
                b.done() ? Ui.DIM : buttonInk);
        if (!b.done()) {
            bodyClick(b.x(), y, b.w(), b.h(), () -> {
                ResourceLocation id = ResourceLocation.tryParse(b.eventId());
                if (id != null) {
                    GuideClientApi.sendEvent(id);
                }
                ProgressFeedback.click();
                invalidateLayouts();
            });
        }
    }

    /** The node's flavour under the body: the short rule, the italic lines and the signature at the right. */
    private void drawFlavorSection(GuiGraphics g, GuidePageLayout.FlavorSection fs, int off) {
        int ruleColor = (Ui.ACCENT & 0x00FFFFFF) | 0x55000000;
        g.fill(fs.ruleX(), fs.ruleY() + off, fs.ruleX() + fs.ruleW(), fs.ruleY() + off + 1, ruleColor);
        int advance = lineHeight(1f) + 4;
        for (int i = 0; i < fs.lines().size(); i++) {
            var line = Ui.italic(fs.lines().get(i));
            int y = fs.textY() + off + i * advance;
            if (fs.centered()) {
                Ui.textCenter(g, font, line, fs.textX() + fs.textW() / 2, y, Ui.FLAVOR_TEXT);
            } else {
                Ui.text(g, font, line, fs.textX(), y, Ui.FLAVOR_TEXT);
            }
        }
        for (int i = 0; i < fs.attributionLines().size(); i++) {
            int y = fs.attrY() + off + i * advance;
            Ui.textRight(g, font, Ui.italic(fs.attributionLines().get(i)), fs.textX() + fs.textW(), y, Ui.DIM);
        }
    }

    private void drawLines(GuiGraphics g, List<GuidePageLayout.Line> lines, int off, float scale, int baseColor,
                           int mouseX, int mouseY) {
        drawLines(g, lines, off, scale, baseColor, mouseX, mouseY, false, true);
    }

    private void drawLines(GuiGraphics g, List<GuidePageLayout.Line> lines, int off, float scale, int baseColor,
                           int mouseX, int mouseY, boolean italic) {
        drawLines(g, lines, off, scale, baseColor, mouseX, mouseY, italic, !italic);
    }

    private void drawLines(GuiGraphics g, List<GuidePageLayout.Line> lines, int off, float scale, int baseColor,
                           int mouseX, int mouseY, boolean italic, boolean boldTint) {
        for (GuidePageLayout.Line line : lines) {
            for (GuidePageLayout.Piece piece : line.pieces()) {
                int px = piece.x();
                int py = piece.y() + off;
                int pw = piece.w();
                int ph = piece.h();
                boolean over = hit(mouseX, mouseY, px, py, pw, ph) && inBody(py, ph);
                FtbText.Token token = piece.token();
                if (piece.icon()) {
                    ItemStack stack = token.kind() == FtbText.Token.Kind.RECIPE
                            ? recipeStack(token.target()) : stackOf(token);
                    drawItem(g, stack, px, py, 12);
                    if (!stack.isEmpty()) {
                        if (over) {
                            if (isTagToken(token)) {
                                hoverTip = List.of(stack.getHoverName(), Component.literal(token.target()));
                            } else {
                                hoverStack = stack;
                            }
                        }
                        bodyClick(px, py, 12, 12, () -> {
                            ProgressFeedback.click();
                            showRecipes(stack);
                        });
                    }
                    continue;
                }
                FtbText.Token.Kind kind = token.kind();
                if (kind == FtbText.Token.Kind.KEYBIND) {
                    Ui.surface(g, px, py, pw, ph, Ui.R2, Ui.PAGE_HEADER);
                    Ui.outline(g, px, py, pw, ph, Ui.R2, Ui.HAIRLINE);
                    Ui.textScaled(g, font, piece.text(), px + 4, py, scale, Ui.TEXT);
                    continue;
                }
                if (kind == FtbText.Token.Kind.BADGE) {
                    GuideDecorStyle.BadgeColors bc = currentBadgeColors(token.badgeTone());
                    Ui.surface(g, px, py, pw, ph, Ui.R2, bc.bg());
                    Ui.outline(g, px, py, pw, ph, Ui.R2, bc.border());
                    String drawn = Ui.trimStyled(font, piece.text(), Math.max(4, pw - 8), bc.bold(), scale);
                    Ui.textScaled(g, font, drawn, px + 4, py, scale, bc.text());
                    continue;
                }
                if (kind == FtbText.Token.Kind.ITEM && token.hasItemBadge()) {
                    GuideDecorStyle.BadgeColors bc = currentBadgeColors(token.itemBadgeTone());
                    Ui.surface(g, px, py, pw, ph, Ui.R2, bc.bg());
                    Ui.outline(g, px, py, pw, ph, Ui.R2, over ? Ui.ACCENT : bc.border());
                    ItemStack stack = stackOf(token);
                    drawItem(g, stack, px + 3, py + Math.max(0, (ph - 12) / 2), 12);
                    int lh = lineHeight(scale);
                    String drawn = Ui.trimStyled(font, piece.text(), Math.max(4, pw - 21), bc.bold(), scale);
                    Ui.textScaled(g, font, drawn, px + 17, py + Math.max(0, (ph - lh) / 2), scale, bc.text());
                    if (!stack.isEmpty()) {
                        if (over) {
                            if (isTagToken(token)) {
                                hoverTip = List.of(stack.getHoverName(), Component.literal(token.target()));
                            } else {
                                hoverStack = stack;
                            }
                        }
                        bodyClick(px, py, Math.max(1, pw), Math.max(1, ph), () -> {
                            ProgressFeedback.click();
                            showRecipes(stack);
                        });
                    }
                    continue;
                }
                int textX = px;
                int textW = pw;
                if (kind == FtbText.Token.Kind.TOOLTIP && piece.tipIcon()) {
                    int iconSize = GuidePageLayout.tipIconSize(scale);
                    ResourceLocation tex = ResourceLocation.tryParse(token.tooltipIcon());
                    if (tex != null) {
                        int[] dims = Tiles.textureSize(tex);
                        if (dims[0] > 0 && dims[1] > 0) {
                            g.blit(tex, px, py + (ph - iconSize) / 2, iconSize, iconSize, 0, 0, dims[0], dims[1], dims[0], dims[1]);
                        }
                    }
                    textX = px + iconSize + GuidePageLayout.TIP_ICON_GAP;
                    textW = Math.max(0, pw - iconSize - GuidePageLayout.TIP_ICON_GAP);
                }
                boolean link = kind == FtbText.Token.Kind.QUEST || kind == FtbText.Token.Kind.RECIPE
                        || kind == FtbText.Token.Kind.OPEN_URL;
                int color = baseColor;
                if (link || kind == FtbText.Token.Kind.COMMAND) {
                    color = Ui.ACCENT;
                } else if ((kind == FtbText.Token.Kind.ITEM || kind == FtbText.Token.Kind.ENTITY
                        || kind == FtbText.Token.Kind.ITEM_NAME) && over) {
                    color = Ui.ACCENT;
                }
                if (kind == FtbText.Token.Kind.MARK) {
                    GuideDecorStyle.MarkColors mc = GuideDecorStyle.markColors(token.markTone(),
                            Ui.PANEL, Ui.ACCENT, Ui.CALLOUT_WARN, color);
                    int bandH = Math.max(3, Math.round(ph * 0.45f));
                    int bandY = py + ph - bandH;
                    g.fill(px, bandY, px + pw, bandY + bandH, mc.band());
                    color = mc.text();
                }
                if (italic) {
                    Ui.textScaled(g, font, Ui.italic(piece.text()), textX, py, scale, color);
                } else if (boldTint && !link && (Ui.PAGE_BOLD >>> 24) > 0
                        && (piece.text().indexOf("§l") >= 0 || piece.text().indexOf("§L") >= 0)) {
                    Ui.textScaled(g, font, Ui.emphasizeBold(piece.text(), Ui.PAGE_BOLD), textX, py, scale, color);
                } else {
                    Ui.textScaled(g, font, piece.text(), textX, py, scale, color);
                }
                if (kind == FtbText.Token.Kind.UNDERLINE) {
                    g.fill(px, py + ph - 1, px + pw, py + ph, GuideDecorStyle.underlineColor(Ui.PAGE_HEADING));
                }
                if (kind == FtbText.Token.Kind.TOOLTIP) {
                    g.fill(textX, py + ph - 1, textX + textW, py + ph, Ui.DIM);
                    if (over) {
                        hoverTip = List.of(Component.literal(FtbText.legacyColors(token.target())));
                    }
                }
                if (link) {
                    int lineColor = over ? Ui.ACCENT : Tiles.withAlpha(Ui.ACCENT, 0.42f);
                    g.fill(px, py + ph, px + pw, py + ph + 1, lineColor);
                    if (over && kind == FtbText.Token.Kind.RECIPE) {
                        ItemStack stack = recipeStack(token.target());
                        if (!stack.isEmpty()) {
                            hoverStack = stack;
                        }
                    } else if (over && kind == FtbText.Token.Kind.QUEST) {
                        List<Component> tip = linkTooltip(token);
                        if (tip != null) {
                            hoverTip = tip;
                        }
                    }
                    FtbText.Token linkToken = token;
                    bodyClick(px, py, Math.max(1, pw), Math.max(1, ph), () -> {
                        if (linkToken.kind() == FtbText.Token.Kind.QUEST) {
                            // the page's own open plays the click
                            activate(linkToken);
                        } else {
                            ProgressFeedback.click();
                            activate(linkToken);
                        }
                    });
                } else if (kind == FtbText.Token.Kind.COMMAND) {
                    if (over) {
                        g.fill(px, py + ph, px + pw, py + ph + 1, Ui.ACCENT);
                    }
                    String command = token.target();
                    bodyClick(px, py, Math.max(1, pw), Math.max(1, ph), () -> confirmCommand(command));
                } else if (kind == FtbText.Token.Kind.ITEM || kind == FtbText.Token.Kind.ENTITY
                        || kind == FtbText.Token.Kind.ITEM_NAME) {
                    ItemStack stack = stackOf(token);
                    if (!stack.isEmpty()) {
                        if (over) {
                            if (isTagToken(token)) {
                                hoverTip = List.of(stack.getHoverName(), Component.literal(token.target()));
                            } else {
                                hoverStack = stack;
                            }
                        }
                        bodyClick(px, py, Math.max(1, pw), Math.max(1, ph), () -> {
                            ProgressFeedback.click();
                            showRecipes(stack);
                        });
                    }
                }
            }
        }
    }

    private void drawTable(GuiGraphics g, GuidePageLayout.PlacedTable table, int off, int mouseX, int mouseY) {
        if (table.rows().isEmpty()) {
            return;
        }
        int bottom = table.y() + off + table.h();
        int headerRule = Tiles.withAlpha(Ui.HAIRLINE, 0.90f);
        int rowRule = Tiles.withAlpha(Ui.HAIRLINE, 0.32f);
        int zebraTint = (Ui.HAIRLINE & 0x00FFFFFF) | 0x0A000000;
        int dataRow = 0;
        for (GuidePageLayout.TableRow row : table.rows()) {
            int ry = row.y() + off;
            if (row.header()) {
                if ((Ui.PAGE_HEADER >>> 24) > 0) {
                    g.fill(table.x(), ry, table.x() + table.w(), ry + row.h(), Ui.PAGE_HEADER);
                }
            } else {
                if ((dataRow & 1) == 1) {
                    g.fill(table.x(), ry, table.x() + table.w(), ry + row.h(), zebraTint);
                }
                dataRow++;
            }
        }
        for (GuidePageLayout.TableRow row : table.rows()) {
            int color = row.header() ? Ui.PAGE_HEADING : Ui.TEXT;
            for (GuidePageLayout.TableCell cell : row.cells()) {
                drawLines(g, cell.lines(), off, 1f, color, mouseX, mouseY);
            }
        }
        // Lightweight book typography: solid header underline + subtle horizontal row rules, zero vertical gridlines.
        for (int i = 0; i < table.rows().size(); i++) {
            GuidePageLayout.TableRow row = table.rows().get(i);
            int ry = row.y() + off;
            if (row.header()) {
                g.fill(table.x(), ry + row.h(), table.x() + table.w(), ry + row.h() + 1, headerRule);
            } else if (i > 1) {
                g.fill(table.x(), ry - 1, table.x() + table.w(), ry, rowRule);
            }
        }
        g.fill(table.x(), bottom, table.x() + table.w(), bottom + 1, rowRule);
    }

    private void drawToc(GuiGraphics g, GuidePageLayout.PlacedToc toc, int off, int mouseX, int mouseY) {
        for (GuidePageLayout.TocRow row : toc.rows()) {
            drawLines(g, row.lines(), off, 1f, Ui.TEXT, mouseX, mouseY);
            int ordinal = row.headingOrdinal();
            bodyClick(toc.x(), row.y() + off, toc.w(), row.h(), () -> jumpToHeading(ordinal));
        }
    }

    /** Jumps to the {@code #section} anchor the opening link carried, once; later layouts leave the place alone. */
    private void applyPendingSection() {
        if (pendingSection == null) {
            return;
        }
        String section = pendingSection;
        pendingSection = null;
        int index = PageDoc.matchHeadingIndex(GuidePageLayout.expandConditionals(blocks, measurer), section);
        if (index >= 0) {
            jumpToHeading(index);
        }
    }

    private void jumpToHeading(int ordinal) {
        if (spreadMode) {
            int index = SpreadPageLayout.spreadIndexOfHeading(spreadDoc, ordinal);
            if (index >= 0) {
                spreadIndex = index;
            }
            return;
        }
        if (page == null) {
            return;
        }
        GuidePageLayout.PlacedHeading heading = headingAt(page.blocks(), ordinal, new int[] {-1});
        if (heading != null) {
            int target = heading.y() - page.contentTop();
            smoothScroll.jumpTo(Math.max(0, Math.min(page.maxScroll(), target)));
            scroll = (int) Math.round(smoothScroll.position());
        }
    }

    /** The {@code ordinal}-th listed heading in these blocks (rows searched in their columns, page order). */
    private static GuidePageLayout.PlacedHeading headingAt(List<GuidePageLayout.Placed> blocks, int ordinal,
                                                           int[] seen) {
        for (GuidePageLayout.Placed placed : blocks) {
            if (placed instanceof GuidePageLayout.PlacedHeading heading
                    && GuidePageLayout.headingHasWords(heading)) {
                seen[0]++;
                if (seen[0] == ordinal) {
                    return heading;
                }
            } else if (placed instanceof GuidePageLayout.PlacedRow row) {
                for (GuidePageLayout.RowColumn column : row.columns()) {
                    GuidePageLayout.PlacedHeading found = headingAt(column.blocks(), ordinal, seen);
                    if (found != null) {
                        return found;
                    }
                }
            } else if (placed instanceof GuidePageLayout.PlacedCard card) {
                GuidePageLayout.PlacedHeading found = headingAt(card.blocks(), ordinal, seen);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void drawSubPages(GuiGraphics g, GuidePageLayout.PlacedSubPages sub, int off, int mouseX, int mouseY) {
        ClientModel model = ClientProgress.model();
        for (GuidePageLayout.SubRow row : sub.rows()) {
            int ry = row.y() + off;
            ClientModel.Node target = model == null ? null : model.nodesByKey.get(row.key());
            ItemStack icon = target == null ? ItemStack.EMPTY : target.icon;
            if (icon != null && !icon.isEmpty()) {
                int iconY = ry + Math.max(0, (row.h() - 12) / 2);
                drawItem(g, icon, sub.x() + 2, iconY, 12);
                if (hit(mouseX, mouseY, sub.x() + 2, ry, 12, row.h()) && inBody(ry, row.h())) {
                    hoverStack = icon;
                }
            }
            String title = ellipsizeTitle(row.title(), Math.max(0, sub.w() - 18));
            int textY = ry + Math.max(0, (row.h() - 9) / 2);
            Ui.text(g, font, title, sub.x() + 18, textY, Ui.TEXT);
            String key = row.key();
            bodyClick(sub.x(), ry, sub.w(), row.h(), () -> {
                ProgressFeedback.click();
                open(this, key);
            });
        }
    }

    /** The namespace a chapter or node key carries, or null when it wrote none. */
    private static String namespaceOf(String key) {
        if (key == null) {
            return null;
        }
        int colon = key.indexOf(':');
        return colon > 0 ? key.substring(0, colon) : null;
    }

    /** Whether a completed chapter id names a chapter of this model (or the prefix of one of its nodes). */
    private static boolean chapterExists(ClientModel m, String chapterId) {
        for (ClientModel.Chapter chapter : m.chapters) {
            if (chapterId.equals(chapter.id)) {
                return true;
            }
        }
        String prefix = chapterId + "/";
        for (String key : m.nodesByKey.keySet()) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** A copy of {@code lines} with every text piece bolded and shifted right by {@code dx}, for spread heads. */
    private static List<GuidePageLayout.Line> boldShifted(List<GuidePageLayout.Line> lines, int dx) {
        List<GuidePageLayout.Line> out = new ArrayList<>(lines.size());
        for (GuidePageLayout.Line line : lines) {
            List<GuidePageLayout.Piece> pieces = new ArrayList<>(line.pieces().size());
            for (GuidePageLayout.Piece piece : line.pieces()) {
                String text = piece.text();
                FtbText.Token.Kind tk = piece.token() == null ? null : piece.token().kind();
                boolean chipPiece = tk == FtbText.Token.Kind.KEYBIND || tk == FtbText.Token.Kind.BADGE
                        || (tk == FtbText.Token.Kind.ITEM && piece.token().hasItemBadge());
                if (!piece.icon() && !chipPiece && !text.isEmpty() && !text.startsWith("§l")) {
                    text = "§l" + text;
                }
                pieces.add(new GuidePageLayout.Piece(piece.token(), text, piece.x() + dx, piece.y(),
                        piece.w(), piece.h(), piece.icon(), piece.tipIcon()));
            }
            out.add(new GuidePageLayout.Line(line.y(), line.h(), List.copyOf(pieces)));
        }
        return out;
    }

    private String ellipsizeTitle(String title, int maxWidth) {
        if (title == null || font.width(title) <= maxWidth) {
            return title == null ? "" : title;
        }
        String dots = "…";
        int dotsW = font.width(dots);
        if (dotsW > maxWidth) {
            return "";
        }
        return font.plainSubstrByWidth(title, maxWidth - dotsW) + dots;
    }

    private void confirmCommand(String command) {
        String cmd = command == null ? "" : command.strip();
        if (cmd.startsWith("/")) {
            cmd = cmd.substring(1);
        }
        if (cmd.isEmpty()) {
            return;
        }
        String shown = "/" + cmd;
        String run = cmd;
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new ConfirmScreen(ok -> {
            if (ok && mc.player != null) {
                mc.player.connection.sendCommand(run);
            }
            mc.setScreen(this);
        }, Component.translatable("screen.kuronami_guide.command.title"),
                Component.literal(shown),
                Component.translatable("screen.kuronami_guide.command.run"),
                Component.translatable("screen.kuronami_guide.command.cancel")));
    }

    /**
     * One picture of an image block: the framed picture itself, the album row under it (the counter between its
     * prev/next buttons) when several paths were written, and the caption under that. A zoomable picture opens
     * the lightbox over this page.
     */
    private void drawImage(GuiGraphics g, GuidePageLayout.PlacedImage img, int off, int mouseX, int mouseY) {
        int count = img.targets().size();
        if (count == 0 || img.imageW() <= 0 || img.imageH() <= 0) {
            return;
        }
        int occurrence = imageOccurrences.getOrDefault(img.targets(), 0);
        imageOccurrences.put(img.targets(), occurrence + 1);
        ImageKey key = new ImageKey(List.copyOf(img.targets()), occurrence);
        imageKeys.put(img, key);
        int index = Math.max(0, Math.min(count - 1, imageIndices.getOrDefault(key, 0)));
        ResourceLocation tex = ResourceLocation.tryParse(img.targets().get(index));
        if (tex == null) {
            return;
        }
        int iy = img.imageY() + off;
        if (img.border()) {
            Ui.outline(g, img.imageX() - 1, iy - 1, img.imageW() + 2, img.imageH() + 2, Ui.R2, Ui.HAIRLINE);
        }
        // the shown picture keeps its own proportions, fitted and centred inside the block's frame: an album's
        // later pictures may be sized differently from the first, and must never stretch to the frame.
        int[] size = Tiles.textureSize(tex);
        int dx = img.imageX();
        int dy = iy;
        int dw = img.imageW();
        int dh = img.imageH();
        if (size[0] > 0 && size[1] > 0) {
            float fit = Math.min(img.imageW() / (float) size[0], img.imageH() / (float) size[1]);
            dw = Math.max(1, Math.round(size[0] * fit));
            dh = Math.max(1, Math.round(size[1] * fit));
            dx = img.imageX() + Math.max(0, (img.imageW() - dw) / 2);
            dy = iy + Math.max(0, (img.imageH() - dh) / 2);
            { g.pose().pushPose(); g.pose().translate(dx, dy, 0); g.pose().scale((float) (dw) / (float) (size[0]), (float) (dh) / (float) (size[1]), 1.0F); g.blit(tex, 0, 0, 0, 0, size[0], size[1], size[0], size[1]); g.pose().popPose(); };
        } else {
            { g.pose().pushPose(); g.pose().translate(dx, dy, 0); g.pose().scale((float) (dw) / (float) (dw), (float) (dh) / (float) (dh), 1.0F); g.blit(tex, 0, 0, 0, 0, dw, dh, dw, dh); g.pose().popPose(); };
        }
        if (img.zoomable()) {
            int at = index;
            bodyClick(dx, dy, dw, dh, () -> openLightbox(img.targets(), at));
        }
        GuidePageLayout.Rect prev = img.prevButton();
        GuidePageLayout.Rect next = img.nextButton();
        if (prev != null && next != null && count > 1) {
            drawAlbumButton(g, prev, off, "<");
            drawAlbumButton(g, next, off, ">");
            String counter = (index + 1) + "/" + count;
            int counterX = prev.x() + prev.w() + 4;
            int counterW = Ui.textWidth(font, counter);
            Ui.textCenter(g, font, counter, counterX + counterW / 2, prev.y() + off + 3, Ui.DIM);
            bodyClick(prev.x(), prev.y() + off, prev.w(), prev.h(), () -> cycleImage(img, -1));
            bodyClick(next.x(), next.y() + off, next.w(), next.h(), () -> cycleImage(img, 1));
        }
        if (!img.captionLines().isEmpty()) {
            drawLines(g, img.captionLines(), off, 1f, Ui.DIM, mouseX, mouseY);
        }
    }

    /** One album step button: the little surface and its chevron glyph. */
    private void drawAlbumButton(GuiGraphics g, GuidePageLayout.Rect button, int off, String glyph) {
        int y = button.y() + off;
        Ui.surface(g, button.x(), y, button.w(), button.h(), Ui.R2, Ui.PAGE_HEADER);
        Ui.outline(g, button.x(), y, button.w(), button.h(), Ui.R2, Ui.HAIRLINE);
        Ui.textCenter(g, font, glyph, button.x() + button.w() / 2, y + 3, Ui.TEXT);
    }

    /** Turns an album's shown picture by {@code step}, wrapping at both ends. */
    private void cycleImage(GuidePageLayout.PlacedImage img, int step) {
        int count = img.targets().size();
        if (count <= 0) {
            return;
        }
        ImageKey key = imageKeys.get(img);
        if (key == null) {
            key = new ImageKey(List.copyOf(img.targets()), 0);
        }
        int current = imageIndices.getOrDefault(key, 0);
        imageIndices.put(key, Math.floorMod(current + step, count));
    }

    /** Opens the enlarged picture over this page at {@code index} of {@code targets}. */
    private void openLightbox(List<String> targets, int index) {
        if (targets == null || targets.isEmpty()) {
            return;
        }
        lightboxTargets = List.copyOf(targets);
        lightboxIndex = Math.max(0, Math.min(targets.size() - 1, index));
    }

    /** Closes only the enlarged picture; the page behind it stays exactly as it was. */
    private void closeLightbox() {
        lightboxTargets = null;
        lightboxPrev = null;
        lightboxNext = null;
    }

    /** Steps the enlarged picture, wrapping at both ends. */
    private void cycleLightbox(int step) {
        if (lightboxTargets == null || lightboxTargets.isEmpty()) {
            return;
        }
        lightboxIndex = Math.floorMod(lightboxIndex + step, lightboxTargets.size());
    }

    /**
     * The lightbox over the page: a dim over everything, the shown picture at its largest fit inside the screen
     * (its own proportions kept), and its step buttons when the block wrote several pictures. Drawn in screen
     * coordinates after the page itself, in both the column and the spread book.
     */
    private void drawLightbox(GuiGraphics g, int mouseX, int mouseY) {
        lightboxPrev = null;
        lightboxNext = null;
        if (lightboxTargets == null || lightboxTargets.isEmpty()) {
            return;
        }
        int dim = (Ui.PANEL & 0x00FFFFFF) | 0xC0000000;
        g.fill(0, 0, width, height, dim);
        if (lightboxIndex < 0 || lightboxIndex >= lightboxTargets.size()) {
            lightboxIndex = 0;
        }
        String target = lightboxTargets.get(lightboxIndex);
        ResourceLocation tex = ResourceLocation.tryParse(target);
        int[] size = tex == null ? new int[]{0, 0} : Tiles.textureSize(tex);
        int maxW = Math.max(1, (int) Math.round(width * 0.82));
        int maxH = Math.max(1, (int) Math.round(height * 0.82));
        int texW = Math.max(1, size[0]);
        int texH = Math.max(1, size[1]);
        float fit = Math.min(maxW / (float) texW, maxH / (float) texH);
        int dw = Math.max(1, Math.round(texW * fit));
        int dh = Math.max(1, Math.round(texH * fit));
        int x = (width - dw) / 2;
        int y = (height - dh) / 2;
        if (tex != null && size[0] > 0 && size[1] > 0) {
            { g.pose().pushPose(); g.pose().translate(x, y, 0); g.pose().scale((float) (dw) / (float) (texW), (float) (dh) / (float) (texH), 1.0F); g.blit(tex, 0, 0, 0, 0, texW, texH, texW, texH); g.pose().popPose(); };
        }
        if (lightboxTargets.size() > 1) {
            int btn = 28;
            int cy = y + dh / 2;
            int prevX = Math.max(4, x - btn - 8);
            int nextX = Math.min(width - btn - 4, x + dw + 8);
            lightboxPrev = new GuidePageLayout.Rect(prevX, cy - btn / 2, btn, btn);
            lightboxNext = new GuidePageLayout.Rect(nextX, cy - btn / 2, btn, btn);
            drawLightboxButton(g, lightboxPrev, "<", mouseX, mouseY);
            drawLightboxButton(g, lightboxNext, ">", mouseX, mouseY);
            String counter = (lightboxIndex + 1) + "/" + lightboxTargets.size();
            Ui.textCenter(g, font, counter, width / 2, y + dh + 6, Ui.TEXT);
        }
    }

    /** One lightbox step button, lit while the pointer is over it. */
    private void drawLightboxButton(GuiGraphics g, GuidePageLayout.Rect button, String glyph, int mouseX, int mouseY) {
        boolean over = button.contains(mouseX, mouseY);
        Ui.surface(g, button.x(), button.y(), button.w(), button.h(), Ui.R2,
                over ? Ui.PANEL : Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, button.x(), button.y(), button.w(), button.h(), Ui.R2, Ui.HAIRLINE);
        Ui.textCenter(g, font, glyph, button.x() + button.w() / 2, button.y() + 10, Ui.TEXT);
    }

    /**
     * A spotlight: the centred title, the framed enlarged item (several items, or a {@code #tag}, turn over once
     * a second like the inline ones), and the caption under it. The item opens its recipes when the token links.
     */
    private void drawSpotlight(GuiGraphics g, GuidePageLayout.PlacedSpotlight spot, int off, int mouseX, int mouseY) {
        String shown = null;
        ItemStack stack = ItemStack.EMPTY;
        if (!spot.items().isEmpty()) {
            int count = spot.items().size();
            int index = count == 1 ? 0 : (int) ((System.currentTimeMillis() / 1000) % count);
            shown = spot.items().get(index);
            stack = shown.startsWith("#") ? resolveTag(shown) : itemStack(shown);
        }
        if (spot.titleRotates()) {
            // no title was written and the picture turns: the words name the picture showing now, never a stale one
            String name = stack.isEmpty() || shown == null ? "" : stack.getHoverName().getString();
            int titleY = spot.titleLines().isEmpty() ? spot.y() + off : spot.titleLines().get(0).y() + off;
            String text = ellipsizeTitle(name, Math.max(0, spot.w() - name.length()));
            if (!text.isEmpty()) {
                Ui.textCenter(g, font, "§l" + text, spot.x() + spot.w() / 2, titleY, Ui.PAGE_HEADING);
            }
        } else if (!spot.titleLines().isEmpty()) {
            drawLines(g, boldShifted(spot.titleLines(), 0), off, 1f, Ui.PAGE_HEADING, mouseX, mouseY, false, false);
        }
        int by = spot.boxY() + off;
        Ui.surface(g, spot.boxX(), by, spot.boxW(), spot.boxH(), Ui.R2, Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, spot.boxX(), by, spot.boxW(), spot.boxH(), Ui.R2, Ui.HAIRLINE);
        if (!stack.isEmpty()) {
            int itemSize = Math.max(16, spot.boxW() - 4);
            int ix = spot.boxX() + Math.max(0, (spot.boxW() - itemSize) / 2);
            int iy = by + Math.max(0, (spot.boxH() - itemSize) / 2);
            drawItem(g, stack, ix, iy, itemSize);
            if (hit(mouseX, mouseY, ix, iy, itemSize, itemSize) && inBody(iy, itemSize)) {
                if (shown.startsWith("#")) {
                    hoverTip = List.of(stack.getHoverName(), Component.literal(shown));
                } else {
                    hoverStack = stack;
                }
            }
            if (spot.linkRecipe()) {
                ItemStack at = stack;
                bodyClick(ix, iy, itemSize, itemSize, () -> {
                    ProgressFeedback.click();
                    showRecipes(at);
                });
            }
        }
        if (!spot.captionLines().isEmpty()) {
            drawLines(g, spot.captionLines(), off, 1f, Ui.DIM, mouseX, mouseY);
        }
    }

    /**
     * An entity view: the framed box with the turning 3D entity inside (its spawn egg when the entity cannot be
     * made), and the name label under it — the written name, or the entity's own. The frame takes the drags that
     * turn it by hand.
     */
    private void drawEntityView(GuiGraphics g, GuidePageLayout.PlacedEntityView view, int off, int mouseX, int mouseY) {
        int by = view.boxY() + off;
        Ui.surface(g, view.boxX(), by, view.boxW(), view.boxH(), Ui.R2, Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, view.boxX(), by, view.boxW(), view.boxH(), Ui.R2, Ui.HAIRLINE);
        Entity entity = GuideEntityPreview.entityFor(view.entityId(), view.nbt());
        boolean drawn = false;
        if (entity != null) {
            int[] scissor = null;
            if (spreadMode && (spreadScale != 1f || uiScaleRatio != 1f)) {
                scissor = SpreadPageLayout.scaledScissor(uiWidth, uiHeight, spreadScale, view.boxX(), by,
                        view.boxX() + view.boxW(), by + view.boxH());
                scissor = GuideUiScale.toMcScissor(scissor[0], scissor[1], scissor[2], scissor[3], uiScaleRatio);
            } else if (!spreadMode && uiScaleRatio != 1f) {
                int y0 = page != null ? Math.max(by, page.contentTop()) : by;
                int y1 = page != null ? Math.min(by + view.boxH(), page.contentBottom()) : by + view.boxH();
                scissor = GuideUiScale.toMcScissor(view.boxX(), y0, view.boxX() + view.boxW(), Math.max(y0, y1), uiScaleRatio);
            }
            drawn = GuideEntityPreview.render(g, entity,
                    GuideEntityPreview.cacheKey(view.entityId(), view.nbt()), view.boxX(), by, view.boxW(),
                    view.boxH(), view.scale(), entityRotation(view), view.offset(), scissor,
                    view.style(), view.tint(), previewContext(view.style()));
        }
        if (!drawn) {
            ItemStack egg = entityIcon(view.entityId());
            if (!egg.isEmpty()) {
                int ex = view.boxX() + Math.max(0, (view.boxW() - 32) / 2);
                int ey = by + Math.max(0, (view.boxH() - 32) / 2);
                drawItem(g, egg, ex, ey, 32);
                if (ClientModel.isMissingStack(egg) && hit(mouseX, mouseY, ex, ey, 32, 32) && inBody(ey, 32)) {
                    hoverStack = egg;
                }
            }
        }
        if (!view.nameLines().isEmpty()) {
            drawLines(g, view.nameLines(), off, 1f, Ui.DIM, mouseX, mouseY);
        } else if (entity != null) {
            Component display = entity.getDisplayName();
            String caption = GuideDecorStyle.defaultEntityCaption(view.style(),
                    display == null ? null : display.getString());
            if (!caption.isEmpty()) {
                Ui.textCenter(g, font, caption, view.boxX() + view.boxW() / 2,
                        by + view.boxH() + 3, Ui.DIM);
            }
        }
        if (page != null) {
            int top = Math.max(by, page.contentTop());
            int bottom = Math.min(by + view.boxH(), page.contentBottom());
            if (bottom > top) {
                entityHits.add(new EntityHit(view, new GuidePageLayout.Rect(view.boxX(), top, view.boxW(),
                        bottom - top)));
            }
        }
    }

    /** An inline {@code {stamp:<tex>}} image placed in the page flow. */
    private void drawInlineStamp(GuiGraphics g, GuidePageLayout.PlacedStamp stamp, int off) {
        ResourceLocation tex = com.kuronami.guide.platform.ResourceIds.tryParse(stamp.texture());
        if (tex != null) {
            Tiles.textureIcon(g, tex, stamp.drawX(), stamp.drawY() + off, stamp.size());
        }
    }

    private com.kuronami.guide.api.client.EntityPreviewContext previewContext(String style) {
        ClientModel m = ClientProgress.model();
        ClientModel.Node n = m == null || nodeKey == null ? null : m.nodesByKey.get(nodeKey);
        ClientModel.Chapter ch = m == null || nodeKey == null ? null : m.chapterOf.get(nodeKey);
        boolean unlocked = nodeKey == null || ClientProgress.isGuideReached(nodeKey)
                || !ClientProgress.isUnknownActive(n);
        return new com.kuronami.guide.api.client.EntityPreviewContext(
                bookId, ch == null ? null : ch.id, nodeKey, style, unlocked);
    }

    private void drawModelView(GuiGraphics g, GuidePageLayout.PlacedModelView view, int off, int mouseX, int mouseY) {
        int by = view.boxY() + off;
        Ui.surface(g, view.boxX(), by, view.boxW(), view.boxH(), Ui.R2, Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, view.boxX(), by, view.boxW(), view.boxH(), Ui.R2, Ui.HAIRLINE);
        int[] scissor = null;
        if (spreadMode && (spreadScale != 1f || uiScaleRatio != 1f)) {
            scissor = SpreadPageLayout.scaledScissor(uiWidth, uiHeight, spreadScale, view.boxX(), by,
                    view.boxX() + view.boxW(), by + view.boxH());
            scissor = GuideUiScale.toMcScissor(scissor[0], scissor[1], scissor[2], scissor[3], uiScaleRatio);
        } else if (!spreadMode && uiScaleRatio != 1f) {
            int y0 = page != null ? Math.max(by, page.contentTop()) : by;
            int y1 = page != null ? Math.min(by + view.boxH(), page.contentBottom()) : by + view.boxH();
            scissor = GuideUiScale.toMcScissor(view.boxX(), y0, view.boxX() + view.boxW(), Math.max(y0, y1), uiScaleRatio);
        }
        PageDoc.ModelView s = view.spec();
        PageTargets.ModelSpec mSpec = new PageTargets.ModelSpec(s.target(), s.mode(), s.autoScale(),
                s.scale(), s.rotate(), s.yaw(), s.pitch(), s.style(), s.tint(),
                s.head(), s.chest(), s.legs(), s.feet(), s.mainhand(), s.offhand(),
                s.blockState(), s.nbt());
        GuideModelStage.render(g, mSpec, view.boxX(), by, view.boxW(), view.boxH(),
                modelRotation(view), s.pitch(), scissor, previewContext(s.style()));
        if (!view.nameLines().isEmpty()) {
            drawLines(g, view.nameLines(), off, 1f, Ui.DIM, mouseX, mouseY);
        }
        if (spreadMode) {
            modelHits.add(new ModelHit(view, new GuidePageLayout.Rect(view.boxX(), by, view.boxW(), view.boxH())));
        } else if (page != null) {
            int top = Math.max(by, page.contentTop());
            int bottom = Math.min(by + view.boxH(), page.contentBottom());
            if (bottom > top) {
                modelHits.add(new ModelHit(view, new GuidePageLayout.Rect(view.boxX(), top, view.boxW(), bottom - top)));
            }
        }
    }

    private float modelRotation(GuidePageLayout.PlacedModelView view) {
        GuidePageLayout.EntitySpin spin = modelSpins.get(view);
        if (spin != null) {
            return spin.yawAt(System.currentTimeMillis(), view.spec().rotate());
        }
        return ModelStageMath.spinYaw(view.spec().yaw(), view.spec().rotate(), false, false, 0f, 0L,
                System.currentTimeMillis());
    }

    private void startModelDrag(GuidePageLayout.PlacedModelView view, double x) {
        float current = modelRotation(view);
        modelSpins.put(view, new GuidePageLayout.EntitySpin(current, true, 0L));
        dragModel = view;
        modelDragLastX = x;
    }

    private void endModelDrag() {
        if (dragModel == null) {
            return;
        }
        GuidePageLayout.EntitySpin spin = modelSpins.get(dragModel);
        if (spin != null) {
            spin.dragging = false;
            spin.releasedAtMs = System.currentTimeMillis();
        }
        dragModel = null;
    }

    private void drawDrops(GuiGraphics g, GuidePageLayout.PlacedDrops drops, int off, int mouseX, int mouseY) {
        int curY = drops.y() + off;
        if (!drops.title().isEmpty()) {
            Ui.text(g, font, drops.title(), drops.x(), curY, Ui.MUTED);
            curY += drops.titleH();
        }
        int cols = Math.max(1, drops.cols());
        int cw = drops.chipW();
        int ch = drops.chipH();
        int gap = drops.gap();
        for (int i = 0; i < drops.entries().size(); i++) {
            PageDoc.DropEntry entry = drops.entries().get(i);
            int cx = drops.x() + (i % cols) * (cw + gap);
            int cy = curY + (i / cols) * (ch + gap);
            boolean over = hit(mouseX, mouseY, cx, cy, cw, ch) && inBody(cy, ch);
            Ui.surface(g, cx, cy, cw, ch, Ui.R2, over ? Ui.OVERLAY_1 : Ui.PANEL_TRANSLUCENT);
            Ui.outline(g, cx, cy, cw, ch, Ui.R2, over ? Ui.ACCENT : Ui.HAIRLINE);
            String target = entry.target() == null ? "" : entry.target();
            ItemStack stack = target.startsWith("#") ? resolveTag(target) : itemStack(target);
            if (!stack.isEmpty()) {
                int ix = cx + (cw - 16) / 2;
                int iy = entry.chance().isEmpty() ? cy + (ch - 16) / 2 : cy + 2;
                drawItem(g, stack, ix, iy, 16);
                if (entry.count() > 1) {
                    g.renderItemDecorations(font, stack, ix, iy, String.valueOf(entry.count()));
                }
                if (over) {
                    if (!entry.chance().isEmpty()) {
                        hoverTip = List.of(stack.getHoverName(),
                                Component.literal(entry.chance()).withStyle(ChatFormatting.GRAY));
                    } else {
                        hoverStack = stack;
                    }
                }
                ItemStack clicked = stack.copy();
                clicks.add(new Click(cx, cy, cw, ch, () -> showRecipes(clicked), clicked));
            }
            if (!entry.chance().isEmpty()) {
                String lbl = Ui.trimStyled(font, entry.chance(), cw - 4, false, 0.8f);
                Ui.textCenter(g, font, lbl, cx + cw / 2, cy + ch - 10, Ui.MUTED);
            }
        }
    }

    /**
     * The yaw an entity view shows now: the angle a drag left it at (resting, then turning on again after a
     * pause), else its written start ({@code defaultRotation}; {@code offset} lifts the preview vertically
     * instead) turning at about thirty degrees a second while it rotates.
     */
    private float entityRotation(GuidePageLayout.PlacedEntityView view) {
        GuidePageLayout.EntitySpin spin = entitySpins.get(view);
        if (spin != null) {
            return spin.yawAt(System.currentTimeMillis(), view.rotate());
        }
        float rotation = view.defaultRotation();
        if (view.rotate()) {
            rotation += (System.currentTimeMillis() % 12000L) / 1000f * 30f;
        }
        return rotation;
    }

    /**
     * A press on an entity view starts its drag at the angle it shows now, so the first move turns from what the
     * player sees (also when the spread is drawn scaled and the press had to be converted back).
     */
    private void startEntityDrag(GuidePageLayout.PlacedEntityView view, double x) {
        float current = entityRotation(view);
        entitySpins.put(view, new GuidePageLayout.EntitySpin(current, true, 0L));
        dragEntity = view;
        entityDragLastX = x;
    }

    /** The hand let go: the view keeps the angle it was left at, then turns on again after the pause. */
    private void endEntityDrag() {
        if (dragEntity == null) {
            return;
        }
        GuidePageLayout.EntitySpin spin = entitySpins.get(dragEntity);
        if (spin != null) {
            spin.dragging = false;
            spin.releasedAtMs = System.currentTimeMillis();
        }
        dragEntity = null;
    }

    /**
     * An item grid: each cell on its slot, each holding its item with the written count at its corner. Hover shows
     * the item (a {@code #tag} cell names its tag too); a click opens its recipes. A labelled grid draws the live
     * item name under every cell, two lines at most.
     */
    private void drawItemGrid(GuiGraphics g, GuidePageLayout.PlacedItemGrid grid, int off, int mouseX, int mouseY) {
        int cols = Math.max(1, grid.cols());
        int cell = grid.cell();
        int itemSize = Math.max(8, cell - 2);
        int labelLineH = Math.max(7, measurer.lineHeight(GuidePageLayout.ITEM_GRID_LABEL_SCALE));
        for (int i = 0; i < grid.items().size(); i++) {
            PageDoc.ItemSlot slot = grid.items().get(i);
            int sx = grid.x() + (i % cols) * grid.colPitch();
            int sy = grid.y() + off + (i / cols) * grid.rowPitch();
            int cx = sx + Math.max(0, (grid.slotW() - cell) / 2);
            int cy = sy;
            boolean over = hit(mouseX, mouseY, sx, sy, grid.slotW(), grid.rowH()) && inBody(sy, grid.rowH());
            Ui.surface(g, cx, cy, cell, cell, Ui.R2, Ui.PANEL_TRANSLUCENT);
            Ui.outline(g, cx, cy, cell, cell, Ui.R2, Ui.HAIRLINE);
            String target = slot.target() == null ? "" : slot.target();
            ItemStack stack = target.startsWith("#") ? resolveTag(target) : itemStack(target);
            if (!stack.isEmpty()) {
                drawItem(g, stack, cx + 1, cy + 1, itemSize);
                if (slot.count() > 1) {
                    String count = String.valueOf(slot.count());
                    int tw = Ui.textWidth(font, count);
                    Ui.text(g, font, count, cx + cell - tw - 1, cy + cell - 9, Ui.TEXT);
                }
                if (over) {
                    if (target.startsWith("#")) {
                        hoverTip = List.of(stack.getHoverName(), Component.literal(target));
                    } else {
                        hoverStack = stack;
                    }
                }
                ItemStack at = stack;
                bodyClick(sx, sy, grid.slotW(), grid.rowH(), () -> {
                    ProgressFeedback.click();
                    showRecipes(at);
                });
            }
            if (grid.labels()) {
                String name = stack.isEmpty() ? target : stack.getHoverName().getString();
                List<String> lines = GuidePageLayout.itemGridLabelLines(name, grid.slotW(),
                        s -> Ui.textWidthScaled(font, s, GuidePageLayout.ITEM_GRID_LABEL_SCALE));
                for (int li = 0; li < lines.size(); li++) {
                    String text = lines.get(li);
                    int lw = Ui.textWidthScaled(font, text, GuidePageLayout.ITEM_GRID_LABEL_SCALE);
                    int lx = sx + Math.max(0, (grid.slotW() - lw) / 2);
                    Ui.textScaled(g, font, text, lx, cy + cell + 3 + li * labelLineH,
                            GuidePageLayout.ITEM_GRID_LABEL_SCALE, over ? Ui.ACCENT : Ui.TEXT);
                }
            }
        }
    }

    /**
     * An embedded recipe is the installed viewer's own drawing, scaled into the column when it is wider than the
     * column: the pose stack carries the scale and the pointer is turned back into the recipe's own coordinates, so
     * slots, tooltips and clicks land where the viewer expects them. The body's scissor clips it like any block.
     */
    private void drawRecipeEmbed(GuiGraphics g, GuidePageLayout.PlacedRecipeEmbed row, int off, int mouseX, int mouseY) {
        ClientModel.BookFeatures features = bookFeatures();
        if (features != null && !features.recipeEmbeds()) {
            return;
        }
        RecipeViewer viewer = RecipeViewer.Holder.get();
        if (viewer == null) {
            return;
        }
        List<EmbeddedRecipe> candidates = viewer.embedAll(row.target());
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        int occurrence = embedOccurrences.getOrDefault(row.target(), 0);
        embedOccurrences.put(row.target(), occurrence + 1);
        EmbedKey key = new EmbedKey(row.target(), occurrence);
        embedKeys.put(row, key);
        embedCounts.put(key, candidates.size());
        int index = Math.max(0, Math.min(candidates.size() - 1, embedIndices.getOrDefault(key, 0)));
        EmbeddedRecipe recipe = candidates.get(index);
        int y = row.y() + off;
        int boxH = Math.max(1, row.h() - (candidates.size() >= 2 ? GuidePageLayout.EMBED_PAGER_H : 0));
        float scale = Math.min(GuidePageLayout.embedScale(recipe.width(), row.w()),
                boxH / (float) Math.max(1, recipe.height()));
        int drawnW = Math.max(1, Math.round(recipe.width() * scale));
        int drawnH = Math.max(1, Math.round(recipe.height() * scale));
        int drawX = row.x() + Math.max(0, (row.w() - drawnW) / 2);
        int drawY = y + Math.max(0, (boxH - drawnH) / 2);
        int localX = GuidePageLayout.embedLocal(mouseX, drawX, scale);
        int localY = GuidePageLayout.embedLocal(mouseY, drawY, scale);
        // a viewer's tick runs at game-tick rate, not once per rendered frame (2026-12-09 review): at most one
        // tick per 50 ms per carousel slot, so an animated embed advances like it does outside this page
        EmbedTickKey tickKey = new EmbedTickKey(row.target(), occurrence, index);
        long now = System.currentTimeMillis();
        Long tickedAt = embedTickedAt.get(tickKey);
        if (tickedAt == null || now - tickedAt >= 50) {
            embedTickedAt.put(tickKey, now);
            recipe.tick();
        }
        g.pose().pushPose();
        g.pose().translate(drawX, drawY, 0);
        g.pose().scale(scale, scale, 1f);
        RecipePanelStyle.pushBook(bookMeta);
        try {
            recipe.render(g, 0, 0, localX, localY, partialTick);
        } finally {
            RecipePanelStyle.popBook();
            g.pose().popPose();
        }
        int clipTop = page == null ? drawY : Math.max(drawY, page.contentTop());
        int clipBottom = page == null ? drawY + drawnH : Math.min(drawY + drawnH, page.contentBottom());
        if (page != null && clipBottom > clipTop) {
            embedHits.add(new EmbedHit(recipe, drawX, clipTop, drawnW, clipBottom - clipTop, drawY, scale));
        }
        if (clipBottom > clipTop && hit(mouseX, mouseY, drawX, clipTop, drawnW, clipBottom - clipTop)) {
            pendingEmbedOverlays.add(new PendingEmbedOverlay(recipe, drawX, drawY, clipTop, clipBottom,
                    scale, localX, localY));
            List<Component> tip = recipe.tooltip(localX, localY);
            if (tip != null && !tip.isEmpty()) {
                hoverTip = tip;
            }
        }
        GuidePageLayout.Rect prev = row.prevButton();
        GuidePageLayout.Rect next = row.nextButton();
        if (prev != null && next != null && candidates.size() > 1) {
            drawAlbumButton(g, prev, off, "<");
            drawAlbumButton(g, next, off, ">");
            String counter = (index + 1) + "/" + candidates.size();
            int counterCenterX = (prev.x() + prev.w() + next.x()) / 2;
            Ui.textCenter(g, font, counter, counterCenterX, prev.y() + off + 3, Ui.DIM);
            bodyClick(prev.x(), prev.y() + off, prev.w(), prev.h(), () -> cycleEmbed(row, -1));
            bodyClick(next.x(), next.y() + off, next.w(), next.h(), () -> cycleEmbed(row, 1));
        }
    }

    /** Turns an embed carousel by {@code step}, wrapping at both ends. */
    private void cycleEmbed(GuidePageLayout.PlacedRecipeEmbed row, int step) {
        EmbedKey key = embedKeys.get(row);
        if (key == null) {
            key = new EmbedKey(row.target(), 0);
        }
        // the drawn candidate count, not the layout's stale one: a reload can add or drop recipes
        int count = Math.max(1, embedCounts.getOrDefault(key, row.count()));
        int current = embedIndices.getOrDefault(key, 0);
        embedIndices.put(key, Math.floorMod(current + step, count));
        ProgressFeedback.click();
    }

    /**
     * Draws the embed overlays the body pass held back (the viewer's tooltip and slot highlight), after the page
     * scissor is lifted: a viewer draws its tooltip at the slot, and inside the scissor it was cut at the page
     * edge. Kept off while the search or the lightbox covers the page, like the other tooltips. Each overlay goes
     * on at the recipe's drawn origin and scale, so it lands where the recipe was.
     */
    private void drawPendingEmbedOverlays(GuiGraphics g) {
        if (pendingEmbedOverlays.isEmpty() || searchOverlay().isOpen()
                || (lightboxTargets != null && !lightboxTargets.isEmpty())) {
            return;
        }
        RecipePanelStyle.pushBook(bookMeta);
        try {
            for (PendingEmbedOverlay o : pendingEmbedOverlays) {
                g.pose().pushPose();
                g.pose().translate(o.x(), o.y(), 0);
                g.pose().scale(o.scale(), o.scale(), 1f);
                try {
                    o.recipe().renderOverlay(g, 0, 0, o.localX(), o.localY(), partialTick);
                } finally {
                    g.pose().popPose();
                }
            }
        } finally {
            RecipePanelStyle.popBook();
        }
    }

    /**
     * A piece another mod draws itself, inside the body's scissor like every block. Its failure this frame (or no
     * piece registered any more) leaves only the empty frame standing in its measured place; the piece is asked
     * again next frame. The part is built from the data snapshot filed for this occurrence — empty until the
     * server answers, which is drawn the same way.
     */
    private void drawPart(GuiGraphics g, GuidePageLayout.PlacedPart row, int off, int mouseX, int mouseY) {
        int y = row.y() + off;
        PartContext context = partContext(row.target(), row.args());
        boolean drawn = context != null
                && GuideClientApi.renderPart(context, g, row.x(), y, row.w(), mouseX, mouseY);
        if (!drawn) {
            Ui.outline(g, row.x(), y, row.w(), row.h(), Ui.R2, Ui.HAIRLINE);
        }
        if (page != null) {
            int top = Math.max(y, page.contentTop());
            int bottom = Math.min(y + row.h(), page.contentBottom());
            if (bottom > top) {
                partHits.add(new PartHit(row, row.x(), top, bottom - top, y));
            }
        }
    }

    /** The context of one piece occurrence on this page, or null when its id cannot be read. Within one frame the
     *  same occurrence is asked for by the measurer, the drawer and the pointer handlers; the memo (cleared at
     *  every render and in {@link #init()}) keeps it to one {@code dataFor} copy apiece (2026-12-09 review C2). */
    private PartContext partContext(String target, Map<String, String> args) {
        String memoKey = PartClient.key(nodeKey, target, args);
        if (partMemo.containsKey(memoKey)) {
            return partMemo.get(memoKey);
        }
        ResourceLocation id = target == null ? null : ResourceLocation.tryParse(target);
        PartContext context = id == null ? null
                : new PartContext(nodeKey, id, args, PartClient.dataFor(nodeKey, target, args), effectiveOrigin());
        partMemo.put(memoKey, context);
        return context;
    }

    /** Routes the page to a registered whole-page renderer: the node's {@code page_type} wins, else a
     *  {@code {page_type:...}} head token. An unregistered id leaves the ordinary body in place. */
    private void resolveCustomPage() {
        customPageType = null;
        customPageArgs = Map.of();
        customContext = null;
        if (node == null) {
            return;
        }
        ResourceLocation id = node.pageType == null || node.pageType.isBlank() ? null
                : ResourceLocation.tryParse(node.pageType);
        if (id != null) {
            if (GuideClientApi.hasPageRenderer(id.toString())) {
                customPageType = id;
                customPageArgs = argsFromData(node.pageData);
            }
            return;
        }
        if (!blocks.isEmpty() && blocks.get(0) instanceof PageDoc.PageType head) {
            ResourceLocation headId = ResourceLocation.tryParse(head.target());
            if (headId != null && GuideClientApi.hasPageRenderer(headId.toString())) {
                customPageType = headId;
                customPageArgs = head.args();
            }
        }
    }

    /** The node's {@code page_data} scalars as page arguments, so a renderer can read them either way. */
    private static Map<String, String> argsFromData(CompoundTag data) {
        if (data == null) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : data.getAllKeys()) {
            var tag = data.get(key);
            if (tag != null) {
                out.put(key, tag.getAsString());
            }
        }
        return out;
    }

    /** Builds (and remembers, for pointer dispatch) the context of one custom frame at the given rectangle. */
    private PageRenderContext buildCustomContext(int x, int y, int w, int h, int rightX, int pageWidth) {
        ResourceLocation pageId = ResourceLocation.tryParse(nodeKey);
        if (pageId == null) {
            pageId = new ResourceLocation(Constants.MOD_ID, "page");
        }
        PageRenderContext ctx = new PageRenderContext(pageId, customPageType, customPageArgs, spreadMode,
                x, y, w, h, rightX, pageWidth, effectiveOrigin(), node == null ? null : node.pageData);
        customContext = ctx;
        return ctx;
    }

    /** A translation key when the pack wrote one, else the words as written (a missing key reads as itself). */
    private static String translatedOrLiteral(String text) {
        return text == null || text.isBlank() ? "" : Component.translatable(text).getString();
    }

    /** Drops both cached layouts, so conditions and button states are re-judged on the next frame. */
    private void invalidateLayouts() {
        layoutKey = null;
        spreadKey = null;
    }

    private void drawScene(GuiGraphics g, GuidePageLayout.PlacedScene s, int off, int mouseX, int mouseY) {
        int y = s.y() + off;
        boolean shown = inBody(y, s.h());
        Optional<GuideScene> loaded = scene(s.target());
        if (loaded.isEmpty()) {
            return;
        }
        GuideScene scene = loaded.get();
        com.kuronami.guide.scene.SceneOptions options = sceneOptionsFor(scene);
        boolean showBar = s.showControls()
                || options.unifiedBarShown(scene.hasLayers(), scene.hasInteractiveAnnotations(), true);
        int fh = s.frameH() > 0 ? s.frameH() : Math.max(1, s.h() - (showBar ? GuideScene.CONTROLS : 0));
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        GuideScene.setThemeStyle(Ui.ACCENT, light);

        SceneControlsDraw.MaterialsLayout card = null;
        if (options.materials() && shown && scene.materialsVisible()) {
            SceneControlsDraw.MaterialsLayout laid = SceneControlsDraw.materialsLayout(
                    scene.blockCounts().size(), s.x(), y, s.w(), fh);
            if (laid.fits() && laid.show() + laid.extra() > 0) {
                card = laid;
            }
        }
        boolean overCard = card != null && hit(mouseX, mouseY, card.cardX(), card.cardY(), card.cardW(), card.cardH());
        // Update 3D pin/box hover before rendering so the single-box translucent highlight reacts with zero frame lag.
        if (scene.usesAnnotationPins()) {
            scene.reconcileExternalHover(mouseX, mouseY);
            if (!overCard && !scene.isOverCaption(mouseX, mouseY) && shown && hit(mouseX, mouseY, s.x(), y, s.w(), fh)) {
                scene.updateAnnotationHover(mouseX, mouseY);
            } else {
                scene.clearAnnotationHover();
            }
        }

        int[] scissor = null;
        if (spreadMode && (spreadScale != 1f || uiScaleRatio != 1f)) {
            scissor = SpreadPageLayout.scaledScissor(uiWidth, uiHeight, spreadScale, s.x(), y, s.x() + s.w(),
                    y + fh);
            scissor = GuideUiScale.toMcScissor(scissor[0], scissor[1], scissor[2], scissor[3], uiScaleRatio);
        } else if (!spreadMode && uiScaleRatio != 1f) {
            int y0 = page != null ? Math.max(y + 1, page.contentTop()) : y + 1;
            int y1 = page != null ? Math.min(y + fh - 1, page.contentBottom()) : y + fh - 1;
            scissor = GuideUiScale.toMcScissor(s.x() + 1, y0, s.x() + s.w() - 1, Math.max(y0, y1), uiScaleRatio);
        }
        scene.renderView(g, font, s.x(), y, s.w(), fh, partialTick, shown, scissor);
        if (page != null) {
            int top = Math.max(y, page.contentTop());
            int bottom = Math.min(y + fh, page.contentBottom());
            if (bottom > top) {
                sceneHits.add(new SceneHit(scene, new GuidePageLayout.Rect(s.x(), top, s.w(), bottom - top)));
            }
        }

        GuideScene.AnnotationCaption activeCaption = scene.usesAnnotationPins() ? scene.activeAnnotationCaption() : null;
        if (!overCard && !scene.isOverCaption(mouseX, mouseY) && shown && hit(mouseX, mouseY, s.x(), y, s.w(), fh)) {
            if (scene.usesAnnotationPins()) {
                // In pins mode, annotation explanations render in the calm bottom caption bar rather than a cursor tooltip.
                BlockState hovered = scene.pick(mouseX, mouseY);
                if (hovered != null && !hovered.isAir()) {
                    sceneHoverStack = sceneStackFor(scene, hovered);
                    if (activeCaption == null && options.tooltip()) {
                        hoverTip = sceneHoverTip(scene, hovered, options.materials());
                    }
                }
            } else {
                List<Component> annotation = scene.hoverAnnotationLines(mouseX, mouseY);
                if (!annotation.isEmpty()) {
                    if (options.tooltip()) {
                        hoverTip = annotation;
                    }
                    BlockState hovered = scene.pick(mouseX, mouseY);
                    if (hovered != null && !hovered.isAir()) {
                        sceneHoverStack = sceneStackFor(scene, hovered);
                    }
                } else {
                    BlockState hovered = scene.pick(mouseX, mouseY);
                    if (hovered != null && !hovered.isAir()) {
                        if (options.tooltip()) {
                            hoverTip = sceneHoverTip(scene, hovered, options.materials());
                        }
                        sceneHoverStack = sceneStackFor(scene, hovered);
                    }
                }
            }
        }
        if (card != null) {
            drawMaterialsCard(g, scene, card);
        }
        // Pillar 2 & 3: floating corner chips are removed; control bar (or active annotation caption) occupies y + fh.
        if (activeCaption != null && shown) {
            int barBottom = y + fh + (showBar ? GuideScene.CONTROLS : 0);
            drawAnnotationCaptionBar(g, scene, activeCaption, s.x(), y, barBottom, s.w(), light, mouseX, mouseY);
        } else {
            scene.clearCaptionBounds();
            if (showBar) {
                drawLayerRow(g, scene, s.x(), y + fh, s.w(), mouseX, mouseY);
            } else {
                scene.setExternalAnnotationHover(-1);
            }
        }
    }

    /**
     * Replaces the scene's bottom control bar with a calm, fully opaque, 1px-bordered single-row caption bar strictly
     * inside the {@link GuideScene#CONTROLS} slot (zero 3D overlap, zero gutter crossing; full multi-line text appears
     * in hover tooltip when truncated).
     */
    private void drawAnnotationCaptionBar(GuiGraphics g, GuideScene scene, GuideScene.AnnotationCaption caption,
                                          int x, int frameTop, int barBottom, int w, boolean light,
                                          int mouseX, int mouseY) {
        int cardH = GuideScene.CONTROLS;
        int cardY = Math.max(frameTop, barBottom - cardH);
        int padX = 4;
        int badgeSz = 11;
        int closeReserve = caption.pinned() ? 14 : 0;
        int textX = x + padX + badgeSz + 4;
        int textRoom = Math.max(16, x + w - padX - closeReserve - textX);

        String titleStr = caption.label() == null ? "" : caption.label().strip();
        String bodyStr = caption.text() == null ? "" : caption.text().strip().replaceAll("\\s*\\r?\\n\\s*", " ");

        scene.setCaptionBounds(x, cardY, w, cardH);
        int bg = light ? 0xFAF6ECDC : 0xFA221D18;
        int rim = light ? 0xCC8C7458 : Ui.HAIRLINE;
        Ui.surface(g, x, cardY, w, cardH, Ui.R2, bg);
        Ui.outline(g, x, cardY, w, cardH, Ui.R2, rim);

        // Numbered badge [n]
        int bx = x + padX;
        int by = cardY + (cardH - badgeSz) / 2;
        int accent = 0xFF000000 | (Ui.ACCENT & 0xFFFFFF);
        g.fill(bx + 1, by, bx + badgeSz - 1, by + badgeSz, accent);
        g.fill(bx, by + 1, bx + badgeSz, by + badgeSz - 1, accent);
        String num = String.valueOf(caption.number());
        int nw = font.width(num);
        int numCol = (((accent >> 16) & 0xFF) * 0.2126 + ((accent >> 8) & 0xFF) * 0.7152
                + (accent & 0xFF) * 0.0722) / 255.0 > 0.42 ? 0xFF1A1410 : 0xFFFFFFFF;
        g.drawString(font, num, bx + (badgeSz - nw + 1) / 2, by + 2, numCol, false);

        int ty = cardY + (cardH - 8) / 2;
        boolean truncated = false;
        if (!titleStr.isEmpty()) {
            String boldTitle = "§l" + titleStr;
            int tw = Ui.textWidth(font, boldTitle);
            if (tw >= textRoom || bodyStr.isEmpty()) {
                String trimmed = QuestBand.trim(font, titleStr, textRoom);
                if (!trimmed.equals(titleStr) || !bodyStr.isEmpty()) {
                    truncated = true;
                }
                Ui.text(g, font, "§l" + trimmed, textX, ty, Ui.BRIGHT);
            } else {
                Ui.text(g, font, boldTitle, textX, ty, Ui.BRIGHT);
                int bodyX = textX + tw + 4;
                int bodyRoom = Math.max(0, x + w - padX - closeReserve - bodyX);
                if (bodyRoom >= 12) {
                    String sepBody = "— " + bodyStr;
                    String trimmed = QuestBand.trim(font, sepBody, bodyRoom);
                    if (!trimmed.equals(sepBody)) {
                        truncated = true;
                    }
                    Ui.text(g, font, trimmed, bodyX, ty, Ui.TEXT);
                } else {
                    truncated = true;
                }
            }
        } else if (!bodyStr.isEmpty()) {
            String trimmed = QuestBand.trim(font, bodyStr, textRoom);
            if (!trimmed.equals(bodyStr)) {
                truncated = true;
            }
            Ui.text(g, font, trimmed, textX, ty, Ui.TEXT);
        }

        boolean overClose = false;
        if (caption.pinned()) {
            int cx = x + w - 14;
            int cy = cardY + (cardH - 12) / 2;
            overClose = hit(mouseX, mouseY, cx, cy, 12, 12);
            if (overClose) {
                Ui.surface(g, cx, cy, 12, 12, Ui.R2, Ui.OVERLAY_1);
            }
            Tiles.icon(g, "cross", cx + 2, cy + 2, 8, overClose ? Ui.BRIGHT : Ui.MUTED);
            bodyClick(cx, cy, 12, 12, () -> {
                ProgressFeedback.click();
                scene.clearPinnedAnnotation();
            });
        }
        // Consume clicks on the caption bar so they never pass through to the 3D scene behind.
        bodyClick(x, cardY, w, cardH, () -> {});

        if (hit(mouseX, mouseY, x, cardY, w, cardH) && !overClose
                && (truncated || (caption.text() != null && caption.text().contains("\n")))) {
            List<Component> tip = new ArrayList<>();
            if (!titleStr.isEmpty()) {
                tip.add(Component.literal(titleStr).withStyle(ChatFormatting.BOLD));
            }
            if (caption.text() != null && !caption.text().isBlank()) {
                for (String para : caption.text().split("\\r?\\n")) {
                    if (!para.isBlank()) {
                        tip.add(Component.literal(para.strip()).withStyle(ChatFormatting.GRAY));
                    }
                }
            }
            if (!tip.isEmpty()) {
                hoverTip = tip;
            }
        }
    }

    /** A scene block's clean tooltip: its name and how many of it this scene shows. */
    private static List<Component> sceneHoverTip(GuideScene scene, BlockState state) {
        return sceneHoverTip(scene, state, true);
    }

    private static List<Component> sceneHoverTip(GuideScene scene, BlockState state, boolean withCount) {
        List<Component> tip = new ArrayList<>();
        tip.add(state.getBlock().getName());
        int count = withCount ? scene.countOf(state.getBlock()) : 0;
        if (count > 0) {
            tip.add(Component.literal("×" + count));
        }
        return tip;
    }

    /** A stack naming a hovered scene block, for the recipe keys: its counted stack, else the block's own item. */
    private static ItemStack sceneStackFor(GuideScene scene, BlockState hovered) {
        for (GuideScene.BlockCount counted : scene.blockCounts()) {
            if (counted.block() == hovered.getBlock() && !counted.stack().isEmpty()) {
                return counted.stack();
            }
        }
        return hovered.getBlock().asItem() == Items.AIR ? ItemStack.EMPTY : new ItemStack(hovered.getBlock().asItem());
    }

    /** The materials card over the frame's foot, at the layout {@link #drawScene} worked out before the hover pick:
     *  what the shown range needs, held stock in green. Clicking it closes it. */
    private void drawMaterialsCard(GuiGraphics g, GuideScene scene, SceneControlsDraw.MaterialsLayout layout) {
        List<GuideScene.BlockCount> counts = scene.blockCounts();
        int cols = layout.cols();
        int pad = SceneControlsDraw.CARD_PAD;
        int rowH = SceneControlsDraw.CARD_ROW_H;
        int cardX = layout.cardX();
        int cardY = layout.cardY();
        int cellW = layout.cellW();
        Ui.surface(g, cardX, cardY, layout.cardW(), layout.cardH(), Ui.R2, Ui.PANEL);
        Ui.outline(g, cardX, cardY, layout.cardW(), layout.cardH(), Ui.R2, Ui.HAIRLINE);
        for (int i = 0; i < layout.show() && i < counts.size(); i++) {
            GuideScene.BlockCount entry = counts.get(i);
            int cx = cardX + pad + (i % cols) * cellW;
            int cy = cardY + pad + (i / cols) * rowH;
            if (!entry.stack().isEmpty()) {
                drawItem(g, entry.stack(), cx, cy, 12);
            }
            String countText = "×" + entry.count();
            int countColor = SceneControlsDraw.heldCount(entry.stack()) >= entry.count()
                    ? Tiles.GREEN_TEXT : Ui.MUTED;
            int nameRoom = cellW - 16 - Ui.textWidth(font, countText) - 4;
            String name = entry.block().getName().getString();
            Ui.text(g, font, QuestBand.trim(font, name, Math.max(10, nameRoom)), cx + 15, cy + 2, Ui.TEXT);
            Ui.text(g, font, countText, cx + cellW - Ui.textWidth(font, countText) - 2, cy + 2, countColor);
        }
        if (layout.extraRow() && layout.extra() > 0) {
            Ui.text(g, font, "+" + layout.extra(), cardX + pad,
                    cardY + pad + (layout.rows() - 1) * rowH + 2, Ui.MUTED);
        }
        bodyClick(cardX, cardY, layout.cardW(), layout.cardH(), () -> scene.setMaterialsVisible(false));
    }

    /**
     * Unified single-row control bar under the 3D diorama (v4.0.0 Pillar 2):
     * left: layer stepper + single/stack toggle; center: subtle annotation pips {@code [1][2][3]} when room permits;
     * right: materials toggle + reset + fullscreen expand (replacing the legacy floating corner chips).
     */
    private void drawLayerRow(GuiGraphics g, GuideScene scene, int x, int rowY, int w, int mouseX, int mouseY) {
        com.kuronami.guide.scene.SceneOptions options = sceneOptionsFor(scene);
        int h = GuideScene.CONTROLS;
        int textY = rowY + (h - 8) / 2;
        int gap = 3;
        int btnW = Math.min(16, Math.max(0, w));
        boolean layered = scene.hasLayers() && options.layers();
        int totalLayers = scene.maxY() - scene.minY() + 1;
        boolean allCumulative = layered && !scene.singleLayer() && scene.visibleMaxY() >= scene.maxY();
        String label = "";
        int labelW = 0;
        if (layered) {
            label = allCumulative
                    ? Component.translatable("screen.kuronami_guide.page.layers_all").getString()
                    : "Y:" + (scene.visibleMaxY() - scene.minY() + 1) + "/" + totalLayers;
            labelW = Ui.textWidth(font, label);
        }
        String mode = layered ? Component.translatable(scene.singleLayer()
                ? "screen.kuronami_guide.page.scene_single"
                : "screen.kuronami_guide.page.scene_stack").getString() : "";
        int modeW = layered ? Ui.textWidth(font, mode) + 8 : 0;
        String blocks = Component.translatable("screen.kuronami_guide.page.scene_blocks").getString();
        int blocksW = Ui.textWidth(font, blocks) + 8;

        boolean showLabel = layered;
        boolean showPlus = layered;
        boolean showMode = layered;
        boolean showBlocks = options.materials();
        boolean showReset = options.reset();
        boolean showExpand = options.expand();
        String shortLabel = allCumulative ? "Y:" + totalLayers + "/" + totalLayers : label;
        int shortLabelW = Ui.textWidth(font, shortLabel);

        while (unifiedRowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showMode) {
            showMode = false;
        }
        if (unifiedRowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && allCumulative && shortLabelW < labelW) {
            label = shortLabel;
            labelW = shortLabelW;
        }
        while (unifiedRowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showBlocks) {
            showBlocks = false;
        }
        while (unifiedRowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showReset) {
            showReset = false;
        }
        while (unifiedRowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showLabel) {
            showLabel = false;
        }
        while (unifiedRowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showPlus) {
            showPlus = false;
        }

        int cursor = x;
        if (layered) {
            boolean minusDown = scene.visibleMaxY() <= scene.minY();
            boolean plusDown = scene.visibleMaxY() >= scene.maxY();
            layerButton(g, "−", cursor, rowY, btnW, h, mouseX, mouseY, !minusDown);
            if (!minusDown) {
                int minusX = cursor;
                bodyClick(minusX, rowY, btnW, h, () -> {
                    ProgressFeedback.click();
                    scene.setVisibleMaxY(scene.visibleMaxY() - 1);
                });
            }
            cursor += btnW;
            if (showLabel) {
                cursor += gap;
                Ui.text(g, font, label, cursor, textY, Ui.MUTED);
                cursor += labelW;
            }
            if (showPlus) {
                cursor += gap;
                int plusX = cursor;
                layerButton(g, "+", plusX, rowY, btnW, h, mouseX, mouseY, !plusDown);
                if (!plusDown) {
                    bodyClick(plusX, rowY, btnW, h, () -> {
                        ProgressFeedback.click();
                        scene.setVisibleMaxY(scene.visibleMaxY() + 1);
                    });
                }
                cursor += btnW;
            }
            if (showMode) {
                cursor += gap;
                int modeX = cursor;
                textChip(g, mode, modeX, rowY, modeW, h, mouseX, mouseY, scene.singleLayer(), () -> {
                    ProgressFeedback.click();
                    if (!scene.singleLayer()) {
                        scene.setSingleLayer(true);
                        scene.setVisibleMaxY(scene.minY());
                    } else {
                        scene.toggleSingleLayer();
                    }
                });
                cursor += modeW;
            }
        }

        int rightCursor = x + w;
        if (showExpand) {
            rightCursor -= btnW;
            int ex = rightCursor;
            boolean overEx = btnW > 0 && hit(mouseX, mouseY, ex, rowY, btnW, h) && inBody(rowY, h);
            Ui.surface(g, ex, rowY, btnW, h, Ui.R2, overEx ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
            Ui.outline(g, ex, rowY, btnW, h, Ui.R2, Ui.HAIRLINE);
            Tiles.icon(g, "plus", ex + (btnW - 10) / 2f, rowY + (h - 10) / 2f, 10,
                    overEx ? Ui.BRIGHT : Ui.MUTED);
            if (overEx) {
                hoverTip = List.of(Component.translatable("screen.kuronami_guide.page.scene_expand"));
            }
            bodyClick(ex, rowY, btnW, h, () -> openSceneExpanded(scene));
        }
        if (showReset) {
            if (showExpand) {
                rightCursor -= gap;
            }
            rightCursor -= btnW;
            int resetX = rightCursor;
            boolean overReset = btnW > 0 && hit(mouseX, mouseY, resetX, rowY, btnW, h) && inBody(rowY, h);
            Ui.surface(g, resetX, rowY, btnW, h, Ui.R2, overReset ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
            Ui.outline(g, resetX, rowY, btnW, h, Ui.R2, Ui.HAIRLINE);
            Tiles.icon(g, "scene_replay", resetX + (btnW - 10) / 2f, rowY + (h - 10) / 2f, 10,
                    overReset ? Ui.BRIGHT : Ui.MUTED);
            bodyClick(resetX, rowY, btnW, h, () -> {
                ProgressFeedback.click();
                scene.resetView();
            });
        }
        if (showBlocks) {
            if (showExpand || showReset) {
                rightCursor -= gap;
            }
            rightCursor -= blocksW;
            int blocksX = rightCursor;
            textChip(g, blocks, blocksX, rowY, blocksW, h, mouseX, mouseY, scene.materialsVisible(), () -> {
                ProgressFeedback.click();
                scene.toggleMaterialsVisible();
            });
        }

        // Center subtle annotation pips [1][2][3] when room permits; omitted cleanly on narrow widths.
        int extHover = -1;
        int extX = 0, extY = 0, extW = 0, extH = 0;
        if (scene.usesAnnotationPins()) {
            List<com.kuronami.guide.scene.AnnotationPinLayout.PlacedPin> pins = scene.placedAnnotationPins();
            int freeLeft = layered ? cursor + gap + 2 : x;
            int freeRight = rightCursor - gap - 2;
            int freeW = freeRight - freeLeft;
            if (!pins.isEmpty() && freeW >= 14) {
                int pipSz = 13;
                int pipGap = 2;
                int maxPips = Math.min(pins.size(), (freeW + pipGap) / (pipSz + pipGap));
                if (maxPips > 0) {
                    int pipsW = maxPips * pipSz + (maxPips - 1) * pipGap;
                    int px = freeLeft + Math.max(0, (freeW - pipsW) / 2);
                    int py = rowY + (h - pipSz) / 2;
                    for (int i = 0; i < maxPips; i++) {
                        com.kuronami.guide.scene.AnnotationPinLayout.PlacedPin pin = pins.get(i);
                        boolean overPip = hit(mouseX, mouseY, px, py, pipSz, pipSz) && inBody(rowY, h);
                        if (overPip) {
                            extHover = pin.index();
                            extX = px;
                            extY = py;
                            extW = pipSz;
                            extH = pipSz;
                        }
                        Ui.surface(g, px, py, pipSz, pipSz, Ui.R2, overPip ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
                        Ui.outline(g, px, py, pipSz, pipSz, Ui.R2,
                                overPip ? Ui.ACCENT : Tiles.withAlpha(Ui.ACCENT, 0.55f));
                        String num = String.valueOf(pin.number());
                        int nw = font.width(num);
                        g.drawString(font, num, px + (pipSz - nw + 1) / 2, py + 3,
                                overPip ? Ui.BRIGHT : Ui.MUTED, false);
                        int idx = pin.index();
                        bodyClick(px, py, pipSz, pipSz, () -> {
                            ProgressFeedback.click();
                            scene.togglePinnedAnnotation(idx);
                        });
                        px += pipSz + pipGap;
                    }
                }
            }
        }
        scene.setExternalAnnotationHover(extHover, extX, extY, extW, extH);
    }

    /** The unified scene row's full width with the given pieces shown, gaps included. */
    private static int unifiedRowWidth(boolean layered, int btnW, boolean showLabel, int labelW, boolean showPlus,
                                       boolean showMode, int modeW, boolean showBlocks, int blocksW,
                                       boolean showReset, boolean showExpand, int gap) {
        int leftW = 0;
        if (layered) {
            leftW = btnW;
            if (showLabel) {
                leftW += gap + labelW;
            }
            if (showPlus) {
                leftW += gap + btnW;
            }
            if (showMode) {
                leftW += gap + modeW;
            }
        }
        int rightCount = (showBlocks ? 1 : 0) + (showReset ? 1 : 0) + (showExpand ? 1 : 0);
        int rightW = (showBlocks ? blocksW : 0) + (showReset ? btnW : 0) + (showExpand ? btnW : 0)
                + Math.max(0, rightCount - 1) * gap;
        return leftW + rightW + (leftW > 0 && rightW > 0 ? gap : 0);
    }

    /** Kept for compatibility with any caller measuring the legacy row width. */
    private static int sceneRowWidth(boolean layered, int btnW, boolean showLabel, int labelW, boolean showPlus,
                                     boolean showMode, int modeW, boolean showBlocks, int blocksW,
                                     boolean showReset, int gap) {
        return unifiedRowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, false, gap);
    }

    /** A labelled chip in the scene row: shared fill and hairline, brighter on hover, selected while its card is open. */
    private void textChip(GuiGraphics g, String label, int x, int y, int w, int h, int mouseX, int mouseY,
                          boolean active, Runnable action) {
        if (w <= 0) {
            return;
        }
        boolean over = hit(mouseX, mouseY, x, y, w, h) && inBody(y, h);
        Ui.surface(g, x, y, w, h, Ui.R2, active ? Ui.OVERLAY_2 : over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
        Ui.outline(g, x, y, w, h, Ui.R2, Ui.HAIRLINE);
        int color = active || over ? Ui.BRIGHT : Ui.MUTED;
        Ui.text(g, font, label, x + (w - Ui.textWidth(font, label)) / 2, y + (h - 8) / 2, color);
        bodyClick(x, y, w, h, action);
    }

    private void layerButton(GuiGraphics g, String glyph, int x, int y, int w, int h, int mouseX, int mouseY,
                             boolean enabled) {
        boolean over = enabled && hit(mouseX, mouseY, x, y, w, h) && inBody(y, h);
        Ui.surface(g, x, y, w, h, Ui.R2, over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
        Ui.outline(g, x, y, w, h, Ui.R2, Ui.HAIRLINE);
        int color = !enabled ? Ui.DIM : (over ? Ui.BRIGHT : Ui.MUTED);
        int gw = Ui.textWidth(font, glyph);
        Ui.text(g, font, glyph, x + (w - gw) / 2, y + (h - 8) / 2, color);
    }

    // ------------------------------------------------------------------ footer

    private void drawFooter(GuiGraphics g, GuidePageLayout.Footer footer, int off, ClientModel m, int mouseX,
                            int mouseY) {
        if (footer.nextLabelY() > 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.page.next"), page.contentX(),
                    footer.nextLabelY() + off, Ui.DIM);
        }
        drawPills(g, footer.next(), off, m, mouseX, mouseY);
        if (footer.requiresLabelY() > 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.page.requires"), page.contentX(),
                    footer.requiresLabelY() + off, Ui.DIM);
        }
        drawPills(g, footer.requires(), off, m, mouseX, mouseY);
    }

    private void drawPills(GuiGraphics g, List<GuidePageLayout.Pill> pills, int off, ClientModel m, int mouseX,
                           int mouseY) {
        for (GuidePageLayout.Pill pill : pills) {
            int y = pill.y() + off;
            boolean over = hit(mouseX, mouseY, pill.x(), y, pill.w(), pill.h()) && inBody(y, pill.h());
            if (over) {
                Ui.surface(g, pill.x(), y, pill.w(), pill.h(), Ui.R2, Ui.OVERLAY_1);
            }
            ClientModel.Node dep = m == null ? null : m.nodesByKey.get(pill.key());
            if (dep != null && !dep.icon.isEmpty()) {
                drawItem(g, dep.icon, pill.x() + PILL_PAD, y + (PILL_H - PILL_ICON) / 2, PILL_ICON);
            }
            State st = ClientProgress.state(pill.key());
            String icon = statusIcon(st);
            int rightEdge = pill.x() + pill.w() - PILL_PAD - PILL_CHEVRON - 4;
            if (icon != null) {
                int statusX = rightEdge - GuidePageLayout.PILL_STATUS;
                Tiles.icon(g, icon, statusX, y + (PILL_H - GuidePageLayout.PILL_STATUS) / 2f,
                        GuidePageLayout.PILL_STATUS, statusColor(st));
                rightEdge = statusX - 4;
            }
            int textX = pill.x() + PILL_PAD + PILL_ICON + 4;
            String label = QuestBand.trim(font, pill.title(), Math.max(12, rightEdge - textX));
            Ui.text(g, font, label, textX, y + (PILL_H - 8) / 2, over ? Ui.TEXT : Ui.MUTED);
            Tiles.icon(g, "chevron_right", pill.x() + pill.w() - PILL_PAD - PILL_CHEVRON,
                    y + (PILL_H - PILL_CHEVRON) / 2f, PILL_CHEVRON, Ui.DIM);
            bodyClick(pill.x(), y, pill.w(), pill.h(), () -> open(this, pill.key()));
        }
    }

    private static String statusIcon(State state) {
        return switch (state) {
            case LOCKED -> "lock";
            case DONE -> "tick";
            case CLAIM -> "gift";
            default -> null;
        };
    }

    private static int statusColor(State state) {
        return switch (state) {
            case LOCKED -> Ui.DIM;
            case DONE -> Tiles.GREEN_TEXT;
            case CLAIM -> Ui.BADGE;
            default -> Ui.MUTED;
        };
    }

    // ------------------------------------------------------------------ scrollbar

    private void drawScrollbar(GuiGraphics g, GuidePageLayout.Page current, int mouseX, int mouseY) {
        if (current.maxScroll() <= 0) {
            scrollThumbH = 0;
            return;
        }
        int viewH = current.contentBottom() - current.contentTop();
        int total = Math.max(1, current.totalHeight());
        int thumb = Math.max(16, (int) Math.round((double) viewH * viewH / total));
        thumb = Math.min(thumb, viewH);
        scrollThumbH = thumb;
        int ty = current.contentTop()
                + (int) Math.round((double) scroll * (viewH - thumb) / Math.max(1, current.maxScroll()));
        boolean over = mouseX >= current.scrollbarX() - 2 && mouseX <= current.scrollbarX() + 5
                && mouseY >= current.contentTop() && mouseY < current.contentBottom();
        Ui.surface(g, current.scrollbarX(), ty, 3, thumb, 1, over ? Ui.SCROLLBAR_HOVER : Ui.SCROLLBAR);
    }

    private void dragScrollTo(double mouseY, GuidePageLayout.Page current) {
        int viewH = current.contentBottom() - current.contentTop();
        int thumb = scrollThumbH > 0 ? scrollThumbH : 16;
        int travel = Math.max(1, viewH - thumb);
        double ratio = (mouseY - current.contentTop() - thumb / 2.0) / travel;
        smoothScroll.jumpTo(Math.max(0, Math.min(current.maxScroll(), ratio * current.maxScroll())));
        scroll = (int) Math.round(smoothScroll.position());
    }

    // ------------------------------------------------------------------ measurement

    /** The game-side half of the layout: text widths, item names, scene heights and image sizes. */
    private final class ScreenMeasurer implements GuidePageLayout.Measurer {
        @Override
        public int lineHeight(float scale) {
            return Math.max(1, Math.round(9f * scale * ClientConfig.textScale()));
        }

        @Override
        public int width(String text, float scale) {
            return Ui.textWidthScaled(font, text, scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            return wrapText(text, firstWidth, width, scale);
        }

        @Override
        public String display(FtbText.Token token) {
            if (token.kind() == FtbText.Token.Kind.ITEM || token.kind() == FtbText.Token.Kind.ENTITY
                    || token.kind() == FtbText.Token.Kind.ITEM_NAME) {
                ItemStack stack = stackOf(token);
                if (!stack.isEmpty()) {
                    return stack.getHoverName().getString();
                }
            }
            if (token.kind() == FtbText.Token.Kind.RECIPE && token.text().equals(token.target())) {
                ItemStack stack = recipeStack(token.target());
                if (!stack.isEmpty()) {
                    return stack.getHoverName().getString();
                }
            }
            return token.text();
        }

        @Override
        public int sceneHeight(String target, int width) {
            Optional<GuideScene> loaded = scene(target);
            if (loaded.isEmpty()) {
                return 0;
            }
            GuideScene scene = loaded.get();
            return scene.frameHeight() + sceneControlsHeight(target);
        }

        @Override
        public int sceneControlsHeight(String target) {
            Optional<GuideScene> loaded = scene(target);
            if (loaded.isEmpty()) {
                return 0;
            }
            GuideScene scene = loaded.get();
            boolean row = sceneOptionsFor(scene).unifiedBarShown(
                    scene.hasLayers(), scene.hasInteractiveAnnotations(), true);
            return row ? GuideScene.CONTROLS : 0;
        }

        @Override
        public GuidePageLayout.Size recipeSize(String target) {
            ClientModel.BookFeatures features = bookFeatures();
            if (features != null && !features.recipeEmbeds()) {
                return new GuidePageLayout.Size(0, 0);
            }
            RecipeViewer viewer = RecipeViewer.Holder.get();
            ResourceLocation id = ResourceLocation.tryParse(target);
            if (viewer == null || id == null) {
                return new GuidePageLayout.Size(0, 0);
            }
            return viewer.embed(id)
                    .map(recipe -> new GuidePageLayout.Size(recipe.width(), recipe.height()))
                    .orElse(new GuidePageLayout.Size(0, 0));
        }

        @Override
        public GuidePageLayout.EmbedLayout embedLayout(String target) {
            ClientModel.BookFeatures features = bookFeatures();
            if (features != null && !features.recipeEmbeds()) {
                return new GuidePageLayout.EmbedLayout(0, 0, 0);
            }
            RecipeViewer viewer = RecipeViewer.Holder.get();
            if (viewer == null) {
                return new GuidePageLayout.EmbedLayout(0, 0, 0);
            }
            List<EmbeddedRecipe> all = viewer.embedAll(target);
            if (all == null || all.isEmpty()) {
                return new GuidePageLayout.EmbedLayout(0, 0, 0);
            }
            int w = 0;
            int h = 0;
            for (EmbeddedRecipe recipe : all) {
                w = Math.max(w, recipe.width());
                h = Math.max(h, recipe.height());
            }
            return new GuidePageLayout.EmbedLayout(w, h, all.size());
        }

        @Override
        public int partHeight(String target, Map<String, String> args, int maxWidth) {
            if (!GuideClientApi.hasPart(target)) {
                return 0;
            }
            PartContext context = partContext(target, args);
            return context == null ? 0 : GuideClientApi.measurePart(context, maxWidth);
        }

        @Override
        public String keybindText(String target) {
            return "[" + Component.keybind(target == null ? "" : target).getString() + "]";
        }

        @Override
        public List<GuidePageLayout.Related> subPages(String chapterId) {
            ClientModel m = ClientProgress.model();
            if (m == null) {
                return List.of();
            }
            String id = chapterId == null || chapterId.isEmpty() ? GuidePageScreen.this.chapterId : chapterId;
            if (id != null && !id.isEmpty() && id.indexOf(':') < 0 && id.indexOf('/') < 0) {
                // a bare chapter name belongs to this book's namespace, as a bare quest name does
                String ns = namespaceOf(GuidePageScreen.this.chapterId);
                if (ns == null) {
                    ns = namespaceOf(GuidePageScreen.this.nodeKey);
                }
                if (ns != null) {
                    String completed = ns + ":" + id;
                    if (chapterExists(m, completed)) {
                        id = completed;
                    }
                }
            }
            if (id == null || id.isEmpty() || ClientProgress.chapterAlwaysHidden(id)) {
                return List.of();
            }
            String prefix = id + "/";
            List<GuidePageLayout.Related> out = new ArrayList<>();
            for (ClientModel.Node n : m.nodesByKey.values()) {
                if (!n.key.startsWith(prefix) || n.key.equals(GuidePageScreen.this.nodeKey)) {
                    continue;
                }
                if (!ClientProgress.visible(n.key)) {
                    continue;
                }
                out.add(new GuidePageLayout.Related(n.key, n.title == null ? n.id : n.title.getString()));
            }
            return List.copyOf(out);
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredWidth, int declaredHeight, int maxWidth) {
            ResourceLocation rl = ResourceLocation.tryParse(target);
            int tw = 0;
            int th = 0;
            if (rl != null) {
                int[] size = Tiles.textureSize(rl);
                tw = size[0];
                th = size[1];
            }
            int w = declaredWidth > 0 ? declaredWidth : tw;
            int h = declaredHeight > 0 ? declaredHeight : th;
            if (w <= 0 || h <= 0) {
                return new GuidePageLayout.Size(0, 0);
            }
            if (w > maxWidth) {
                h = (int) Math.max(1, Math.round((double) h * maxWidth / w));
                w = maxWidth;
            }
            return new GuidePageLayout.Size(w, h);
        }

        @Override
        public int questCardHeight(String target, String title, int width) {
            ClientModel m = ClientProgress.model();
            if (m == null || target == null || target.isBlank()) {
                return 0;
            }
            String resolved = GuideLinks.resolveQuestTarget(target, GuidePageScreen.this.chapterId);
            if (resolved.equals(GuidePageScreen.this.nodeKey)) {
                // this page's own quest already rides the band at its top; a card would only draw it twice
                return 0;
            }
            ClientModel.Node found = m.nodesByKey.get(resolved);
            if (found == null) {
                return 0;
            }
            ClientModel.Chapter ch = m.chapterOf.get(resolved);
            if (ch != null && ClientProgress.chapterAlwaysHidden(ch.id)) {
                return 0;
            }
            if (!ClientProgress.visible(resolved)) {
                return 0;
            }
            // a book with quest text off ({@code features.quest_with_text}) shows no quest band on its pages
            if (!QuestBand.has(m, found, ch)) {
                return 0;
            }
            int strip = QuestBand.measureStrip(m, found, width);
            return strip <= 0 ? 0 : strip + lineHeight(1f) + 4;
        }

        @Override
        public boolean buttonDone(String eventId, String when) {
            return when != null && !when.isBlank()
                    && PageConditions.eval(when, GuidePageScreen.this.chapterId, nodeKey, screenState);
        }

        @Override
        public boolean conditionTrue(String condition) {
            return PageConditions.eval(condition, GuidePageScreen.this.chapterId, nodeKey, screenState);
        }
    }

    private int lineHeight(float scale) {
        return Math.max(1, Math.round(9f * scale * ClientConfig.textScale()));
    }

    private List<String> wrapText(String text, int firstWidth, int width, float scale) {
        return GuidePageLayout.wrapLines(text, firstWidth, width, s -> Ui.textWidthScaled(font, s, scale));
    }

    // ------------------------------------------------------------------ items and links

    private Optional<GuideScene> scene(String target) {
        return scenes.computeIfAbsent(target, t -> GuideScene.load(t, id -> {
            ClientModel model = ClientProgress.model();
            return model == null ? null : model.sceneJson(id);
        }));
    }

    static ItemStack stackOf(FtbText.Token token) {
        if ((token.kind() == FtbText.Token.Kind.ITEM || token.kind() == FtbText.Token.Kind.ITEM_NAME)
                && GuideItems.isTagRef(token.target())) {
            return resolveTag(token.target());
        }
        return token.kind() == FtbText.Token.Kind.ENTITY ? entityIcon(token.target()) : itemStack(token.target());
    }

    /**
     * The item a {@code #tag} token shows right now: one member of the tag, turning over once a second so a tag
     * reads as "any of these" instead of silently picking the first. No member (or no such tag) shows the
     * missing stand-in, so the broken reference stays visible.
     */
    static ItemStack resolveTag(String target) {
        if (!GuideItems.isTagRef(target)) {
            return ItemStack.EMPTY;
        }
        ResourceLocation id = ResourceLocation.tryParse(target.substring(1));
        if (id == null) {
            return ClientModel.missingStack(target);
        }
        var holders = BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id));
        if (holders.isEmpty() || holders.get().size() <= 0) {
            return ClientModel.missingStack(target);
        }
        Item item = holders.get().get(GuideItems.tagIndex(System.currentTimeMillis(), holders.get().size())).value();
        return item == null ? ClientModel.missingStack(target) : new ItemStack(item);
    }

    static boolean isTagToken(FtbText.Token token) {
        return (token.kind() == FtbText.Token.Kind.ITEM || token.kind() == FtbText.Token.Kind.ITEM_NAME)
                && GuideItems.isTagRef(token.target());
    }

    private static ItemStack recipeStack(String target) {
        ItemStack item = realItemStack(target);
        return !item.isEmpty() ? item : RecipeItems.resultStack(target);
    }

    private void activate(FtbText.Token token) {
        switch (token.kind()) {
            case QUEST -> {
                ClientModel m = ClientProgress.model();
                GuideLinks.ResolvedLink resolved = resolveLinkToken(m, token.target());
                switch (resolved.kind()) {
                    case NODE -> {
                        String dest = resolved.id().isEmpty() ? nodeKey : resolved.id();
                        if (resolved.section() != null && dest.equals(nodeKey)) {
                            // a same-page anchor moves this page in place instead of reopening it
                            int index = PageDoc.matchHeadingIndex(GuidePageLayout.expandConditionals(blocks, measurer),
                                    resolved.section());
                            if (index >= 0) {
                                jumpToHeading(index);
                            }
                        } else {
                            open(this, dest, null, resolved.section());
                        }
                    }
                    case CHAPTER -> {
                        if (m != null) {
                            ClientModel.Chapter ch = m.chapters.stream()
                                    .filter(c -> c.id.equals(resolved.id())).findFirst().orElse(null);
                            if (ch != null) {
                                BookSpreadIndexScreen.open(this, BookIndexLogic.effectiveBookId(ch), ch.id);
                            }
                        }
                    }
                    case BOOK -> BookSpreadIndexScreen.open(this, resolved.id(), null);
                    default -> {
                    }
                }
            }
            case RECIPE -> showRecipes(recipeStack(token.target()));
            case OPEN_URL -> {
                if (token.target().startsWith("http://") || token.target().startsWith("https://")) {
                    PendingToasts.suspendOnce();
                    net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(token.target(), this, false);
                }
            }
            default -> {
            }
        }
    }

    private GuideLinks.ResolvedLink resolveLinkToken(@Nullable ClientModel m, String rawTarget) {
        return GuideLinks.resolveTarget(rawTarget, chapterId,
                k -> m != null && m.nodesByKey.containsKey(k),
                c -> m != null && m.chapters.stream().anyMatch(ch -> ch.id.equals(c)),
                b -> m != null && BookIndexLogic.visibleBooks(m).stream().anyMatch(vb -> vb.bookId().equals(b)));
    }

    @Nullable
    private List<Component> linkTooltip(FtbText.Token token) {
        ClientModel m = ClientProgress.model();
        if (m == null) {
            return null;
        }
        GuideLinks.ResolvedLink resolved = resolveLinkToken(m, token.target());
        switch (resolved.kind()) {
            case NODE -> {
                String dest = resolved.id().isEmpty() ? nodeKey : resolved.id();
                ClientModel.Node target = m.nodesByKey.get(dest);
                if (target == null) {
                    return null;
                }
                String entryTitle = ClientProgress.displayTitle(target).getString();
                ClientModel.Chapter ch = m.chapterOf.get(dest);
                String targetBook = ch == null ? null : BookIndexLogic.effectiveBookId(ch);
                if (targetBook != null && !targetBook.equals(bookId)) {
                    ClientModel.BookMeta bm = m.bookMeta(targetBook);
                    String bookTitle = bm != null && bm.title() != null ? bm.title() : targetBook;
                    return List.of(Component.literal(bookTitle + " › " + entryTitle).withStyle(ChatFormatting.GRAY));
                }
                return List.of(Component.literal(entryTitle).withStyle(ChatFormatting.GRAY));
            }
            case CHAPTER -> {
                ClientModel.Chapter ch = m.chapters.stream()
                        .filter(c -> c.id.equals(resolved.id())).findFirst().orElse(null);
                if (ch == null) {
                    return null;
                }
                String targetBook = BookIndexLogic.effectiveBookId(ch);
                if (targetBook != null && !targetBook.equals(bookId)) {
                    ClientModel.BookMeta bm = m.bookMeta(targetBook);
                    String bookTitle = bm != null && bm.title() != null ? bm.title() : targetBook;
                    return List.of(Component.literal(bookTitle + " › " + ch.title.getString())
                            .withStyle(ChatFormatting.GRAY));
                }
                return List.of(Component.literal(ch.title.getString()).withStyle(ChatFormatting.GRAY));
            }
            case BOOK -> {
                ClientModel.BookMeta bm = m.bookMeta(resolved.id());
                String bookTitle = bm != null && bm.title() != null ? bm.title() : resolved.id();
                return List.of(Component.literal(bookTitle).withStyle(ChatFormatting.GRAY));
            }
            default -> {
                return null;
            }
        }
    }

    private boolean hasLibraryButton(@Nullable ClientModel m, BookShell.ChromeSpec pageChrome) {
        return m != null && BookIndexLogic.visibleBooks(m).size() >= 2
                && chromeOn(pageChrome.libraryButton());
    }

    @Nullable
    private String goalHintText() {
        if (bookMeta == null || !bookMeta.softProgress() || !bookMeta.showGoalHint()
                || node == null || node.goal == null || ClientProgress.isUnknownActive(node)) {
            return null;
        }
        String text = node.goal.getString().trim();
        return text.isEmpty() ? null : text;
    }

    /** Renders the subtle one-line goal hint bar under the article header (soft_progress books only). */
    private void drawGoalHintBar(GuiGraphics g, GuidePageLayout.Rect rect, String goalText,
                                 boolean reached, boolean light, int mouseX, int mouseY) {
        int x = rect.x();
        int y = rect.y();
        int w = rect.w();
        int h = rect.h();
        int ink = reached ? Tiles.softReachedInk(light) : Ui.ACCENT;
        int bg = light
                ? (reached ? 0xD8E8E2D0 : 0xD8F3E9D6)
                : (reached ? 0xCC1E2620 : 0xCC242029);
        Ui.surface(g, x, y, w, h, Ui.R2, bg);
        Ui.outline(g, x, y, w, h, Ui.R2, Tiles.withAlpha(ink, 0.45f));
        g.fill(x + 1, y + 2, x + 3, y + h - 2, ink);
        int textX = x + 7;
        String shown;
        int textColor;
        if (reached) {
            Ui.text(g, font, "✓", textX, y + (h - 8) / 2, ink);
            textX += Ui.textWidth(font, "✓") + 4;
            shown = goalText;
            textColor = ink;
        } else {
            int cy = y + (h - 7) / 2;
            g.fill(textX, cy, textX + 1, cy + 7, ink);
            g.fill(textX + 1, cy + 1, textX + 2, cy + 6, ink);
            g.fill(textX + 2, cy + 2, textX + 3, cy + 5, ink);
            g.fill(textX + 3, cy + 3, textX + 4, cy + 4, ink);
            textX += 7;
            shown = Component.translatable("screen.kuronami_guide.goal_hint", goalText).getString();
            textColor = Ui.TEXT;
        }
        int room = Math.max(12, x + w - textX - 5);
        String fit = QuestBand.trim(font, shown, room);
        Ui.text(g, font, fit, textX, y + (h - 8) / 2, textColor);
        if (rect.contains(mouseX, mouseY) && !fit.equals(shown)) {
            hoverTip = List.of(Component.literal(shown).withStyle(ChatFormatting.GRAY));
        }
    }

    private static void showRecipes(ItemStack stack) {
        RecipeViewer viewer = RecipeViewer.Holder.get();
        if (viewer != null && !stack.isEmpty() && !ClientModel.isMissingStack(stack)) {
            viewer.showRecipes(stack);
        }
    }

    /** The item the id names, or empty when this game has no such item; the display form is {@link #itemStack}. */
    private static ItemStack realItemStack(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return ItemStack.EMPTY;
        }
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(rl).map(ItemStack::new)
                .orElse(ItemStack.EMPTY);
    }

    /**
     * The item a token shows: the real item when the id resolves, else the missing stand-in, so a pack written
     * for a mod that is not installed (or with a typo) still shows something in place of nothing.
     */
    private static ItemStack itemStack(String id) {
        ItemStack real = realItemStack(id);
        return !real.isEmpty() ? real : ClientModel.missingStack(id);
    }

    private static ItemStack entityIcon(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return ClientModel.missingEntityStack(id);
        }
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        if (type == null) {
            return ClientModel.missingEntityStack(id);
        }
        var egg = net.minecraft.world.item.SpawnEggItem.byId(type);
        return new ItemStack(egg != null ? egg : net.minecraft.world.item.Items.SPAWNER);
    }

    private static void drawItem(GuiGraphics g, ItemStack stack, int x, int y, int size) {
        if (stack.isEmpty()) {
            return;
        }
        float scale = size / 16f;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    // ------------------------------------------------------------------ input

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private boolean inBody(int y, int h) {
        return page != null && y + h > page.contentTop() && y < page.contentBottom();
    }

    /** Only the visible part of a body row inside the scissor may be clicked; the page must already be laid out. */
    private void bodyClick(int x, int y, int w, int h, Runnable action) {
        if (page == null) {
            return;
        }
        int top = Math.max(y, page.contentTop());
        int bottom = Math.min(y + h, page.contentBottom());
        if (bottom > top) {
            clicks.add(new Click(x, top, w, bottom - top, action, ItemStack.EMPTY));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (searchOverlay().isOpen()) {
            // the overlay is modal: it takes the click, wherever it lands (beside the panel closes it)
            searchOverlay().mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (lightboxTargets != null) {
            // the enlarged picture is modal in screen coordinates: its steps turn it, any other press closes
            // only it (the page behind it is untouched, in the column and the spread book alike)
            int mx = (int) mouseX;
            int my = (int) mouseY;
            if (button == 0 && lightboxNext != null && lightboxNext.contains(mx, my)) {
                ProgressFeedback.click();
                cycleLightbox(1);
                return true;
            }
            if (button == 0 && lightboxPrev != null && lightboxPrev.contains(mx, my)) {
                ProgressFeedback.click();
                cycleLightbox(-1);
                return true;
            }
            if (button == 0) {
                closeLightbox();
            }
            return true;
        }
        double lmxD = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
        double lmyD = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        int lmx = (int) Math.round(lmxD);
        int lmy = (int) Math.round(lmyD);
        if (suppressOwnBackdrop || spreadMode) {
            int fmx = spreadMode ? (int) mouseX : lmx;
            int fmy = spreadMode ? (int) mouseY : lmy;
            double fmxD = spreadMode ? mouseX : lmxD;
            double fmyD = spreadMode ? mouseY : lmyD;
            FrameRenderContext frameCtx = pressFrameContext(fmx, fmy);
            if (GuideClientApi.clickFrame(frameSpec.renderer(), frameCtx, fmxD, fmyD, button)) {
                return true;
            }
        }
        if (splitMode) {
            for (NavHit navHit : navHits) {
                if (hit(lmx, lmy, navHit.rect().x(), navHit.rect().y(),
                        navHit.rect().w(), navHit.rect().h())) {
                    navClick(navHit);
                    return true;
                }
            }
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (spreadMode && spreadDoc != null) {
            return mouseClickedSpread(spreadMouseX(mouseX), spreadMouseY(mouseY), button);
        }
        int mx = lmx;
        int my = lmy;
        if (customContext != null && customContext.x() <= mx && mx < customContext.x() + customContext.width()
                && customContext.y() <= my && my < customContext.y() + customContext.height()
                && GuideClientApi.clickPageRenderer(customContext, lmxD, lmyD, button)) {
            return true;
        }
        if (page != null && my >= page.contentTop() && my < page.contentBottom()) {
            // an embedded recipe takes any button: left and right mean recipes and uses in the viewer's own handling
            for (EmbedHit region : embedHits) {
                if (hit(mx, my, region.x(), region.hitY(), region.w(), region.h())) {
                    int localX = GuidePageLayout.embedLocal(mx, region.x(), region.scale());
                    int localY = GuidePageLayout.embedLocal(my, region.originY(), region.scale());
                    boolean handled;
                    RecipePanelStyle.pushBook(bookMeta);
                    try {
                        handled = region.recipe().mouseClicked(localX, localY, button);
                    } finally {
                        RecipePanelStyle.popBook();
                    }
                    if (handled) {
                        ProgressFeedback.click();
                        return true;
                    }
                }
            }
            // a page piece takes any button too, at part-local coordinates rebuilt from its unclipped top
            for (PartHit region : partHits) {
                if (hit(mx, my, region.x(), region.hitY(), region.row().w(), region.h())) {
                    PartContext context = partContext(region.row().target(), region.row().args());
                    if (context != null && GuideClientApi.clickPart(context,
                            mx - region.x(), my - region.originY(), button)) {
                        return true;
                    }
                }
            }
        }
        if (button != 0) {
            return false;
        }
        for (Click click : headerClicks) {
            if (hit(mx, my, click.x(), click.y(), click.w(), click.h())) {
                // each header action plays its own click once it is known to act
                click.action().run();
                return true;
            }
        }
        if (page != null && my >= page.contentTop() && my < page.contentBottom()) {
            for (Click click : clicks) {
                if (hit(mx, my, click.x(), click.y(), click.w(), click.h())) {
                    click.action().run();
                    return true;
                }
            }
            if (page.maxScroll() > 0 && mx >= page.scrollbarX() - 2 && mx <= page.scrollbarX() + 5) {
                draggingScroll = true;
                dragScrollTo(lmyD, page);
                return true;
            }
            for (SceneHit hit : sceneHits) {
                if (hit.rect().contains(mx, my)) {
                    dragScene = hit.scene();
                    scenePressX = lmxD;
                    scenePressY = lmyD;
                    return true;
                }
            }
            for (EntityHit hit : entityHits) {
                if (hit.rect().contains(mx, my)) {
                    startEntityDrag(hit.view(), mx);
                    return true;
                }
            }
            for (ModelHit hit : modelHits) {
                if (hit.rect().contains(mx, my)) {
                    startModelDrag(hit.view(), mx);
                    return true;
                }
            }
        }
        if (button == 0 && page != null && !splitMode && !page.sheet().contains(mx, my)) {
            // the header, the body, the scrollbar and the scenes above took their presses first; anything beside the
            // sheet is this page's way back, so the outside works as a button the size of the screen
            back();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (searchOverlay().isOpen()) {
            return true;
        }
        if (lightboxTargets != null) {
            return true;
        }
        double lmxD = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
        double lmyD = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        double uiStretch = uiScaleRatio > 0f ? uiScaleRatio : 1f;
        if (customContext != null) {
            double cx = spreadMode ? spreadMouseX(mouseX) : lmxD;
            double cy = spreadMode ? spreadMouseY(mouseY) : lmyD;
            double stretch = spreadMode ? Math.max(0.01f, spreadScale * uiStretch) : uiStretch;
            if (GuideClientApi.dragPageRenderer(customContext, cx, cy, button,
                    dragX / stretch, dragY / stretch)) {
                return true;
            }
        }
        if (draggingScroll && page != null) {
            dragScrollTo(lmyD, page);
            return true;
        }
        if (dragModel != null) {
            double cx = spreadMode ? spreadMouseX(mouseX) : lmxD;
            double delta = cx - modelDragLastX;
            modelDragLastX = cx;
            float turn = (float) delta * 0.7f;
            GuidePageLayout.EntitySpin spin = modelSpins.get(dragModel);
            if (spin == null) {
                spin = new GuidePageLayout.EntitySpin(modelRotation(dragModel), true, 0L);
                modelSpins.put(dragModel, spin);
            }
            spin.angle += turn;
            return true;
        }
        if (dragEntity != null) {
            // a horizontal drag turns the preview by hand; the angle it is left at is the one it keeps showing.
            // the press was taken in book coordinates, so the drag turns back the same way; with the vanilla
            // inventory orientation a rightward drag turns the model right, so the turn is subtracted.
            double cx = spreadMode ? spreadMouseX(mouseX) : lmxD;
            double delta = cx - entityDragLastX;
            entityDragLastX = cx;
            float turn = (float) delta * 0.5f;
            GuidePageLayout.EntitySpin spin = entitySpins.get(dragEntity);
            if (spin == null) {
                spin = new GuidePageLayout.EntitySpin(entityRotation(dragEntity), true, 0L);
                entitySpins.put(dragEntity, spin);
            }
            spin.angle -= turn;
            return true;
        }
        if (dragScene != null) {
            if (sceneOptionsFor(dragScene).rotate()) {
                float scale = spreadMode ? Math.max(0.01f, spreadScale * (float) uiStretch) : (float) uiStretch;
                dragScene.drag(dragX / scale, dragY / scale);
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (searchOverlay().isOpen()) {
            draggingScroll = false;
            dragScene = null;
            endEntityDrag();
            endModelDrag();
            return true;
        }
        double rawMouseX = mouseX;
        double rawMouseY = mouseY;
        if (spreadMode) {
            // the scene was pressed in the book's own coordinates: turn the release back the same way
            mouseX = spreadMouseX(mouseX);
            mouseY = spreadMouseY(mouseY);
        } else {
            mouseX = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
            mouseY = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        }
        if (customContext != null
                && GuideClientApi.releasePageRenderer(customContext, mouseX, mouseY, button)) {
            draggingScroll = false;
            dragScene = null;
            endEntityDrag();
            endModelDrag();
            return true;
        }
        draggingScroll = false;
        endEntityDrag();
        endModelDrag();
        GuideScene released = dragScene;
        dragScene = null;
        if (released != null && button == 0) {
            double moved = Math.hypot(mouseX - scenePressX, mouseY - scenePressY);
            if (moved < 4) {
                if (released.usesAnnotationPins()) {
                    int hitAnn = released.hitAnnotationAt((int) mouseX, (int) mouseY);
                    if (hitAnn >= 0) {
                        released.togglePinnedAnnotation(hitAnn);
                        ProgressFeedback.click();
                        return super.mouseReleased(rawMouseX, rawMouseY, button);
                    }
                }
                BlockState hit = released.pick((int) mouseX, (int) mouseY);
                if (hit != null && !hit.isAir() && hit.getBlock().asItem() != Items.AIR) {
                    ItemStack stack = new ItemStack(hit.getBlock().asItem());
                    String key = ItemTooltips.guideFor(stack);
                    if (key != null) {
                        // the page's own open plays the click
                        open(this, key);
                    } else {
                        ProgressFeedback.click();
                        showRecipes(stack);
                    }
                } else if (released.pinnedAnnotationIndex() >= 0) {
                    released.clearPinnedAnnotation();
                }
            }
        }
        return super.mouseReleased(rawMouseX, rawMouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaY) {
        if (searchOverlay().isOpen()) {
            searchOverlay().mouseScrolled(mouseX, mouseY, deltaY);
            return true;
        }
        if (lightboxTargets != null) {
            return true;
        }
        double lmxD = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
        double lmyD = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        int lmx = (int) Math.round(lmxD);
        int lmy = (int) Math.round(lmyD);
        if (splitMode && navPaneRect != null && navPaneRect.contains(lmx, lmy)) {
            navScroll = Math.max(0, Math.min(maxNavScroll,
                    navScroll - (int) Math.round(deltaY * 18)));
            return true;
        }
        if (spreadMode && customContext != null) {
            int mx = spreadMouseX(mouseX);
            int my = spreadMouseY(mouseY);
            if (customContext.x() <= mx && mx < customContext.x() + customContext.width()
                    && customContext.y() <= my && my < customContext.y() + customContext.height()
                    && GuideClientApi.scrollPageRenderer(customContext, mx, my, 0, deltaY)) {
                return true;
            }
        }
        if (Screen.hasControlDown()) {
            int zx = spreadMode ? spreadMouseX(mouseX) : lmx;
            int zy = spreadMode ? spreadMouseY(mouseY) : lmy;
            for (SceneHit hit : sceneHits) {
                if (hit.rect().contains(zx, zy)) {
                    com.kuronami.guide.scene.SceneOptions o = sceneOptionsFor(hit.scene());
                    if (!o.rotate() && !o.controls()) {
                        return true;
                    }
                    hit.scene().zoomBy(-deltaY);
                    return true;
                }
            }
        }
        if (spreadMode) {
            // a wheel turn is a page turn: down goes on, up goes back
            if (deltaY < 0) {
                turnSpread(1);
            } else if (deltaY > 0) {
                turnSpread(-1);
            }
            return true;
        }
        if (customContext != null
                && customContext.x() <= lmxD && lmxD < customContext.x() + customContext.width()
                && customContext.y() <= lmyD && lmyD < customContext.y() + customContext.height()
                && GuideClientApi.scrollPageRenderer(customContext, lmxD, lmyD, 0, deltaY)) {
            return true;
        }
        int max = page == null ? 0 : page.maxScroll();
        smoothScroll.wheel(deltaY, max);
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (searchOverlay().isOpen()) {
            // the overlay is modal: typed characters belong to its field
            searchOverlay().charTyped(c, modifiers);
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (lightboxTargets != null) {
            // the enlarged picture is modal too: arrows step it, Escape closes only it (never the page); this
            // comes before the search toggle so Ctrl+K cannot open the search over the picture
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT) {
                cycleLightbox(-1);
            } else if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT) {
                cycleLightbox(1);
            } else if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                closeLightbox();
            }
            return true;
        }
        if (BookKeys.ctrl(BookKeys.FULL_SEARCH, keyCode, scanCode)
                && (searchOverlay().isOpen() || chromeOn(frameSpec.chrome().search()))) {
            // checked before the overlay's own routing, so the same press that opens it also closes it
            ProgressFeedback.click();
            if (searchOverlay().isOpen()) {
                searchOverlay().close();
            } else {
                searchOverlay().open(this);
            }
            return true;
        }
        if (searchOverlay().isOpen()) {
            // the overlay is modal: every key is its field's (Escape and Enter are its own)
            searchOverlay().keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            closeToGame();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE) {
            back();
            return true;
        }
        if (customContext != null
                && GuideClientApi.keyPageRenderer(customContext, keyCode, scanCode, modifiers)) {
            return true;
        }
        if (spreadMode) {
            // a spread turns by arrow and page keys, like the arrows at its feet
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT
                    || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP) {
                turnSpread(-1);
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT
                    || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN) {
                turnSpread(1);
                return true;
            }
        }
        RecipeViewer viewer = RecipeViewer.Holder.get();
        boolean plainMod = !Screen.hasControlDown() && !Screen.hasAltDown();
        if (viewer != null && plainMod && keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_R) {
            if (tryEmbedLookup(false)) {
                return true;
            }
            ItemStack stack = recipeKeyStack();
            if (!stack.isEmpty()) {
                viewer.showRecipes(stack.copy());
                return true;
            }
        }
        if (viewer != null && plainMod && keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_U) {
            if (tryEmbedLookup(true)) {
                return true;
            }
            ItemStack stack = recipeKeyStack();
            if (!stack.isEmpty()) {
                viewer.showUses(stack.copy());
                return true;
            }
        }
        if (page != null && page.maxScroll() > 0) {
            int step = Math.max(28, (page.contentBottom() - page.contentTop()) - 32);
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN) {
                smoothScroll.moveTo(smoothScroll.target() + step, page.maxScroll());
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP) {
                smoothScroll.moveTo(smoothScroll.target() - step, page.maxScroll());
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN) {
                smoothScroll.moveTo(smoothScroll.target() + 28, page.maxScroll());
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_UP) {
                smoothScroll.moveTo(smoothScroll.target() - 28, page.maxScroll());
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_HOME) {
                smoothScroll.jumpTo(0);
                scroll = 0;
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_END) {
                smoothScroll.jumpTo(page.maxScroll());
                scroll = page.maxScroll();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        super.removed();
        if (openingExpandedScene) {
            // the full-screen scene viewer is a visit, not a close: keep the scenes, part data and book
            // look exactly as they were for the return
            openingExpandedScene = false;
            PendingToasts.flushIfNotSuspended(() -> {
            });
            return;
        }
        // the book's look and click sound never outlive this screen, even when a (possibly stale) suspension
        // skips the toast flush: a guide screen opened next re-applies its own look in init(), so restoring
        // here is always safe, and a real close must not leave the palette on an inventory or vanilla screen
        Ui.applyBookLook((ClientModel.BookMeta) null);
        ProgressFeedback.setClickSoundOverride(null);
        // the book is closed for good only when no transition suspended the flush (see PendingToasts)
        PendingToasts.flushIfNotSuspended(() -> {
            QuestToast.flushPending();
            ExperienceToast.flushPending();
            RewardToast.flushPending();
        });
        scenes.clear();
        // the page's part snapshots go with it, so a session keeps only the page on screen (2026-12-09 review C3)
        PartClient.forgetPage(nodeKey);
    }
}
