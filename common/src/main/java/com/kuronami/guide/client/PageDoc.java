package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.List;

/**
 * The blocks a guide page's description is made of (2026-12-05). The description reaches us as {@link FtbText.Line}s,
 * the same lines the details sheet already draws; this turns them into the page's one column: headings, paragraphs,
 * bullets, callouts, rules and the standalone scene, image and recipe rows.
 * <p>
 * Plain Java on purpose: the page's layout can be worked out and tested without the game, and the parser never decides
 * where anything is drawn. Inline {@code **bold**} becomes {@code §l ... §r} in the TEXT tokens (an unclosed marker is
 * left as written), so the drawing code keeps its existing markup path.
 */
final class PageDoc {

    /** One block of the page, in source order. */
    sealed interface Block permits Heading, Bullet, Callout, Rule, Scene, Image, RecipeRow, PartRow, Paragraph, Flavor {
    }

    /** {@code # }, {@code ## } or {@code ### } at the head of a line, with the marker removed. */
    record Heading(int level, List<FtbText.Token> tokens) implements Block {
    }

    /** {@code - }, {@code * } or {@code ・} at the head of a line, with the marker removed. */
    record Bullet(List<FtbText.Token> tokens) implements Block {
    }

    /** Consecutive {@code > } lines; {@code > ! } is a warning. Each entry is one stripped source line. */
    record Callout(boolean warning, List<List<FtbText.Token>> lines) implements Block {
    }

    /** A line of {@code ---} or {@code ***}. */
    record Rule() implements Block {
    }

    /**
     * Card flavour: consecutive {@code > ~ } (or {@code >~ }) lines. When the last line opens with {@code -- } or
     * {@code — }, that line is the attribution with its marker removed, and {@code null} when the block signs nothing.
     */
    record Flavor(List<List<FtbText.Token>> lines, List<FtbText.Token> attribution) implements Block {
    }

    /** A standalone {@code {scene:...}} token; surrounding text stays a paragraph. */
    record Scene(String target) implements Block {
    }

    /** A standalone {@code {image:...}} token, with the size the description declared (0 when it declared none). */
    record Image(String target, int width, int height) implements Block {
    }

    /** A standalone {@code {embed:...}} token, drawn by the installed recipe viewer's own layout when one is present. */
    record RecipeRow(String target) implements Block {
    }

    /**
     * A standalone {@code {part:<id> key=value}} token: a piece another mod draws in the page, with the arguments
     * the line wrote. An id with no registered piece draws no row.
     */
    record PartRow(String target, java.util.Map<String, String> args) implements Block {
        PartRow {
            args = args == null ? java.util.Map.of() : java.util.Map.copyOf(args);
        }
    }

    /**
     * A normal line of text. {@code paragraphBreak} is true when a blank line came before it: the layout opens 10px
     * there instead of the 4px a plain line break gets.
     */
    record Paragraph(List<FtbText.Token> tokens, boolean paragraphBreak) implements Block {
    }

    private PageDoc() {
    }

    static List<Block> parse(List<FtbText.Line> lines) {
        List<Block> out = new ArrayList<>();
        boolean blankBefore = false;
        int i = 0;
        while (i < lines.size()) {
            FtbText.Line line = lines.get(i);
            if (line.blank()) {
                blankBefore = true;
                i++;
                continue;
            }
            int flavorPrefix = flavorPrefix(line);
            if (flavorPrefix > 0) {
                List<List<FtbText.Token>> content = new ArrayList<>();
                content.add(bold(strip(line, flavorPrefix)));
                i++;
                while (i < lines.size()) {
                    int nextPrefix = flavorPrefix(lines.get(i));
                    if (nextPrefix <= 0) {
                        break;
                    }
                    content.add(bold(strip(lines.get(i), nextPrefix)));
                    i++;
                }
                List<FtbText.Token> attribution = null;
                if (!content.isEmpty()) {
                    int sign = attributionPrefix(content.get(content.size() - 1));
                    if (sign > 0) {
                        attribution = bold(stripTokens(content.remove(content.size() - 1), sign));
                    }
                }
                out.add(new Flavor(List.copyOf(content), attribution));
                blankBefore = false;
                continue;
            }
            CalloutLine callout = callout(line);
            if (callout != null) {
                List<List<FtbText.Token>> content = new ArrayList<>();
                content.add(bold(callout.tokens()));
                i++;
                while (i < lines.size()) {
                    CalloutLine next = callout(lines.get(i));
                    if (next == null || next.warning() != callout.warning()) {
                        break;
                    }
                    content.add(bold(next.tokens()));
                    i++;
                }
                out.add(new Callout(callout.warning(), List.copyOf(content)));
                blankBefore = false;
                continue;
            }
            String plain = plain(line);
            if (plain != null && (plain.strip().equals("---") || plain.strip().equals("***"))) {
                out.add(new Rule());
                i++;
                blankBefore = false;
                continue;
            }
            int level = headingLevel(line);
            if (level > 0) {
                out.add(new Heading(level, bold(strip(line, level + 1))));
                i++;
                blankBefore = false;
                continue;
            }
            int bullet = bulletPrefix(line);
            if (bullet > 0) {
                out.add(new Bullet(bold(strip(line, bullet))));
                i++;
                blankBefore = false;
                continue;
            }
            addLine(out, line, blankBefore);
            blankBefore = false;
            i++;
        }
        return List.copyOf(out);
    }

    /**
     * One normal line: a run of text, split around any standalone scene, image or recipe token. The text before the
     * first such token is a paragraph; each later run is its own paragraph on the same source line.
     */
    private static void addLine(List<Block> out, FtbText.Line line, boolean blankBefore) {
        List<FtbText.Token> run = new ArrayList<>();
        boolean first = true;
        for (FtbText.Token token : line.tokens()) {
            Block special = special(token);
            if (special == null) {
                run.add(token);
                continue;
            }
            addParagraph(out, run, first && blankBefore);
            first = false;
            out.add(special);
        }
        addParagraph(out, run, first && blankBefore);
    }

    private static Block special(FtbText.Token token) {
        return switch (token.kind()) {
            case SCENE -> new Scene(token.target());
            case IMAGE -> new Image(token.target(), token.width(), token.height());
            case RECIPE_EMBED -> new RecipeRow(token.target());
            case PART -> new PartRow(token.target(), token.args());
            default -> null;
        };
    }

    private static void addParagraph(List<Block> out, List<FtbText.Token> run, boolean paragraphBreak) {
        if (run.isEmpty()) {
            return;
        }
        boolean visible = false;
        for (FtbText.Token token : run) {
            if (token.kind() != FtbText.Token.Kind.TEXT || !token.text().isBlank()) {
                visible = true;
                break;
            }
        }
        if (visible) {
            out.add(new Paragraph(bold(run), paragraphBreak));
        }
        run.clear();
    }

    private record CalloutLine(boolean warning, List<FtbText.Token> tokens) {
    }

    /** The flavour marker's length at the head of a line ({@code > ~ } or {@code >~ }), or 0 when there is none. */
    private static int flavorPrefix(FtbText.Line line) {
        String head = headText(line);
        if (head == null) {
            return 0;
        }
        if (head.startsWith("> ~ ")) {
            return 4;
        }
        return head.startsWith(">~ ") ? 3 : 0;
    }

    /** The signature marker's length at the head of a flavour line ({@code -- } or {@code — }), or 0. */
    private static int attributionPrefix(List<FtbText.Token> tokens) {
        if (tokens.isEmpty() || tokens.get(0).kind() != FtbText.Token.Kind.TEXT) {
            return 0;
        }
        String head = tokens.get(0).text();
        if (head.startsWith("-- ")) {
            return 3;
        }
        return head.startsWith("— ") ? 2 : 0;
    }

    private static CalloutLine callout(FtbText.Line line) {
        String head = headText(line);
        if (head == null) {
            return null;
        }
        if (head.startsWith("> ! ")) {
            return new CalloutLine(true, strip(line, 4));
        }
        if (head.startsWith(">! ")) {
            return new CalloutLine(true, strip(line, 3));
        }
        if (head.startsWith("> ")) {
            return new CalloutLine(false, strip(line, 2));
        }
        return null;
    }

    private static int headingLevel(FtbText.Line line) {
        String head = headText(line);
        if (head == null) {
            return 0;
        }
        if (head.startsWith("### ")) {
            return 3;
        }
        if (head.startsWith("## ")) {
            return 2;
        }
        if (head.startsWith("# ")) {
            return 1;
        }
        return 0;
    }

    private static int bulletPrefix(FtbText.Line line) {
        String head = headText(line);
        if (head == null) {
            return 0;
        }
        if (head.startsWith("- ") || head.startsWith("* ")) {
            return 2;
        }
        return head.startsWith("・") ? 1 : 0;
    }

    /** The text of the line's first token when it is TEXT; markers only count at the true head of a line. */
    private static String headText(FtbText.Line line) {
        if (line.tokens().isEmpty()) {
            return null;
        }
        FtbText.Token first = line.tokens().get(0);
        return first.kind() == FtbText.Token.Kind.TEXT ? first.text() : null;
    }

    /** The line's text with any non-text tokens removed, or null when the line holds a special token. */
    private static String plain(FtbText.Line line) {
        StringBuilder out = new StringBuilder();
        for (FtbText.Token token : line.tokens()) {
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                return null;
            }
            out.append(token.text());
        }
        return out.toString();
    }

    /** Removes {@code count} characters of the line's head, which always live in its first TEXT token. */
    private static List<FtbText.Token> strip(FtbText.Line line, int count) {
        return stripTokens(line.tokens(), count);
    }

    /** Removes {@code count} characters of the tokens' head, which always live in the first TEXT token. */
    private static List<FtbText.Token> stripTokens(List<FtbText.Token> tokens, int count) {
        List<FtbText.Token> out = new ArrayList<>(tokens.size());
        int left = count;
        for (FtbText.Token token : tokens) {
            if (left > 0 && token.kind() == FtbText.Token.Kind.TEXT) {
                String text = token.text();
                if (text.length() <= left) {
                    left -= text.length();
                    continue;
                }
                out.add(withText(token, text.substring(left)));
                left = 0;
            } else {
                out.add(token);
            }
        }
        return out;
    }

    /** Turns paired {@code **...**} in every TEXT token into bold markup; an unclosed marker stays as written. */
    private static List<FtbText.Token> bold(List<FtbText.Token> tokens) {
        List<FtbText.Token> out = new ArrayList<>(tokens.size());
        for (FtbText.Token token : tokens) {
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                out.add(token);
                continue;
            }
            String text = bold(token.text());
            if (!text.isEmpty()) {
                out.add(withText(token, text));
            }
        }
        return List.copyOf(out);
    }

    private static String bold(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int from = 0;
        while (true) {
            int open = text.indexOf("**", from);
            if (open < 0) {
                out.append(text, from, text.length());
                return out.toString();
            }
            int close = text.indexOf("**", open + 2);
            if (close < 0) {
                out.append(text, from, text.length());
                return out.toString();
            }
            out.append(text, from, open).append("\u00a7l").append(text, open + 2, close).append("\u00a7r");
            from = close + 2;
        }
    }

    private static FtbText.Token withText(FtbText.Token token, String text) {
        return new FtbText.Token(token.kind(), text, token.target(), token.width(), token.height(), token.count(), token.args());
    }
}
