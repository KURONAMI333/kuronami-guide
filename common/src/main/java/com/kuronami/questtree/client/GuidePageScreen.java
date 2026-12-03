package com.kuronami.questtree.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.kuronami.guide.scene.GuideScene;

/**
 * The guidebook's page view: one node's description drawn as a readable page, with embedded recipes and the same links
 * as the quest sheet. The page is the "book" side of the tree and page pair; the tree stays the {@link ProgressScreen}.
 */
public final class GuidePageScreen extends Screen {

    private final String nodeKey;
    private final Screen parent;
    private ClientModel.Node node;
    private String chapterTitle = "";
    private String chapterId = "";
    private int scroll;
    private int maxScroll;
    private int pageX;
    private int pageY;
    private int pageW;
    private int pageH;
    private int contentTop;
    private int contentBottom;
    private ItemStack hoverStack = ItemStack.EMPTY;
    private final List<Click> clicks = new ArrayList<>();
    /** Scenes of this page by their place in the text, built the first time they are drawn; empty when unreadable. */
    private final Map<Integer, Optional<GuideScene>> scenes = new HashMap<>();
    private float partialTick;
    private int treeX;
    private int treeY;
    private int treeW;
    /** Height of the header's button and of a scene's control buttons. */
    private static final int BTN = 16;

    /** The quest band drawn under the title; clicks go into this page's click list. */
    private final QuestBand band = new QuestBand();
    private final QuestBand.Host bandHost = new QuestBand.Host() {
        @Override
        public void click(int x, int y, int w, int h, Runnable run) {
            addClick(x, y, w, h, run, ItemStack.EMPTY);
        }

        @Override
        public void hover(ItemStack stack) {
            hoverStack = stack;
        }

        @Override
        public void goTo(String key) {
            open(parent, key);
        }
    };

    private record Click(int x, int y, int w, int h, Runnable action, ItemStack stack) {
    }

    static {
        // scene labels wear the book's floating card instead of Ponder's black box
        com.kuronami.guide.scene.SceneUi.labelBox = (g, x, y, w, h) ->
                Ui.frame(g, x - 4, y - 4, w + 8, h + 7, Ui.R2, Ui.HAIRLINE, Ui.HAIRLINE, Ui.FLOATING);
    }

    private GuidePageScreen(Screen parent, String nodeKey) {
        super(Component.literal(""));
        this.parent = parent;
        this.nodeKey = nodeKey;
    }

    /** Opens a node as a page; an unknown or hidden node and every refusal of the book leave the screen alone. */
    public static void open(Screen parent, String nodeKey) {
        ClientModel m = ClientProgress.model();
        if (m == null || !m.nodesByKey.containsKey(nodeKey) || !ClientProgress.visible(nodeKey)) {
            return;
        }
        if (ProgressScreen.refused()) {
            return;
        }
        Minecraft.getInstance().setScreen(new GuidePageScreen(parent, nodeKey));
    }

    @Override
    protected void init() {
        ClientModel m = ClientProgress.model();
        node = m == null ? null : m.nodesByKey.get(nodeKey);
        if (node != null) {
            ClientModel.Chapter chapter = m.chapterOf.get(nodeKey);
            chapterTitle = chapter == null ? "" : chapter.title.getString();
            chapterId = chapter == null ? "" : chapter.id;
        }
        pageW = Math.min(460, width - 40);
        pageH = height - 48;
        pageX = (width - pageW) / 2;
        pageY = 20;
        contentTop = pageY + 40;
        contentBottom = pageY + pageH - 12;
        treeW = Ui.textWidth(font, Component.translatable("screen.kuronami_quest_tree.page_tree")) + 2 * Ui.S2;
        treeX = pageX + pageW - treeW - Ui.S2;
        treeY = pageY + Ui.S2;
    }

    /** The tree button and Escape both return the way the page was opened, keeping the tree's search word. */
    private void back() {
        if (parent != null) {
            Minecraft.getInstance().setScreen(parent);
        } else if (ProgressScreen.refused()) {
            // The book was locked while this page was open: leave instead of staying stuck on the page.
            Minecraft.getInstance().setScreen(null);
        } else {
            ProgressScreen.openAt(GuideLinks.pageTarget(nodeKey));
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hoverStack = ItemStack.EMPTY;
        clicks.clear();
        this.partialTick = partialTick;
        // the book's blur, ground and sheet, so the page reads as part of the book (and follows its theme and packs)
        renderBlurredBackground(partialTick);
        Tiles.ground(g, width, height, Ui.GROUND_SCRIM);
        if (GlassPanel.on()) {
            GlassPanel.render(g, GlassPanel.SHEET, GlassPanel.Kind.REGULAR, pageX, pageY, pageW, pageH, Ui.R4,
                    mouseX, mouseY);
        } else {
            Ui.floating(g, pageX, pageY, pageW, pageH, Ui.PANEL);
        }
        Ui.text(g, font, node == null ? Component.literal(nodeKey) : node.title, pageX + 8, pageY + 9, Ui.BRIGHT);
        if (!chapterTitle.isEmpty()) {
            Ui.text(g, font, chapterTitle, pageX + 8, pageY + 22, Ui.DIM);
        }
        boolean overTree = hit(mouseX, mouseY, treeX, treeY, treeW, BTN);
        Ui.surface(g, treeX, treeY, treeW, BTN, Ui.R2, overTree ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
        Ui.outline(g, treeX, treeY, treeW, BTN, Ui.R2, Ui.HAIRLINE);
        Ui.textCenter(g, font, Component.translatable("screen.kuronami_quest_tree.page_tree"), treeX + treeW / 2,
                treeY + (BTN - 8) / 2, Ui.TEXT);
        Ui.divider(g, pageX + 8, contentTop - 5, pageW - 16);
        g.enableScissor(contentTop > 0 ? pageX + 2 : 0, contentTop, pageX + pageW - 2, contentBottom);
        int y = drawBody(g, mouseX, mouseY, contentTop - scroll);
        g.disableScissor();
        maxScroll = GuideScroll.maxScroll(y, scroll, contentBottom);
        scroll = Mth.clamp(scroll, 0, maxScroll);
        if (hoverStack != null && !hoverStack.isEmpty()) {
            g.renderTooltip(font, hoverStack, mouseX, mouseY);
        }
    }

    /** Draws tokens and records click areas; returns the y just below the last line. */
    private int drawBody(GuiGraphics g, int mouseX, int mouseY, int startY) {
        if (node == null) {
            return startY;
        }
        int x = pageX + 8;
        int w = pageW - 16;
        int y = startY;
        ClientModel m = ClientProgress.model();
        if (m != null && QuestBand.has(node, m.chapterOf.get(nodeKey))) {
            // the quest band under the title: the same block as the tree's card (UI_PLAN step 1)
            y = band.render(g, bandHost, m, node, x, y, w, mouseX, mouseY, 6, true, contentTop, contentBottom) + 8;
        }
        int sceneIndex = 0;
        for (FtbText.Line line : node.description) {
            if (line.blank()) {
                y += 6;
                continue;
            }
            int cx = x;
            boolean block = false;
            for (FtbText.Token token : line.tokens()) {
                if (token.kind() == FtbText.Token.Kind.RECIPE_EMBED) {
                    if (cx > x) {
                        y += 12;
                        cx = x;
                    }
                    y += embed(g, token, x, y, mouseX, mouseY);
                    block = true;
                    continue;
                }
                if (token.kind() == FtbText.Token.Kind.SCENE) {
                    if (cx > x) {
                        y += 12;
                        cx = x;
                    }
                    y += scene(g, token, sceneIndex++, x, y, w, mouseX, mouseY);
                    block = true;
                    continue;
                }
                if (token.kind() == FtbText.Token.Kind.ITEM || token.kind() == FtbText.Token.Kind.ENTITY) {
                    ItemStack stack = token.kind() == FtbText.Token.Kind.ENTITY
                            ? entityIcon(token.target()) : itemStack(token.target());
                    if (!stack.isEmpty()) {
                        if (cx + 18 > x + w) {
                            cx = x;
                            y += 12;
                        }
                        g.renderItem(stack, cx, y);
                        hover(mouseX, mouseY, cx, y, 16, 16, stack);
                        ItemStack it = stack;
                        addClick(cx, y, 16, 16, () -> showRecipes(it), stack);
                        cx += 18;
                        continue;
                    }
                }
                boolean link = token.kind() != FtbText.Token.Kind.TEXT;
                String text = token.text();
                int room = Math.max(1, x + w - cx);
                List<net.minecraft.util.FormattedCharSequence> parts = font.split(Component.literal(text), room);
                for (int i = 0; i < parts.size(); i++) {
                    if (i > 0) {
                        cx = x;
                        y += 12;
                    }
                    int tw = font.width(parts.get(i));
                    Ui.text(g, font, parts.get(i), cx, y, link ? Ui.ACCENT : Ui.TEXT);
                    if (link) {
                        FtbText.Token.Kind kind = token.kind();
                        String target = token.target();
                        addClick(cx, y - 1, Math.max(1, tw), 11,
                                () -> activate(kind, target), ItemStack.EMPTY);
                    }
                    cx += tw;
                }
            }
            if (!block) {
                y += 12;
            }
        }
        return y;
    }

    private int embed(GuiGraphics g, FtbText.Token token, int x, int y, int mouseX, int mouseY) {
        ResourceLocation id = ResourceLocation.tryParse(token.target());
        GuideRecipe model = id == null ? null : GuideRecipeView.resolve(id).orElse(null);
        if (model == null) {
            Ui.text(g, font, token.target(), x, y, Ui.ACCENT);
            addClick(x, y - 1, Math.max(1, Ui.textWidth(font, token.target())), 11,
                    () -> activate(FtbText.Token.Kind.RECIPE, token.target()), ItemStack.EMPTY);
            return 16;
        }
        for (GuideRecipeView.Hit hit : GuideRecipeView.draw(g, font, model, x, y, 16,
                mouseX, mouseY, contentTop, contentBottom)) {
            if (hit.viewer()) {
                ItemStack stack = itemStack(hit.item());
                if (!stack.isEmpty()) {
                    hover(mouseX, mouseY, hit.x(), hit.y(), hit.w(), hit.h(), stack);
                    ItemStack it = stack;
                    addClick(hit.x(), hit.y(), hit.w(), hit.h(), () -> showRecipes(it), stack);
                }
            } else {
                String recipe = hit.recipe();
                addClick(hit.x(), hit.y(), hit.w(), hit.h(),
                        () -> activate(FtbText.Token.Kind.RECIPE, recipe), ItemStack.EMPTY);
            }
        }
        return Math.max(16, GuideRecipeLayout.height(model, 16, 2)) + 4;
    }

    /** Draws one embedded scene with its controls; a scene that cannot be read or drawn takes no room (the log says why). */
    private int scene(GuiGraphics g, FtbText.Token token, int index, int x, int y, int w, int mouseX, int mouseY) {
        Optional<GuideScene> loaded = scenes.computeIfAbsent(index, i -> GuideScene.load(token.target()));
        if (loaded.isEmpty()) {
            return 0;
        }
        GuideScene scene = loaded.get();
        // y + scroll is where the scene starts with the page at its start; -2 keeps the control row off the edge
        scene.fitTo(contentBottom - (y + scroll) - 2, contentBottom - contentTop - 2);
        boolean shown = GuideScroll.visible(y, scene.height(), contentTop, contentBottom);
        int fh = scene.frameHeight();
        Ui.frame(g, x, y, w, fh, Ui.R2, Ui.HAIRLINE, Ui.HAIRLINE, Ui.RAIL_CLOSED);
        try {
            scene.renderView(g, font, x, y, w, partialTick, shown);
        } catch (RuntimeException e) {
            // a block that cannot draw in the scene's level must not take the game down: hide the scene from now on
            com.mojang.logging.LogUtils.getLogger().warn("Guide scene {} failed to draw; hiding it", token.target(), e);
            scenes.put(index, Optional.empty());
            return 0;
        }
        sceneControls(g, scene, x, y + fh + (GuideScene.CONTROLS - BTN) / 2, w, mouseX, mouseY);
        return scene.height() + 6;
    }

    /** The row under a scene: back, replay and next as the book's icon buttons, then how far the scene has played. */
    private void sceneControls(GuiGraphics g, GuideScene scene, int x, int y, int w, int mouseX, int mouseY) {
        String[] icons = {"scene_back", "scene_replay", "scene_next"};
        Runnable[] actions = {scene::back, scene::replay, scene::next};
        int cx = x;
        for (int i = 0; i < icons.length; i++) {
            boolean over = hit(mouseX, mouseY, cx, y, BTN, BTN);
            Ui.surface(g, cx, y, BTN, BTN, Ui.R2, over ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
            Ui.raised(g, cx, y, BTN, BTN);
            Tiles.icon(g, icons[i], cx + 3, y + 3, 10, over ? Ui.BRIGHT : Ui.TEXT);
            addClick(cx, y, BTN, BTN, actions[i], ItemStack.EMPTY);
            cx += BTN + Ui.S1;
        }
        int barX = cx + Ui.S2;
        int barW = Math.max(10, x + w - barX);
        int barY = y + BTN / 2 - 1;
        Ui.surface(g, barX, barY, barW, 3, 1, Ui.HAIRLINE);
        Ui.sunken(g, barX, barY, barW, 3);
        int done = Math.round(barW * scene.progress());
        if (done > 0) {
            Ui.surface(g, barX, barY, done, 3, 1, Tiles.BLUE);
        }
        for (float k : scene.keyframes()) {
            int kx = barX + Math.round(barW * k);
            g.fill(kx, barY - 2, kx + 1, barY + 5, Ui.MUTED);
        }
    }

    @Override
    public void removed() {
        super.removed();
        // let the scenes' levels go with the screen; a reopened page reads its scenes again (picks up a resource reload)
        scenes.clear();
        // the baked block buffers are only swept when the cache is next read, so free them with the screen
        com.kuronami.guide.scene.ponder.foundation.element.WorldSectionElementImpl.releaseBuffers();
    }

    @Override
    public void tick() {
        super.tick();
        for (Optional<GuideScene> scene : scenes.values()) {
            scene.ifPresent(GuideScene::tick);
        }
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Only a row the scissor shows may be clicked or show its tooltip. */
    private void addClick(int x, int y, int w, int h, Runnable action, ItemStack stack) {
        if (GuideScroll.visible(y, h, contentTop, contentBottom)) {
            clicks.add(new Click(x, y, w, h, action, stack));
        }
    }

    private void hover(int mx, int my, int x, int y, int w, int h, ItemStack stack) {
        if (GuideScroll.visible(y, h, contentTop, contentBottom) && hit(mx, my, x, y, w, h)) {
            hoverStack = stack;
        }
    }

    private void activate(FtbText.Token.Kind kind, String target) {
        if (kind == FtbText.Token.Kind.QUEST) {
            ProgressScreen.openAt(GuideLinks.resolveQuestTarget(target, chapterId));
        } else if (kind == FtbText.Token.Kind.RECIPE) {
            ResourceLocation id = ResourceLocation.tryParse(target);
            ItemStack stack = id == null ? ItemStack.EMPTY
                    : net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id).map(ItemStack::new)
                            .orElse(ItemStack.EMPTY);
            if (!stack.isEmpty()) {
                showRecipes(stack);
            }
        } else if (kind == FtbText.Token.Kind.OPEN_URL && (target.startsWith("http://") || target.startsWith("https://"))) {
            net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(this, target);
        }
    }

    private static void showRecipes(ItemStack stack) {
        RecipeViewer viewer = RecipeViewer.Holder.get();
        if (viewer != null && !stack.isEmpty()) {
            viewer.showRecipes(stack);
        }
    }

    private static ItemStack itemStack(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return ItemStack.EMPTY;
        }
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(rl).map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    private static ItemStack entityIcon(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return ItemStack.EMPTY;
        }
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        if (type == null) {
            return ItemStack.EMPTY;
        }
        var egg = net.minecraft.world.item.SpawnEggItem.byId(type);
        return new ItemStack(egg != null ? egg : net.minecraft.world.item.Items.SPAWNER);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == 0 && hit((int) mouseX, (int) mouseY, treeX, treeY, treeW, BTN)) {
            back();
            return true;
        }
        if (button != 0 || mouseY < contentTop || mouseY >= contentBottom) {
            return false;
        }
        for (Click click : clicks) {
            if (hit((int) mouseX, (int) mouseY, click.x(), click.y(), click.w(), click.h())) {
                click.action().run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        scroll = Mth.clamp(scroll - (int) Math.round(deltaY * 12), 0, maxScroll);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            back();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
