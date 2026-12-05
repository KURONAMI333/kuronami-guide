package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads one Markdown page with an optional YAML-like frontmatter block.
 * <p>
 * The format is deliberately small: a first {@code ---} line, {@code key: value} lines, and a closing {@code ---}
 * line. Scalars, inline JSON objects/arrays and indented block arrays/maps are enough for the guide fields, so the
 * parser needs no YAML library. Everything after the closing line is the page body and is never interpreted, so a
 * horizontal rule in the body cannot be mistaken for a second frontmatter block. Leading and trailing blank space is
 * trimmed from the body so a page reads the same however the author spaced the fence; inner line breaks stay.
 * <p>
 * Parse failures never throw: the caller gets the problems next to the body so a broken page is reported and skipped
 * without stopping the rest of the pack.
 */
public final class FrontmatterParser {

    public record Result(boolean hasFrontmatter, JsonObject meta, String body,
                         List<GuideDataValidator.Problem> problems) {
    }

    private FrontmatterParser() {
    }

    public static Result parse(String file, String raw) {
        String text = normalize(raw);
        String[] lines = text.split("\n", -1);
        List<GuideDataValidator.Problem> problems = new ArrayList<>();
        if (lines.length == 0 || !isFence(lines[0])) {
            return new Result(false, new JsonObject(), text.strip(), List.of());
        }
        int close = -1;
        for (int i = 1; i < lines.length; i++) {
            if (isFence(lines[i])) {
                close = i;
                break;
            }
        }
        if (close < 0) {
            problems.add(problem(file, 1, "frontmatter is not closed: a second --- line is required"));
            return new Result(false, new JsonObject(), "", List.copyOf(problems));
        }
        String body = join(lines, close + 1).strip();
        List<Line> block = new ArrayList<>();
        for (int i = 1; i < close; i++) {
            String line = lines[i];
            int indent = leadingIndent(line);
            if (hasTabIndent(line, indent)) {
                problems.add(problem(file, i + 1, "tab indentation is not allowed in frontmatter"));
                return new Result(true, new JsonObject(), body, List.copyOf(problems));
            }
            String content = line.substring(indent);
            if (content.isBlank() || content.startsWith("#")) {
                continue;
            }
            block.add(new Line(content, indent, i + 1));
        }
        JsonObject meta = new JsonObject();
        try {
            int next = parseMap(block, 0, block.isEmpty() ? 0 : block.get(0).indent, meta);
            if (next < block.size()) {
                throw new SyntaxException(block.get(next).lineNo,
                        "unexpected indentation or content: " + block.get(next).content.strip());
            }
        } catch (SyntaxException ex) {
            problems.add(problem(file, ex.line, ex.getMessage()));
            return new Result(true, new JsonObject(), body, List.copyOf(problems));
        }
        normalizeRequires(meta);
        return new Result(true, meta, body, List.copyOf(problems));
    }

    private static String normalize(String raw) {
        String text = raw == null ? "" : raw;
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static boolean isFence(String line) {
        return line.strip().equals("---");
    }

    private static int leadingIndent(String line) {
        int i = 0;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
            i++;
        }
        return i;
    }

    private static boolean hasTabIndent(String line, int indent) {
        for (int i = 0; i < indent; i++) {
            if (line.charAt(i) == '\t') {
                return true;
            }
        }
        return false;
    }

    private static String join(String[] lines, int from) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < lines.length; i++) {
            if (i > from) {
                b.append('\n');
            }
            b.append(lines[i]);
        }
        return b.toString();
    }

    private static GuideDataValidator.Problem problem(String file, int line, String message) {
        return new GuideDataValidator.Problem(GuideDataValidator.Severity.ERROR, file, "line " + line, message);
    }

    /** Parses {@code key: value} lines at one indentation level into {@code out}. */
    private static int parseMap(List<Line> lines, int index, int indent, JsonObject out) {
        int i = index;
        while (i < lines.size()) {
            Line line = lines.get(i);
            if (line.indent < indent) {
                break;
            }
            if (line.indent > indent) {
                throw new SyntaxException(line.lineNo, "unexpected indentation: " + line.content.strip());
            }
            if (isArrayItem(line.content)) {
                break;
            }
            int colon = keyColon(line.content);
            if (colon < 0) {
                throw new SyntaxException(line.lineNo, "expected 'key: value' but found: " + line.content.strip());
            }
            String key = line.content.substring(0, colon).strip();
            if (key.isEmpty()) {
                throw new SyntaxException(line.lineNo, "frontmatter key is empty");
            }
            String rest = line.content.substring(colon + 1).strip();
            i++;
            if (valueText(rest).isEmpty()) {
                if (i < lines.size() && lines.get(i).indent > indent) {
                    int childIndent = lines.get(i).indent;
                    if (isArrayItem(lines.get(i).content)) {
                        JsonArray array = new JsonArray();
                        i = parseArray(lines, i, childIndent, array);
                        out.add(key, array);
                    } else {
                        JsonObject child = new JsonObject();
                        i = parseMap(lines, i, childIndent, child);
                        out.add(key, child);
                    }
                } else {
                    out.add(key, JsonNull.INSTANCE);
                }
            } else {
                out.add(key, value(rest, line.lineNo));
            }
        }
        return i;
    }

    /** Parses {@code - value}, {@code - key: value} and inline JSON elements at one indentation level. */
    private static int parseArray(List<Line> lines, int index, int indent, JsonArray out) {
        int i = index;
        while (i < lines.size()) {
            Line line = lines.get(i);
            if (line.indent != indent || !isArrayItem(line.content)) {
                break;
            }
            String content = line.content.substring(1).strip();
            if (content.isEmpty()) {
                i++;
                if (i < lines.size() && lines.get(i).indent > indent) {
                    int childIndent = lines.get(i).indent;
                    if (isArrayItem(lines.get(i).content)) {
                        JsonArray inner = new JsonArray();
                        i = parseArray(lines, i, childIndent, inner);
                        out.add(inner);
                    } else {
                        JsonObject inner = new JsonObject();
                        i = parseMap(lines, i, childIndent, inner);
                        out.add(inner);
                    }
                } else {
                    out.add(JsonNull.INSTANCE);
                }
                continue;
            }
            if (content.startsWith("{") || content.startsWith("[")) {
                out.add(inline(content, line.lineNo));
                i++;
                continue;
            }
            int colon = keyColon(content);
            if (colon < 0) {
                out.add(scalar(content, line.lineNo));
                i++;
                continue;
            }
            JsonObject element = new JsonObject();
            String key = content.substring(0, colon).strip();
            String rest = content.substring(colon + 1).strip();
            if (key.isEmpty()) {
                throw new SyntaxException(line.lineNo, "array element key is empty");
            }
            i++;
            if (valueText(rest).isEmpty()) {
                if (i < lines.size() && lines.get(i).indent > indent) {
                    int childIndent = lines.get(i).indent;
                    if (isArrayItem(lines.get(i).content)) {
                        JsonArray array = new JsonArray();
                        i = parseArray(lines, i, childIndent, array);
                        element.add(key, array);
                    } else {
                        JsonObject child = new JsonObject();
                        i = parseMap(lines, i, childIndent, child);
                        element.add(key, child);
                    }
                } else {
                    element.add(key, JsonNull.INSTANCE);
                }
            } else {
                element.add(key, value(rest, line.lineNo));
            }
            // sibling keys of the same element are indented past the dash
            if (i < lines.size() && lines.get(i).indent > indent && !isArrayItem(lines.get(i).content)) {
                JsonObject siblings = new JsonObject();
                i = parseMap(lines, i, lines.get(i).indent, siblings);
                siblings.entrySet().forEach(e -> element.add(e.getKey(), e.getValue()));
            }
            out.add(element);
        }
        return i;
    }

    private static boolean isArrayItem(String content) {
        return content.equals("-") || content.startsWith("- ");
    }

    /** The first YAML key separator (colon followed by whitespace or end-of-line) outside quotes, or -1. */
    private static int keyColon(String text) {
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else if (c == '\\' && quote == '"') {
                    i++;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == ':' && (i + 1 == text.length() || Character.isWhitespace(text.charAt(i + 1)))) {
                return i;
            }
        }
        return -1;
    }

    /** Drops a trailing {@code # comment} outside quoted strings; mid-word apostrophes stay literal text. */
    private static String valueText(String text) {
        String s = text.strip();
        if (s.isEmpty()) {
            return "";
        }
        char first = s.charAt(0);
        if (first == '{' || first == '[') {
            return s;
        }
        if (first == '"' || first == '\'') {
            int end = findClosingQuote(s, 0);
            if (end > 0) {
                String tail = s.substring(end + 1).strip();
                if (tail.isEmpty() || tail.startsWith("#")) {
                    return s.substring(0, end + 1);
                }
            }
            return s;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '#' && (i == 0 || Character.isWhitespace(s.charAt(i - 1)))) {
                return s.substring(0, i).strip();
            }
        }
        return s;
    }

    private static int findClosingQuote(String s, int open) {
        char quote = s.charAt(open);
        for (int i = open + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote == '"' && c == '\\') {
                i++;
                continue;
            }
            if (quote == '\'' && c == '\'' && i + 1 < s.length() && s.charAt(i + 1) == '\'') {
                i++;
                continue;
            }
            if (c == quote) {
                return i;
            }
        }
        return -1;
    }

    private static JsonElement value(String text, int lineNo) {
        String valueText = valueText(text);
        if (valueText.startsWith("{") || valueText.startsWith("[")) {
            return inlineFlow(valueText, lineNo);
        }
        return scalar(valueText, lineNo);
    }

    private static JsonElement scalar(String text, int lineNo) {
        String value = text.strip();
        if (value.startsWith("\"")) {
            return inlineJson(value, lineNo);
        }
        if (value.length() >= 2 && value.startsWith("'") && value.endsWith("'")) {
            return new JsonPrimitive(value.substring(1, value.length() - 1).replace("''", "'"));
        }
        if (value.equals("true")) {
            return new JsonPrimitive(true);
        }
        if (value.equals("false")) {
            return new JsonPrimitive(false);
        }
        if (value.equals("null") || value.equals("~")) {
            return JsonNull.INSTANCE;
        }
        if (value.matches("[-+]?\\d+")) {
            try {
                return new JsonPrimitive(Long.parseLong(value));
            } catch (NumberFormatException ignored) {
                // too large for long: keep it as text rather than lose the value
            }
        }
        if (value.matches("[-+]?\\d*\\.\\d+([eE][-+]?\\d+)?")
                || value.matches("[-+]?\\d+[eE][-+]?\\d+")) {
            try {
                return new JsonPrimitive(Double.parseDouble(value));
            } catch (NumberFormatException ignored) {
                // fall through to text
            }
        }
        return new JsonPrimitive(value);
    }

    private static JsonElement inline(String text, int lineNo) {
        return inlineFlow(text, lineNo);
    }

    /** Parses a YAML flow object/array or strict JSON value, preserving unquoted {@code namespace:path} ids. */
    private static JsonElement inlineFlow(String text, int lineNo) {
        try {
            FlowParser parser = new FlowParser(text, lineNo);
            JsonElement parsed = parser.readValue(0);
            parser.skipSpace();
            if (!parser.eof() && parser.peek() != '#') {
                throw new SyntaxException(lineNo, "unexpected trailing content: " + text.substring(parser.pos));
            }
            return parsed;
        } catch (SyntaxException ex) {
            throw ex;
        } catch (StackOverflowError | RuntimeException ex) {
            throw new SyntaxException(lineNo, "could not parse JSON value: " + ex.getMessage());
        }
    }

    private static JsonElement inlineJson(String text, int lineNo) {
        try {
            JsonReader reader = new JsonReader(new StringReader(text));
            reader.setLenient(true);
            return JsonParser.parseReader(reader);
        } catch (SyntaxException ex) {
            throw ex;
        } catch (StackOverflowError | RuntimeException ex) {
            throw new SyntaxException(lineNo, "could not parse JSON value: " + ex.getMessage());
        }
    }

    /** Bounded-depth parser for inline {@code { ... }} and {@code [ ... ]} values with YAML unquoted resource ids. */
    private static final class FlowParser {
        private static final int MAX_DEPTH = 32;
        private final String s;
        private final int lineNo;
        int pos;

        FlowParser(String s, int lineNo) {
            this.s = s;
            this.lineNo = lineNo;
        }

        boolean eof() {
            return pos >= s.length();
        }

        char peek() {
            return s.charAt(pos);
        }

        void skipSpace() {
            while (!eof() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }

        JsonElement readValue(int depth) {
            if (depth > MAX_DEPTH) {
                throw new SyntaxException(lineNo, "nesting depth exceeds " + MAX_DEPTH);
            }
            skipSpace();
            if (eof()) {
                throw new SyntaxException(lineNo, "unexpected end of inline value");
            }
            char c = peek();
            if (c == '{') {
                return readObject(depth + 1);
            }
            if (c == '[') {
                return readArray(depth + 1);
            }
            if (c == '"') {
                return readDoubleQuoted();
            }
            if (c == '\'') {
                return readSingleQuoted();
            }
            int start = pos;
            while (!eof()) {
                char ch = peek();
                if (ch == ',' || ch == '}' || ch == ']') {
                    break;
                }
                pos++;
            }
            String token = s.substring(start, pos).strip();
            if (token.isEmpty()) {
                throw new SyntaxException(lineNo, "expected value in inline block");
            }
            return scalar(token, lineNo);
        }

        private JsonObject readObject(int depth) {
            pos++; // '{'
            JsonObject obj = new JsonObject();
            skipSpace();
            if (!eof() && peek() == '}') {
                pos++;
                return obj;
            }
            while (!eof()) {
                skipSpace();
                String key = readKey();
                skipSpace();
                if (eof() || peek() != ':') {
                    throw new SyntaxException(lineNo, "expected ':' after key '" + key + "'");
                }
                pos++; // ':'
                obj.add(key, readValue(depth));
                skipSpace();
                if (eof()) {
                    throw new SyntaxException(lineNo, "unterminated inline object");
                }
                char next = peek();
                if (next == '}') {
                    pos++;
                    return obj;
                }
                if (next == ',') {
                    pos++;
                    skipSpace();
                    if (!eof() && peek() == '}') {
                        pos++;
                        return obj;
                    }
                    continue;
                }
                throw new SyntaxException(lineNo, "expected ',' or '}' in inline object");
            }
            throw new SyntaxException(lineNo, "unterminated inline object");
        }

        private JsonArray readArray(int depth) {
            pos++; // '['
            JsonArray arr = new JsonArray();
            skipSpace();
            if (!eof() && peek() == ']') {
                pos++;
                return arr;
            }
            while (!eof()) {
                arr.add(readValue(depth));
                skipSpace();
                if (eof()) {
                    throw new SyntaxException(lineNo, "unterminated inline array");
                }
                char next = peek();
                if (next == ']') {
                    pos++;
                    return arr;
                }
                if (next == ',') {
                    pos++;
                    skipSpace();
                    if (!eof() && peek() == ']') {
                        pos++;
                        return arr;
                    }
                    continue;
                }
                throw new SyntaxException(lineNo, "expected ',' or ']' in inline array");
            }
            throw new SyntaxException(lineNo, "unterminated inline array");
        }

        private String readKey() {
            if (eof()) {
                throw new SyntaxException(lineNo, "expected key in inline object");
            }
            char c = peek();
            if (c == '"') {
                return readDoubleQuoted().getAsString();
            }
            if (c == '\'') {
                return readSingleQuoted().getAsString();
            }
            int start = pos;
            while (!eof()) {
                char ch = peek();
                if (ch == ':' || ch == ',' || ch == '}' || ch == ']') {
                    break;
                }
                pos++;
            }
            String key = s.substring(start, pos).strip();
            if (key.isEmpty()) {
                throw new SyntaxException(lineNo, "empty key in inline object");
            }
            return key;
        }

        private JsonPrimitive readDoubleQuoted() {
            int end = findClosingQuote(s, pos);
            if (end < 0) {
                throw new SyntaxException(lineNo, "unterminated double-quoted string");
            }
            String literal = s.substring(pos, end + 1);
            pos = end + 1;
            return inlineJson(literal, lineNo).getAsJsonPrimitive();
        }

        private JsonPrimitive readSingleQuoted() {
            int end = findClosingQuote(s, pos);
            if (end < 0) {
                throw new SyntaxException(lineNo, "unterminated single-quoted string");
            }
            String inner = s.substring(pos + 1, end).replace("''", "'");
            pos = end + 1;
            return new JsonPrimitive(inner);
        }
    }

    private static void normalizeRequires(JsonObject meta) {
        JsonElement requires = meta.get("requires");
        if (requires == null || !requires.isJsonArray()) {
            return;
        }
        JsonObject normalized = new JsonObject();
        normalized.add("nodes", requires);
        meta.add("requires", normalized);
    }

    private record Line(String content, int indent, int lineNo) {
    }

    private static final class SyntaxException extends RuntimeException {
        final int line;

        SyntaxException(int line, String message) {
            super(message);
            this.line = line;
        }
    }
}
