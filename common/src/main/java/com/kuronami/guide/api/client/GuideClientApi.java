package com.kuronami.guide.api.client;

import com.google.gson.JsonObject;
import com.kuronami.guide.Constants;
import com.kuronami.guide.client.GuidePageScreen;
import com.kuronami.guide.client.PartClient;
import com.kuronami.guide.client.ProgressScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How a task or a reward registered with {@link com.kuronami.guide.api.GuideApi} looks on the quest screen.
 * <h2>What it does</h2>
 * A type another mod registers shows up in the details panel with the built-in row: the task's own item and name, and
 * a {@code have/count} on the right. This class lets that mod say what its type looks like instead, without changing
 * anything the quest itself says.
 * <pre>{@code
 * ResourceLocation level = ResourceLocation.fromNamespaceAndPath("example", "level");
 * GuideClientApi.registerTaskDisplay(level, task -> new GuideClientApi.Display(
 *         new ItemStack(Items.EXPERIENCE_BOTTLE),
 *         Component.literal("Level"),
 *         Component.literal((task.current() >= task.required() ? task.required() : task.current()) + "/" + task.required())));
 *
 * GuideClientApi.registerRewardDisplay(level, reward -> new GuideClientApi.Display(
 *         new ItemStack(Items.DIAMOND), Component.literal("Prize"), null));
 * }</pre>
 * <h2>What is passed and what comes back</h2>
 * The task or reward is taken from the book's JSON as written by the pack. The JSON is a copy: changing it changes
 * nothing in the book. A task also gets its current value and the count it needs.
 * <p>
 * A row leaves out whatever the callback does not fill: an empty icon or a null name keeps the built-in one, and a
 * null progress keeps the built-in {@code have/count}. A reward's name is drawn under its icon in the details panel,
 * where a reward table's own name goes.
 * <h2>When it goes wrong</h2>
 * An exception from a callback is caught: that look is dropped and the built-in row is drawn. The first failure of a
 * type is logged once, and that type is not asked again for the rest of the session, so a broken callback cannot fill
 * the log or slow the screen down.
 * <h2>Loading</h2>
 * Client only, and only touched from the quest screen: nothing on a dedicated server refers to this class, so it is
 * never loaded there. Register from the client side of your mod, once, before the book is opened; registering an id
 * again replaces the previous callback.
 *
 * @see com.kuronami.guide.api.GuideApi
 */
public final class GuideClientApi {

    /**
     * What one row shows. {@code icon}: empty keeps the built-in icon. {@code name}: null keeps the built-in name.
     * {@code progress}: null keeps the built-in progress; for a reward it is not drawn.
     */
    public record Display(ItemStack icon, Component name, Component progress) {

        /** Keeps every part of the built-in row. */
        public static final Display NONE = new Display(ItemStack.EMPTY, null, null);

        public Display {
            icon = icon == null ? ItemStack.EMPTY : icon;
        }

        /** Only a different icon. */
        public static Display icon(ItemStack icon) {
            return new Display(icon, null, null);
        }
    }

    /** One task as the book writes it, plus the values the row shows. */
    public record TaskView(JsonObject json, long current, long required) {
    }

    /** One reward as the book writes it. */
    public record RewardView(JsonObject json) {
    }

    /** What a task type looks like. Return {@link Display#NONE} to keep the built-in row. */
    @FunctionalInterface
    public interface TaskDisplay {
        Display display(TaskView task);
    }

    /** What a reward type looks like. Return {@link Display#NONE} to keep the built-in row. */
    @FunctionalInterface
    public interface RewardDisplay {
        Display display(RewardView reward);
    }

    private static final Map<String, TaskDisplay> TASKS = new ConcurrentHashMap<>();
    private static final Map<String, RewardDisplay> REWARDS = new ConcurrentHashMap<>();
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    /**
     * Results an addon callback already gave for one task or reward JSON object, by that object's identity
     * (2026-12-09 review): the quest screen asks every frame, and a callback's answer depends only on the JSON
     * and (for tasks) the current and required values it was handed, so the same question is not re-asked. Weak
     * keys, so a replaced book's JSON dies with its model; cleared whenever a callback is (un)registered, and
     * when it grows past {@link #MEMO_MAX}.
     */
    private static final int MEMO_MAX = 1024;
    private static final Map<JsonObject, Map<String, Display>> TASK_MEMO = new java.util.WeakHashMap<>();
    private static final Map<JsonObject, Map<String, Display>> REWARD_MEMO = new java.util.WeakHashMap<>();

    private GuideClientApi() {
    }

    private static Display memoed(Map<JsonObject, Map<String, Display>> memo, JsonObject json, String key) {
        if (json == null) {
            return null;
        }
        synchronized (memo) {
            Map<String, Display> byKey = memo.get(json);
            return byKey == null ? null : byKey.get(key);
        }
    }

    private static void memoize(Map<JsonObject, Map<String, Display>> memo, JsonObject json, String key,
                                Display display) {
        if (json == null || display == null) {
            return;
        }
        synchronized (memo) {
            if (memo.size() > MEMO_MAX) {
                memo.clear();
            }
            memo.computeIfAbsent(json, j -> new java.util.HashMap<>()).put(key, display);
        }
    }

    private static void clearMemos() {
        synchronized (TASK_MEMO) {
            TASK_MEMO.clear();
        }
        synchronized (REWARD_MEMO) {
            REWARD_MEMO.clear();
        }
    }

    /**
     * Sets how tasks of this type look. {@code id} is the same id the type was registered with on the server; a
     * handler registered again for the same id replaces the old one.
     */
    public static void registerTaskDisplay(ResourceLocation id, TaskDisplay display) {
        register(TASKS, FAILED, id, display, "task");
    }

    /**
     * Sets how rewards of this type look. {@code id} is the same id the type was registered with on the server; a
     * handler registered again for the same id replaces the old one.
     */
    public static void registerRewardDisplay(ResourceLocation id, RewardDisplay display) {
        register(REWARDS, FAILED, id, display, "reward");
    }

    /** Removes a task look, so the built-in row comes back. Returns whether one was there. */
    public static boolean unregisterTaskDisplay(String id) {
        String key = key(id);
        if (key == null) {
            return false;
        }
        FAILED.remove("task:" + key);
        clearMemos();
        return TASKS.remove(key) != null;
    }

    /** Removes a reward look, so the built-in row comes back. Returns whether one was there. */
    public static boolean unregisterRewardDisplay(String id) {
        String key = key(id);
        if (key == null) {
            return false;
        }
        FAILED.remove("reward:" + key);
        clearMemos();
        return REWARDS.remove(key) != null;
    }

    /** Whether a reward type has a display, so the screen gives a reward of that type a slot. Called by the screen. */
    public static boolean hasRewardDisplay(String type) {
        String key = REWARDS.isEmpty() ? null : key(type);
        return key != null && REWARDS.containsKey(key) && !FAILED.contains("reward:" + key);
    }

    /**
     * The look of one task row, or null when the type has no display (or its display failed), in which case the
     * screen draws the built-in row. Called by the quest screen; an addon does not need it.
     */
    public static Display taskDisplay(String type, JsonObject json, long current, long required) {
        if (TASKS.isEmpty()) {
            return null;
        }
        String key = key(type);
        TaskDisplay display = key == null || FAILED.contains("task:" + key) ? null : TASKS.get(key);
        if (display == null) {
            return null;
        }
        String memoKey = key + "|" + current + "|" + required;
        Display memoed = memoed(TASK_MEMO, json, memoKey);
        if (memoed != null) {
            return memoed;
        }
        try {
            Display shown = display.display(new TaskView(json, current, required));
            memoize(TASK_MEMO, json, memoKey, shown);
            return shown;
        } catch (RuntimeException | LinkageError ex) {
            fail(key, "task", ex);
            return null;
        }
    }

    /**
     * The look of one reward row, or null when the type has no display (or its display failed), in which case the
     * screen draws the built-in row. Called by the quest screen; an addon does not need it.
     */
    public static Display rewardDisplay(String type, JsonObject json) {
        if (REWARDS.isEmpty()) {
            return null;
        }
        String key = key(type);
        RewardDisplay display = key == null || FAILED.contains("reward:" + key) ? null : REWARDS.get(key);
        if (display == null) {
            return null;
        }
        Display memoed = memoed(REWARD_MEMO, json, key);
        if (memoed != null) {
            return memoed;
        }
        try {
            Display shown = display.display(new RewardView(json));
            memoize(REWARD_MEMO, json, key, shown);
            return shown;
        } catch (RuntimeException | LinkageError ex) {
            fail(key, "reward", ex);
            return null;
        }
    }

    // ------------------------------------------------------------------ page parts

    /** The height a piece's row keeps when measuring it threw, so the failure still draws as a visible frame. */
    public static final int PART_FAILURE_HEIGHT = 18;

    private static final Map<String, PagePart> PARTS = new ConcurrentHashMap<>();
    static final Set<String> PART_FAILURES_LOGGED = ConcurrentHashMap.newKeySet();

    /**
     * Registers one page piece: a pack then puts it on a page with a {@code {part:<id> key=value}} line and the
     * page screen measures, draws and presses it through {@link PagePart}. Registering an id again replaces the
     * piece (and lets a piece whose failure was already logged be logged afresh). Client only, like the rest of
     * this class.
     */
    public static void registerPart(ResourceLocation id, PagePart part) {
        String key = id == null ? null : id.toString();
        if (key == null || part == null) {
            Constants.LOG.warn("Page part registration needs an id and a piece (id {}, part {})", id, part);
            return;
        }
        PARTS.put(key, part);
        PART_FAILURES_LOGGED.remove(key);
    }

    /** Removes a page piece, for a reload: pages naming it draw no row for it. Returns whether one was there. */
    public static boolean unregisterPart(String id) {
        String key = key(id);
        if (key == null) {
            return false;
        }
        PART_FAILURES_LOGGED.remove(key);
        return PARTS.remove(key) != null;
    }

    /** Whether a piece is registered under this id, so the page screen gives its row a place. Called by the screen. */
    public static boolean hasPart(String id) {
        String key = key(id);
        return key != null && PARTS.containsKey(key);
    }

    /**
     * Fires a named event from the client — what a pressable piece does. The server accepts it only when the
     * event's spec allows a client origin, counts it as exactly 1, and caps the firings per player per tick;
     * anything else is dropped silently. With no connection the event goes nowhere.
     */
    public static void sendEvent(ResourceLocation event) {
        if (event == null) {
            return;
        }
        PartClient.sendEvent(event.toString());
    }

    /**
     * Asks the server again for one piece's data snapshot — the explicit refresh a piece that must stay current
     * calls instead of being re-asked on a timer. The answer lands in the context's data for the next call.
     */
    public static void requestPartData(PartContext context) {
        PartClient.requestRefresh(context);
    }

    /**
     * The height of one piece occurrence, or 0 when no piece is registered under its id (the screen then draws
     * no row). A throwing {@code measure} keeps {@link #PART_FAILURE_HEIGHT} for this layout, is logged once per
     * piece type, and is asked again next frame. Called by the page screen; an addon does not need it.
     */
    public static int measurePart(PartContext context, int maxWidth) {
        PagePart part = context == null ? null : PARTS.get(context.partId().toString());
        if (part == null) {
            return 0;
        }
        try {
            return Math.max(0, part.measure(context, maxWidth));
        } catch (RuntimeException | LinkageError ex) {
            failPart(context.partId().toString(), ex);
            return PART_FAILURE_HEIGHT;
        }
    }

    /**
     * Draws one piece occurrence; false when there is no piece or it threw (the screen then draws the empty
     * frame). A throwing {@code render} fails only this frame: it is logged once per piece type and the piece is
     * drawn again next frame. Called by the page screen; an addon does not need it.
     */
    public static boolean renderPart(PartContext context, GuiGraphics graphics, int x, int y, int width,
                                     int mouseX, int mouseY) {
        PagePart part = context == null ? null : PARTS.get(context.partId().toString());
        if (part == null) {
            return false;
        }
        try {
            part.render(context, graphics, x, y, width, mouseX, mouseY);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            failPart(context.partId().toString(), ex);
            return false;
        }
    }

    /**
     * Offers one press to one piece occurrence at part-local coordinates; whether the piece took it. A throwing
     * {@code mouseClicked} fails only this press: logged once per piece type, the press falls through. Called by
     * the page screen; an addon does not need it.
     */
    public static boolean clickPart(PartContext context, double x, double y, int button) {
        PagePart part = context == null ? null : PARTS.get(context.partId().toString());
        if (part == null) {
            return false;
        }
        try {
            return part.mouseClicked(context, x, y, button);
        } catch (RuntimeException | LinkageError ex) {
            failPart(context.partId().toString(), ex);
            return false;
        }
    }

    // ------------------------------------------------------------------ whole pages

    private static final Map<String, GuidePageRenderer> PAGE_RENDERERS = new ConcurrentHashMap<>();
    static final Set<String> PAGE_RENDERER_FAILURES_LOGGED = ConcurrentHashMap.newKeySet();

    /**
     * Registers one whole-page renderer: a node whose {@code page_type} (or a page head's
     * {@code {page_type:<id>}} line) names this id draws through it instead of the book's body text. Registering
     * an id again replaces the renderer (and lets a renderer whose failure was already logged be logged afresh).
     * Client only, like the rest of this class.
     */
    public static void registerPageRenderer(ResourceLocation id, GuidePageRenderer renderer) {
        String key = id == null ? null : id.toString();
        if (key == null || renderer == null) {
            Constants.LOG.warn("Page renderer registration needs an id and a renderer (id {}, renderer {})",
                    id, renderer);
            return;
        }
        PAGE_RENDERERS.put(key, renderer);
        PAGE_RENDERER_FAILURES_LOGGED.remove(key);
    }

    /** Removes a whole-page renderer, for a reload: pages naming it draw their ordinary body text again. */
    public static boolean unregisterPageRenderer(String id) {
        String key = key(id);
        if (key == null) {
            return false;
        }
        PAGE_RENDERER_FAILURES_LOGGED.remove(key);
        return PAGE_RENDERERS.remove(key) != null;
    }

    /** Whether a renderer is registered under this id, so the page screen hands the page over to it. */
    public static boolean hasPageRenderer(String id) {
        String key = key(id);
        return key != null && PAGE_RENDERERS.containsKey(key);
    }

    /** Whether a renderer is registered under this id. */
    public static boolean hasPageRenderer(ResourceLocation id) {
        return id != null && PAGE_RENDERERS.containsKey(id.toString());
    }

    private static GuidePageRenderer pageRendererOf(PageRenderContext context) {
        return context == null ? null : PAGE_RENDERERS.get(context.pageType().toString());
    }

    /**
     * Draws one whole page through its renderer; false when none is registered under the page's type or it
     * threw (the screen then draws the ordinary body). A throwing {@code render} fails only this frame: it is
     * logged once per renderer type and the renderer is asked again next frame. Called by the page screen.
     */
    public static boolean renderPageRenderer(PageRenderContext context, GuiGraphics graphics, int mouseX,
                                             int mouseY, float partialTick) {
        GuidePageRenderer renderer = pageRendererOf(context);
        if (renderer == null) {
            return false;
        }
        try {
            renderer.render(graphics, context, mouseX, mouseY, partialTick);
            return true;
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failPageRenderer(context.pageType().toString(), ex);
            return false;
        }
    }

    /** The same dispatch as {@link #renderPageRenderer}. */
    public static boolean renderPage(PageRenderContext context, GuiGraphics graphics, int mouseX, int mouseY,
                                     float partialTick) {
        return renderPageRenderer(context, graphics, mouseX, mouseY, partialTick);
    }

    /** Offers one press to the page's renderer; whether it took the press. A throwing renderer fails only this press. */
    public static boolean clickPageRenderer(PageRenderContext context, double x, double y, int button) {
        GuidePageRenderer renderer = pageRendererOf(context);
        if (renderer == null) {
            return false;
        }
        try {
            return renderer.mouseClicked(context, x, y, button);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failPageRenderer(context.pageType().toString(), ex);
            return false;
        }
    }

    /** Offers one drag to the page's renderer; whether it took the drag. */
    public static boolean dragPageRenderer(PageRenderContext context, double mouseX, double mouseY, int button,
                                           double dragX, double dragY) {
        GuidePageRenderer renderer = pageRendererOf(context);
        if (renderer == null) {
            return false;
        }
        try {
            return renderer.mouseDragged(context, mouseX, mouseY, button, dragX, dragY);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failPageRenderer(context.pageType().toString(), ex);
            return false;
        }
    }

    /** Offers one release to the page's renderer; whether it took the release. */
    public static boolean releasePageRenderer(PageRenderContext context, double mouseX, double mouseY, int button) {
        GuidePageRenderer renderer = pageRendererOf(context);
        if (renderer == null) {
            return false;
        }
        try {
            return renderer.mouseReleased(context, mouseX, mouseY, button);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failPageRenderer(context.pageType().toString(), ex);
            return false;
        }
    }

    /** Offers one wheel turn to the page's renderer; whether it took the turn. */
    public static boolean scrollPageRenderer(PageRenderContext context, double mouseX, double mouseY,
                                             double deltaX, double deltaY) {
        GuidePageRenderer renderer = pageRendererOf(context);
        if (renderer == null) {
            return false;
        }
        try {
            return renderer.mouseScrolled(context, mouseX, mouseY, deltaX, deltaY);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failPageRenderer(context.pageType().toString(), ex);
            return false;
        }
    }

    /** Offers one key press to the page's renderer; whether it took the press. */
    public static boolean keyPageRenderer(PageRenderContext context, int keyCode, int scanCode, int modifiers) {
        GuidePageRenderer renderer = pageRendererOf(context);
        if (renderer == null) {
            return false;
        }
        try {
            return renderer.keyPressed(context, keyCode, scanCode, modifiers);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failPageRenderer(context.pageType().toString(), ex);
            return false;
        }
    }

    private static void failPageRenderer(String key, Throwable ex) {
        if (PAGE_RENDERER_FAILURES_LOGGED.add(key)) {
            Constants.LOG.warn("Page renderer '{}' failed; the page draws its ordinary body this frame and the "
                    + "renderer is asked again: {}", key, ex.toString());
        }
    }

    // ------------------------------------------------------------------ book frames

    private static final Map<String, BookFrameRenderer> FRAME_RENDERERS = new ConcurrentHashMap<>();
    static final Set<String> FRAME_RENDERER_FAILURES = ConcurrentHashMap.newKeySet();

    /**
     * Registers one book-frame renderer: a book whose {@code frame.renderer} names this id draws its backdrop,
     * frame, foreground and presses through it. Registering an id again replaces the renderer (and lets a
     * renderer whose failure was already logged be logged afresh). Client only, like the rest of this class.
     */
    public static void registerFrameRenderer(ResourceLocation id, BookFrameRenderer renderer) {
        String key = id == null ? null : id.toString();
        if (key == null || renderer == null) {
            Constants.LOG.warn("Frame renderer registration needs an id and a renderer (id {}, renderer {})",
                    id, renderer);
            return;
        }
        FRAME_RENDERERS.put(key, renderer);
        FRAME_RENDERER_FAILURES.remove(key);
    }

    /** Removes a frame renderer, for a reload: the book draws its own frame again. Returns whether one was there. */
    public static boolean unregisterFrameRenderer(ResourceLocation id) {
        String key = key(id == null ? null : id.toString());
        if (key == null) {
            return false;
        }
        FRAME_RENDERER_FAILURES.remove(key);
        return FRAME_RENDERERS.remove(key) != null;
    }

    /** Whether a frame renderer is registered under this id and has not failed. Called by the screens. */
    public static boolean hasFrameRenderer(String id) {
        return frameRendererOf(id) != null;
    }

    private static BookFrameRenderer frameRendererOf(String id) {
        String key = key(id);
        if (key == null || FRAME_RENDERER_FAILURES.contains(key)) {
            return null;
        }
        return FRAME_RENDERERS.get(key);
    }

    /** Draws a frame renderer's backdrop; a broken renderer is dropped for the session after one warning. */
    public static void renderFrameBackdrop(String id, FrameRenderContext context) {
        BookFrameRenderer renderer = frameRendererOf(id);
        if (renderer == null || context == null) {
            return;
        }
        GuiGraphics g = context.graphics();
        com.mojang.blaze3d.vertex.PoseStack.Pose pose = pushForRenderer(g);
        try {
            renderer.renderBackdrop(context);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failFrameRenderer(id, ex);
        } finally {
            restoreAfterRenderer(g, pose);
        }
    }

    /**
     * Draws a frame renderer's frame; whether it drew one (the book then skips its own surface). A broken renderer
     * returns false and is dropped for the session after one warning.
     */
    public static boolean renderFrame(String id, FrameRenderContext context) {
        BookFrameRenderer renderer = frameRendererOf(id);
        if (renderer == null || context == null) {
            return false;
        }
        GuiGraphics g = context.graphics();
        com.mojang.blaze3d.vertex.PoseStack.Pose pose = pushForRenderer(g);
        try {
            return renderer.renderFrame(context);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failFrameRenderer(id, ex);
            return false;
        } finally {
            restoreAfterRenderer(g, pose);
        }
    }

    /** Draws a frame renderer's foreground; a broken renderer is dropped for the session after one warning. */
    public static void renderFrameForeground(String id, FrameRenderContext context) {
        BookFrameRenderer renderer = frameRendererOf(id);
        if (renderer == null || context == null) {
            return;
        }
        GuiGraphics g = context.graphics();
        com.mojang.blaze3d.vertex.PoseStack.Pose pose = pushForRenderer(g);
        try {
            renderer.renderForeground(context);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failFrameRenderer(id, ex);
        } finally {
            restoreAfterRenderer(g, pose);
        }
    }

    /** The pose the renderer starts from, after one push it may not pop itself; null without a drawing surface. */
    private static com.mojang.blaze3d.vertex.PoseStack.Pose pushForRenderer(GuiGraphics g) {
        if (g == null) {
            return null;
        }
        com.mojang.blaze3d.vertex.PoseStack.Pose pose = g.pose().last();
        g.pose().pushPose();
        return pose;
    }

    /**
     * Puts back what a throwing renderer may have left behind: the shader colour, and the pose stack down to the
     * depth it was handed (a renderer that pops below it stops at the stack's base instead of underflowing).
     */
    private static void restoreAfterRenderer(GuiGraphics g, com.mojang.blaze3d.vertex.PoseStack.Pose pose) {
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        if (g == null || pose == null) {
            return;
        }
        for (int i = 0; i < 64 && g.pose().last() != pose && !g.pose().clear(); i++) {
            g.pose().popPose();
        }
    }

    /** Offers one press to a frame renderer; whether it took it. A broken renderer is dropped after one warning. */
    public static boolean clickFrame(String id, FrameRenderContext context, double mouseX, double mouseY, int button) {
        BookFrameRenderer renderer = frameRendererOf(id);
        if (renderer == null || context == null) {
            return false;
        }
        try {
            return renderer.mouseClicked(context, mouseX, mouseY, button);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failFrameRenderer(id, ex);
            return false;
        }
    }

    private static void failFrameRenderer(String id, Throwable ex) {
        String key = key(id);
        if (key != null && FRAME_RENDERER_FAILURES.add(key)) {
            Constants.LOG.warn("Frame renderer '{}' failed; the book draws its own frame from now on: {}",
                    key, ex.toString());
        }
    }

    // ------------------------------------------------------------------ book screens

    private static final Map<String, BookScreenFactory> BOOK_SCREENS = new ConcurrentHashMap<>();
    static final Set<String> BOOK_SCREEN_FAILURES = ConcurrentHashMap.newKeySet();
    /** The book ids whose factory is running on this thread, so one factory can open another book but not itself. */
    private static final ThreadLocal<Set<String>> BOOK_SCREEN_DISPATCH =
            ThreadLocal.withInitial(java.util.HashSet::new);
    /** Remembers which book id created each custom book screen so widgets like GuideRecipeWidget inherit its theme. */
    private static final Map<Screen, String> CUSTOM_SCREEN_BOOKS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * Registers the screen one book asks for by id ({@code "screen"} in its settings). Registering an id again
     * replaces the factory (and lets one whose failure was already logged be tried afresh). Client only.
     */
    public static void registerBookScreen(ResourceLocation id, BookScreenFactory factory) {
        String key = id == null ? null : id.toString();
        if (key == null || factory == null) {
            Constants.LOG.warn("Book screen registration needs an id and a factory (id {}, factory {})", id, factory);
            return;
        }
        BOOK_SCREENS.put(key, factory);
        BOOK_SCREEN_FAILURES.remove(key);
    }

    /** Removes a book's screen, so the standard one opens again. Returns whether one was registered. */
    public static boolean unregisterBookScreen(ResourceLocation id) {
        String key = key(id == null ? null : id.toString());
        if (key == null) {
            return false;
        }
        BOOK_SCREEN_FAILURES.remove(key);
        return BOOK_SCREENS.remove(key) != null;
    }

    /** Whether a book screen is registered under this id and has not failed. Called by the opening screens. */
    public static boolean hasBookScreen(String id) {
        return bookScreenFactoryOf(id) != null;
    }

    private static BookScreenFactory bookScreenFactoryOf(String id) {
        String key = key(id);
        if (key == null || BOOK_SCREEN_FAILURES.contains(key)) {
            return null;
        }
        return BOOK_SCREENS.get(key);
    }

    /** Whether the registered custom book screen handles its own {@code open_sound} (defaults to {@code true}). */
    public static boolean bookScreenHandlesOpenSound(String id) {
        BookScreenFactory factory = bookScreenFactoryOf(id);
        if (factory == null) {
            return false;
        }
        try {
            return factory.handlesOpenSound();
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Returns the book id associated with a custom {@link BookScreenFactory} screen, or null if unrelated. */
    public static @org.jetbrains.annotations.Nullable String bookIdOfScreen(
            @org.jetbrains.annotations.Nullable Screen screen) {
        return screen == null ? null : CUSTOM_SCREEN_BOOKS.get(screen);
    }

    /**
     * Builds the screen a book's id names, or empty when none is registered (the caller opens the standard
     * screen), the factory failed already, or it returned null. A throwing factory is logged once and dropped for
     * the session; a factory that re-enters the standard opener gets the standard screen, not a second dispatch.
     * Called by the screens; an addon does not need it.
     */
    public static java.util.Optional<Screen> createBookScreen(String id, BookScreenFactory.Context context) {
        BookScreenFactory factory = bookScreenFactoryOf(id);
        if (factory == null || context == null) {
            return java.util.Optional.empty();
        }
        String dispatchKey = key(id);
        Set<String> running = BOOK_SCREEN_DISPATCH.get();
        if (dispatchKey == null || !running.add(dispatchKey)) {
            return java.util.Optional.empty();
        }
        try {
            Screen created = factory.create(context);
            if (created != null && context.bookId() != null && !context.bookId().isBlank()) {
                CUSTOM_SCREEN_BOOKS.put(created, context.bookId());
            }
            return java.util.Optional.ofNullable(created);
        } catch (VirtualMachineError ex) {
            throw ex;
        } catch (Throwable ex) {
            failBookScreen(id, ex);
            return java.util.Optional.empty();
        } finally {
            running.remove(dispatchKey);
            if (running.isEmpty()) {
                BOOK_SCREEN_DISPATCH.remove();
            }
        }
    }

    private static void failBookScreen(String id, Throwable ex) {
        String key = key(id);
        if (key != null && BOOK_SCREEN_FAILURES.add(key)) {
            Constants.LOG.warn("Book screen '{}' failed; the standard screen opens from now on: {}", key, ex.toString());
        }
    }

    // ------------------------------------------------------------------ data view

    /** Every book with a chapter, as the client currently holds it; empty before the guide data is synced. */
    public static List<GuideDataView.BookView> books() {
        return GuideDataView.books();
    }

    /** One book by id, or empty when it has no chapters or nothing is synced. */
    public static java.util.Optional<GuideDataView.BookView> book(String bookId) {
        return GuideDataView.book(bookId);
    }

    /** One entry by its global key, or empty when no such node is synced. */
    public static java.util.Optional<GuideDataView.EntryView> entry(String nodeKey) {
        return GuideDataView.entry(nodeKey);
    }

    /** Entries matching {@code query} in one book, or in every book when {@code bookId} is null. */
    public static List<GuideDataView.SearchHitView> search(String bookId, String query) {
        return GuideDataView.search(bookId, query);
    }

    /** Opens one book at its first chapter (null or blank: the library, or the only book). */
    public static void openBook(String bookId) {
        ProgressScreen.openBook(bookId == null || bookId.isBlank() ? null : bookId);
    }

    /** Opens one book at a specific chapter id (null chapter opens the remembered or first chapter). */
    public static void openBook(@org.jetbrains.annotations.Nullable String bookId,
                                @org.jetbrains.annotations.Nullable String chapterId) {
        if (chapterId == null || chapterId.isBlank()) {
            openBook(bookId);
            return;
        }
        ProgressScreen.openBookAtChapter(bookId, chapterId.strip());
    }

    /**
     * One-line client helper for book item right-click: opens {@code bookId} only on the client side and returns
     * whether the client handled the open. Safe to call from common {@code Item#use} guarded by {@code level.isClientSide}.
     */
    public static boolean openBookFromItem(@org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level,
                                           @org.jetbrains.annotations.Nullable String bookId) {
        if (level == null || !level.isClientSide) {
            return false;
        }
        openBook(bookId);
        return true;
    }

    // ------------------------------------------------------------------ entity preview customizers

    private static final Map<String, java.util.function.BiConsumer<net.minecraft.world.entity.Entity, EntityPreviewContext>>
            ENTITY_CUSTOMIZERS = new ConcurrentHashMap<>();
    private static final Set<String> ENTITY_CUSTOMIZER_FAILURES = ConcurrentHashMap.newKeySet();

    /**
     * Registers a client-side customizer run before rendering preview entities of {@code entityTypeId} inside
     * {@code {entity_view}}, {@code {model_view mode=entity}}, {@link GuideEntityWidget}, and {@link GuideModelWidget}.
     * Mods can inspect {@link EntityPreviewContext} (book/chapter/node/style/unlocked) and configure entity state or
     * {@code SynchedEntityData} (e.g. revealing a two-form mob's awakened appearance once unlocked).
     */
    public static void registerEntityPreviewCustomizer(
            ResourceLocation entityTypeId,
            java.util.function.BiConsumer<net.minecraft.world.entity.Entity, EntityPreviewContext> customizer) {
        String k = entityTypeId == null ? null : entityTypeId.toString();
        if (k == null || customizer == null) {
            Constants.LOG.warn("Entity preview customizer registration needs an entityTypeId and callback (id {}, cb {})",
                    entityTypeId, customizer);
            return;
        }
        ENTITY_CUSTOMIZERS.put(k, customizer);
        ENTITY_CUSTOMIZER_FAILURES.remove(k);
    }

    /** Removes a previously registered entity preview customizer; returns whether one was present. */
    public static boolean unregisterEntityPreviewCustomizer(ResourceLocation entityTypeId) {
        String k = entityTypeId == null ? null : entityTypeId.toString();
        if (k == null) {
            return false;
        }
        ENTITY_CUSTOMIZER_FAILURES.remove(k);
        return ENTITY_CUSTOMIZERS.remove(k) != null;
    }

    /** Applies the registered customizer for {@code entityTypeId}, if any; failures log once and never crash UI. */
    public static void applyEntityPreviewCustomizer(@org.jetbrains.annotations.Nullable String entityTypeId,
                                                    @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Entity entity,
                                                    @org.jetbrains.annotations.Nullable EntityPreviewContext context) {
        if (ENTITY_CUSTOMIZERS.isEmpty() || entity == null) {
            return;
        }
        String k = key(entityTypeId);
        if (k == null || ENTITY_CUSTOMIZER_FAILURES.contains(k)) {
            return;
        }
        var customizer = ENTITY_CUSTOMIZERS.get(k);
        if (customizer == null) {
            return;
        }
        try {
            customizer.accept(entity, context == null ? EntityPreviewContext.EMPTY : context);
        } catch (RuntimeException | LinkageError ex) {
            if (ENTITY_CUSTOMIZER_FAILURES.add(k)) {
                Constants.LOG.warn("Entity preview customizer for '{}' failed; skipping for this session: {}",
                        k, ex.toString());
            }
        }
    }

    /** Opens one entry as a page; a null or blank key opens nothing. */
    public static void openEntry(String nodeKey) {
        if (nodeKey == null || nodeKey.isBlank()) {
            return;
        }
        GuidePageScreen.open(null, nodeKey);
    }

    /** Opens the book library (or the only book). */
    public static void openLibrary() {
        GuideDataView.openLibrary();
    }

    /** Marks one entry as read, as opening it would. */
    public static void markRead(String nodeKey) {
        GuideDataView.markRead(nodeKey);
    }

    /** Pins or unpins one entry in one book's bookmarks; whether it is pinned afterwards. */
    public static boolean toggleBookmark(String bookId, String nodeKey) {
        return GuideDataView.toggleBookmark(bookId, nodeKey);
    }

    /** Asks the server to pay what one finished entry owes. */
    public static void claimRewards(String nodeKey) {
        GuideDataView.claimRewards(nodeKey);
    }

    private static void failPart(String key, Throwable ex) {
        if (PART_FAILURES_LOGGED.add(key)) {
            Constants.LOG.warn("Page part '{}' failed; its row draws as an empty frame this frame and the piece is asked again: {}",
                    key, ex.toString());
        }
    }

    private static <T> void register(Map<String, T> into, Set<String> failed, ResourceLocation id, T display, String kind) {
        String key = id == null ? null : id.toString();
        if (key == null || display == null) {
            Constants.LOG.warn("{} display registration needs an id and a handler (id {}, handler {})", kind, id, display);
            return;
        }
        into.put(key, display);
        // a type whose look failed may be fixed by a new registration, so it is asked again from then on
        failed.remove(kind + ":" + key);
        clearMemos();
    }

    private static void fail(String key, String kind, Throwable ex) {
        if (FAILED.add(kind + ":" + key)) {
            Constants.LOG.warn("{} display for '{}' failed; its rows keep the built-in look: {}", kind, key, ex.toString());
        }
    }

    /** The same namespaced form the server's registry uses, so {@code level} and {@code minecraft:level} are one id. */
    private static String key(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? null : rl.toString();
    }
}
