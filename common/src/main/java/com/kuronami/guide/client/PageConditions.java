package com.kuronami.guide.client;

/**
 * Judges the {@code :::if <expr>} conditions a page may carry, in plain Java so the layouts and JUnit can both
 * use it: {@code done:<node>}, {@code claimed:<node>}, {@code unlocked:<node>}, {@code read:<node>} and
 * {@code stage:<node>>=<n>} atoms, combined with {@code not:<expr>}, {@code &&} and {@code ||}. The node is a
 * chapter/node key, or a bare name belonging to the current chapter; {@code self} is the page's own node.
 * Anything unknown or malformed judges false, so a typo hides its block instead of breaking the page.
 */
final class PageConditions {

    /** What the screen knows about one node; every question takes the resolved chapter/node key. */
    interface State {
        boolean done(String key);

        boolean claimed(String key);

        boolean unlocked(String key);

        boolean read(String key);

        int stage(String key);

        /** Whether this node's {@code reached_when} soft-progress condition holds. */
        default boolean reached(String key) {
            return false;
        }

        /** Whether the referenced Minecraft advancement ({@code ns:path}) is completed. */
        default boolean advancement(String id) {
            return false;
        }
    }

    private PageConditions() {
    }

    /**
     * Whether {@code expression} holds for this page. {@code currentChapter} resolves a bare node name and
     * {@code currentKey} is what {@code self} means; a null state judges every atom false.
     */
    static boolean eval(String expression, String currentChapter, String currentKey, State state) {
        if (expression == null || state == null) {
            return false;
        }
        String trimmed = expression.strip();
        if (trimmed.isEmpty()) {
            return false;
        }
        Cursor cursor = new Cursor(trimmed, currentChapter, currentKey, state);
        boolean value = cursor.or();
        return cursor.malformed ? false : value;
    }

    /** One pass over the expression: {@code ||} loosest, then {@code &&}, then {@code not:}, then an atom. */
    private static final class Cursor {
        private final String text;
        private final String chapter;
        private final String key;
        private final State state;
        private int at;
        private boolean malformed;

        Cursor(String text, String chapter, String key, State state) {
            this.text = text;
            this.chapter = chapter;
            this.key = key;
            this.state = state;
        }

        boolean or() {
            boolean value = and();
            while (skip("||")) {
                value = and() || value;
            }
            return value;
        }

        boolean and() {
            boolean value = unary();
            while (skip("&&")) {
                value = unary() && value;
            }
            return value;
        }

        boolean unary() {
            skipSpaces();
            if (text.startsWith("not:", at)) {
                at += "not:".length();
                return !unary();
            }
            return atom();
        }

        boolean atom() {
            skipSpaces();
            int start = at;
            while (at < text.length() && text.charAt(at) != '&' && text.charAt(at) != '|' && !Character.isWhitespace(text.charAt(at))) {
                at++;
            }
            // a stage atom carries spaces around >= in some packs ("stage:x >= 2"): fold them in
            skipSpaces();
            if (text.startsWith(">=", at)) {
                at += 2;
                skipSpaces();
                while (at < text.length() && text.charAt(at) != '&' && text.charAt(at) != '|') {
                    at++;
                }
            }
            String word = text.substring(start, at).strip().replace(" ", "").replace("\t", "");
            if (word.isEmpty()) {
                malformed = true;
                return false;
            }
            return judge(word);
        }

        private boolean judge(String word) {
            if (word.equals("self")) {
                return key != null && state.done(key);
            }
            int colon = word.indexOf(':');
            if (colon <= 0) {
                return false;
            }
            String kind = word.substring(0, colon);
            String rest = word.substring(colon + 1);
            switch (kind) {
                case "done":
                    return state.done(resolve(rest));
                case "claimed":
                    return state.claimed(resolve(rest));
                case "unlocked":
                    return state.unlocked(resolve(rest));
                case "read":
                    return state.read(resolve(rest));
                case "reached":
                    return state.reached(resolve(rest));
                case "advancement":
                    return state.advancement(rest.strip());
                case "stage": {
                    int split = rest.lastIndexOf(">=");
                    if (split < 0) {
                        return false;
                    }
                    int needed;
                    try {
                        needed = Integer.parseInt(rest.substring(split + 2).strip());
                    } catch (NumberFormatException notANumber) {
                        return false;
                    }
                    return state.stage(resolve(rest.substring(0, split))) >= needed;
                }
                default:
                    return false;
            }
        }

        /** {@code self} is this page's node; a bare name belongs to the current chapter; a key stands as written. */
        private String resolve(String node) {
            String trimmed = node == null ? "" : node.strip();
            if (trimmed.equals("self")) {
                return key == null ? "" : key;
            }
            return GuideLinks.resolveQuestTarget(trimmed, chapter);
        }

        private boolean skip(String operator) {
            skipSpaces();
            if (text.startsWith(operator, at)) {
                at += operator.length();
                return true;
            }
            return false;
        }

        private void skipSpaces() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }
    }
}
