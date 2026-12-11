package com.kuronami.guide.client;

/**
 * The two directions between the tree and a guide page. Both keep the same node key: a page's "back to tree" target is
 * the node the page was opened from, and a tree's page link is the same key written as a quest token.
 */
public final class GuideLinks {

    private GuideLinks() {
    }

    /**
     * A quest link target split at its section anchor: {@code nodeKey} is the resolved chapter/node (empty for a
     * same-page {@code #section} link) and {@code section} is the heading anchor after {@code #}, or null when the
     * link names no section.
     */
    public record QuestTarget(String nodeKey, String section) {
    }

    /** The node a page returns to. */
    public static String pageTarget(String nodeKey) {
        return nodeKey;
    }

    /** Resolves a quest link written in a description; a bare node name belongs to the current chapter. */
    public static String resolveQuestTarget(String target, String currentChapter) {
        return resolveQuestTargetWithSection(target, currentChapter).nodeKey();
    }

    /**
     * Resolves a quest link with an optional {@code #section} anchor: {@code chapter/node#section},
     * {@code node#section} and {@code #section} (same page, empty node key) are all read here; the section is split
     * off before the bare-name rule runs, so the anchor never becomes part of a node key.
     */
    public static QuestTarget resolveQuestTargetWithSection(String target, String currentChapterId) {
        if (target == null) {
            return new QuestTarget("", null);
        }
        String node = target;
        String section = null;
        int anchor = target.indexOf('#');
        if (anchor >= 0) {
            node = target.substring(0, anchor);
            section = target.substring(anchor + 1);
        }
        if (!node.isEmpty() && currentChapterId != null && !currentChapterId.isEmpty()
                && node.indexOf('/') < 0 && node.indexOf(':') < 0) {
            node = currentChapterId + "/" + node;
        }
        return new QuestTarget(node, section);
    }
}
