package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure responsive geometry and browser-style navigation history ({@code ←} / {@code →}) for {@link SidebarBookScreen}
 * ({@code shell.style: "sidebar"}). Game-independent so auto-collapse on narrow viewports (including {@code 427x240}),
 * sidebar toggle, and history push/back/forward semantics are verified in JUnit without Minecraft.
 */
final class SidebarBookLayout {

    /** Logical widths below this threshold auto-collapse the left accordion pane so the reading column stays spacious. */
    static final int NARROW_COLLAPSE_W = 460;
    static final int HEADER_H = 24;

    private SidebarBookLayout() {
    }

    /** Computed frame, sidebar, and reading-pane rectangles in logical GUI coordinates. */
    record Layout(boolean narrow, boolean sidebarVisible, boolean overlaySidebar,
                  int frameX, int frameY, int frameW, int frameH,
                  int sidebarX, int sidebarY, int sidebarW, int sidebarH,
                  int contentX, int contentY, int contentW, int contentH) {
    }

    /**
     * Computes responsive sidebar + 1-column reading geometry inside {@code (screenW, screenH)}.
     *
     * @param userSidebarOpen explicit user toggle ({@code null} means automatic: open on wide, collapsed on narrow)
     */
    static Layout compute(int screenW, int screenH, @Nullable Boolean userSidebarOpen) {
        int sw = Math.max(240, screenW);
        int sh = Math.max(180, screenH);
        int marginX = Math.max(6, Math.min(20, sw / 24));
        int marginY = Math.max(6, Math.min(18, sh / 20));
        int frameW = Math.min(Math.max(228, sw - marginX * 2), 740);
        int frameH = Math.min(Math.max(168, sh - marginY * 2), 420);
        int frameX = (sw - frameW) / 2;
        int frameY = (sh - frameH) / 2;

        boolean narrow = sw < NARROW_COLLAPSE_W;
        boolean visible = userSidebarOpen != null ? userSidebarOpen : !narrow;
        boolean overlay = narrow && visible;
        int sidebarW = visible ? Math.max(118, Math.min(176, Math.round(frameW * (narrow ? 0.44f : 0.28f)))) : 0;

        int sidebarX = frameX;
        int sidebarY = frameY;
        int sidebarH = frameH;

        int contentX = (visible && !overlay) ? frameX + sidebarW + 1 : frameX;
        int contentW = Math.max(120, frameX + frameW - contentX);
        int contentY = frameY;
        int contentH = frameH;

        return new Layout(narrow, visible, overlay,
                frameX, frameY, frameW, frameH,
                sidebarX, sidebarY, sidebarW, sidebarH,
                contentX, contentY, contentW, contentH);
    }

    /** Browser-style back/forward navigation stack for reading entries inside the sidebar shell. */
    static final class History {
        private final List<String> entries = new ArrayList<>();
        private int cursor = -1;

        void visit(@Nullable String nodeKey) {
            if (nodeKey == null || nodeKey.isBlank()) {
                return;
            }
            if (cursor >= 0 && nodeKey.equals(entries.get(cursor))) {
                return;
            }
            while (entries.size() > cursor + 1) {
                entries.remove(entries.size() - 1);
            }
            entries.add(nodeKey);
            cursor = entries.size() - 1;
        }

        boolean canBack() {
            return cursor > 0;
        }

        boolean canForward() {
            return cursor >= 0 && cursor + 1 < entries.size();
        }

        @Nullable
        String peekBack() {
            return canBack() ? entries.get(cursor - 1) : null;
        }

        @Nullable
        String peekForward() {
            return canForward() ? entries.get(cursor + 1) : null;
        }

        @Nullable
        String back() {
            if (!canBack()) {
                return null;
            }
            cursor--;
            return entries.get(cursor);
        }

        @Nullable
        String forward() {
            if (!canForward()) {
                return null;
            }
            cursor++;
            return entries.get(cursor);
        }

        @Nullable
        String current() {
            return cursor >= 0 && cursor < entries.size() ? entries.get(cursor) : null;
        }

        int size() {
            return entries.size();
        }
    }
}
