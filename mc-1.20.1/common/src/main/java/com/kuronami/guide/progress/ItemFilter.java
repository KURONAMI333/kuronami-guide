package com.kuronami.guide.progress;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Wave 1 (1.20.1) pure half of {@code ItemFilter}: the expression parser (cached {@link #parse}, the
 * {@link Node} tree it builds, {@link #filterExpression} for a smart-filter item's JSON) verbatim, without the
 * evaluation half that reads live item stacks and registries ({@code test(...)}/{@code examples()} and their
 * {@code Eval} helper name 1.21.1 Minecraft types). The loader port in Wave 2 brings evaluation back against
 * 1.20.1 stacks; until then {@code ProgressValidator} and {@code ItemFilterTest} read only the parsed shape.
 */
public final class ItemFilter {

    /** Item id of the FTB Filter System smart filter. */
    public static final String SMART_FILTER_ID = "ftbfiltersystem:smart_filter";
    /** Data component holding the filter expression on a smart filter item. */
    public static final String FILTER_COMPONENT = "ftbfiltersystem:filter";

    private static final String NAMESPACE = "ftbfiltersystem";
    // nesting deeper than this is treated as malformed instead of risking a stack overflow
    private static final int MAX_DEPTH = 64;
    private static final int CACHE_LIMIT = 4096;
    private static final Map<String, ItemFilter> CACHE = new ConcurrentHashMap<>();

    private final String expression;
    private final Node root;
    private final String error;
    private final Set<String> unsupported;

    private ItemFilter(String expression, Node root, String error, Set<String> unsupported) {
        this.expression = expression;
        this.root = root;
        this.error = error;
        this.unsupported = unsupported;
    }

    /**
     * Parses a filter expression. Never throws: malformed input gives a filter that matches nothing and reports
     * {@link #isValid()} {@code false}. Results are cached by expression string.
     */
    public static ItemFilter parse(String expr) {
        String key = expr == null ? "" : expr;
        if (expr == null) {
            return new ItemFilter(key, null, "no expression", Set.of());
        }
        ItemFilter cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        ItemFilter f;
        try {
            Set<String> unsupported = new LinkedHashSet<>();
            Node root = new Node(Node.Kind.AND, "root", key, parseList(key, 0, unsupported));
            f = new ItemFilter(key, root, null, Collections.unmodifiableSet(unsupported));
        } catch (Malformed | RuntimeException e) {
            f = new ItemFilter(key, null, String.valueOf(e.getMessage()), Set.of());
        }
        if (CACHE.size() >= CACHE_LIMIT) {
            CACHE.clear();
        }
        CACHE.put(key, f);
        return f;
    }

    /** Drops the parse cache and every cached example list. Call after tags or registries are reloaded. */
    public static void clearCache() {
        CACHE.clear();
    }

    /**
     * Whether a task item JSON is a smart filter carrying an expression, e.g.
     * {@code {"id":"ftbfiltersystem:smart_filter","components":{"ftbfiltersystem:filter":"item(minecraft:stone)"}}}.
     */
    public static boolean isFilterItem(JsonObject itemJson) {
        return filterExpression(itemJson) != null;
    }

    /** The filter expression of a smart filter item JSON, or {@code null} when the JSON is not one. */
    public static String filterExpression(JsonObject itemJson) {
        if (itemJson == null || !itemJson.has("id") || !itemJson.get("id").isJsonPrimitive()
                || !SMART_FILTER_ID.equals(itemJson.get("id").getAsString())) {
            return null;
        }
        JsonElement comps = itemJson.get("components");
        if (comps == null || !comps.isJsonObject()) {
            return null;
        }
        JsonElement f = comps.getAsJsonObject().get(FILTER_COMPONENT);
        return f != null && f.isJsonPrimitive() ? f.getAsString() : null;
    }

    /** The expression this filter was parsed from. */
    public String expression() {
        return expression;
    }

    /** Whether the expression parsed. An invalid filter matches nothing and has no examples. */
    public boolean isValid() {
        return root != null;
    }

    /** Why parsing failed, or {@code null} when the filter is valid. */
    public String error() {
        return error;
    }

    /**
     * The implicit top-level {@code and} (function name {@code root}) whose children are the expression's terms,
     * or {@code null} when the filter is invalid.
     */
    public Node root() {
        return root;
    }

    /**
     * Function names that parsed but cannot be evaluated here and always evaluate to false: names FTB Filter System
     * does not define (including other mods' filters, reported with their namespace) and {@code custom}, which
     * needs FTB Filter System's own event. Meant for logging once per filter.
     */
    public Set<String> unsupportedFunctions() {
        return unsupported;
    }

    @Override
    public String toString() {
        return root == null ? "invalid(" + expression + ")" : root.childrenString();
    }

    private static final class Malformed extends Exception {
        Malformed(String message) {
            super(message);
        }
    }

    private static List<Node> parseList(String s, int depth, Set<String> unsupported) throws Malformed {
        if (depth > MAX_DEPTH) {
            throw new Malformed("nested too deeply");
        }
        List<Node> out = new ArrayList<>();
        s = s.trim();
        while (!s.isEmpty()) {
            int open = s.indexOf('(');
            if (open <= 0) {
                throw new Malformed("expected name(argument) at: " + s);
            }
            int close = matchingParen(s, open);
            String fn = functionName(s.substring(0, open).trim());
            String arg = unescape(s.substring(open + 1, close).trim());
            out.add(build(fn, arg, depth, unsupported));
            s = s.substring(close + 1).trim();
        }
        return out;
    }

    private static int matchingParen(String s, int open) throws Malformed {
        int level = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '(') {
                level++;
            } else if (c == ')' && --level == 0) {
                return i;
            }
        }
        throw new Malformed("unbalanced parentheses: " + s);
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\\' && ++i >= s.length()) {
                break;
            }
            b.append(s.charAt(i));
        }
        return b.toString();
    }

    /** Normalised function name: the path for the ftbfiltersystem namespace, the full location otherwise. */
    private static String functionName(String name) throws Malformed {
        int colon = name.indexOf(':');
        String ns = colon > 0 ? name.substring(0, colon) : NAMESPACE;
        String path = colon > 0 ? name.substring(colon + 1) : name;
        if (!validNamespace(ns) || path.isEmpty() || !validPath(path)) {
            throw new Malformed("invalid filter name: " + name);
        }
        return ns.equals(NAMESPACE) ? path : ns + ":" + path;
    }

    private static boolean validLocation(String s) {
        int colon = s.indexOf(':');
        String ns = colon >= 0 ? s.substring(0, colon) : "minecraft";
        String path = colon >= 0 ? s.substring(colon + 1) : s;
        return validNamespace(ns) && validPath(path);
    }

    private static boolean validNamespace(String ns) {
        for (int i = 0; i < ns.length(); i++) {
            char c = ns.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.')) {
                return false;
            }
        }
        return true;
    }

    private static boolean validPath(String path) {
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.' || c == '/')) {
                return false;
            }
        }
        return true;
    }

    private static Node build(String fn, String arg, int depth, Set<String> unsupported) throws Malformed {
        switch (fn) {
            case "and":
                return new Node(Node.Kind.AND, fn, arg, parseList(arg, depth + 1, unsupported));
            case "or":
                return new Node(Node.Kind.OR, fn, arg, parseList(arg, depth + 1, unsupported));
            case "only_one":
                return new Node(Node.Kind.ONLY_ONE, fn, arg, parseList(arg, depth + 1, unsupported));
            case "not": {
                List<Node> children = parseList(arg, depth + 1, unsupported);
                if (children.size() > 1) {
                    throw new Malformed("not() takes at most one filter");
                }
                return new Node(Node.Kind.NOT, fn, arg, children);
            }
            case "item":
            case "item_tag":
                if (arg.isEmpty() || !validLocation(arg)) {
                    throw new Malformed("invalid id in " + fn + "(" + arg + ")");
                }
                return new Node(fn.equals("item") ? Node.Kind.ITEM : Node.Kind.ITEM_TAG, fn, arg, List.of());
            case "mod":
                return new Node(Node.Kind.MOD, fn, arg, List.of());
            case "block":
                return new Node(Node.Kind.BLOCK, fn, arg, List.of());
            case "component": {
                // FTB Filter System: optional "strict:" / "fuzzy:" prefix (fuzzy by default), then SNBT
                boolean strict = arg.startsWith("strict:");
                String data = strict || arg.startsWith("fuzzy:") ? arg.substring(arg.indexOf(':') + 1) : arg;
                Node n = new Node(Node.Kind.COMPONENT, fn, arg, List.of());
                n.strict = strict;
                n.data = data;
                return n;
            }
            case "stack_size":
            case "max_stack_size":
            case "food_value":
            case "durability": {
                Node n = new Node(switch (fn) {
                    case "stack_size" -> Node.Kind.STACK_SIZE;
                    case "max_stack_size" -> Node.Kind.MAX_STACK_SIZE;
                    case "food_value" -> Node.Kind.FOOD_VALUE;
                    default -> Node.Kind.DURABILITY;
                }, fn, arg, List.of());
                parseComparison(n, arg, fn.equals("durability"));
                return n;
            }
            case "expression": {
                // "<expression>/<display name>": FTB splits at the first '/'
                String[] parts = arg.split("/", 2);
                Node sub = new Node(Node.Kind.AND, "root", parts[0], parseList(parts[0], depth + 1, unsupported));
                Node n = new Node(Node.Kind.EXPRESSION, fn, arg, List.of(sub));
                n.data = parts.length > 1 ? parts[1] : "";
                return n;
            }
            case "custom":
                unsupported.add(fn);
                return new Node(Node.Kind.CUSTOM, fn, arg, List.of());
            default:
                unsupported.add(fn);
                return new Node(Node.Kind.UNKNOWN, fn, arg, List.of());
        }
    }

    /** FTB Filter System's NumericComparison: operator, then an integer, then '%' where allowed. */
    private static void parseComparison(Node n, String arg, boolean allowPercent) throws Malformed {
        String s = arg;
        if (s.endsWith("%")) {
            if (!allowPercent) {
                throw new Malformed("percentage not allowed in " + n.function + "(" + arg + ")");
            }
            n.percent = true;
            s = s.substring(0, s.length() - 1);
        }
        int digit = -1;
        for (int i = 0; i < s.length(); i++) {
            if (Character.isDigit(s.charAt(i))) {
                digit = i;
                break;
            }
        }
        if (digit < 0) {
            throw new Malformed("no number in " + n.function + "(" + arg + ")");
        }
        String op = s.substring(0, digit);
        if (!List.of("=", "!=", ">", "<", "<=", ">=").contains(op)) {
            throw new Malformed("unknown comparison '" + op + "' in " + n.function + "(" + arg + ")");
        }
        try {
            n.value = Integer.parseInt(s.substring(digit));
        } catch (NumberFormatException e) {
            throw new Malformed("bad number in " + n.function + "(" + arg + ")");
        }
        n.op = op;
    }

    /** One parsed term. Compound terms have children; leaf terms keep their (unescaped) argument. */
    public static final class Node {

        /** What a term does. UNKNOWN and CUSTOM always evaluate to false. */
        public enum Kind {
            AND, OR, NOT, ONLY_ONE, ITEM, ITEM_TAG, MOD, BLOCK, COMPONENT,
            STACK_SIZE, MAX_STACK_SIZE, DURABILITY, FOOD_VALUE, EXPRESSION, CUSTOM, UNKNOWN
        }

        private final Kind kind;
        private final String function;
        private final String argument;
        private final List<Node> children;
        // leaf details, set while parsing
        private boolean strict;
        private String data;
        private String op;
        private int value;
        private boolean percent;
        // resolved game object (Item, TagKey, CompoundTag, mod item list), filled lazily by Eval
        private volatile Object resolved;

        Node(Kind kind, String function, String argument, List<Node> children) {
            this.kind = kind;
            this.function = function;
            this.argument = argument;
            this.children = List.copyOf(children);
        }

        /** The kind of term. */
        public Kind kind() {
            return kind;
        }

        /** Function name without the {@code ftbfiltersystem:} namespace ({@code root} for the top level). */
        public String function() {
            return function;
        }

        /** The argument text after unescaping (for compounds, the children's source). */
        public String argument() {
            return argument;
        }

        /** Child terms of {@code and}/{@code or}/{@code not}/{@code only_one}/{@code expression}. */
        public List<Node> children() {
            return children;
        }

        /** For {@code component}: whether the prefix was {@code strict:}. */
        public boolean strict() {
            return strict;
        }

        /** For {@code component}: the SNBT without its prefix; for {@code expression}: the display name. */
        public String data() {
            return data;
        }

        /** For comparison terms: the operator ({@code = != > < <= >=}), else {@code null}. */
        public String op() {
            return op;
        }

        /** For comparison terms: the number compared against. */
        public int value() {
            return value;
        }

        /** For {@code durability}: whether the number is a percentage of the maximum. */
        public boolean percent() {
            return percent;
        }

        String childrenString() {
            StringBuilder b = new StringBuilder();
            for (Node c : children) {
                b.append(c);
            }
            return b.toString();
        }

        /** Canonical form: {@code name(argument)}, compounds with their children concatenated. */
        @Override
        public String toString() {
            boolean compound = kind == Kind.AND || kind == Kind.OR || kind == Kind.NOT || kind == Kind.ONLY_ONE;
            return function + "(" + (compound ? childrenString() : argument) + ")";
        }

        boolean containsUnsupported() {
            if (kind == Kind.UNKNOWN || kind == Kind.CUSTOM) {
                return true;
            }
            for (Node c : children) {
                if (c.containsUnsupported()) {
                    return true;
                }
            }
            return false;
        }
    }
}
