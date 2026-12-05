package com.kuronami.questtree.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kuronami.questtree.client.edit.EditorClipboard;
import com.kuronami.questtree.client.edit.EditorSelection;
import com.kuronami.questtree.client.edit.GridSnap;
import com.kuronami.questtree.client.edit.MoveBatch;
import com.kuronami.questtree.client.editor.ContentSchema;
import com.kuronami.questtree.network.EditorReplies;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The map editor's overlay on {@link ProgressScreen} (Guide Phase 2 Wave 2B): the node selection and its drags
 * (move, box, link), the right-click menus, the notices and the change log, and every screen the editor opens
 * (node and chapter editors, pickers, bulk size, restore, translations, restrictions, export). The screen owns
 * the map itself and dispatches the pointer and keys here; this class owns the editing gestures and reaches the
 * screen's view, model and size through {@link Host}. Its screens take the tree screen as their parent, handed
 * over as {@code host.screen()}.
 */
final class ProgressEditorOverlay {

    /** What the tree screen gives the editor. */
    interface Host {
        ClientModel model();

        ClientModel.Chapter chapter();

        float[] view(ClientModel.Chapter ch);

        boolean overMap(double mx, double my);

        /** The tree screen itself, as the parent of every editor screen this overlay opens. */
        ProgressScreen screen();

        /** Clears the screen's selected node (toggling edit mode leaves the details card). */
        void clearSelectedNode();

        Font font();

        int width();

        int height();

        int lastMouseX();

        int lastMouseY();
    }

    private static final float OVERLAY_Z = Tiles.OVERLAY_Z;

    private final Host host;

    ProgressEditorOverlay(Host host) {
        this.host = host;
    }


    // ------------------------------------------------------------------ entry points the screen calls

    /** Whether the pointer is dragging selected nodes (the screen leaves the hover alone then). */
    boolean moveDrag() {
        return editDrag == EditDrag.MOVE;
    }

    /** Whether a node is in the editor selection (its ring is drawn on the map). */
    boolean selected(String key) {
        return editSelection.contains(key);
    }

    boolean hasMenu() {
        return editorMenu != null;
    }

    /** A click while a menu shows: its row runs, anything else just closes it. */
    boolean menuClick(double mx, double my) {
        return editorMenuClick(mx, my);
    }

    /** Per frame: drops optimistic moves the server refused, and abandons gestures if editing was turned off. */
    void prune(ClientModel m) {
        EditorSession.pruneOptimistic(m, editDrag == EditDrag.MOVE && editOriginal != null
                ? editOriginal.keySet() : Set.of());
        if (!EditorSession.active() && (editorMenu != null || editDrag != EditDrag.NONE || linkFrom != null
                || !editSelection.isEmpty())) {
            // the server turned editing off under an open map: leave no half-finished gesture behind
            editSelection.clear();
            cancelEditGestures();
        }
    }

    /** A chapter change drops the pick and any gesture. */
    void resetForChapter() {
        editSelection.clear();
        cancelEditGestures();
    }

    void releaseLinkKey() {
        linkKeyHeld = false;
    }

    /** Dev tour only: select a visible node in edit mode (the map's own selection marks, not the details sheet). */
    void selectFirst(ClientModel.Chapter ch) {
        editSelection.clear();
        for (ClientModel.Node n : ch.nodes.values()) {
            if (ClientProgress.visible(n.key)) {
                editSelection.click(n.key, false);
                return;
            }
        }
    }

    /** Dev tour only: open one node's edit screen at once, the way a double click in edit mode does. */
    void openNodeEditorNow(ClientModel.Chapter ch, ClientModel.Node n) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            mc.setScreen(new NodeEditScreen(host.screen(), ch.id, n.id));
        }
    }

    /** Dev tour only: open one chapter's settings screen at once. */
    void openChapterEditorNow(ClientModel.Chapter ch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            mc.setScreen(new ChapterEditScreen(host.screen(), ch.id));
        }
    }

    /** Dev tour only: open the item and block restrictions at once. */
    void openRestrictionsNow() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            mc.setScreen(new RestrictionsEditScreen(host.screen()));
        }
    }

    // ------------------------------------------------------------------ editing (phase 2)

    private enum EditDrag { NONE, MOVE, BOX, LINK }

    private final EditorSelection editSelection = new EditorSelection();
    private EditDrag editDrag = EditDrag.NONE;
    private double editStartMx;
    private double editStartMy;
    private boolean editAdditive;
    /** Original positions of the nodes in the current drag, by global key. */
    private Map<String, double[]> editOriginal;
    private boolean editMoved;
    /** A press on an already picked node: the pick is narrowed to it on release unless the pointer moved (group drag). */
    private String editPressedKey;
    /** The node of the previous plain click and when it happened, for a double-click that opens the editor. */
    private String editClickKey;
    private long editClickAt;
    private double editBoxX0;
    private double editBoxY0;
    private double editBoxX1;
    private double editBoxY1;
    private String linkFrom;
    private boolean linkKeyHeld;
    private boolean linkArmed;
    private EditorMenu editorMenu;

    /** One row of the right-click menu. */
    private record EditorMenuEntry(Component label, boolean enabled, Runnable run) {
    }

    private static final class EditorMenu {
        final int x;
        final int y;
        final int w;
        final int h;
        final List<EditorMenuEntry> entries;

        EditorMenu(int x, int y, int w, List<EditorMenuEntry> entries) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = entries.size() * MENU_ROW + 2 * Ui.S1;
            this.entries = entries;
        }
    }

    private static final int MENU_ROW = 18;
    private static final int EDIT_NOTICE_MS = 4000;

    boolean active() {
        return EditorSession.active() && host.chapter() != null;
    }

    /** A node's drawn position: the optimistic one while its move waits for the server, else the synced one. */
    double editX(ClientModel.Node n) {
        double[] p = EditorSession.optimistic().get(n.key);
        return p == null ? n.x : p[0];
    }

    double editY(ClientModel.Node n) {
        double[] p = EditorSession.optimistic().get(n.key);
        return p == null ? n.y : p[1];
    }

    /** The gear beside the pin: E or a click turns the map into the editor and back. */
    void toggleEditor() {
        if (!EditorSession.allowed()) {
            return;
        }
        EditorSession.toggle();
        host.clearSelectedNode();
        editSelection.clear();
        cancelEditGestures();
        ProgressFeedback.click();
    }

    private ClientModel.Node nodeAt(ClientModel.Chapter ch, float[] v, double mx, double my) {
        ClientModel.Node hit = null;
        for (ClientModel.Node n : ch.nodes.values()) {
            if (!ClientProgress.visible(n.key)) {
                continue;
            }
            double sx = v[0] + editX(n) * ProgressScreen.UNIT * v[2];
            double sy = v[1] + editY(n) * ProgressScreen.UNIT * v[2];
            double half = ProgressScreen.NODE * n.size * v[2] / 2;
            // a tile off the screen cannot be under the pointer, so it is not tested either
            if (sx + half < 0 || sx - half > host.width() || sy + half < 0 || sy - half > host.height()) {
                continue;
            }
            if (Math.abs(mx - sx) <= half && Math.abs(my - sy) <= half) {
                hit = n;
            }
        }
        return hit;
    }

    /** A requirement line under the pointer: the dependent, the raw reference, and the required node's key. */
    private record Edge(String from, String ref, String toKey) {
    }

    private Edge edgeAt(ClientModel.Chapter ch, float[] v, double mx, double my) {
        ClientModel cm = host.model();
        if (cm == null) {
            return null;
        }
        Edge best = null;
        double bestD = 6;
        for (ClientModel.Node n : ch.nodes.values()) {
            if (!ClientProgress.visible(n.key)) {
                continue;
            }
            for (int i = 0; i < n.requireKeys.size(); i++) {
                String key = n.requireKeys.get(i);
                ClientModel.Node p = cm.nodesByKey.get(key);
                if (p == null || cm.chapterOf.get(key) != ch || !ClientProgress.visible(key)) {
                    continue;
                }
                double x1 = v[0] + editX(p) * ProgressScreen.UNIT * v[2];
                double y1 = v[1] + editY(p) * ProgressScreen.UNIT * v[2];
                double x2 = v[0] + editX(n) * ProgressScreen.UNIT * v[2];
                double y2 = v[1] + editY(n) * ProgressScreen.UNIT * v[2];
                // a line no part of which reaches the screen is not measured against the pointer either
                if (!MapCull.segmentVisible(x1, y1, x2, y2, 0, 0, host.width(), host.height(), 6)) {
                    continue;
                }
                double d = segmentDistance(mx, my, x1, y1, x2, y2);
                if (d < bestD) {
                    bestD = d;
                    best = new Edge(n.id, n.requires.get(i), key);
                }
            }
        }
        return best;
    }

    private static double segmentDistance(double px, double py, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len = dx * dx + dy * dy;
        if (len < 1e-6) {
            return Math.hypot(px - x1, py - y1);
        }
        double t = Math.max(0, Math.min(1, ((px - x1) * dx + (py - y1) * dy) / len));
        return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
    }

    private double mapX(float[] v, double mx) {
        return (mx - v[0]) / (ProgressScreen.UNIT * v[2]);
    }

    private double mapY(float[] v, double my) {
        return (my - v[1]) / (ProgressScreen.UNIT * v[2]);
    }

    private void cancelEditGestures() {
        if (editDrag == EditDrag.MOVE && editOriginal != null) {
            // a drag that never reached the server: the nodes go back to where they were
            EditorSession.optimistic().putAll(editOriginal);
        }
        editPressedKey = null;
        editDrag = EditDrag.NONE;
        editOriginal = null;
        editMoved = false;
        linkFrom = null;
        linkArmed = false;
        editorMenu = null;
    }

    private void openEditorMenu(double mx, double my, List<EditorMenuEntry> entries) {
        if (entries.isEmpty()) {
            editorMenu = null;
            return;
        }
        int w = 120;
        for (EditorMenuEntry e : entries) {
            w = Math.max(w, Ui.textWidth(host.font(), e.label()) + 2 * Ui.S2);
        }
        w = Math.min(w, host.width() - 8);
        int h = entries.size() * MENU_ROW + 2 * Ui.S1;
        int x = Mth.clamp((int) mx, 4, Math.max(4, host.width() - w - 4));
        int y = Mth.clamp((int) my, 4, Math.max(4, host.height() - h - 4));
        editorMenu = new EditorMenu(x, y, w, entries);
    }

    private boolean editorMenuClick(double mx, double my) {
        EditorMenu menu = editorMenu;
        if (menu == null) {
            return false;
        }
        editorMenu = null;
        for (int i = 0; i < menu.entries.size(); i++) {
            int top = menu.y + Ui.S1 + i * MENU_ROW;
            if (mx >= menu.x && mx < menu.x + menu.w && my >= top && my < top + MENU_ROW) {
                EditorMenuEntry e = menu.entries.get(i);
                if (e.enabled()) {
                    e.run().run();
                }
                return true;
            }
        }
        return true;
    }

    void renderEditorMenu(GuiGraphics g, int mouseX, int mouseY) {
        EditorMenu menu = editorMenu;
        if (menu == null) {
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z + 320);
        Ui.floating(g, menu.x, menu.y, menu.w, menu.h, Ui.FLOATING);
        Ui.outline(g, menu.x, menu.y, menu.w, menu.h, Ui.R2, Ui.HAIRLINE);
        for (int i = 0; i < menu.entries.size(); i++) {
            EditorMenuEntry e = menu.entries.get(i);
            int top = menu.y + Ui.S1 + i * MENU_ROW;
            boolean over = mouseX >= menu.x && mouseX < menu.x + menu.w && mouseY >= top && mouseY < top + MENU_ROW;
            if (over && e.enabled()) {
                Ui.surface(g, menu.x + 2, top, menu.w - 4, MENU_ROW, Ui.R1, Ui.OVERLAY_1);
            }
            Ui.text(g, host.font(), e.label(), menu.x + Ui.S2, top + (MENU_ROW - 8) / 2, e.enabled() ? Ui.TEXT : Ui.DIM);
        }
        g.pose().popPose();
    }

    void renderEditorNotices(GuiGraphics g) {
        List<EditorSession.Notice> notices = EditorSession.notices();
        if (notices.isEmpty()) {
            return;
        }
        long now = Util.getMillis();
        int shown = Math.min(4, notices.size());
        int y = host.height() - 28 - shown * 16;
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z + 280);
        for (int i = notices.size() - shown; i < notices.size(); i++) {
            EditorSession.Notice n = notices.get(i);
            long left = EDIT_NOTICE_MS - (now - n.at());
            float alpha = left < 700 ? Math.max(0, left / 700f) : 1f;
            int w = Ui.textWidth(host.font(), n.text()) + 2 * Ui.S2;
            int x = (host.width() - w) / 2;
            Ui.surface(g, x, y, w, 14, Ui.CORNER, Tiles.withAlpha(Ui.FLOATING, alpha * 0.95f));
            Ui.text(g, host.font(), n.text(), x + Ui.S2, y + 3, Tiles.withAlpha(n.error() ? Ui.TEXT_ERROR : Ui.TEXT, alpha));
            y += 16;
        }
        g.pose().popPose();
    }

    /**
     * Other operators' accepted edits, newest at the bottom (2026-10-22, p6-editor). Values only: the op becomes a word
     * and the id a title from the book this client already holds. Under the newest line sit the next undo and redo
     * steps, when the server named any, which is the hint FTB Quests sends with its change packet.
     */
    void renderEditorChangelog(GuiGraphics g) {
        if (!active()) {
            return;
        }
        List<EditorChangelog.Entry> all = EditorChangelog.recent();
        if (all.isEmpty()) {
            return;
        }
        String prefix = "screen.kuronami_quest_tree.editor.change.";
        long now = Util.getMillis();
        int shown = Math.min(EditorChangelog.SHOWN, all.size());
        ClientModel cm = host.model();
        List<Component> lines = new ArrayList<>();
        List<Boolean> dim = new ArrayList<>();
        List<Long> stamps = new ArrayList<>();
        for (int i = all.size() - shown; i < all.size(); i++) {
            EditorChangelog.Entry e = all.get(i);
            Component action = Component.translatable(prefix + EditorChangelog.action(e.op()));
            String where;
            if (!e.node().isEmpty()) {
                ClientModel.Node n = cm == null ? null : cm.nodesByKey.get(e.chapterId() + "/" + e.node());
                where = n != null ? n.title.getString() : e.node();
            } else {
                String id = e.chapterId();
                ClientModel.Chapter chapter = null;
                if (cm != null) {
                    for (ClientModel.Chapter c : cm.chapters) {
                        if (c.id.equals(id)) {
                            chapter = c;
                            break;
                        }
                    }
                }
                where = chapter != null ? chapter.title.getString() : id;
            }
            String text = Component.translatable(prefix + "line", action, where).getString();
            if (e.count() > 1) {
                text = text + Component.translatable(prefix + "count", e.count()).getString();
            }
            lines.add(Component.literal(text));
            dim.add(false);
            stamps.add(e.at());
            if (i == all.size() - 1) {
                if (!e.undoOp().isEmpty()) {
                    lines.add(Component.translatable(prefix + "undo_hint",
                            Component.translatable(prefix + EditorChangelog.action(e.undoOp()))));
                    dim.add(true);
                    stamps.add(e.at());
                }
                if (!e.redoOp().isEmpty()) {
                    lines.add(Component.translatable(prefix + "redo_hint",
                            Component.translatable(prefix + EditorChangelog.action(e.redoOp()))));
                    dim.add(true);
                    stamps.add(e.at());
                }
            }
        }
        int y = host.height() - 24 - lines.size() * 11;
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z + 280);
        for (int i = 0; i < lines.size(); i++) {
            long left = EditorChangelog.LIFE_MS - (now - stamps.get(i));
            float alpha = left < 900 ? Math.max(0, left / 900f) : 1f;
            Ui.textRight(g, host.font(), lines.get(i), host.width() - 8, y, Tiles.withAlpha(dim.get(i) ? Ui.DIM : Ui.TEXT, alpha));
            y += 11;
        }
        g.pose().popPose();
    }

    void renderEditorMapOverlay(GuiGraphics g, ClientModel.Chapter ch, float[] v, int mouseX, int mouseY) {
        if (editDrag == EditDrag.BOX) {
            double x0 = v[0] + Math.min(editBoxX0, editBoxX1) * ProgressScreen.UNIT * v[2];
            double y0 = v[1] + Math.min(editBoxY0, editBoxY1) * ProgressScreen.UNIT * v[2];
            double x1 = v[0] + Math.max(editBoxX0, editBoxX1) * ProgressScreen.UNIT * v[2];
            double y1 = v[1] + Math.max(editBoxY0, editBoxY1) * ProgressScreen.UNIT * v[2];
            g.fill((int) x0, (int) y0, (int) Math.ceil(x1), (int) Math.ceil(y1), (Ui.ACCENT & 0xFFFFFF) | 0x33000000);
            Ui.outline(g, (int) x0, (int) y0, Math.max(1, (int) Math.ceil(x1 - x0)),
                    Math.max(1, (int) Math.ceil(y1 - y0)), 0, Ui.ACCENT);
        }
        if (linkFrom != null) {
            ClientModel.Node source = host.model() == null ? null : host.model().nodesByKey.get(linkFrom);
            if (source != null) {
                float x1 = (float) (v[0] + editX(source) * ProgressScreen.UNIT * v[2]);
                float y1 = (float) (v[1] + editY(source) * ProgressScreen.UNIT * v[2]);
                g.pose().pushPose();
                g.pose().translate(0, 0, OVERLAY_Z + 30);
                ProgressScreen.drawLine(g, new ProgressScreen.LineDraw(x1, y1, mouseX, mouseY, 2.5f, 5f, Ui.ACCENT, 0, -1), true);
                ProgressScreen.drawLine(g, new ProgressScreen.LineDraw(x1, y1, mouseX, mouseY, 2.5f, 5f, Ui.ACCENT, 0, -1), false);
                g.pose().popPose();
            }
        }
    }

    // ------------------------------------------------------------------ menus and the screens they open

    private void newQuestAt(ClientModel.Chapter ch, double x, double y) {
        JsonObject node = new JsonObject();
        node.addProperty("x", GridSnap.snap(x));
        node.addProperty("y", GridSnap.snap(y));
        JsonObject args = new JsonObject();
        args.add("node", node);
        EditorSession.send(ch.id, "create_node", args);
    }

    private void editorEmptyMenu(ClientModel.Chapter ch, float[] v, double mx, double my) {
        List<EditorMenuEntry> entries = new ArrayList<>();
        double x = GridSnap.snap(mapX(v, mx));
        double y = GridSnap.snap(mapY(v, my));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.new"), true,
                () -> newQuestAt(ch, x, y)));
        EditorClipboard copy = EditorSession.clipboard();
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.paste"),
                copy != null && !copy.isEmpty(), () -> EditorSession.paste(ch.id, copy, x, y, true)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.chapter.title"), true,
                () -> openChapterEditor(ch)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.chapter.new"), true,
                () -> openNewChapter(ch)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.restrictions.title"),
                true, this::openRestrictions));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.deleted.title"), true,
                this::openDeleted));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.translations"), true,
                this::openTranslations));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.paste_image"), true,
                () -> pasteImage(ch, x, y)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.export"), true,
                () -> exportChapter(ch)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.test"), true,
                () -> confirmTest(ch)));
        openEditorMenu(mx, my, entries);
    }

    /**
     * Copies the node id as the map's own values use it (2026-10-22, p6-editor): FTB Quests copies a quest's code id
     * from the same menu, and KQT names nodes by the same id in requirement refs and translation keys.
     */
    private void copyId(ClientModel.Node n) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.keyboardHandler.setClipboard(n.id);
        EditorSession.note(Component.translatable("screen.kuronami_quest_tree.editor.copy_id.done").getString());
    }

    /**
     * Copies the selected nodes' map positions so they can be written back into a chapter: one node reads as
     * {@code x: 1} / {@code y: 2}, several read as a JSON object keyed by node id.
     */
    private void copyLayout(ClientModel.Chapter ch) {
        Map<String, double[]> positions = selectionPositions(ch);
        List<String> ids = SelectionKeys.idsIn(ch.id, editSelection.ids());
        if (ids.isEmpty()) {
            return;
        }
        StringBuilder text = new StringBuilder();
        if (ids.size() == 1) {
            double[] p = positions.get(ch.id + "/" + ids.get(0));
            if (p == null) {
                return;
            }
            text.append("x: ").append(plain(p[0])).append('\n').append("y: ").append(plain(p[1]));
        } else {
            text.append("{\n");
            boolean first = true;
            for (String id : ids) {
                double[] p = positions.get(ch.id + "/" + id);
                if (p == null) {
                    continue;
                }
                if (!first) {
                    text.append(",\n");
                }
                first = false;
                text.append("  ").append(new com.google.gson.JsonPrimitive(id)).append(": { \"x\": ")
                        .append(plain(p[0])).append(", \"y\": ").append(plain(p[1])).append(" }");
            }
            text.append("\n}");
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.keyboardHandler.setClipboard(text.toString());
        EditorSession.note(Component.translatable("screen.kuronami_quest_tree.editor.copied_layout").getString());
    }

    /** A position as a plain number: {@code 4} for a whole spot, {@code 3.5} for a half one. */
    private static String plain(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
    }

    /**
     * Adds a chapter image from a path in the clipboard (2026-10-22, p6-editor). FTB Quests' "paste image" also only
     * takes a location, not pixels: the path is written into a decoration at the clicked map spot and the chapter is
     * saved whole for that array, so the change is one revision and one undo step.
     */
    private void pasteImage(ClientModel.Chapter ch, double x, double y) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        String image = mc.keyboardHandler.getClipboard().trim();
        if (image.isEmpty()) {
            EditorSession.note(Component.translatable("screen.kuronami_quest_tree.editor.paste_image.empty").getString());
            return;
        }
        JsonObject chapter = ClientProgress.rawChapter(ch.id);
        if (chapter == null) {
            return;
        }
        JsonArray decorations = chapter.has("decorations") && chapter.get("decorations").isJsonArray()
                ? chapter.getAsJsonArray("decorations").deepCopy() : new JsonArray();
        JsonObject decoration = ContentSchema.newDecoration();
        decoration.addProperty("image", image);
        decoration.addProperty("x", GridSnap.snap(x));
        decoration.addProperty("y", GridSnap.snap(y));
        decorations.add(decoration);
        JsonObject patch = new JsonObject();
        patch.add("decorations", decorations);
        JsonObject args = new JsonObject();
        args.add("patch", patch);
        EditorSession.send(ch.id, "update_chapter", args, EditorSession.revision(ch.id), reply -> { });
    }

    /**
     * Every node a link can name, across the namespace's chapters (2026-10-22, p6-editor). A reference is
     * {@code <chapter path>/<node id>} inside one namespace, so the list is what the server's own rule accepts.
     */
    void openLinkPicker(ClientModel.Chapter ch, ClientModel.Node from) {
        ClientModel cm = host.model();
        if (cm == null) {
            return;
        }
        int colon = ch.id.indexOf(':');
        String namespace = colon < 0 ? ch.id : ch.id.substring(0, colon);
        List<EditPickers.Option> options = new ArrayList<>();
        for (ClientModel.Chapter target : cm.chapters) {
            if (!target.namespace.equals(namespace) || target == ch) {
                continue;
            }
            for (ClientModel.Node node : target.nodes.values()) {
                options.add(new EditPickers.Option(target.path + "/" + node.id,
                        Component.literal(target.title.getString() + " · " + node.title.getString()),
                        ItemStack.EMPTY));
            }
        }
        // the current chapter is offered too, with the same chapter-relative refs the server resolves
        for (ClientModel.Node node : ch.nodes.values()) {
            if (node.id.equals(from.id)) {
                continue;
            }
            options.add(new EditPickers.Option(ch.path + "/" + node.id,
                    Component.literal(ch.title.getString() + " · " + node.title.getString()), ItemStack.EMPTY));
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new EditPickerScreen(host.screen(), Component.translatable("screen.kuronami_quest_tree.editor.link_to"),
                options, false, ref -> link(ch.id, from.id, ref)));
    }

    private void link(String chapterId, String from, String to) {
        JsonObject args = new JsonObject();
        args.addProperty("from", from);
        args.addProperty("to", to);
        EditorSession.send(chapterId, "link", args);
    }

    private void openBulkSize(ClientModel.Chapter ch, ClientModel.Node node) {
        List<String> ids = new ArrayList<>();
        for (String key : editSelection.ids()) {
            int slash = key.indexOf('/');
            if (slash > 0 && key.substring(0, slash).equals(ch.id)) {
                ids.add(key.substring(slash + 1));
            }
        }
        if (!ids.contains(node.id)) {
            ids.clear();
            ids.add(node.id);
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new BulkSizeScreen(host.screen(), ch.id, ids));
    }

    private void openTranslations() {
        JsonObject langs = ClientProgress.langs();
        List<EditPickers.Option> options = new ArrayList<>();
        for (String locale : langs.keySet()) {
            options.add(new EditPickers.Option(locale, Component.literal(locale), ItemStack.EMPTY));
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new EditPickerScreen(host.screen(), Component.translatable("screen.kuronami_quest_tree.editor.translations"),
                options, false, locale -> mc.setScreen(new TranslationEditScreen(host.screen(), locale))));
    }

    private void openRestrictions() {
        EditorSession.whenIdle(() -> {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.screen == host.screen()) {
                mc.setScreen(new RestrictionsEditScreen(host.screen()));
            }
        });
    }

    private void openNodeEditor(ClientModel.Chapter ch, ClientModel.Node n) {
        EditorSession.whenIdle(() -> {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.screen == host.screen()) {
                mc.setScreen(new NodeEditScreen(host.screen(), ch.id, n.id));
            }
        });
    }

    private void openChapterEditor(ClientModel.Chapter ch) {
        EditorSession.whenIdle(() -> {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.screen == host.screen()) {
                mc.setScreen(new ChapterEditScreen(host.screen(), ch.id));
            }
        });
    }

    private void openNewChapter(ClientModel.Chapter ch) {
        int colon = ch.id.indexOf(':');
        String namespace = colon < 0 ? ch.id : ch.id.substring(0, colon);
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new NewChapterScreen(host.screen(), namespace));
    }

    void openDeleted() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new RestoreScreen(host.screen()));
    }

    private void exportChapter(ClientModel.Chapter ch) {
        exportChapter(ch, false);
    }

    private void exportChapter(ClientModel.Chapter ch, boolean force) {
        int colon = ch.id.indexOf(':');
        JsonObject args = new JsonObject();
        args.addProperty("namespace", colon < 0 ? ch.id : ch.id.substring(0, colon));
        if (force) {
            args.addProperty("force", true);
        }
        EditorSession.send(ch.id, "export", args, reply -> {
            if (!reply.ok() && reply.lines().stream()
                    .anyMatch(line -> line.startsWith(EditorReplies.EXPORT_FOLDER_EXISTS))) {
                confirmExportOverwrite(ch);
            }
        });
    }

    private void confirmExportOverwrite(ClientModel.Chapter ch) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.screen != host.screen()) {
            return;
        }
        PendingToasts.suspendOnce();
        mc.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(confirmed -> {
            mc.setScreen(host.screen());
            if (confirmed) {
                exportChapter(ch, true);
            }
        }, Component.translatable("screen.kuronami_quest_tree.editor.export"),
                Component.translatable("screen.kuronami_quest_tree.editor.export.overwrite"),
                Component.translatable("screen.kuronami_quest_tree.editor.export.replace"),
                Component.translatable("screen.kuronami_quest_tree.editor.cancel")));
    }

    private void confirmTest(ClientModel.Chapter ch) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        PendingToasts.suspendOnce();
        mc.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(confirmed -> {
            mc.setScreen(host.screen());
            if (confirmed) {
                EditorSession.send(ch.id, "test_chapter", new JsonObject());
            }
        }, Component.translatable("screen.kuronami_quest_tree.editor.test"),
                Component.literal(ch.id), Component.translatable("screen.kuronami_quest_tree.editor.test.yes"),
                Component.translatable("screen.kuronami_quest_tree.editor.cancel")));
    }

    private void editorNodeMenu(ClientModel.Node n, ClientModel.Chapter ch, double mx, double my) {
        if (!editSelection.contains(n.key)) {
            editSelection.click(n.key, false);
        }
        List<EditorMenuEntry> entries = new ArrayList<>();
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.edit"), true,
                () -> openNodeEditor(ch, n)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.duplicate"), true,
                () -> duplicateSelection(ch)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.copy"), true,
                () -> copySelection(ch)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.copy_id"), true,
                () -> copyId(n)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.copy_layout"), true,
                () -> copyLayout(ch)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.delete"), true,
                () -> deleteSelection(ch)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.link"), true,
                () -> beginLink(n.key)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.link_to"), true,
                () -> openLinkPicker(ch, n)));
        entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.size_menu"), true,
                () -> openBulkSize(ch, n)));
        if (!n.requires.isEmpty()) {
            entries.add(new EditorMenuEntry(Component.translatable("screen.kuronami_quest_tree.editor.unlink"), true,
                    () -> editorUnlinkMenu(n, ch, mx, my)));
        }
        openEditorMenu(mx, my, entries);
    }

    private void editorUnlinkMenu(ClientModel.Node n, ClientModel.Chapter ch, double mx, double my) {
        List<EditorMenuEntry> entries = new ArrayList<>();
        ClientModel cm = host.model();
        for (int i = 0; i < n.requireKeys.size(); i++) {
            String key = n.requireKeys.get(i);
            ClientModel.Node p = cm == null ? null : cm.nodesByKey.get(key);
            Component name = p == null ? Component.literal(key) : p.title;
            String ref = n.requires.get(i);
            entries.add(new EditorMenuEntry(
                    Component.translatable("screen.kuronami_quest_tree.editor.unlink.edge", name), true,
                    () -> unlink(ch, n.id, ref)));
        }
        openEditorMenu(mx, my, entries);
    }

    private void editorEdgeMenu(Edge edge, ClientModel.Chapter ch, double mx, double my) {
        ClientModel.Node target = host.model() == null ? null : host.model().nodesByKey.get(edge.toKey());
        Component name = target == null ? Component.literal(edge.toKey()) : target.title;
        openEditorMenu(mx, my, List.of(new EditorMenuEntry(
                Component.translatable("screen.kuronami_quest_tree.editor.unlink.edge", name), true,
                () -> unlink(ch, edge.from(), edge.ref()))));
    }

    private void unlink(ClientModel.Chapter ch, String from, String to) {
        JsonObject args = new JsonObject();
        args.addProperty("from", from);
        args.addProperty("to", to);
        EditorSession.send(ch.id, "unlink", args);
    }

    // ------------------------------------------------------------------ clipboard and moves

    /** Copy the picked nodes from the raw bundle JSON, keeping their relative positions. */
    private void copySelection(ClientModel.Chapter ch) {
        List<EditorClipboard.Entry> entries = new ArrayList<>();
        for (String id : SelectionKeys.idsIn(ch.id, editSelection.ids())) {
            ClientModel.Node n = host.model() == null ? null : host.model().nodesByKey.get(ch.id + "/" + id);
            if (n == null) {
                continue;
            }
            JsonObject raw = ClientProgress.rawNode(ch.id, n.id);
            if (raw != null) {
                entries.add(new EditorClipboard.Entry(n.id, editX(n), editY(n), raw));
            }
        }
        if (!entries.isEmpty()) {
            EditorSession.setClipboard(new EditorClipboard(ch.id, entries));
        }
    }

    private void pasteSelection(ClientModel.Chapter ch) {
        EditorClipboard copy = EditorSession.clipboard();
        if (copy == null || copy.isEmpty()) {
            return;
        }
        float[] v = host.view(ch);
        if (host.overMap(host.lastMouseX(), host.lastMouseY())) {
            EditorSession.paste(ch.id, copy, GridSnap.snap(mapX(v, host.lastMouseX())), GridSnap.snap(mapY(v, host.lastMouseY())), true);
        } else {
            EditorSession.paste(ch.id, copy, copy.minX() + 1, copy.minY() + 1, true);
        }
    }

    void duplicateSelection(ClientModel.Chapter ch) {
        copySelection(ch);
        EditorClipboard copy = EditorSession.clipboard();
        if (copy != null && !copy.isEmpty()) {
            EditorSession.paste(ch.id, copy, copy.minX() + 1, copy.minY() + 1, true);
        }
    }

    private void deleteSelection(ClientModel.Chapter ch) {
        JsonArray ids = new JsonArray();
        for (String id : SelectionKeys.idsIn(ch.id, editSelection.ids())) {
            ids.add(id);
        }
        if (!ids.isEmpty()) {
            JsonObject args = new JsonObject();
            args.add("ids", ids);
            EditorSession.send(ch.id, "delete_nodes", args);
        }
        editSelection.clear();
    }

    private Map<String, double[]> selectionPositions(ClientModel.Chapter ch) {
        Map<String, double[]> out = new LinkedHashMap<>();
        ClientModel cm = host.model();
        for (String key : editSelection.ids()) {
            ClientModel.Node n = cm == null ? null : cm.nodesByKey.get(key);
            if (n != null) {
                out.put(key, new double[]{editX(n), editY(n)});
            }
        }
        return out;
    }

    private void beginMove(ClientModel.Chapter ch) {
        editOriginal = selectionPositions(ch);
        editDrag = EditDrag.MOVE;
        editMoved = false;
        editStartMx = host.lastMouseX();
        editStartMy = host.lastMouseY();
    }

    /** The menu's "Link from here": the source is fixed, the next click on a node is the one that requires it. */
    private void beginLink(String key) {
        linkFrom = key;
        linkArmed = true;
        editDrag = EditDrag.NONE;
    }

    private void finishLink(ClientModel.Chapter ch, double mx, double my) {
        float[] v = host.view(ch);
        ClientModel.Node target = nodeAt(ch, v, mx, my);
        ClientModel.Node source = linkFrom == null || host.model() == null ? null : host.model().nodesByKey.get(linkFrom);
        if (target != null && source != null && !target.key.equals(source.key)) {
            // the node under the pointer requires the node the drag started on
            JsonObject args = new JsonObject();
            args.addProperty("from", target.id);
            args.addProperty("to", source.id);
            EditorSession.send(ch.id, "link", args);
        }
        linkFrom = null;
        linkArmed = false;
        editDrag = EditDrag.NONE;
    }

    private void commitMove(ClientModel.Chapter ch, Map<String, double[]> original, Map<String, double[]> target) {
        if (target.isEmpty()) {
            return;
        }
        MoveBatch batch = new MoveBatch(original, target);
        batch.apply(EditorSession.optimistic());
        JsonArray moves = new JsonArray();
        for (Map.Entry<String, double[]> e : target.entrySet()) {
            String key = e.getKey();
            if (!key.startsWith(ch.id + "/")) {
                continue;
            }
            JsonObject move = new JsonObject();
            move.addProperty("id", key.substring(ch.id.length() + 1));
            move.addProperty("x", e.getValue()[0]);
            move.addProperty("y", e.getValue()[1]);
            moves.add(move);
        }
        if (moves.isEmpty()) {
            return;
        }
        JsonObject args = new JsonObject();
        args.add("nodes", moves);
        // one op, one revision and one undo step for the whole drag; a refusal puts every node back
        EditorSession.send(ch.id, "move_nodes", args, reply -> {
            if (!reply.ok()) {
                batch.rollback(EditorSession.optimistic());
            }
        });
    }

    private void finishMove(ClientModel.Chapter ch) {
        if (!editMoved && editPressedKey != null) {
            editSelection.click(editPressedKey, false);
        }
        editPressedKey = null;
        if (editMoved && editOriginal != null) {
            Map<String, double[]> target = new LinkedHashMap<>();
            for (String key : editOriginal.keySet()) {
                double[] p = EditorSession.optimistic().get(key);
                if (p != null) {
                    target.put(key, p.clone());
                }
            }
            commitMove(ch, editOriginal, target);
        }
        editDrag = EditDrag.NONE;
        editOriginal = null;
        editMoved = false;
    }

    private void nudgeSelection(ClientModel.Chapter ch, int dx, int dy, int step) {
        Map<String, double[]> original = selectionPositions(ch);
        Map<String, double[]> target = new LinkedHashMap<>();
        for (Map.Entry<String, double[]> e : original.entrySet()) {
            target.put(e.getKey(), new double[]{e.getValue()[0] + dx * step, e.getValue()[1] + dy * step});
        }
        commitMove(ch, original, target);
    }

    private void finishBox(ClientModel.Chapter ch) {
        float[] v = host.view(ch);
        EditorSelection.Rect rect = EditorSelection.Rect.of(editBoxX0, editBoxY0, editBoxX1, editBoxY1);
        List<EditorSelection.Hit> hits = new ArrayList<>();
        for (ClientModel.Node n : ch.nodes.values()) {
            if (ClientProgress.visible(n.key)) {
                double half = ProgressScreen.NODE * n.size / (double) ProgressScreen.UNIT / 2;
                hits.add(new EditorSelection.Hit(n.key, editX(n), editY(n), half, half));
            }
        }
        editSelection.box(rect, hits, editAdditive);
        editDrag = EditDrag.NONE;
    }

    // ------------------------------------------------------------------ input (the screen dispatches to these)

    /** Right click on the map: the node's menu, the edge's unlink menu, or the empty map's menu. */
    void rightClickMenu(double mx, double my, ClientModel.Chapter ch) {
        float[] v = host.view(ch);
        ClientModel.Node hit = nodeAt(ch, v, mx, my);
        if (hit != null) {
            editorNodeMenu(hit, ch, mx, my);
        } else {
            Edge edge = edgeAt(ch, v, mx, my);
            if (edge != null) {
                editorEdgeMenu(edge, ch, mx, my);
            } else {
                editorEmptyMenu(ch, v, mx, my);
            }
        }
    }

    /**
     * Left click on the map in edit mode. True when the click was the editor's; false only when it picked
     * nothing, which clears the selection and leaves the click to the map (minimap, pan).
     */
    boolean leftClick(double mx, double my, ClientModel.Chapter ch) {
        float[] v = host.view(ch);
        ClientModel.Node hit = nodeAt(ch, v, mx, my);
        if (linkArmed && linkFrom != null) {
            // "Link from here" picked the source; this click picks the node that will require it
            finishLink(ch, mx, my);
            return true;
        }
        if (linkKeyHeld) {
            if (hit != null) {
                linkFrom = hit.key;
                editDrag = EditDrag.LINK;
            }
            return true;
        }
        if (hit != null) {
            long now = Util.getMillis();
            if (!Screen.hasControlDown() && hit.key.equals(editClickKey) && now - editClickAt < 350) {
                editClickKey = null;
                openNodeEditor(ch, hit);
                return true;
            }
            editClickKey = hit.key;
            editClickAt = now;
            boolean ctrl = Screen.hasControlDown();
            if (!ctrl && editSelection.contains(hit.key)) {
                editPressedKey = hit.key;
            } else {
                editSelection.click(hit.key, ctrl);
                editPressedKey = null;
            }
            if (!editSelection.contains(hit.key)) {
                return true;
            }
            beginMove(ch);
            editStartMx = mx;
            editStartMy = my;
            return true;
        }
        if (Screen.hasShiftDown()) {
            editDrag = EditDrag.BOX;
            editAdditive = Screen.hasControlDown();
            editBoxX0 = mapX(v, mx);
            editBoxY0 = mapY(v, my);
            editBoxX1 = editBoxX0;
            editBoxY1 = editBoxY0;
            return true;
        }
        editSelection.clear();
        return false;
    }

    /** Left-button drag in edit mode: move the picked nodes, or grow the box. */
    boolean dragged(double mx, double my, int button, ClientModel.Chapter ch) {
        if (editDrag == EditDrag.NONE || ch == null || button != 0) {
            return false;
        }
        float[] v = host.view(ch);
        if (editDrag == EditDrag.MOVE && editOriginal != null) {
            if (!editMoved && Math.hypot(mx - editStartMx, my - editStartMy) > 3) {
                editMoved = true;
            }
            double gx = GridSnap.dragDelta(mx - editStartMx, v[2], ProgressScreen.UNIT, !Screen.hasAltDown());
            double gy = GridSnap.dragDelta(my - editStartMy, v[2], ProgressScreen.UNIT, !Screen.hasAltDown());
            if (editMoved) {
                for (Map.Entry<String, double[]> e : editOriginal.entrySet()) {
                    EditorSession.optimistic().put(e.getKey(),
                            new double[]{e.getValue()[0] + gx, e.getValue()[1] + gy});
                }
            }
        } else if (editDrag == EditDrag.BOX) {
            editBoxX1 = mapX(v, mx);
            editBoxY1 = mapY(v, my);
        }
        return true;
    }

    /** Left-button release ends the edit drag (move, box or link). */
    boolean released(double mx, double my, ClientModel.Chapter ch) {
        if (editDrag == EditDrag.NONE || ch == null) {
            return false;
        }
        EditDrag was = editDrag;
        if (was == EditDrag.MOVE) {
            finishMove(ch);
        } else if (was == EditDrag.BOX) {
            finishBox(ch);
        } else if (was == EditDrag.LINK) {
            finishLink(ch, mx, my);
        }
        return true;
    }

    /**
     * Edit-mode keys. The screen checks the duplicate mapping itself first (BookKeysTest pins that call in
     * ProgressScreen.java), so it is not repeated here. True when the key was the editor's.
     */
    boolean keyPressed(int key, int scan, ClientModel.Chapter ech) {
        if (ech != null && (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
                || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) && editSelection.ids().size() == 1) {
            ClientModel.Node n = host.model() == null ? null : host.model().nodesByKey.get(editSelection.ids().get(0));
            if (n != null) {
                openNodeEditor(ech, n);
                return true;
            }
        }
        if (ech != null && Screen.hasControlDown()) {
            if (BookKeys.ctrl(BookKeys.SELECT_ALL, key, scan)) {
                java.util.List<String> all = ech.nodes.values().stream()
                        .filter(n -> ClientProgress.visible(n.key)).map(n -> n.key).toList();
                editSelection.selectAll(all);
                return true;
            }
            if (BookKeys.ctrl(BookKeys.COPY, key, scan)) {
                copySelection(ech);
                return true;
            }
            if (BookKeys.ctrl(BookKeys.PASTE, key, scan)) {
                pasteSelection(ech);
                return true;
            }
            if (BookKeys.ctrl(BookKeys.UNDO, key, scan) && !Screen.hasShiftDown()) {
                EditorSession.send(ech.id, "undo", new JsonObject());
                editSelection.clear();
                return true;
            }
            if (BookKeys.ctrl(BookKeys.REDO, key, scan)
                    || BookKeys.ctrl(BookKeys.UNDO, key, scan) && Screen.hasShiftDown()) {
                EditorSession.send(ech.id, "redo", new JsonObject());
                editSelection.clear();
                return true;
            }
        }
        if (BookKeys.plain(BookKeys.DELETE, key, scan) && ech != null) {
            deleteSelection(ech);
            return true;
        }
        if (BookKeys.plain(BookKeys.LINK, key, scan)) {
            linkKeyHeld = true;
            return true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            if (linkFrom != null || editDrag != EditDrag.NONE) {
                cancelEditGestures();
                return true;
            }
            if (!editSelection.isEmpty()) {
                editSelection.clear();
                return true;
            }
        }
        if (ech != null && !editSelection.isEmpty() && switch (key) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT,
                 org.lwjgl.glfw.GLFW.GLFW_KEY_UP, org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN -> true;
            default -> false;
        }) {
            int step = Screen.hasShiftDown() ? 5 : 1;
            int dx = key == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT ? -1 : key == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT ? 1 : 0;
            int dy = key == org.lwjgl.glfw.GLFW.GLFW_KEY_UP ? -1 : key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN ? 1 : 0;
            nudgeSelection(ech, dx, dy, step);
            return true;
        }
        return false;
    }

}
