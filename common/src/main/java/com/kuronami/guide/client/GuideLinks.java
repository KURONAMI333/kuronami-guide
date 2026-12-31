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

    /** Resolution result for {@code {link:...}} / {@code {quest:...}} across nodes, chapters and whole books. */
    public record ResolvedLink(Kind kind, String id, String section) {
        public enum Kind { NODE, CHAPTER, BOOK, NONE }
    }

    /**
     * Three-stage pure resolution for {@code {link:...}} / {@code {quest:...}} tokens:
     * <ol>
     *   <li>Exact node key ({@code ns:chapter/node}, bare {@code node} in {@code currentChapterId}, or same-page {@code #section});</li>
     *   <li>Exact chapter id ({@code ns:chapter});</li>
     *   <li>Exact book id ({@code ns:book}).</li>
     * </ol>
     */
    public static ResolvedLink resolveTarget(String rawTarget, String currentChapterId,
                                             java.util.function.Predicate<String> hasNode,
                                             java.util.function.Predicate<String> hasChapter,
                                             java.util.function.Predicate<String> hasBook) {
        if (rawTarget == null || rawTarget.isBlank()) {
            return new ResolvedLink(ResolvedLink.Kind.NONE, "", null);
        }
        QuestTarget parsed = resolveQuestTargetWithSection(rawTarget.trim(), currentChapterId);
        String key = parsed.nodeKey();
        if (key.isEmpty() && parsed.section() != null) {
            return new ResolvedLink(ResolvedLink.Kind.NODE, "", parsed.section());
        }
        if (hasNode != null && hasNode.test(key)) {
            return new ResolvedLink(ResolvedLink.Kind.NODE, key, parsed.section());
        }
        String bare = rawTarget.trim();
        int hash = bare.indexOf('#');
        if (hash >= 0) {
            bare = bare.substring(0, hash).trim();
        }
        if (!bare.isEmpty() && hasChapter != null && hasChapter.test(bare)) {
            return new ResolvedLink(ResolvedLink.Kind.CHAPTER, bare, null);
        }
        if (!bare.isEmpty() && hasBook != null && hasBook.test(bare)) {
            return new ResolvedLink(ResolvedLink.Kind.BOOK, bare, null);
        }
        // Fallback: preserve legacy node target behaviour if the caller wants to pass through
        return new ResolvedLink(ResolvedLink.Kind.NODE, key, parsed.section());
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
