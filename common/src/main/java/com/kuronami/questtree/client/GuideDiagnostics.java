package com.kuronami.questtree.client;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Narrows the data problems the server sent to the page on screen. A problem names the chapter file and a JSON path
 * ({@code chapters.basics.items.first...}), or a markdown page ({@code pages/basics/first.md}); both point at the node
 * whose page should show it. The order the server sent is kept and a problem repeated under both keys appears once.
 */
final class GuideDiagnostics {

    /** Maximum problems shown on one page so a broken pack never pushes the body completely off screen. */
    static final int MAX_PER_PAGE = 6;

    private GuideDiagnostics() {
    }

    /**
     * The problems that belong to one node's page, in the order they arrived.
     *
     * @param problems  every problem the server attached to the view, possibly empty
     * @param chapterId the chapter's id ({@code namespace:path}), or null when unknown
     * @param nodeId    the node's id inside its chapter, or null when unknown
     */
    static List<GuideClientView.Problem> forPage(List<GuideClientView.Problem> problems, String chapterId,
                                                 String nodeId) {
        if (problems == null || problems.isEmpty() || nodeId == null || nodeId.isBlank()) {
            return List.of();
        }
        String chapterPath = chapterPath(chapterId);
        String itemPrefix = chapterPath.isBlank()
                ? ".items." + nodeId
                : "chapters." + chapterPath + ".items." + nodeId;
        String pagePath = chapterId == null || chapterId.isBlank() ? null : chapterId + "/" + nodeId;
        String pageFile = nodeId + ".md";
        Set<GuideClientView.Problem> kept = new LinkedHashSet<>();
        for (GuideClientView.Problem problem : problems) {
            if (problem == null) {
                continue;
            }
            if (itemPath(problem.path(), itemPrefix) || pagePath != null && pagePath.equals(problem.path())
                    || pageFile(problem.file(), chapterPath, pageFile)) {
                kept.add(problem);
                if (kept.size() >= MAX_PER_PAGE) {
                    break;
                }
            }
        }
        return List.copyOf(kept);
    }

    /** The path without its namespace, or "" when the chapter id is missing. */
    private static String chapterPath(String chapterId) {
        if (chapterId == null) {
            return "";
        }
        int colon = chapterId.indexOf(':');
        return colon < 0 ? chapterId : chapterId.substring(colon + 1);
    }

    /** True when {@code path} names this item, not a longer id that starts the same way. */
    private static boolean itemPath(String path, String prefix) {
        if (path == null) {
            return false;
        }
        int at = path.indexOf(prefix);
        if (at < 0) {
            return false;
        }
        int end = at + prefix.length();
        return end == path.length() || path.charAt(end) == '.' || path.charAt(end) == '[';
    }

    /** True when {@code file} is this page's markdown source ({@code pages/<chapter>/<node>.md}). */
    private static boolean pageFile(String file, String chapterPath, String pageFile) {
        if (file == null || !file.startsWith("pages/") || !file.endsWith("/" + pageFile)) {
            return false;
        }
        return chapterPath.isBlank() || file.contains("/" + chapterPath + "/");
    }
}
