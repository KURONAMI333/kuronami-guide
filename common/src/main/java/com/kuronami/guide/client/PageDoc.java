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
    sealed interface Block permits Heading, Bullet, Callout, Rule, Scene, Image, RecipeRow, PartRow, Paragraph, Flavor,
            Table, Toc, SubPages {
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

    /** How a table column lines its cell text up; the separator row's colons say which. */
    enum Align {
        LEFT, CENTER, RIGHT
    }

    /**
     * A markdown table: the header row's cells, then one cell list per data row (padded or trimmed to the header's
     * column count). {@code aligns} holds one alignment per column.
     */
    record Table(List<List<FtbText.Token>> headers, List<List<List<FtbText.Token>>> rows, List<Align> aligns)
            implements Block {
        Table {
            headers = headers == null ? List.of() : List.copyOf(headers);
            rows = rows == null ? List.of() : List.copyOf(rows);
            aligns = aligns == null ? List.of() : List.copyOf(aligns);
        }
    }

    /** A {@code {toc}} token: the list of this page's own headings. */
    record Toc() implements Block {
    }

    /** A {@code {subpages}} / {@code {category_index}} token: the pages of one chapter ({@code ""} = this page's). */
    record SubPages(String chapterId) implements Block {
    }

    /** One entry of a page's table of contents: heading level, its tokens and its plain title text. */
    record TocEntry(int level, List<FtbText.Token> tokens, String title) {
    }

    /** The headings a {@code {toc}} would list, in page order; a heading with no words of its own lists nothing. */
    static List<TocEntry> tocEntries(List<Block> blocks) {
        List<TocEntry> out = new ArrayList<>();
        for (Block block : blocks) {
            if (block instanceof Heading heading) {
                String title = plainText(heading.tokens());
                if (!title.isBlank()) {
                    out.add(new TocEntry(heading.level(), heading.tokens(), title));
                }
            }
        }
        return List.copyOf(out);
    }

    /** The words tokens carry, with formatting codes dropped and the ends trimmed. */
    static String plainText(List<FtbText.Token> tokens) {
        StringBuilder out = new StringBuilder();
        for (FtbText.Token token : tokens) {
            if (token.kind() == FtbText.Token.Kind.TEXT) {
                out.append(token.text());
            } else if (!token.text().isEmpty()) {
                out.append(token.text());
            }
        }
        StringBuilder clean = new StringBuilder(out.length());
        for (int i = 0; i < out.length(); i++) {
            if (out.charAt(i) == '\u00a7' && i + 1 < out.length()) {
                i++;
                continue;
            }
            clean.append(out.charAt(i));
        }
        return clean.toString().strip();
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
                content.add(decorate(strip(line, flavorPrefix)));
                i++;
                while (i < lines.size()) {
                    int nextPrefix = flavorPrefix(lines.get(i));
                    if (nextPrefix <= 0) {
                        break;
                    }
                    content.add(decorate(strip(lines.get(i), nextPrefix)));
                    i++;
                }
                List<FtbText.Token> attribution = null;
                if (!content.isEmpty()) {
                    int sign = attributionPrefix(content.get(content.size() - 1));
                    if (sign > 0) {
                        attribution = decorate(stripTokens(content.remove(content.size() - 1), sign));
                    }
                }
                out.add(new Flavor(List.copyOf(content), attribution));
                blankBefore = false;
                continue;
            }
            CalloutLine callout = callout(line);
            if (callout != null) {
                List<List<FtbText.Token>> content = new ArrayList<>();
                content.add(decorate(callout.tokens()));
                i++;
                while (i < lines.size()) {
                    CalloutLine next = callout(lines.get(i));
                    if (next == null || next.warning() != callout.warning()) {
                        break;
                    }
                    content.add(decorate(next.tokens()));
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
                out.add(new Heading(level, decorate(strip(line, level + 1))));
                i++;
                blankBefore = false;
                continue;
            }
            int bullet = bulletPrefix(line);
            if (bullet > 0) {
                out.add(new Bullet(decorate(strip(line, bullet))));
                i++;
                blankBefore = false;
                continue;
            }
            FtbText.Token toc = specialToken(line, FtbText.Token.Kind.TOC);
            if (toc != null) {
                out.add(new Toc());
                i++;
                blankBefore = false;
                continue;
            }
            FtbText.Token subpages = specialToken(line, FtbText.Token.Kind.SUBPAGES);
            if (subpages != null) {
                out.add(new SubPages(subpages.target()));
                i++;
                blankBefore = false;
                continue;
            }
            TableStart table = tableStart(lines, i);
            if (table != null) {
                out.add(table.block());
                i = table.next();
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
            out.add(new Paragraph(decorate(run), paragraphBreak));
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

    /**
     * Turns paired inline markers in every TEXT token into legacy markup: {@code **bold**} {@code §l},
     * {@code *italic*} and {@code _italic_} {@code §o}, {@code __underline__} {@code §n}, {@code ~~strike~~}
     * {@code §m} and {@code `code`} {@code §7}. An unclosed marker stays as written, and a backslash before a
     * marker character writes it literally. A single {@code _} only opens when the characters outside it are not
     * letters or digits, so {@code minecraft:iron_ingot} keeps its underscores.
     */
    private static List<FtbText.Token> decorate(List<FtbText.Token> tokens) {
        List<FtbText.Token> out = new ArrayList<>(tokens.size());
        for (FtbText.Token token : tokens) {
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                out.add(token);
                continue;
            }
            String text = decorate(token.text());
            if (!text.isEmpty()) {
                out.add(withText(token, text));
            }
        }
        return List.copyOf(out);
    }

    private static String decorate(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length() && "\\*_`~".indexOf(text.charAt(i + 1)) >= 0) {
                out.append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            String[] markers = {"**", "__", "~~", "`", "*", "_"};
            boolean matched = false;
            for (String marker : markers) {
                if (!text.startsWith(marker, i)) {
                    continue;
                }
                int close = closeOf(text, marker, i);
                if (close < 0) {
                    out.append(marker);
                    i += marker.length();
                } else {
                    char code = switch (marker) {
                        case "**" -> 'l';
                        case "__" -> 'n';
                        case "~~" -> 'm';
                        case "`" -> '7';
                        default -> 'o';
                    };
                    out.append('\u00a7').append(code)
                            .append(text, i + marker.length(), close)
                            .append("\u00a7r");
                    i = close + marker.length();
                }
                matched = true;
                break;
            }
            if (!matched) {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /**
     * Where the marker opened at {@code open} closes, or -1 when it never does (the marker then stays literal).
     * A single {@code _} also needs a non-alphanumeric neighbour outside both ends.
     */
    private static int closeOf(String text, String marker, int open) {
        if ("_".equals(marker)) {
            if (open > 0 && Character.isLetterOrDigit(text.charAt(open - 1))) {
                return -1;
            }
            int from = open + 1;
            while (true) {
                int close = text.indexOf('_', from);
                if (close < 0) {
                    return -1;
                }
                int after = close + 1;
                if (after >= text.length() || !Character.isLetterOrDigit(text.charAt(after))) {
                    return close;
                }
                from = close + 1;
            }
        }
        return text.indexOf(marker, open + marker.length());
    }

    private static FtbText.Token specialToken(FtbText.Line line, FtbText.Token.Kind kind) {
        for (FtbText.Token token : line.tokens()) {
            if (token.kind() == kind) {
                return token;
            }
        }
        return null;
    }

    private record TableStart(Table block, int next) {
    }

    /**
     * A markdown table opening at {@code lines[start]}: a header row of {@code |}-separated cells (special tokens
     * stay in their cell), a separator row whose cells are dashes with optional colons, then the {@code |} rows
     * that follow, padded or trimmed to the header's column count. Null when the two first lines are not that.
     */
    private static TableStart tableStart(List<FtbText.Line> lines, int start) {
        if (start + 1 >= lines.size() || !containsPipe(lines.get(start))) {
            return null;
        }
        List<List<FtbText.Token>> headers = splitCells(lines.get(start));
        if (headers.isEmpty()) {
            return null;
        }
        List<Align> aligns = separatorAligns(splitCells(lines.get(start + 1)), headers.size());
        if (aligns == null) {
            return null;
        }
        List<List<FtbText.Token>> headerCells = new ArrayList<>(headers.size());
        for (List<FtbText.Token> cell : headers) {
            headerCells.add(decorate(trimCell(cell)));
        }
        List<List<List<FtbText.Token>>> rows = new ArrayList<>();
        int cols = headers.size();
        int j = start + 2;
        while (j < lines.size() && !lines.get(j).blank() && containsPipe(lines.get(j))) {
            List<List<FtbText.Token>> cells = splitCells(lines.get(j));
            List<List<FtbText.Token>> row = new ArrayList<>(cols);
            for (int c = 0; c < cols; c++) {
                row.add(decorate(trimCell(c < cells.size() ? cells.get(c) : List.of())));
            }
            rows.add(List.copyOf(row));
            j++;
        }
        return new TableStart(new Table(List.copyOf(headerCells), List.copyOf(rows), aligns), j);
    }

    /** The alignments a separator row declares, or null when it is not one dash row of {@code cols} cells. */
    private static List<Align> separatorAligns(List<List<FtbText.Token>> cells, int cols) {
        if (cells.size() != cols) {
            return null;
        }
        List<Align> out = new ArrayList<>(cols);
        for (List<FtbText.Token> cell : cells) {
            StringBuilder text = new StringBuilder();
            for (FtbText.Token token : cell) {
                if (token.kind() != FtbText.Token.Kind.TEXT) {
                    return null;
                }
                text.append(token.text());
            }
            String cellText = text.toString().strip();
            boolean left = cellText.startsWith(":");
            boolean right = cellText.endsWith(":") && cellText.length() > 1;
            String dashes = cellText;
            if (left) {
                dashes = dashes.substring(1);
            }
            if (right) {
                dashes = dashes.substring(0, dashes.length() - 1);
            }
            if (dashes.length() < 2 || !dashes.chars().allMatch(c -> c == '-')) {
                return null;
            }
            out.add(left && right ? Align.CENTER : right ? Align.RIGHT : Align.LEFT);
        }
        return List.copyOf(out);
    }

    /** Splits a line's TEXT tokens on {@code |}; every other token stays in the cell it fell into. */
    private static List<List<FtbText.Token>> splitCells(FtbText.Line line) {
        List<List<FtbText.Token>> cells = new ArrayList<>();
        List<FtbText.Token> cell = new ArrayList<>();
        cells.add(cell);
        for (FtbText.Token token : line.tokens()) {
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                cell.add(token);
                continue;
            }
            String text = token.text();
            int from = 0;
            while (true) {
                int bar = text.indexOf('|', from);
                if (bar < 0) {
                    if (from < text.length()) {
                        cell.add(withText(token, text.substring(from)));
                    }
                    break;
                }
                if (bar > from) {
                    cell.add(withText(token, text.substring(from, bar)));
                }
                cell = new ArrayList<>();
                cells.add(cell);
                from = bar + 1;
            }
        }
        // a leading or trailing pipe leaves one empty edge cell; it is the pipe, not a column
        if (cells.size() > 1 && blankCell(cells.get(0))) {
            cells.remove(0);
        }
        if (cells.size() > 1 && blankCell(cells.get(cells.size() - 1))) {
            cells.remove(cells.size() - 1);
        }
        return cells;
    }

    private static boolean blankCell(List<FtbText.Token> cell) {
        for (FtbText.Token token : cell) {
            if (token.kind() != FtbText.Token.Kind.TEXT || !token.text().isBlank()) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsPipe(FtbText.Line line) {
        for (FtbText.Token token : line.tokens()) {
            if (token.kind() == FtbText.Token.Kind.TEXT && token.text().indexOf('|') >= 0) {
                return true;
            }
        }
        return false;
    }

    /** The cell's words with the spaces at its two ends taken off (a special token at an end keeps them). */
    private static List<FtbText.Token> trimCell(List<FtbText.Token> cell) {
        List<FtbText.Token> out = new ArrayList<>(cell);
        for (int k = 0; k < out.size(); k++) {
            FtbText.Token token = out.get(k);
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                break;
            }
            String text = token.text().stripLeading();
            if (text.isEmpty()) {
                out.remove(k);
                k--;
                continue;
            }
            out.set(k, withText(token, text));
            break;
        }
        for (int k = out.size() - 1; k >= 0; k--) {
            FtbText.Token token = out.get(k);
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                break;
            }
            String text = token.text().stripTrailing();
            if (text.isEmpty()) {
                out.remove(k);
                continue;
            }
            out.set(k, withText(token, text));
            break;
        }
        return out;
    }

    private static FtbText.Token withText(FtbText.Token token, String text) {
        return new FtbText.Token(token.kind(), text, token.target(), token.width(), token.height(), token.count(), token.args());
    }
}
