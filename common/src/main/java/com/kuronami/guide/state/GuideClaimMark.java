package com.kuronami.guide.state;

import java.util.Set;

/**
 * The claim mark of one reward. A v1 node writes {@code node#index}; a v2 item writes {@code item#stage#index},
 * because the same item pays its rewards again in each stage. Both the screens and the server read either shape from
 * here instead of splitting the string themselves.
 */
public final class GuideClaimMark {

    private GuideClaimMark() {
    }

    /** A mark split into its parts; {@code stage} is 0 for v1, which has no stage. */
    public record Parsed(String itemKey, int stage, int index, boolean v2) {
    }

    /** The v1 shape: the node key and the reward's position in the node. */
    public static String v1(String node, int index) {
        return node + "#" + index;
    }

    /** The v2 shape: the item key, the stage that pays the reward, and its position in that stage. */
    public static String v2(String itemKey, int stage, int index) {
        return itemKey + "#" + stage + "#" + index;
    }

    /**
     * Whether one reward of this item is marked as taken. A v2 item is looked up at stage 0: the first stage's rewards
     * are the ones the item's tile shows, and a later stage's rewards are shown by the stage 2 screen.
     */
    public static boolean claimed(Set<String> marks, String itemKey, int index, boolean v2Item) {
        return marks.contains(v2Item ? v2(itemKey, 0, index) : v1(itemKey, index));
    }

    /** Splits either shape; null when the mark is neither (a node or item key never holds a '#'). */
    public static Parsed parse(String mark) {
        if (mark == null) {
            return null;
        }
        int first = mark.indexOf('#');
        if (first <= 0) {
            return null;
        }
        int second = mark.indexOf('#', first + 1);
        if (second < 0) {
            int index = number(mark, first + 1, mark.length());
            return index < 0 ? null : new Parsed(mark.substring(0, first), 0, index, false);
        }
        int stage = number(mark, first + 1, second);
        int index = number(mark, second + 1, mark.length());
        if (stage < 0 || index < 0) {
            return null;
        }
        return new Parsed(mark.substring(0, first), stage, index, true);
    }

    private static int number(String s, int from, int to) {
        if (from >= to) {
            return -1;
        }
        try {
            return Integer.parseInt(s.substring(from, to));
        } catch (NumberFormatException ex) {
            return -1;
        }
    }
}
