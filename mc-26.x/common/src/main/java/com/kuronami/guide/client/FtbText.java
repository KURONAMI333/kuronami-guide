package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

/**
 * Parses the markup FTB Quests descriptions are written in into lines of drawable tokens. The parser is plain Java, so
 * the client screen and JUnit can both use it without the game.
 * <p>
 * Besides the markup FTB Quests already writes ({@code &x} colours, {@code \n}, {@code {@pagebreak}},
 * {@code {image:path width:150 height:150}}), this understands three link tokens of its own:
 * {@code {open_url:url label}}, {@code {quest:chapter/node label}} and {@code {recipe:namespace:item label}},
 * plus an inline item token: {@code {item:namespace:item}} / {@code {item:namespace:item 4}}.
 * A token this parser does not know stays in the text as written, so a pack that uses a newer ftb-quests token loses
 * nothing (2026-10-21). The guidebook adds {@code {embed:namespace:recipe}}: a recipe drawn in the description itself,
 * where {@code {recipe:}} stays an external-viewer link.
 */
final class FtbText {

    /** A texture path and nothing else: no scheme, no backslash, no leading slash, no upper case. */
    private static final Pattern IMAGE_TARGET = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_.-][a-z0-9/._-]*");
    /** An item id, with the namespace optional (Minecraft's own default is {@code minecraft}). */
    private static final Pattern ITEM_TARGET = Pattern.compile("(?:[a-z0-9_.-]+:)?[a-z0-9_.-][a-z0-9/._-]*");

    /**
     * One run of a description line. TEXT carries markup colour codes; links carry their target. An ITEM token
     * carries the id in {@code target} and its stack size in {@code count} (1 when the description gives none).
     * A PART token carries the piece id in {@code target} and its page arguments in {@code args} (empty for every
     * other kind).
     */
    record Token(Kind kind, String text, String target, int width, int height, int count, Map<String, String> args) {
        enum Kind {
            TEXT, IMAGE, OPEN_URL, QUEST, RECIPE, ITEM, ITEM_NAME, ENTITY, RECIPE_EMBED, SCENE, PART,
            KEYBIND, TOOLTIP, COMMAND, TOC, SUBPAGES, SPOTLIGHT, ENTITY_VIEW, ITEM_GRID,
            QUEST_CARD, ACTION_BUTTON, PAGE_TYPE, STAMP, BADGE, MARK, UNDERLINE, PAGE_BREAK,
            MODEL_VIEW, DROPS
        }

        Token {
            args = args == null ? Map.of() : Map.copyOf(args);
        }

        static Token text(String text) {
            return new Token(Kind.TEXT, text, "", 0, 0, 1, Map.of());
        }

        static Token image(String target, int width, int height) {
            return new Token(Kind.IMAGE, "", target, width, height, 1, Map.of());
        }

        static Token image(String target, int width, int height, Map<String, String> args) {
            return new Token(Kind.IMAGE, "", target, width, height, 1, args);
        }

        /** A spotlight: {@code target} is the comma-joined item ids (a {@code #tag} keeps its {@code #}). */
        static Token spotlight(String target, Map<String, String> args) {
            return new Token(Kind.SPOTLIGHT, "", target, 0, 0, 1, args);
        }

        /** An entity view: {@code target} is the entity id and {@code args} its page arguments. */
        static Token entityView(String target, Map<String, String> args) {
            return new Token(Kind.ENTITY_VIEW, "", target, 0, 0, 1, args);
        }

        /** A universal 3D model stage ({@code {model_view:...}}). */
        static Token modelView(String target, Map<String, String> args) {
            return new Token(Kind.MODEL_VIEW, "", target, 0, 0, 1, args);
        }

        /** A data-driven loot/drops list ({@code {drops:item1[@25%][*2],... [title="..."]}}). */
        static Token drops(String target, Map<String, String> args) {
            return new Token(Kind.DROPS, "", target, 0, 0, 1, args);
        }

        /** A standalone stamp image: {@code target} is the texture resource id and {@code args} its size/align. */
        static Token stamp(String target, Map<String, String> args) {
            return new Token(Kind.STAMP, "", target, 0, 0, 1, args);
        }

        /** An item grid: {@code target} is the comma-joined {@code id[*count]} specs. */
        static Token itemGrid(String target, Map<String, String> args) {
            return new Token(Kind.ITEM_GRID, "", target, 0, 0, 1, args);
        }

        static Token link(Kind kind, String target, String label) {
            return new Token(kind, label, target, 0, 0, 1, Map.of());
        }

        static Token item(String target, int count) {
            return item(target, count, Map.of());
        }

        static Token item(String target, int count, Map<String, String> args) {
            return new Token(Kind.ITEM, "", target, 0, 0, count, args);
        }

        /** A bare live item name ({@code {item_name:<id>}}): no icon, the item's own name as the words. */
        static Token itemName(String target) {
            return new Token(Kind.ITEM_NAME, "", target, 0, 0, 1, Map.of());
        }

        /** Whether an item token draws its live name beside the icon ({@code label} / {@code name}). */
        boolean hasItemLabel() {
            return kind == Kind.ITEM && "true".equals(args.get("label"));
        }

        /** Whether an item token draws its icon and live name inside a rounded chip ({@code badge}). */
        boolean hasItemBadge() {
            return kind == Kind.ITEM && "true".equals(args.get("badge"));
        }

        /** The chip tone for an item badge ({@code neutral} or {@code accent}). */
        String itemBadgeTone() {
            return normalizeItemBadgeTone(args.get("tone"));
        }

        /** An inline pill/badge ({@code {badge:<text> [tone=...]}} or {@code `<text>`}). */
        static Token badge(String text, String tone) {
            return new Token(Kind.BADGE, text, "", 0, 0, 1, Map.of("tone", normalizeBadgeTone(tone)));
        }

        /** The tone of a badge token ({@code neutral}, {@code accent}, {@code warn} or {@code ok}). */
        String badgeTone() {
            return normalizeBadgeTone(args.get("tone"));
        }

        /** An inline highlight marker ({@code {mark:<text> [tone=...]}} or {@code ==<text>==}). */
        static Token mark(String text, String tone) {
            return new Token(Kind.MARK, text, "", 0, 0, 1, Map.of("tone", normalizeMarkTone(tone)));
        }

        /** The tone of a highlight marker token ({@code accent} or {@code warn}). */
        String markTone() {
            return normalizeMarkTone(args.get("tone"));
        }

        /** An inline subtle underline ({@code __<text>__}). */
        static Token underline(String text) {
            return new Token(Kind.UNDERLINE, text, "", 0, 0, 1, Map.of());
        }

        static Token entity(String target) {
            return new Token(Kind.ENTITY, "", target, 0, 0, 1, Map.of());
        }

        /** An embedded recipe: {@code target} is a recipe id, drawn inline instead of opening a viewer. */
        static Token embed(String target) {
            return new Token(Kind.RECIPE_EMBED, "", target, 0, 0, 1, Map.of());
        }

        /** An embedded scene: {@code target} names {@code assets/<ns>/kuronami_guide/scenes/<scene>.json}. */
        static Token scene(String target) {
            return new Token(Kind.SCENE, "", target, 0, 0, 1, Map.of());
        }

        /** A page piece: {@code target} is the piece id and {@code args} its page arguments. */
        static Token part(String target, Map<String, String> args) {
            return new Token(Kind.PART, "", target, 0, 0, 1, args);
        }

        /** A key name ({@code {key:...}}): {@code target} is the keybind id the screen resolves to a key label. */
        static Token keybind(String target) {
            return new Token(Kind.KEYBIND, "", target, 0, 0, 1, Map.of());
        }

        /** A hover tip: {@code text} is the drawn label, {@code target} the legacy-coloured hover text. */
        static Token tooltip(String label, String hover) {
            return tooltip(label, hover, "");
        }

        /** A hover tip with an optional inline texture icon drawn before the label. */
        static Token tooltip(String label, String hover, String icon) {
            Map<String, String> args = icon == null || icon.isEmpty() ? Map.of() : Map.of("icon", icon);
            return new Token(Kind.TOOLTIP, label, hover, 0, 0, 1, args);
        }

        /** The inline icon texture of a tooltip token, or {@code ""} when it draws none. */
        String tooltipIcon() {
            return args.getOrDefault("icon", "");
        }

        /** A command link: {@code target} is the command as written, {@code text} the label it shows. */
        static Token command(String command, String label) {
            return new Token(Kind.COMMAND, label, command, 0, 0, 1, Map.of());
        }

        /** A table of contents token ({@code {toc}}): lists this page's headings. */
        static Token toc() {
            return new Token(Kind.TOC, "", "", 0, 0, 1, Map.of());
        }

        /** A subpage list token: {@code target} is the chapter id, or empty for the chapter this page belongs to. */
        static Token subpages(String chapterId) {
            return new Token(Kind.SUBPAGES, "", chapterId == null ? "" : chapterId, 0, 0, 1, Map.of());
        }

        /** A quest card: {@code target} is the quest key as written, {@code args} its page arguments (title). */
        static Token questCard(String target, Map<String, String> args) {
            return new Token(Kind.QUEST_CARD, "", target, 0, 0, 1, args);
        }

        /** An action button: {@code target} is the event id, {@code args} carries label/done_label/when. */
        static Token actionButton(String target, Map<String, String> args) {
            return new Token(Kind.ACTION_BUTTON, "", target, 0, 0, 1, args);
        }

        /** An explicit spread page break ({@code {page_break}}). */
        static Token pageBreak() {
            return new Token(Kind.PAGE_BREAK, "", "", 0, 0, 1, Map.of());
        }

        /** A whole-page type declaration: {@code target} is the page-type id, {@code args} its page arguments. */
        static Token pageType(String target, Map<String, String> args) {
            return new Token(Kind.PAGE_TYPE, "", target, 0, 0, 1, args);
        }
    }

    /** One source line. A blank line is a paragraph break, not an empty drawing line. */
    record Line(List<Token> tokens) {
        boolean blank() {
            for (Token t : tokens) {
                if (t.kind() == Token.Kind.IMAGE || t.kind() == Token.Kind.ITEM
                        || t.kind() == Token.Kind.ITEM_NAME
                        || t.kind() == Token.Kind.ENTITY || t.kind() == Token.Kind.RECIPE_EMBED
                        || t.kind() == Token.Kind.SCENE || t.kind() == Token.Kind.PART
                        || t.kind() == Token.Kind.KEYBIND || t.kind() == Token.Kind.TOOLTIP
                        || t.kind() == Token.Kind.COMMAND || t.kind() == Token.Kind.TOC
                        || t.kind() == Token.Kind.SUBPAGES || t.kind() == Token.Kind.SPOTLIGHT
                        || t.kind() == Token.Kind.ENTITY_VIEW || t.kind() == Token.Kind.ITEM_GRID
                        || t.kind() == Token.Kind.MODEL_VIEW || t.kind() == Token.Kind.DROPS
                        || t.kind() == Token.Kind.QUEST_CARD || t.kind() == Token.Kind.ACTION_BUTTON
                        || t.kind() == Token.Kind.PAGE_TYPE || t.kind() == Token.Kind.STAMP
                        || t.kind() == Token.Kind.PAGE_BREAK
                        || !t.text().isBlank()) {
                    return false;
                }
            }
            return true;
        }
    }

    static String legacyColors(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && s.charAt(i + 1) == '&') {
                out.append('&');
                i++;
            } else if (c == '&' && i + 1 < s.length() && "0123456789abcdefklmnor".indexOf(Character.toLowerCase(s.charAt(i + 1))) >= 0) {
                out.append('\u00a7').append(Character.toLowerCase(s.charAt(i + 1)));
                i++;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** Turns a JSON text component into the same markup, keeping the clicks a description may carry. */
    static String componentMarkup(Component component) {
        StringBuilder out = new StringBuilder();
        for (Component leaf : FlatComponents.flatten(component)) {
            String text = leaf.getString();
            if (text.isEmpty()) {
                continue;
            }
            ClickEvent click = leaf.getStyle().getClickEvent();
            if (click instanceof ClickEvent.OpenUrl openUrl) {
                out.append("{open_url:").append(openUrl.uri()).append(' ').append(text).append('}');
            } else if (click instanceof ClickEvent.ChangePage changePage) {
                String target = String.valueOf(changePage.page()); // 26.x ChangePage carries an int; the string form is unrecoverable
                int page = target.lastIndexOf('/');
                if (page > 0 && target.substring(page + 1).chars().allMatch(Character::isDigit)) {
                    target = target.substring(0, page);
                }
                out.append("{quest:").append(target).append(' ').append(text).append('}');
            } else {
                out.append(text.replace("\\&", "&").replace("&", "\\&"));
            }
        }
        return out.toString();
    }

    /**
     * Reads a description that is entirely a JSON text component as a component, and otherwise reads each of its lines
     * that is entirely a component. FTB Quests keeps a description as an array of lines and the importer joins them
     * with {@code \n}, so a pack may put plain text and JSON components in the same description, and a pretty-printed
     * component spans lines. {@code resolver} returns null when the text is not JSON it can read, and the text then
     * stays as written.
     */
    static String resolveJsonLines(String raw, Function<String, String> resolver) {
        String whole = resolveWholeJson(raw, resolver);
        if (whole != null) {
            return whole;
        }
        StringBuilder out = new StringBuilder(raw.length());
        boolean first = true;
        int start = 0;
        for (int i = 0; i <= raw.length(); i++) {
            boolean end = i == raw.length();
            if (!end && raw.charAt(i) != '\n' && raw.charAt(i) != '\r') {
                continue;
            }
            if (!first) {
                out.append('\n');
            }
            first = false;
            String line = raw.substring(start, i);
            String resolved = resolveJsonLine(line, resolver);
            out.append(resolved != null ? resolved : line);
            if (!end && raw.charAt(i) == '\r' && i + 1 < raw.length() && raw.charAt(i + 1) == '\n') {
                i++;
            }
            start = i + 1;
        }
        return out.toString();
    }

    /** A component formatted over several lines; single-line JSON is left to the line pass. */
    private static String resolveWholeJson(String raw, Function<String, String> resolver) {
        String trimmed = raw.strip();
        if (trimmed.indexOf('\n') < 0 && trimmed.indexOf('\r') < 0) {
            return null;
        }
        return resolveContainer(trimmed, resolver);
    }

    private static String resolveJsonLine(String line, Function<String, String> resolver) {
        return resolveContainer(line.strip(), resolver);
    }

    private static String resolveContainer(String trimmed, Function<String, String> resolver) {
        if (trimmed.length() < 2) {
            return null;
        }
        char first = trimmed.charAt(0);
        char last = trimmed.charAt(trimmed.length() - 1);
        boolean object = first == '{' && last == '}' && startsWithKey(trimmed);
        boolean array = first == '[' && last == ']' && startsWithElement(trimmed);
        if (!object && !array) {
            return null;
        }
        try {
            return resolver.apply(trimmed);
        } catch (RuntimeException notJson) {
            return null;
        }
    }

    /** A {@code [} only opens JSON when an object, string or array follows; {@code [Optional]} is prose. */
    private static boolean startsWithElement(String trimmed) {
        char next = nextNonSpace(trimmed);
        return next == '{' || next == '"' || next == '[';
    }

    /** A {@code {} only opens JSON when a key or the end follows, so prose in braces is not parsed. */
    private static boolean startsWithKey(String trimmed) {
        char next = nextNonSpace(trimmed);
        return next == '"' || next == '}';
    }

    private static char nextNonSpace(String trimmed) {
        for (int i = 1; i < trimmed.length(); i++) {
            if (!Character.isWhitespace(trimmed.charAt(i))) {
                return trimmed.charAt(i);
            }
        }
        return 0;
    }

    static List<Line> descriptionLines(String raw) {
        List<Line> out = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        List<Token> line = new ArrayList<>();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\n' || c == '\r') {
                flush(text, line);
                out.add(new Line(List.copyOf(line)));
                line.clear();
                continue;
            }
            if (c == '\\' && i + 1 < raw.length() && raw.charAt(i + 1) == 'n') {
                flush(text, line);
                out.add(new Line(List.copyOf(line)));
                line.clear();
                i++;
                continue;
            }
            if (c == '{') {
                int end = tokenEnd(raw, i + 1);
                if (end > i) {
                    String body = raw.substring(i + 1, end);
                    if (body.equals("@pagebreak")) {
                        // a page break is a paragraph break in this sheet (WP5 gives it pages)
                        flush(text, line);
                        out.add(new Line(List.copyOf(line)));
                        line.clear();
                        out.add(new Line(List.of()));
                        i = end;
                        continue;
                    }
                    Token token = token(body);
                    if (token != null) {
                        flush(text, line);
                        line.add(token);
                        i = end;
                        continue;
                    }
                }
            }
            text.append(c);
        }
        flush(text, line);
        out.add(new Line(List.copyOf(line)));
        while (!out.isEmpty() && out.get(out.size() - 1).blank()) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    /**
     * The index of the {@code }} closing the token whose {@code {} was just consumed, or -1 when the line holds none.
     * A brace inside a double-quoted attribute value does not close the token — an {@code nbt="{...}"} value carries
     * braces of its own — and a backslash escape inside the quotes hides the character after it.
     */
    static int tokenEnd(String raw, int from) {
        boolean quoted = false;
        for (int j = from; j < raw.length(); j++) {
            char c = raw.charAt(j);
            if (quoted) {
                if (c == '\\' && j + 1 < raw.length()) {
                    j++;
                } else if (c == '"') {
                    quoted = false;
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == '}') {
                return j;
            }
        }
        return -1;
    }

    /**
     * Whether a token's first word moves to the next line before wrapping: it does not fit the room left on this line,
     * but fits a whole line. A word that fits no line (a long link label, Japanese prose with no spaces) stays where
     * it is and {@link #wrap} breaks it between characters.
     */
    static boolean movesFirstWordDown(int used, String text, int width, java.util.function.ToIntFunction<String> measure) {
        if (used <= 0) {
            return false;
        }
        int space = text.indexOf(' ');
        String firstWord = space >= 0 ? text.substring(0, space + 1) : text;
        int wordWidth = measure.applyAsInt(firstWord);
        return wordWidth > Math.max(1, width - used) && wordWidth <= width;
    }

    /**
     * Splits one token's text into lines at {@code width}, keeping the legacy colour and style codes that were active
     * when a line starts, so a word carried to the next line keeps the colour it had. {@code firstWidth} is the room
     * left on the current line and later lines get {@code width}. A word wider than the line is broken between
     * characters instead of running past it.
     */
    static List<String> wrap(String text, int firstWidth, int width, java.util.function.ToIntFunction<String> measure) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        StringBuilder style = new StringBuilder();
        int used = 0;
        int limit = Math.max(1, firstWidth);
        int full = Math.max(1, width);
        int i = 0;
        while (i < text.length()) {
            int start = i;
            i = endOfWord(text, i);
            String word = text.substring(start, i);
            int wordWidth = measure.applyAsInt(word);
            if (used > 0 && used + wordWidth > limit) {
                out.add(line.toString());
                line = new StringBuilder(style);
                used = 0;
                limit = full;
            }
            if (wordWidth <= limit - used) {
                line.append(word);
                updateStyle(style, word);
                used += wordWidth;
                continue;
            }
            for (int j = 0; j < word.length(); ) {
                if (word.charAt(j) == '\u00a7' && j + 1 < word.length()) {
                    line.append(word, j, j + 2);
                    updateStyle(style, word.substring(j, j + 2));
                    j += 2;
                    continue;
                }
                int chars = Character.charCount(word.codePointAt(j));
                String point = word.substring(j, j + chars);
                int pointWidth = measure.applyAsInt(point);
                if (used > 0 && used + pointWidth > limit) {
                    out.add(line.toString());
                    line = new StringBuilder(style);
                    used = 0;
                    limit = full;
                }
                line.append(point);
                used += pointWidth;
                j += chars;
            }
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
        if (out.isEmpty()) {
            out.add(text);
        }
        return out;
    }

    /** A word with the space after it, or the rest of the text. */
    private static int endOfWord(String text, int start) {
        int i = start;
        while (i < text.length() && text.charAt(i) != ' ') {
            i++;
        }
        return i < text.length() ? i + 1 : i;
    }

    /** Keeps the § colour and style codes a line carries, so the next line can start in the same state. */
    private static void updateStyle(StringBuilder style, String segment) {
        for (int i = 0; i + 1 < segment.length(); i++) {
            if (segment.charAt(i) != '\u00a7') {
                continue;
            }
            char code = Character.toLowerCase(segment.charAt(i + 1));
            if (code == 'r') {
                style.setLength(0);
            } else if ("0123456789abcdef".indexOf(code) >= 0) {
                style.setLength(0);
                style.append('\u00a7').append(code);
            } else if ("klmno".indexOf(code) >= 0) {
                style.append('\u00a7').append(code);
            }
            i++;
        }
    }

    private static void flush(StringBuilder text, List<Token> line) {
        if (text.isEmpty()) {
            return;
        }
        line.add(Token.text(legacyColors(text.toString())));
        text.setLength(0);
    }

    /** A brace token, or null when the braces are prose. */
    private static Token token(String body) {
        if (body.startsWith("image:") || body.startsWith("gallery:")) {
            return imageToken(body.substring(body.indexOf(':') + 1));
        }
        if (body.startsWith("spotlight:")) {
            return spotlightToken(body.substring("spotlight:".length()));
        }
        if (body.startsWith("entity_view:")) {
            return entityViewToken(body.substring("entity_view:".length()));
        }
        if (body.startsWith("model_view:")) {
            return modelViewToken(body.substring("model_view:".length()));
        }
        if (body.startsWith("drops:")) {
            return dropsToken(body.substring("drops:".length()));
        }
        if (body.startsWith("stamp:")) {
            return stampToken(body.substring("stamp:".length()));
        }
        if (body.startsWith("item_grid:")) {
            return itemGridToken(body.substring("item_grid:".length()));
        }
        if (body.equals("page_break")) {
            return Token.pageBreak();
        }
        if (body.equals("toc")) {
            return Token.toc();
        }
        if (body.equals("subpages") || body.equals("category_index")) {
            return Token.subpages("");
        }
        if (body.startsWith("subpages:")) {
            String chapter = body.substring("subpages:".length()).strip();
            return chapter.isEmpty() ? Token.subpages("") : Token.subpages(chapter);
        }
        if (body.startsWith("category_index:")) {
            String chapter = body.substring("category_index:".length()).strip();
            return chapter.isEmpty() ? Token.subpages("") : Token.subpages(chapter);
        }
        if (body.startsWith("badge:")) {
            return badgeToken(body.substring("badge:".length()));
        }
        if (body.startsWith("mark:")) {
            return markToken(body.substring("mark:".length()));
        }
        if (body.startsWith("key:")) {
            String name = body.substring("key:".length()).strip();
            return name.isEmpty() ? null : Token.keybind(name);
        }
        if (body.startsWith("tip:")) {
            String rest = body.substring("tip:".length());
            int split = rest.indexOf('|');
            if (split < 0) {
                // no hover text: the braces stay prose
                return null;
            }
            String label = rest.substring(0, split).strip();
            String after = rest.substring(split + 1).strip();
            String hover = after;
            String icon = "";
            int bar = after.indexOf('|');
            if (bar >= 0) {
                String candidateHover = after.substring(0, bar).strip();
                String candidateIcon = after.substring(bar + 1).strip();
                if (!candidateHover.isEmpty() && validTipIcon(candidateIcon)) {
                    hover = candidateHover;
                    icon = candidateIcon;
                }
            }
            return label.isEmpty() || hover.isEmpty() ? null : Token.tooltip(label, hover, icon);
        }
        if (body.startsWith("command:")) {
            return command(body.substring("command:".length()));
        }
        if (body.startsWith("tag:")) {
            return tag(body.substring("tag:".length()));
        }
        if (body.startsWith("item:")) {
            return item(body.substring("item:".length()));
        }
        if (body.startsWith("item_name:")) {
            String target = body.substring("item_name:".length()).strip();
            // an id the game could never parse would draw nothing; keep the braces as prose instead
            return itemTargetOk(target) ? Token.itemName(target) : null;
        }
        if (body.startsWith("entity:")) {
            String[] parts = body.substring("entity:".length()).strip().split("\\s+");
            if (parts.length == 0 || !ITEM_TARGET.matcher(parts[0]).matches()) {
                // an id the game could never parse would draw nothing; keep the braces as prose instead
                return null;
            }
            return Token.entity(parts[0]);
        }
        if (body.startsWith("open_url:")) {
            return link(Token.Kind.OPEN_URL, "open_url:", body.substring("open_url:".length()));
        }
        if (body.startsWith("quest_card:")) {
            return questCardToken(body.substring("quest_card:".length()));
        }
        if (body.startsWith("button:")) {
            return buttonToken(body.substring("button:".length()));
        }
        if (body.startsWith("page_type:")) {
            return pageTypeToken(body.substring("page_type:".length()));
        }
        if (body.startsWith("quest:")) {
            return link(Token.Kind.QUEST, "quest:", body.substring("quest:".length()));
        }
        if (body.startsWith("link:")) {
            return link(Token.Kind.QUEST, "link:", body.substring("link:".length()));
        }
        if (body.startsWith("recipe:")) {
            return link(Token.Kind.RECIPE, "recipe:", body.substring("recipe:".length()));
        }
        if (body.startsWith("embed:")) {
            EmbedSpec spec = EmbedSpec.parse(body.substring("embed:".length()));
            return spec.isEmpty() ? null : Token.embed(spec.canonical());
        }
        if (body.startsWith("scene:")) {
            String id = body.substring("scene:".length()).strip();
            return ITEM_TARGET.matcher(id).matches() ? Token.scene(id) : null;
        }
        if (body.startsWith("part:")) {
            return part(body.substring("part:".length()));
        }
        return null;
    }

    /**
     * Splits on whitespace without splitting inside a double-quoted run, keeping the quotes in the parts so
     * {@link #unquote} can read them later. An unclosed quote runs to the end of the value.
     */
    static List<String> splitQuoted(String value) {
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < value.length()) {
            while (i < value.length() && Character.isWhitespace(value.charAt(i))) {
                i++;
            }
            if (i >= value.length()) {
                break;
            }
            int start = i;
            boolean quoted = false;
            while (i < value.length()) {
                char c = value.charAt(i);
                if (quoted) {
                    if (c == '\\' && i + 1 < value.length()) {
                        i += 2;
                    } else {
                        if (c == '"') {
                            quoted = false;
                        }
                        i++;
                    }
                } else if (c == '"') {
                    quoted = true;
                    i++;
                } else if (Character.isWhitespace(c)) {
                    break;
                } else {
                    i++;
                }
            }
            out.add(value.substring(start, i));
        }
        return out;
    }

    /** The value with one pair of surrounding double quotes removed and its {@code \"}/{@code \\} escapes undone. */
    static String unquote(String value) {
        if (value == null || value.length() < 2 || !value.startsWith("\"") || !value.endsWith("\"")) {
            return value == null ? "" : value;
        }
        String inner = value.substring(1, value.length() - 1);
        StringBuilder out = new StringBuilder(inner.length());
        for (int i = 0; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (c == '\\' && i + 1 < inner.length() && (inner.charAt(i + 1) == '"' || inner.charAt(i + 1) == '\\')) {
                out.append(inner.charAt(i + 1));
                i++;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** Whether a part reads as a {@code key=value} or legacy {@code key:value} attribute rather than a list entry. */
    private static boolean isAttrPart(String part) {
        int eq = part.indexOf('=');
        int colon = part.indexOf(':');
        int cut = eq > 0 && (colon < 0 || eq < colon) ? eq : colon;
        if (cut <= 0) {
            return false;
        }
        String key = part.substring(0, cut).toLowerCase(Locale.ROOT);
        return switch (key) {
            case "width", "height", "caption", "title", "border", "zoom", "scale", "offset", "rotate",
                    "rotation", "yaw", "pitch", "mode", "style", "tint", "silhouette", "head", "chest", "legs",
                    "feet", "mainhand", "offhand", "block_state",
                    "name", "nbt", "cols", "link_recipe", "text", "event", "label", "done_label", "when" -> true;
            default -> false;
        };
    }

    /**
     * Joins a comma list written with spaces after its commas ({@code a.png, b.png}) back into its first part.
     * Returns the joined first part and the index just past it, via {@code parts} being trimmed in place is not
     * possible, so callers consume {@code parts} from {@code from} on and use {@link #joinCommaParts}.
     */
    private static int commaHeadEnd(List<String> parts) {
        int end = 1;
        while (end < parts.size() && parts.get(end - 1).endsWith(",") && !isAttrPart(parts.get(end))) {
            end++;
        }
        return end;
    }

    private static String joinCommaParts(List<String> parts, int end) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < end; i++) {
            out.append(parts.get(i));
        }
        return out.toString();
    }

    /** The {@code key=value} (or legacy {@code key:value}) attributes among {@code parts[from..]}, values unquoted. */
    static Map<String, String> parseAttrs(List<String> parts, int from) {
        Map<String, String> args = new LinkedHashMap<>();
        for (int i = from; i < parts.size(); i++) {
            String part = parts.get(i);
            int eq = part.indexOf('=');
            int colon = part.indexOf(':');
            int cut = eq > 0 && (colon < 0 || eq < colon) ? eq : colon;
            if (cut <= 0) {
                continue;
            }
            String key = part.substring(0, cut).toLowerCase(Locale.ROOT);
            args.put(key, unquote(part.substring(cut + 1)));
        }
        return args;
    }

    private static List<String> csv(String value) {
        List<String> out = new ArrayList<>();
        for (String piece : value.split(",")) {
            String trimmed = piece.strip();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    /**
     * {@code {image:<path>[,<path>...] [width:W] [height:H] [caption="..."] [border=true] [zoom=false]}} and its
     * {@code {gallery:...}} synonym. {@code title=} is a caption alias; {@code width=}/{@code height=} spellings are
     * read too. A path the game could never load keeps the whole token as prose, as the single-image form always did.
     */
    private static Token imageToken(String rest) {
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty()) {
            return null;
        }
        int headEnd = commaHeadEnd(parts);
        List<String> targets = csv(joinCommaParts(parts, headEnd));
        if (targets.isEmpty()) {
            return null;
        }
        for (String target : targets) {
            if (!IMAGE_TARGET.matcher(target).matches()) {
                return null;
            }
        }
        Map<String, String> args = parseAttrs(parts, headEnd);
        int width = number(args.getOrDefault("width", "0"));
        int height = number(args.getOrDefault("height", "0"));
        args.remove("width");
        args.remove("height");
        if (!args.containsKey("caption") && args.containsKey("title")) {
            args.put("caption", args.get("title"));
        }
        return Token.image(String.join(",", targets), width, height, args);
    }

    /** {@code {spotlight:<item>[,<item>...] [title="..."] [text="..."] [link_recipe=true]}}; {@code #tag} ids allowed. */
    private static Token spotlightToken(String rest) {
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty() || isAttrPart(parts.get(0))) {
            return null;
        }
        int headEnd = commaHeadEnd(parts);
        List<String> items = csv(joinCommaParts(parts, headEnd));
        if (items.isEmpty()) {
            return null;
        }
        for (String item : items) {
            if (!itemTargetOk(item)) {
                return null;
            }
        }
        Map<String, String> args = parseAttrs(parts, headEnd);
        if (!args.containsKey("text") && args.containsKey("caption")) {
            args.put("text", args.get("caption"));
        }
        return Token.spotlight(String.join(",", items), args);
    }

    /** {@code {entity_view:<entity> [scale=1.0] [offset=0] [rotate=true] [rotation=-45] [name="..."] [height=100] [style=normal|silhouette|ink] [silhouette=true] [tint=#RRGGBB]}}. */
    static Token entityViewToken(String rest) {
        if (rest == null) {
            return null;
        }
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty() || !ITEM_TARGET.matcher(parts.get(0)).matches()) {
            return null;
        }
        return Token.entityView(parts.get(0), parseAttrs(parts, 1));
    }

    /**
     * {@code {model_view:[target] [mode=item|armor_set|block|entity] [scale=auto|<float>] [rotate=true|false]
     * [yaw=<deg>] [pitch=<deg>] [height=<px>] [name="..."] [style=normal|silhouette|ink] [tint=#RRGGBB]
     * [head=...] [chest=...] [legs=...] [feet=...] [mainhand=...] [offhand=...] [block_state=...] [nbt=...]}}.
     */
    static Token modelViewToken(String rest) {
        if (rest == null) {
            return null;
        }
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty()) {
            return null;
        }
        String first = parts.get(0);
        String target = "";
        int attrStart = 0;
        if (!isAttrPart(first) && !first.contains("=")) {
            if (!ITEM_TARGET.matcher(first).matches()) {
                return null;
            }
            target = first;
            attrStart = 1;
        }
        Map<String, String> args = parseAttrs(parts, attrStart);
        if (target.isEmpty()
                && !args.containsKey("head") && !args.containsKey("chest")
                && !args.containsKey("legs") && !args.containsKey("feet")
                && !args.containsKey("mainhand") && !args.containsKey("offhand")
                && !args.containsKey("block_state")) {
            return null;
        }
        return Token.modelView(target, args);
    }

    /** {@code {drops:<item>[@chance][*count],... [title="..."]}}. */
    static Token dropsToken(String rest) {
        if (rest == null) {
            return null;
        }
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty() || isAttrPart(parts.get(0))) {
            return null;
        }
        int headEnd = commaHeadEnd(parts);
        List<String> entries = csv(joinCommaParts(parts, headEnd));
        if (entries.isEmpty()) {
            return null;
        }
        for (String entry : entries) {
            String base = entry;
            int at = base.indexOf('@');
            if (at > 0) {
                base = base.substring(0, at);
            }
            int star = base.lastIndexOf('*');
            if (star > 0) {
                base = base.substring(0, star);
            }
            if (!itemTargetOk(base.strip())) {
                return null;
            }
        }
        return Token.drops(String.join(",", entries), parseAttrs(parts, headEnd));
    }

    /** {@code {stamp:<texture> [size=28] [align=left|center|right]}}. */
    private static Token stampToken(String rest) {
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty() || !ITEM_TARGET.matcher(parts.get(0)).matches()) {
            return null;
        }
        return Token.stamp(parts.get(0), parseAttrs(parts, 1));
    }

    /** {@code {item_grid:<id>[*count][,<id>...] [cols=N]}}; {@code #tag} ids allowed, count defaults to 1. */
    private static Token itemGridToken(String rest) {
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty() || isAttrPart(parts.get(0))) {
            return null;
        }
        int headEnd = commaHeadEnd(parts);
        List<String> specs = csv(joinCommaParts(parts, headEnd));
        if (specs.isEmpty()) {
            return null;
        }
        for (String spec : specs) {
            int star = spec.lastIndexOf('*');
            String id = star > 0 ? spec.substring(0, star) : spec;
            String count = star > 0 ? spec.substring(star + 1) : "";
            if (!itemTargetOk(id) || (!count.isEmpty() && !count.chars().allMatch(Character::isDigit))) {
                return null;
            }
        }
        return Token.itemGrid(String.join(",", specs), parseAttrs(parts, headEnd));
    }

    /** {@code {quest_card:<chapter/node> [title="..."]}}; a bare node belongs to the current chapter. */
    private static Token questCardToken(String rest) {
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty() || isAttrPart(parts.get(0))) {
            return null;
        }
        return Token.questCard(parts.get(0), parseAttrs(parts, 1));
    }

    /**
     * {@code {button:event=<ns:event_id> label="..." done_label="..." when="..."}}; a button with no event
     * can do nothing, so the braces stay prose.
     */
    private static Token buttonToken(String rest) {
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty()) {
            return null;
        }
        Map<String, String> args = parseAttrs(parts, 0);
        String event = args.getOrDefault("event", "");
        return event.isEmpty() ? null : Token.actionButton(event, args);
    }

    /** {@code {page_type:<ns:id> key=value ...}} at the head of a page: the whole page is another mod's. */
    private static Token pageTypeToken(String rest) {
        List<String> parts = splitQuoted(rest.strip());
        if (parts.isEmpty() || isAttrPart(parts.get(0))) {
            return null;
        }
        return Token.pageType(parts.get(0), parseAttrs(parts, 1));
    }

    /**
     * A page piece: {@code <id>} then {@code key=value} pairs. A value is one run of non-space characters, or a
     * double-quoted run that may hold spaces (with {@code \"} and {@code \\} escapes); a repeated key keeps its
     * last value. Anything malformed — no id, a word without {@code =}, an empty unquoted value, an unclosed
     * quote — stays prose, like every token this parser declines. A closing brace inside a quoted value does not
     * end the token ({@link #tokenEnd}).
     */
    private static Token part(String rest) {
        String value = rest.strip();
        if (value.isEmpty()) {
            return null;
        }
        int split = firstSpace(value);
        String id = split < 0 ? value : value.substring(0, split);
        if (!ITEM_TARGET.matcher(id).matches()) {
            return null;
        }
        Map<String, String> args = new LinkedHashMap<>();
        int i = split < 0 ? value.length() : split;
        while (true) {
            while (i < value.length() && value.charAt(i) == ' ') {
                i++;
            }
            if (i >= value.length()) {
                break;
            }
            int keyStart = i;
            while (i < value.length() && value.charAt(i) != '=' && value.charAt(i) != ' ') {
                i++;
            }
            if (i >= value.length() || value.charAt(i) != '=' || !validPartKey(value.substring(keyStart, i))) {
                return null;
            }
            String key = value.substring(keyStart, i);
            i++;
            if (i >= value.length()) {
                return null;
            }
            String arg;
            if (value.charAt(i) == '"') {
                i++;
                StringBuilder quoted = new StringBuilder();
                boolean closed = false;
                while (i < value.length()) {
                    char c = value.charAt(i);
                    if (c == '\\' && i + 1 < value.length()
                            && (value.charAt(i + 1) == '"' || value.charAt(i + 1) == '\\')) {
                        quoted.append(value.charAt(i + 1));
                        i += 2;
                    } else if (c == '"') {
                        closed = true;
                        i++;
                        break;
                    } else {
                        quoted.append(c);
                        i++;
                    }
                }
                if (!closed || (i < value.length() && value.charAt(i) != ' ')) {
                    return null;
                }
                arg = quoted.toString();
            } else {
                int valueStart = i;
                while (i < value.length() && value.charAt(i) != ' ') {
                    i++;
                }
                if (i == valueStart) {
                    return null;
                }
                arg = value.substring(valueStart, i);
            }
            args.put(key, arg);
        }
        return Token.part(id, args);
    }

    private static int firstSpace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == ' ') {
                return i;
            }
        }
        return -1;
    }

    private static boolean validPartKey(String key) {
        if (key.isEmpty()) {
            return false;
        }
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '_' && c != '-' && c != '.') {
                return false;
            }
        }
        return true;
    }

    /** An item id, or a {@code #tag} id: the leading {@code #} rides along so the screen can resolve the tag. */
    static boolean itemTargetOk(String id) {
        String bare = id.startsWith("#") ? id.substring(1) : id;
        return !bare.isEmpty() && ITEM_TARGET.matcher(bare).matches();
    }

    /** Normalises a {@code {badge:...}} tone to {@code neutral}, {@code accent}, {@code warn} or {@code ok}. */
    static String normalizeBadgeTone(String raw) {
        if (raw == null || raw.isBlank()) {
            return "neutral";
        }
        String s = raw.strip().toLowerCase(Locale.ROOT);
        if ("accent".equals(s) || "warn".equals(s) || "ok".equals(s) || "neutral".equals(s)) {
            return s;
        }
        return "neutral";
    }

    /** Normalises a {@code {mark:...}} tone to {@code accent} or {@code warn}. */
    static String normalizeMarkTone(String raw) {
        if (raw == null || raw.isBlank()) {
            return "accent";
        }
        String s = raw.strip().toLowerCase(Locale.ROOT);
        return "warn".equals(s) ? "warn" : "accent";
    }

    /** Normalises an {@code {item:... badge}} tone to {@code neutral} or {@code accent}. */
    static String normalizeItemBadgeTone(String raw) {
        if (raw == null || raw.isBlank()) {
            return "neutral";
        }
        return "accent".equals(raw.strip().toLowerCase(Locale.ROOT)) ? "accent" : "neutral";
    }

    /**
     * Parses the body of {@code {badge:<text> [tone=...]}} or {@code {mark:<text> [tone=...]}} into
     * {@code [text, rawTone]}, or null when the text is empty or a leading quote is unclosed.
     */
    static String[] parseStyledTokenBody(String rest) {
        if (rest == null) {
            return null;
        }
        String s = rest.strip();
        if (s.isEmpty()) {
            return null;
        }
        if (s.startsWith("\"")) {
            List<String> parts = splitQuoted(s);
            if (parts.isEmpty()) {
                return null;
            }
            String first = parts.get(0);
            if (first.length() < 2 || !first.endsWith("\"")) {
                return null;
            }
            String text = unquote(first).strip();
            if (text.isEmpty()) {
                return null;
            }
            Map<String, String> attrs = parseAttrs(parts, 1);
            return new String[] {text, attrs.getOrDefault("tone", "")};
        }
        int lastSpace = -1;
        for (int i = s.length() - 1; i >= 0; i--) {
            if (Character.isWhitespace(s.charAt(i))) {
                lastSpace = i;
                break;
            }
        }
        if (lastSpace < 0 && s.regionMatches(true, 0, "tone=", 0, 5)) {
            return null;
        }
        String tone = "";
        String text = s;
        if (lastSpace > 0) {
            String tail = s.substring(lastSpace + 1);
            if (tail.length() > 5 && tail.regionMatches(true, 0, "tone=", 0, 5)) {
                tone = unquote(tail.substring(5)).strip();
                text = s.substring(0, lastSpace).strip();
            }
        }
        if (text.isEmpty()) {
            return null;
        }
        return new String[] {text, tone};
    }

    /** {@code {badge:<text> [tone=neutral|accent|warn|ok]}}. */
    private static Token badgeToken(String rest) {
        String[] parsed = parseStyledTokenBody(rest);
        if (parsed == null) {
            return null;
        }
        return Token.badge(legacyColors(parsed[0]), parsed[1]);
    }

    /** {@code {mark:<text> [tone=accent|warn]}}. */
    private static Token markToken(String rest) {
        String[] parsed = parseStyledTokenBody(rest);
        if (parsed == null) {
            return null;
        }
        return Token.mark(legacyColors(parsed[0]), parsed[1]);
    }

    /** {@code {tag:<id> [count] [label]}}: the same item token as {@code {item:#<id>}}. */
    private static Token tag(String rest) {
        String value = rest.strip();
        int split = firstSpace(value);
        String id = split < 0 ? value : value.substring(0, split);
        if (id.isEmpty() || !ITEM_TARGET.matcher(id).matches()) {
            return null;
        }
        return itemToken("#" + id, split < 0 ? "" : value.substring(split + 1));
    }

    /**
     * {@code {item:<id> [count] [label]}} (a {@code #tag} id allowed): the id, its stack size and whether the
     * live name is drawn beside the icon. {@code label} / {@code name} alone (or {@code =true/yes/1}) turn the
     * name on, their false forms turn it off. A word that is neither a count nor a label switch changes nothing.
     */
    private static Token item(String rest) {
        String value = rest.strip();
        int split = firstSpace(value);
        String id = split < 0 ? value : value.substring(0, split);
        return itemToken(id, split < 0 ? "" : value.substring(split + 1));
    }

    private static Token itemToken(String id, String rest) {
        if (!itemTargetOk(id)) {
            // an id the game could never parse would draw nothing; keep the braces as prose instead
            return null;
        }
        int count = 1;
        boolean label = false;
        boolean badge = false;
        String tone = "neutral";
        String trimmed = rest.strip();
        if (!trimmed.isEmpty()) {
            for (String part : trimmed.split("\\s+")) {
                Boolean flag = labelFlag(part);
                if (flag != null) {
                    label = flag;
                    continue;
                }
                Boolean bFlag = badgeFlag(part);
                if (bFlag != null) {
                    badge = bFlag;
                    continue;
                }
                int eq = part.indexOf('=');
                if (eq > 0 && part.substring(0, eq).equalsIgnoreCase("tone")) {
                    tone = normalizeItemBadgeTone(unquote(part.substring(eq + 1)));
                    continue;
                }
                String number = part.startsWith("x") || part.startsWith("X") ? part.substring(1) : part;
                try {
                    count = Math.max(1, Math.min(9999, Integer.parseInt(number)));
                } catch (NumberFormatException notANumber) {
                    // not a count: an unknown word changes nothing
                }
            }
        }
        Map<String, String> args = new LinkedHashMap<>();
        if (label) {
            args.put("label", "true");
        }
        if (badge) {
            args.put("badge", "true");
            args.put("tone", tone);
        }
        return Token.item(id, count, args);
    }

    /** The badge switch a word spells, or null when it is not one: {@code badge}, {@code badge=true} and so on. */
    private static Boolean badgeFlag(String part) {
        int eq = part.indexOf('=');
        String key = (eq < 0 ? part : part.substring(0, eq)).toLowerCase(Locale.ROOT);
        if (!"badge".equals(key)) {
            return null;
        }
        if (eq < 0) {
            return Boolean.TRUE;
        }
        return switch (part.substring(eq + 1).toLowerCase(Locale.ROOT)) {
            case "true", "yes", "1", "on" -> Boolean.TRUE;
            case "false", "no", "0", "off" -> Boolean.FALSE;
            default -> null;
        };
    }

    /** The label switch a word spells, or null when it is not one: {@code label}, {@code name=true} and so on. */
    private static Boolean labelFlag(String part) {
        int eq = part.indexOf('=');
        String key = (eq < 0 ? part : part.substring(0, eq)).toLowerCase(Locale.ROOT);
        if (!key.equals("label") && !key.equals("name")) {
            return null;
        }
        if (eq < 0) {
            return Boolean.TRUE;
        }
        return switch (part.substring(eq + 1).toLowerCase(Locale.ROOT)) {
            case "true", "yes", "1", "on" -> Boolean.TRUE;
            case "false", "no", "0", "off" -> Boolean.FALSE;
            default -> null;
        };
    }

    /**
     * {@code {command:<cmd>|<label>}} or {@code {command:<cmd> <label>}}: with a {@code |} the part before it is the
     * whole command and the part after the label; without one the first space splits command from label, and a
     * command alone shows itself. The command is never run from here: the screen confirms it first.
     */
    private static Token command(String rest) {
        String value = rest.strip();
        if (value.isEmpty()) {
            return null;
        }
        int bar = value.indexOf('|');
        String cmd;
        String label;
        if (bar >= 0) {
            cmd = value.substring(0, bar).strip();
            label = value.substring(bar + 1).strip();
        } else {
            int split = value.indexOf(' ');
            if (split < 0) {
                cmd = value;
                label = value;
            } else {
                cmd = value.substring(0, split).strip();
                label = value.substring(split + 1).strip();
            }
        }
        if (cmd.isEmpty()) {
            return null;
        }
        return Token.command(cmd, label.isEmpty() ? cmd : label);
    }

    /** A tooltip icon: a namespaced {@code .png} texture path with no whitespace and no parent segment. */
    private static boolean validTipIcon(String icon) {
        if (icon.isEmpty() || !icon.endsWith(".png") || icon.contains("..")) {
            return false;
        }
        for (int i = 0; i < icon.length(); i++) {
            if (Character.isWhitespace(icon.charAt(i))) {
                return false;
            }
        }
        return IMAGE_TARGET.matcher(icon).matches();
    }

    /** A link token's body is {@code target} or {@code target label}. */
    private static Token link(Token.Kind kind, String prefix, String rest) {
        String value = rest.strip();
        if (value.isEmpty()) {
            return null;
        }
        int split = value.indexOf(' ');
        String target = split < 0 ? value : value.substring(0, split);
        String label = split < 0 ? target : value.substring(split + 1).strip();
        return Token.link(kind, target, label.isEmpty() ? target : label);
    }

    private static int number(String value) {
        try {
            return Math.max(0, Math.min(1024, Integer.parseInt(value)));
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    private FtbText() {
    }
}
