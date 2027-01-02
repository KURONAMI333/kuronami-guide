package com.kuronami.guide.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The full-text search laid over the book (Ctrl+K): one borderless field and a ranked list of pages whose title,
 * chapter, subtitle, items or body carry the words. While open it takes every key, click and wheel turn, so the map
 * and the page underneath stay where they are; Escape closes it and the screen behind is untouched.
 */
final class GuideSearchOverlay {

    /** Rows on the list at once; a longer list turns with the wheel and PageUp/PageDown. */
    private static final int VISIBLE_ROWS = 8;
    /** Height of one result row: the page's name and chapter, then the body line underneath. */
    private static final int ROW_H = 30;
    /** Height of the borderless query row at the top of the panel. */
    private static final int FIELD_H = 24;
    /** Height reserved for the quiet overflow counter when more matches exist than the cap. */
    private static final int OVERFLOW_H = 14;
    /** Widest the overlay grows to; on a narrow screen it keeps a gutter to each side. */
    private static final int MAX_W = 380;
    /** Above the screens' own overlays, tooltips and the confirm card. */
    private static final float Z = Tiles.OVERLAY_Z + 500;

    private final Font font;
    /** Opens the chosen node; the owner decides whether to open a page or focus it on the tree. */
    private final Consumer<String> opener;
    private final Component placeholder = Component.translatable("screen.kuronami_guide.search_all");

    private EditBox field;
    /** Every visible node in the model, built once per opening; the query narrows and ranks this list. */
    private List<GuideSearchModal.Entry> entries = List.of();
    private List<GuideSearchModal.Hit> hits = List.of();
    private int overflow;
    private boolean open;
    private int selected;
    /** First row on the list, scrolled by the wheel and PageUp/PageDown. */
    private int firstRow;
    /** Last pointer position seen while open, so only actual pointer motion steals focus from keyboard navigation. */
    private int lastMouseX = Integer.MIN_VALUE;
    private int lastMouseY = Integer.MIN_VALUE;

    // geometry of the last frame, read by the mouse between frames
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int boxX;
    private int boxY;
    private int boxW;
    private int listY;
    private int listH;
    private int emptyY;
    private int overflowY;

    GuideSearchOverlay(Font font, Consumer<String> opener) {
        this.font = font;
        this.opener = opener;
    }

    boolean isOpen() {
        return open;
    }

    /** Opens the overlay over the owner's screen: the owner's fields lose the keys, the field here takes them. */
    void open(Screen owner) {
        openWithQuery(owner, "");
    }

    /** Opens the overlay and fills an initial query (used by scripted inspection). */
    void openWithQuery(Screen owner, String initialQuery) {
        entries = buildEntries();
        if (field == null) {
            field = new EditBox(font, 0, 0, 100, 9, placeholder);
            field.setBordered(false);
            field.setMaxLength(120);
            field.setResponder(this::onQuery);
        }
        // refresh text colour on every opening so switching themes (Codex <-> Tome) never keeps stale ink
        field.setTextColor(Ui.TEXT);
        String text = initialQuery == null ? "" : initialQuery;
        field.setValue(text);
        onQuery(text);
        selected = 0;
        firstRow = 0;
        lastMouseX = Integer.MIN_VALUE;
        lastMouseY = Integer.MIN_VALUE;
        open = true;
        owner.setFocused(null);
        field.setFocused(true);
    }

    /** Back to the screen exactly as it was; nothing under the overlay was touched while it was open. */
    void close() {
        open = false;
    }

    /** The searchable nodes: visible nodes of every non-hidden chapter, including subtitle, chapter and item specs. */
    private static List<GuideSearchModal.Entry> buildEntries() {
        ClientModel m = ClientProgress.model();
        if (m == null) {
            return List.of();
        }
        List<GuideSearchModal.Entry> out = new ArrayList<>();
        for (ClientModel.Node node : m.nodesByKey.values()) {
            ClientModel.Chapter chapter = m.chapterOf.get(node.key);
            if (chapter == null || ClientProgress.chapterHidden(chapter.id)
                    || ClientProgress.chapterAlwaysHidden(chapter.id)) {
                continue;
            }
            if (!ClientProgress.visible(node.key)) {
                continue;
            }
            boolean unknown = ClientProgress.isUnknownActive(node);
            String title = ClientProgress.displayTitle(node).getString();
            String chapterTitle = chapter.title.getString();
            StringBuilder extra = new StringBuilder();
            if (unknown) {
                appendFolded(extra, title);
                appendFolded(extra, chapterTitle);
                out.add(new GuideSearchModal.Entry(node.key, title, chapterTitle, extra.toString(), "", ""));
                continue;
            }
            StringBuilder itemNames = new StringBuilder();
            if (!node.icon.isEmpty()) {
                appendFolded(itemNames, node.icon.getHoverName().getString());
            }
            extra.append(node.searchText());
            String liveFlat = GuideSearch.flatten(node.descriptionText, PageTargets::resolveLiveItemName);
            if (!liveFlat.isEmpty()) {
                appendFolded(extra, liveFlat);
            }
            if (!itemNames.isEmpty()) {
                appendFolded(extra, itemNames.toString());
            }
            appendFolded(extra, chapterTitle);
            if (node.subtitle != null) {
                appendFolded(extra, node.subtitle.getString());
            }
            for (ClientModel.Task task : node.tasks) {
                if (!task.skipped) {
                    appendFolded(extra, task.itemSpec());
                    appendFolded(itemNames, task.itemSpec());
                }
            }
            String body = GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName);
            if (body.isEmpty() && node.subtitle != null) {
                body = node.subtitle.getString();
            }
            out.add(new GuideSearchModal.Entry(node.key, title, chapterTitle, extra.toString(), body,
                    itemNames.toString()));
        }
        return out;
    }

    private static void appendFolded(StringBuilder out, String raw) {
        String folded = GuideSearch.normalizeQuery(raw);
        if (!folded.isEmpty()) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(folded);
        }
    }

    /** {@code setValue} does not run the responder, so opening calls the query handler once itself. */
    private void onQuery(String value) {
        GuideSearchModal.Result result = GuideSearchModal.searchResult(entries, value, GuideSearchModal.LIMIT);
        hits = result.hits();
        overflow = result.overflow();
        selected = 0;
        firstRow = 0;
    }

    // ------------------------------------------------------------------ input (modal: everything is consumed)

    boolean keyPressed(int key, int scan, int modifiers) {
        switch (key) {
            case InputConstants.KEY_ESCAPE -> {
                ProgressFeedback.click();
                close();
                return true;
            }
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                openSelected();
                return true;
            }
            case InputConstants.KEY_UP -> {
                step(-1);
                return true;
            }
            case InputConstants.KEY_DOWN -> {
                step(1);
                return true;
            }
            case InputConstants.KEY_PAGEUP -> {
                jump(-VISIBLE_ROWS);
                return true;
            }
            case InputConstants.KEY_PAGEDOWN -> {
                jump(VISIBLE_ROWS);
                return true;
            }
            default -> {
                // the field takes typing, cursor keys in the word, copy and paste; nothing reaches the screen behind
                field.keyPressed(GuiCompat.keyEvent(key, scan, modifiers));
                return true;
            }
        }
    }

    boolean charTyped(char c, int modifiers) {
        field.charTyped(new net.minecraft.client.input.CharacterEvent(c));
        return true;
    }

    boolean mouseClicked(double mx, double my, int button) {
        if (mx < panelX || mx >= panelX + panelW || my < panelY || my >= panelY + panelH) {
            ProgressFeedback.click();
            close();
            return true;
        }
        if (my >= boxY && my < boxY + FIELD_H) {
            field.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(mx, my, new net.minecraft.client.input.MouseButtonInfo(button, 0)), false);
            return true;
        }
        if (button == 0 && my >= listY && my < listY + listH && !hits.isEmpty()) {
            int index = firstRow + (int) ((my - listY) / ROW_H);
            if (index >= 0 && index < hits.size()) {
                selected = index;
                // the target's own open (a page or the map) plays the click, so selecting here stays silent
                openSelected();
            }
        }
        return true;
    }

    boolean mouseScrolled(double mx, double my, double scrollY) {
        int max = Math.max(0, hits.size() - VISIBLE_ROWS);
        firstRow = Math.clamp(firstRow - (int) Math.round(scrollY), 0, max);
        return true;
    }

    /** The chosen target opens through the owner's callback after the overlay closes. */
    private void openSelected() {
        if (hits.isEmpty() || selected < 0 || selected >= hits.size()) {
            return;
        }
        String key = hits.get(selected).key();
        close();
        opener.accept(key);
    }

    private void step(int delta) {
        if (hits.isEmpty()) {
            return;
        }
        selected = Math.floorMod(selected + delta, hits.size());
        keepSelectedVisible();
    }

    private void jump(int delta) {
        if (hits.isEmpty()) {
            return;
        }
        selected = Math.clamp(selected + delta, 0, hits.size() - 1);
        keepSelectedVisible();
    }

    private void keepSelectedVisible() {
        if (selected < firstRow) {
            firstRow = selected;
        } else if (selected >= firstRow + VISIBLE_ROWS) {
            firstRow = selected - VISIBLE_ROWS + 1;
        }
        firstRow = Math.clamp(firstRow, 0, Math.max(0, hits.size() - VISIBLE_ROWS));
    }

    // ------------------------------------------------------------------ rendering

    void render(GuiGraphicsExtractor g, int screenW, int screenH, int mouseX, int mouseY) {
        if (!open || field == null) {
            return;
        }
        panelW = Math.min(MAX_W, Math.max(220, screenW - 2 * Ui.S3));
        panelX = (screenW - panelW) / 2;
        int pad = Ui.S2 + 2;
        boxX = panelX + pad;
        boxW = panelW - 2 * pad;
        boolean queryEmpty = field.getValue().isEmpty();
        int maxRows = Math.max(3, Math.min(VISIBLE_ROWS, (screenH - 96) / ROW_H));
        int rows = Math.min(hits.size(), maxRows);
        listH = rows * ROW_H;

        int contentH = FIELD_H;
        if (!queryEmpty) {
            contentH += 9;
            if (hits.isEmpty()) {
                contentH += 14;
            } else {
                contentH += listH;
                if (overflow > 0) {
                    contentH += OVERFLOW_H;
                }
            }
        }
        panelH = contentH + 2 * pad;
        panelY = Math.clamp((screenH - panelH) / 3, Ui.S3, Math.max(Ui.S3, screenH - panelH - Ui.S3));
        boxY = panelY + pad;

        int dividerY = 0;
        emptyY = -1;
        listY = -1;
        overflowY = -1;
        int y = boxY + FIELD_H;
        if (!queryEmpty) {
            dividerY = y + 3;
            y = dividerY + 6;
            if (hits.isEmpty()) {
                emptyY = y + 2;
            } else {
                listY = y;
                y += listH;
                if (overflow > 0) {
                    overflowY = y + 3;
                }
            }
        }

        g.pose().pushMatrix();
        g.pose().translate(0, 0);
        g.fill(0, 0, screenW, screenH, Ui.GROUND_SCRIM);
        Ui.floating(g, panelX, panelY, panelW, panelH, Ui.PANEL);
        Ui.outline(g, panelX, panelY, panelW, panelH, Ui.R4, Ui.HAIRLINE);
        if (queryEmpty) {
            Ui.text(g, font, placeholder, boxX + 2, boxY + (FIELD_H - 8) / 2, Ui.DIM);
        }
        field.setX(boxX + 2);
        field.setY(boxY + (FIELD_H - 9) / 2);
        field.setWidth(boxW - 4);
        field.setHeight(9);
        GuiCompat.renderWidget(g, field, mouseX, mouseY, 0);
        if (dividerY > 0) {
            Ui.divider(g, boxX, dividerY, boxW);
        }
        if (listY >= 0) {
            renderRows(g, rows, mouseX, mouseY);
        } else if (emptyY >= 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.search_empty"),
                    boxX + 2, emptyY, Ui.DIM);
        }
        if (overflowY >= 0) {
            Ui.textRight(g, font, "+" + overflow, boxX + boxW - 2, overflowY, Ui.DIM);
        }
        g.pose().popMatrix();
    }

    private void renderRows(GuiGraphicsExtractor g, int rows, int mouseX, int mouseY) {
        ClientModel model = ClientProgress.model();
        int rowX = boxX;
        int rowW = boxW;
        boolean mouseMoved = lastMouseX != Integer.MIN_VALUE && (mouseX != lastMouseX || mouseY != lastMouseY);
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        if (mouseMoved && mouseX >= rowX && mouseX < rowX + rowW && mouseY >= listY && mouseY < listY + listH) {
            int hovered = firstRow + (mouseY - listY) / ROW_H;
            if (hovered >= 0 && hovered < hits.size()) {
                selected = hovered;
            }
        }
        for (int i = firstRow; i < firstRow + rows && i < hits.size(); i++) {
            int rowY = listY + (i - firstRow) * ROW_H;
            boolean sel = i == selected;
            if (sel) {
                Ui.surface(g, rowX, rowY, rowW, ROW_H - 2, Ui.R3, Ui.OVERLAY_2);
            }
            GuideSearchModal.Hit hit = hits.get(i);
            ClientModel.Node node = model == null ? null : model.nodesByKey.get(hit.key());
            int textX = rowX + 6;
            if (node != null && !node.icon.isEmpty()) {
                g.item(node.icon, rowX + 5, rowY + (ROW_H - 2 - 16) / 2);
                textX = rowX + 26;
            }
            int rightEdge = rowX + rowW - 6;
            int room = Ui.textRoom(rightEdge - textX);
            String chapter = font.plainSubstrByWidth(hit.chapter(), Ui.textRoom(Math.min(96, room / 3)));
            int chapterW = chapter.isEmpty() ? 0 : font.width(chapter) + 8;
            String title = font.plainSubstrByWidth(hit.title(), Math.max(24, room - chapterW));
            Ui.text(g, font, title, textX, rowY + 5, sel ? Ui.BRIGHT : Ui.TEXT);
            if (!chapter.isEmpty()) {
                Ui.textRight(g, font, chapter, rightEdge, rowY + 5, Ui.DIM);
            }
            String snippet = font.plainSubstrByWidth(hit.snippet(), room);
            if (!snippet.isEmpty()) {
                Ui.text(g, font, snippet, textX, rowY + 16, Ui.DIM);
            }
        }
    }
}
