package com.kuronami.guide.client;

import com.kuronami.guide.api.client.FrameRenderContext;
import com.mojang.blaze3d.platform.InputConstants;


import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Mth;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Client preferences, opened from the gear in the chapter list (2026-10-20). Rows are labels and values only; a click
 * changes the value and saves it at once, the way FTB Quests' player settings do.
 */
public final class SettingsScreen extends GuideScreen {

    private static final int ROW_H = 26;
    private static final int PANEL_W = 300;
    private static final float[] SCALES = {0.75f, 1f, 1.25f, 1.5f};
    private static final float[] TEXT_SCALES = {0.85f, 1f, 1.15f};
    /** The rows a reading-only book keeps, in the order it shows them. */
    private static final List<String> READING_ONLY_KEYS = List.of(
            "text_size", "ui_scale", "book_size", "sounds", "high_contrast", "theme", "keys", "wiki", "guide");

    private final Screen parent;
    /** The book this was opened from, or null when it was opened from a quest screen: a book keeps its binding. */
    @Nullable
    private final String bookId;
    /** Every row in the full order, with the id the reading-only filter selects by. */
    private final List<String> allRowIds = new ArrayList<>();
    private final List<Row> allRows = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private float scroll;
    private float scrollTarget;
    /** The book's form while this was opened from one, read once per open (and again after a theme change). */
    @Nullable
    private ClientModel.BookMeta bookMeta;
    /** The book drawn behind the list when a book is known: its vessel, sheet metrics and fit scale. */
    private BookShell bookShell = BookShell.EMPTY;
    @Nullable
    private BookAppearance.Resolved bookAppearance;
    @Nullable
    private BookAppearance.Metrics bookMetrics;
    private float bookScale = 1f;
    private int bookX;
    private int bookY;
    /** The inside of the book's two pages, in book coordinates: where the header and the list are drawn. */
    @Nullable
    private GuidePageLayout.Rect bookInner;
    private float uiScaleRatio = 1f;
    private int uiWidth;
    private int uiHeight;

    private interface Row {
        Component label();

        Component value();

        void click();
    }

    @Override
    protected void init() {
        bookMeta = bookId == null ? null : metaOfBook();
        boolean readingOnly = bookId != null && bookMeta != null
                && BookIndexLogic.isReadingOnlySettings(bookMeta.features());
        rows.clear();
        if (readingOnly) {
            for (String key : READING_ONLY_KEYS) {
                int index = allRowIds.indexOf(key);
                if (index >= 0) {
                    rows.add(allRows.get(index));
                }
            }
        } else {
            rows.addAll(allRows);
        }
        refreshBook();
    }

    /** One row added with the id a reading-only book selects it by. */
    private void addRow(String id, Row row) {
        allRowIds.add(id);
        allRows.add(row);
    }

    @Nullable
    private ClientModel.BookMeta metaOfBook() {
        ClientModel m = ClientProgress.model();
        return m == null ? null : m.bookMeta(bookId);
    }

    public SettingsScreen(Screen parent) {
        this(parent, null);
    }

    public SettingsScreen(Screen parent, @Nullable String bookId) {
        super(Component.translatable("screen.kuronami_guide.settings"));
        this.parent = parent;
        this.bookId = bookId;
        addRow("notifications", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.notifications");
            }

            @Override
            public Component value() {
                return Component.translatable("screen.kuronami_guide.settings.notification."
                        + ClientConfig.notificationStyle().id);
            }

            @Override
            public void click() {
                ClientConfig.notificationStyle = ClientConfig.notificationStyle().next();
            }
        });
        addRow("reward_notifications", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.reward_notifications");
            }

            @Override
            public Component value() {
                return Component.translatable("screen.kuronami_guide.settings.notification."
                        + ClientConfig.rewardStyle().id);
            }

            @Override
            public void click() {
                ClientConfig.rewardStyle = ClientConfig.rewardStyle().next();
            }
        });
        addRow("sounds", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.sounds");
            }

            @Override
            public Component value() {
                return onOff(ClientConfig.completionSounds());
            }

            @Override
            public void click() {
                ClientConfig.completionSounds = !ClientConfig.completionSounds;
            }
        });
        addRow("tracker_side", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.tracker_side");
            }

            @Override
            public Component value() {
                return Component.translatable("screen.kuronami_guide.settings."
                        + (ClientConfig.trackerRight() ? "right" : "left"));
            }

            @Override
            public void click() {
                ClientConfig.trackerRight = !ClientConfig.trackerRight;
            }
        });
        addRow("tracker_scale", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.tracker_scale");
            }

            @Override
            public Component value() {
                return Component.literal(Math.round(ClientConfig.trackerScale() * 100) + "%");
            }

            @Override
            public void click() {
                float now = ClientConfig.trackerScale();
                for (int i = 0; i < SCALES.length; i++) {
                    if (Math.abs(SCALES[i] - now) < 0.01f) {
                        ClientConfig.trackerScale = SCALES[(i + 1) % SCALES.length];
                        return;
                    }
                }
                ClientConfig.trackerScale = SCALES[1];
            }
        });
        addRow("tracker_mode", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.tracker_mode");
            }

            @Override
            public Component value() {
                return Component.translatable("screen.kuronami_guide.settings.tracker."
                        + ClientConfig.trackerMode().id);
            }

            @Override
            public void click() {
                ClientConfig.trackerMode = ClientConfig.trackerMode().next();
            }
        });
        addRow("tracker_x", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.tracker_x");
            }

            @Override
            public Component value() {
                return offset(ClientConfig.trackerOffsetX());
            }

            @Override
            public void click() {
                ClientConfig.trackerOffsetX = nextOffset(ClientConfig.trackerOffsetX());
            }
        });
        addRow("tracker_y", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.tracker_y");
            }

            @Override
            public Component value() {
                return offset(ClientConfig.trackerOffsetY());
            }

            @Override
            public void click() {
                ClientConfig.trackerOffsetY = nextOffset(ClientConfig.trackerOffsetY());
            }
        });
        addRow("keep_rail", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.keep_rail");
            }

            @Override
            public Component value() {
                return onOff(ClientConfig.keepRailOpen());
            }

            @Override
            public void click() {
                ClientConfig.setKeepRailOpenExplicit(!ClientConfig.keepRailOpen());
            }
        });
        addRow("text_size", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.text_size");
            }

            @Override
            public Component value() {
                return Component.literal(Math.round(ClientConfig.textScale() * 100) + "%");
            }

            @Override
            public void click() {
                float now = ClientConfig.textScale();
                for (int i = 0; i < TEXT_SCALES.length; i++) {
                    if (Math.abs(TEXT_SCALES[i] - now) < 0.01f) {
                        ClientConfig.textScale = TEXT_SCALES[(i + 1) % TEXT_SCALES.length];
                        Ui.textScale = ClientConfig.textScale;
                        return;
                    }
                }
                ClientConfig.textScale = 1f;
                Ui.textScale = 1f;
            }
        });
        addRow("ui_scale", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.ui_scale");
            }

            @Override
            public Component value() {
                return Component.translatable("screen.kuronami_guide.settings.ui_scale."
                        + ClientConfig.guideUiScale().id);
            }

            @Override
            public void click() {
                ClientConfig.setGuideUiScale(ClientConfig.guideUiScale().next());
                refreshBook();
            }
        });
        addRow("book_size", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.book_size");
            }

            @Override
            public Component value() {
                return Component.translatable("screen.kuronami_guide.settings.book_size."
                        + (BookAppearance.compact(bookId) ? "compact" : "standard"));
            }

            @Override
            public void click() {
                BookAppearance.toggleCompact(bookId);
                refreshBook();
            }
        });
        addRow("high_contrast", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.high_contrast");
            }

            @Override
            public Component value() {
                return onOff(ClientConfig.highContrast());
            }

            @Override
            public void click() {
                ClientConfig.highContrast = !ClientConfig.highContrast;
                Ui.loadPalette(net.minecraft.client.Minecraft.getInstance().getResourceManager());
                refreshBook();
            }
        });
        addRow("theme", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.theme");
            }

            @Override
            public Component value() {
                return Component.translatable("screen.kuronami_guide.settings.theme." + ClientConfig.theme());
            }

            @Override
            public void click() {
                ClientConfig.setTheme(Themes.next(ClientConfig.theme()));
                Ui.loadPalette(net.minecraft.client.Minecraft.getInstance().getResourceManager());
                refreshBook();
            }
        });
        addRow("keys", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.keys");
            }

            @Override
            public Component value() {
                return Component.literal(">");
            }

            @Override
            public void click() {
                if (minecraft != null) {
                    GuiCompat.setScreen(minecraft, new KeyReferenceScreen(SettingsScreen.this));
                }
            }
        });
        ClientModel model = ClientProgress.model();
        if (model != null && model.wikiUrl != null) {
            addRow("wiki", linkRow("wiki", model.wikiUrl));
        }
        if (model != null && model.guideUrl != null) {
            addRow("guide", linkRow("guide", model.guideUrl));
        }
        addRow("auto_pin", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.auto_pin");
            }

            @Override
            public Component value() {
                return onOff(ClientConfig.autoPin());
            }

            @Override
            public void click() {
                ClientConfig.autoPin = !ClientConfig.autoPin;
            }
        });
        addRow("pinned_exclude_flexible", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.pinned_exclude_flexible");
            }

            @Override
            public Component value() {
                return onOff(ClientConfig.pinnedExcludeFlexible());
            }

            @Override
            public void click() {
                ClientConfig.pinnedExcludeFlexible = !ClientConfig.pinnedExcludeFlexible;
            }
        });
        addRow("inventory_button", new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings.inventory_button");
            }

            @Override
            public Component value() {
                return onOff(ClientConfig.inventoryButton());
            }

            @Override
            public void click() {
                ClientConfig.inventoryButton = !ClientConfig.inventoryButton;
            }
        });
    }

    /** A pack-defined Wiki / Guide address, opened through the vanilla "are you sure" card. */
    private Row linkRow(String id, String url) {
        return new Row() {
            @Override
            public Component label() {
                return Component.translatable("screen.kuronami_guide.settings." + id);
            }

            @Override
            public Component value() {
                return Component.literal(">");
            }

            @Override
            public void click() {
                net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(SettingsScreen.this, java.net.URI.create(url));
            }
        };
    }

    private static final int[] OFFSETS = {-48, -40, -32, -24, -16, -8, 0, 8, 16, 24, 32, 40, 48};

    private static int nextOffset(int now) {
        for (int i = 0; i < OFFSETS.length; i++) {
            if (OFFSETS[i] == now) {
                return OFFSETS[(i + 1) % OFFSETS.length];
            }
        }
        return 0;
    }

    private static Component offset(int value) {
        return Component.translatable("screen.kuronami_guide.settings.px", value);
    }

    private static Component onOff(boolean on) {
        return Component.translatable(on ? "screen.kuronami_guide.settings.on" : "screen.kuronami_guide.settings.off");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * A row grows with the text so a larger setting does not squeeze the label into the row above. Enlarged text also
     * gets a little more padding, which keeps the 120% view tall enough to scroll (2026-10-22 review).
     */
    private static int rowHeight() {
        float scale = ClientConfig.textScale();
        int padding = scale > 1f ? Math.round(40 * (scale - 1f)) : 0;
        return Math.max(ROW_H, Math.round(ROW_H * scale) + padding);
    }

    private static int textHeight() {
        return Math.max(8, Math.round(8 * ClientConfig.textScale()));
    }

    private int contentHeight() {
        return rows.size() * rowHeight() + 8;
    }

    private void syncUiScale() {
        float nextRatio = Ui.guideUiScaleRatio();
        int nextW = GuideUiScale.logicalExtent(width, nextRatio);
        int nextH = GuideUiScale.logicalExtent(height, nextRatio);
        boolean changed = nextRatio != uiScaleRatio || nextW != uiWidth || nextH != uiHeight;
        uiScaleRatio = nextRatio;
        uiWidth = nextW;
        uiHeight = nextH;
        if (changed && bookId != null && width > 0 && height > 0) {
            refreshBook();
        }
    }

    private int logicalWidth() {
        return uiWidth > 0 ? uiWidth : width;
    }

    private int logicalHeight() {
        return uiHeight > 0 ? uiHeight : height;
    }

    /** The title stays at its usual place while the list fits; a short screen moves it up to leave room to scroll. */
    private int titleY() {
        int h = logicalHeight();
        int natural = Math.max(24, h / 2 - (contentHeight() + 30) / 2);
        int room = h - (natural + 22) - 8;
        return contentHeight() <= room ? natural : 8;
    }

    private int panelTop() {
        return titleY() + 22;
    }

    private int panelHeight() {
        return Math.min(contentHeight(), Math.max(rowHeight() + 8, logicalHeight() - panelTop() - 8));
    }

    private float maxScroll() {
        if (usesBookLook()) {
            return Math.max(0, contentHeight() - Math.max(1, bookListBottom() - bookListTop()));
        }
        return Math.max(0, contentHeight() - panelHeight());
    }

    // ------------------------------------------------------------------ inside the book

    /** Whether the list is drawn on the book it was opened from (a known book, laid out at least once). */
    private boolean usesBookLook() {
        return bookId != null && bookInner != null;
    }

    private int bookListTop() {
        return bookInner == null ? 0 : bookInner.y() + 26;
    }

    private int bookListBottom() {
        return bookInner == null ? 0 : bookInner.bottom() - 4;
    }

    private int bookPanelW() {
        return bookInner == null ? PANEL_W : Math.min(PANEL_W, Math.max(1, bookInner.w() - 12));
    }

    private int bookPanelX() {
        return bookInner == null ? 0 : bookInner.x() + (bookInner.w() - bookPanelW()) / 2;
    }

    private GuidePageLayout.Rect bookBackRect() {
        return new GuidePageLayout.Rect(bookInner.x() + 2, bookInner.y() + 5, 16, 16);
    }

    /** The pointer in the book's own coordinates: uiScale and the fit scale turned back around the screen centre. */
    private int toBookX(double mouseX) {
        double lx = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
        int uw = logicalWidth();
        return bookScale == 1f ? (int) Math.round(lx)
                : Math.round(uw / 2f + ((float) lx - uw / 2f) / bookScale);
    }

    private int toBookY(double mouseY) {
        double ly = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        int uh = logicalHeight();
        return bookScale == 1f ? (int) Math.round(ly)
                : Math.round(uh / 2f + ((float) ly - uh / 2f) / bookScale);
    }

    /**
     * Re-reads the book's form and the palette it brings, then lays the book out at the screen: the same board,
     * fit scale and inside pages as the spread page, so the settings sit in the book they came from.
     */
    private void refreshBook() {
        uiScaleRatio = Ui.guideUiScaleRatio();
        uiWidth = GuideUiScale.logicalExtent(width, uiScaleRatio);
        uiHeight = GuideUiScale.logicalExtent(height, uiScaleRatio);
        bookMeta = bookId == null ? null : metaOfBook();
        Ui.applyBookLook(bookId != null ? bookMeta : null);
        if (bookId == null) {
            bookShell = BookShell.EMPTY;
            bookAppearance = null;
            bookMetrics = null;
            bookInner = null;
            bookScale = 1f;
            return;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        bookShell = bookMeta == null ? BookShell.EMPTY
                : bookMeta.shell().resolved(mc == null ? null : mc.getResourceManager());
        bookAppearance = BookAppearance.resolve(bookMeta == null ? null : bookMeta.bookTexture(),
                BookIndexLogic.effectiveTheme(bookMeta));
        BookAppearance.Metrics baseMt = bookAppearance.metrics();
        int uw = logicalWidth();
        int uh = logicalHeight();
        BookAppearance.Metrics mt = BookAppearance.responsive(uw, uh, baseMt,
                BookAppearance.compact(bookId));
        bookMetrics = mt;
        bookScale = BookAppearance.spreadScale(uw, uh, baseMt, BookAppearance.compact(bookId));
        bookX = (uw - mt.bookW()) / 2;
        bookY = (uh - mt.bookH()) / 2;
        GuidePageLayout.Rect leftPage = new GuidePageLayout.Rect(bookX + mt.leftPage().x(),
                bookY + mt.leftPage().y(), mt.leftPage().w(), mt.leftPage().h());
        GuidePageLayout.Rect rightPage = new GuidePageLayout.Rect(bookX + mt.rightPage().x(),
                bookY + mt.rightPage().y(), mt.rightPage().w(), mt.rightPage().h());
        bookInner = new GuidePageLayout.Rect(leftPage.x(), leftPage.y(),
                Math.max(1, rightPage.right() - leftPage.x()),
                Math.max(1, leftPage.bottom() - leftPage.y()));
    }

    @Override
    public void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Ui.textScale = ClientConfig.textScale();
        syncUiScale();
        if (usesBookLook()) {
            renderInBook(g, mouseX, mouseY, partialTick);
            return;
        }
        renderPlain(g, mouseX, mouseY, partialTick);
    }

    private void renderPlain(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(0, 0, width, height, Ui.GROUND);
        int uw = logicalWidth();
        int lmx = (int) Math.round(GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio));
        int lmy = (int) Math.round(GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio));
        int x = (uw - PANEL_W) / 2;
        int y = titleY();
        int top = panelTop();
        int h = panelHeight();
        scrollTarget = Math.clamp(scrollTarget, 0, maxScroll());
        scroll += (scrollTarget - scroll) * 0.35f;
        scroll = Math.clamp(scroll, 0, maxScroll());
        g.pose().pushMatrix();
        if (uiScaleRatio != 1f) {
            g.pose().scale(uiScaleRatio, uiScaleRatio);
        }
        Ui.textCenter(g, font, title, uw / 2, y, Ui.TEXT);
        Ui.surface(g, x, top, PANEL_W, h, Ui.R4, Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, x, top, PANEL_W, h, Ui.R4, Ui.HAIRLINE);
        int listTop = top + 4;
        int listBottom = top + h - 4;
        int[] sc = uiScaleRatio != 1f
                ? GuideUiScale.toMcScissor(x, listTop, x + PANEL_W, listBottom, uiScaleRatio)
                : null;
        drawRows(g, x, listTop, PANEL_W, listBottom, lmx, lmy, sc);
        if (maxScroll() > 0) {
            int track = h - 8;
            int knobH = Math.max(12, Math.round(track * h / (float) contentHeight()));
            int knobY = listTop + Math.round((track - knobH) * (scroll / maxScroll()));
            Ui.surface(g, x + PANEL_W - 4, listTop, 2, track, Ui.CORNER, Ui.OVERLAY_2);
            Ui.surface(g, x + PANEL_W - 4, knobY, 2, knobH, Ui.CORNER, Ui.MUTED);
        }
        g.pose().popMatrix();
    }

    /** The book itself stays: its board, the header with the way back, and the rows on its open pages. */
    private void renderInBook(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        FrameRenderContext frameCtx = new FrameRenderContext(g, bookId, "spread", "settings", width, height,
                0, 0, width, height, mouseX, mouseY, partialTick, 0);
        FrameDraw.drawBackdrop(g, width, height, bookShell, frameCtx,
                () -> renderBlurredBackground(partialTick));
        if (bookAppearance == null || bookMetrics == null) {
            return;
        }
        int uw = logicalWidth();
        int uh = logicalHeight();
        int umx = toBookX(mouseX);
        int umy = toBookY(mouseY);
        scrollTarget = Math.clamp(scrollTarget, 0, maxScroll());
        scroll += (scrollTarget - scroll) * 0.35f;
        scroll = Math.clamp(scroll, 0, maxScroll());
        g.pose().pushMatrix();
        if (uiScaleRatio != 1f) {
            g.pose().scale(uiScaleRatio, uiScaleRatio);
        }
        if (bookScale != 1f) {
            g.pose().translate(uw / 2f, uh / 2f);
            g.pose().scale(bookScale, bookScale);
            g.pose().translate(-uw / 2f, -uh / 2f);
        }
        BookAppearance.drawBoard(g, bookAppearance, bookX, bookY, bookMetrics);
        drawBookHeader(g, umx, umy);
        int x = bookPanelX();
        int w = bookPanelW();
        int listTop = bookListTop();
        int listBottom = bookListBottom();
        if (listBottom > listTop) {
            GuidePageLayout.Rect clip = new GuidePageLayout.Rect(x, listTop, w, listBottom - listTop);
            int[] sc = BookTreeLayout.toScreenScissor(clip, uw, uh, bookScale);
            sc = GuideUiScale.toMcScissor(sc[0], sc[1], sc[2], sc[3], uiScaleRatio);
            drawRows(g, x, listTop, w, listBottom, umx, umy, sc);
            if (maxScroll() > 0) {
                int track = listBottom - listTop;
                int knobH = Math.max(12, Math.round(track * track / (float) contentHeight()));
                int knobY = listTop + Math.round((track - knobH) * (scroll / maxScroll()));
                Ui.surface(g, x + w - 4, listTop, 2, track, Ui.CORNER, Ui.OVERLAY_2);
                Ui.surface(g, x + w - 4, knobY, 2, knobH, Ui.CORNER, Ui.MUTED);
            }
        }
        g.pose().popMatrix();
    }

    /** The way back, the gear that names this screen, and the title over a hairline, on the book's inside. */
    private void drawBookHeader(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        GuidePageLayout.Rect back = bookBackRect();
        boolean overBack = back.contains(mouseX, mouseY);
        if (overBack) {
            Ui.surface(g, back.x(), back.y(), back.w(), back.h(), Ui.R2, Ui.OVERLAY_1);
        }
        Tiles.icon(g, "back", back.x() + (back.w() - 9) / 2f, back.y() + (back.h() - 9) / 2f, 9,
                overBack ? Ui.BRIGHT : Ui.MUTED);
        Tiles.icon(g, "gear", bookInner.x() + 25, bookInner.y() + 8, 10, Ui.MUTED);
        Ui.text(g, font, title, bookInner.x() + 40, bookInner.y() + 9, Ui.BRIGHT);
        g.fill(bookInner.x(), bookInner.y() + 23, bookInner.x() + bookInner.w(), bookInner.y() + 24,
                Ui.HAIRLINE);
    }

    /**
     * The rows between {@code listTop} and {@code listBottom}, scrolled, hovered and clipped. {@code scissor} is
     * the screen-space clip when the list is drawn scaled inside the book; null clips to the panel itself.
     */
    private void drawRows(GuiGraphicsExtractor g, int x, int listTop, int panelW, int listBottom, int mouseX,
                          int mouseY, int @Nullable [] scissor) {
        int off = Math.round(scroll);
        int rowH = rowHeight();
        int textY = Math.max(0, (rowH - textHeight()) / 2);
        if (scissor == null) {
            g.enableScissor(x, listTop, x + panelW, listBottom);
        } else {
            g.enableScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
        }
        boolean inPanel = mouseX >= x && mouseX < x + panelW && mouseY >= listTop && mouseY < listBottom;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int ry = listTop + i * rowH - off;
            if (ry + rowH <= listTop || ry >= listBottom) {
                continue;
            }
            boolean hover = inPanel && mouseX >= x + 4 && mouseX < x + panelW - 4
                    && mouseY >= ry && mouseY < ry + rowH;
            if (hover) {
                Ui.surface(g, x + 4, ry, panelW - 8, rowH, Ui.R2, Ui.OVERLAY_1);
            }
            Ui.text(g, font, row.label(), x + 12, ry + textY, hover ? Ui.TEXT : Ui.MUTED);
            Ui.textRight(g, font, row.value(), x + panelW - 12, ry + textY, Ui.TEXT);
        }
        g.disableScissor();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (usesBookLook()) {
            return mouseClickedInBook(mx, my, button);
        }
        if (button != 0) {
            return super.mouseClicked(mx, my, button);
        }
        double lx = GuideUiScale.toLogicalMouse(mx, uiScaleRatio);
        double ly = GuideUiScale.toLogicalMouse(my, uiScaleRatio);
        int x = (logicalWidth() - PANEL_W) / 2;
        int top = panelTop();
        int listTop = top + 4;
        int listBottom = top + panelHeight() - 4;
        if (lx < x || lx >= x + PANEL_W || ly < listTop || ly >= listBottom) {
            return super.mouseClicked(mx, my, button);
        }
        int off = Math.round(scroll);
        int rowH = rowHeight();
        for (int i = 0; i < rows.size(); i++) {
            int ry = listTop + i * rowH - off;
            if (lx >= x + 4 && lx < x + PANEL_W - 4 && ly >= ry && ly < ry + rowH) {
                rows.get(i).click();
                ClientConfig.save();
                syncUiScale();
                ProgressFeedback.click();
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    /** A press on the book: the header's back, a row, or the world outside it (which is the way back too). */
    private boolean mouseClickedInBook(double mouseX, double mouseY, int button) {
        int mx = toBookX(mouseX);
        int my = toBookY(mouseY);
        if (button != 0) {
            return true;
        }
        if (bookBackRect().contains(mx, my)) {
            onClose();
            return true;
        }
        int x = bookPanelX();
        int w = bookPanelW();
        int listTop = bookListTop();
        int listBottom = bookListBottom();
        int off = Math.round(scroll);
        int rowH = rowHeight();
        if (mx >= x + 4 && mx < x + w - 4 && my >= listTop && my < listBottom) {
            for (int i = 0; i < rows.size(); i++) {
                int ry = listTop + i * rowH - off;
                if (my >= ry && my < ry + rowH && ry + rowH > listTop && ry < listBottom) {
                    rows.get(i).click();
                    ClientConfig.save();
                    refreshBook();
                    ProgressFeedback.click();
                    return true;
                }
            }
        }
        if (mx < bookX || mx >= bookX + bookMetrics.bookW() || my < bookY
                || my >= bookY + bookMetrics.bookH()) {
            onClose();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (usesBookLook()) {
            int bx = toBookX(mx);
            int by = toBookY(my);
            if (bx >= bookX && bx < bookX + bookMetrics.bookW() && by >= bookY
                    && by < bookY + bookMetrics.bookH() && maxScroll() > 0) {
                scrollTarget = Math.clamp(scrollTarget - (float) scrollY * rowHeight() * 2, 0, maxScroll());
            }
            return true;
        }
        double lx = GuideUiScale.toLogicalMouse(mx, uiScaleRatio);
        double ly = GuideUiScale.toLogicalMouse(my, uiScaleRatio);
        int x = (logicalWidth() - PANEL_W) / 2;
        int top = panelTop();
        if (maxScroll() > 0 && lx >= x && lx < x + PANEL_W && ly >= top && ly < top + panelHeight()) {
            scrollTarget = Math.clamp(scrollTarget - (float) scrollY * rowHeight() * 2, 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (bookId != null && key == InputConstants.KEY_BACKSPACE) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            ProgressFeedback.click();
            GuiCompat.setScreen(minecraft, parent);
        }
    }

    /** Dev tour only: show the list from its top. */
    void tourScrollTop() {
        scroll = 0;
        scrollTarget = 0;
    }

    /** Dev tour only: show the list from its bottom. */
    void tourScrollBottom() {
        scroll = maxScroll();
        scrollTarget = scroll;
    }
}
