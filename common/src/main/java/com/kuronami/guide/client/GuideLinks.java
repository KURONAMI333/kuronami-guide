package com.kuronami.guide.client;

/**
 * The two directions between the tree and a guide page. Both keep the same node key: a page's "back to tree" target is
 * the node the page was opened from, and a tree's page link is the same key written as a quest token.
 */
public final class GuideLinks {

    private GuideLinks() {
    }

    /** The node a page returns to. */
    public static String pageTarget(String nodeKey) {
        return nodeKey;
    }

    /** Resolves a quest link written in a description; a bare node name belongs to the current chapter. */
    public static String resolveQuestTarget(String target, String currentChapter) {
        if (target == null) {
            return "";
        }
        if (currentChapter != null && !currentChapter.isEmpty()
                && target.indexOf('/') < 0 && target.indexOf(':') < 0) {
            return currentChapter + "/" + target;
        }
        return target;
    }
}
