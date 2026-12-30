package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.network.PartTagBytes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GuideDataValidator {

    public enum Severity {
        ERROR, WARNING
    }

    public record Problem(Severity severity, String file, String path, String message) {

        public String format() {
            return (file == null || file.isEmpty() ? "guide" : file)
                    + " " + (path == null || path.isEmpty() ? "-" : path) + " - " + message;
        }
    }

    public static final class Result {
        public final List<Problem> problems = new ArrayList<>();
        public final Set<String> unreachableStages = new LinkedHashSet<>();

        public int errors() {
            int n = 0;
            for (Problem p : problems) {
                if (p.severity() == Severity.ERROR) {
                    n++;
                }
            }
            return n;
        }

        public int warnings() {
            int n = 0;
            for (Problem p : problems) {
                if (p.severity() == Severity.WARNING) {
                    n++;
                }
            }
            return n;
        }
    }

    private static final Set<String> KNOWN_CONDITIONS = Set.of(
            "item_stage", "value", "spent_value", "mod_loaded",
            "stage", "score", "item", "advancement", "party_size");

    private enum Context {
        OPENS, VISIBLE, TASK, REWARD
    }

    private final GuideData data;
    private final Set<String> pages;
    private final Map<String, String> pageTexts;
    private final Result result = new Result();
    private final Map<String, Condition> liveOpens = new LinkedHashMap<>();

    private GuideDataValidator(GuideData data, Set<String> pages, Map<String, String> pageTexts) {
        this.data = data;
        this.pages = pages;
        this.pageTexts = pageTexts == null ? Map.of() : pageTexts;
    }

    public static Result validate(GuideData data, Set<String> pages) {
        return validate(data, pages, Map.of());
    }

    /**
     * @param pageTexts page key (as the caller files them) to the page's markdown text, for the checks that read
     *                  the text itself (how many pieces one page names); may be empty
     */
    public static Result validate(GuideData data, Set<String> pages, Map<String, String> pageTexts) {
        GuideDataValidator v = new GuideDataValidator(data, pages, pageTexts);
        v.checkReferences();
        v.checkReachability();
        v.checkParts();
        return v.result;
    }

    /** One {@code {part:<id> <args>}} line on a page, as the page text writes it. */
    private static final Pattern PART_LINE = Pattern.compile("\\{part:([^\\s}]+)([^}]*)\\}");

    /**
     * A page may name at most {@link PartTagBytes#MAX_PARTS} pieces per data request (counted as the client
     * counts: distinct id-and-arguments, a bare id read as {@code minecraft:<id>}); more than that loses the
     * rest silently at runtime, so the pack gets a warning here instead.
     */
    private void checkParts() {
        for (Map.Entry<String, String> page : pageTexts.entrySet()) {
            String text = page.getValue();
            if (text == null || !text.contains("{part:")) {
                continue;
            }
            Set<String> distinct = new LinkedHashSet<>();
            Matcher matcher = PART_LINE.matcher(text);
            while (matcher.find()) {
                String id = matcher.group(1);
                String normalized = id.contains(":") ? id : "minecraft:" + id;
                distinct.add(normalized + '\u0000' + canonicalArgs(matcher.group(2)));
            }
            if (distinct.size() > PartTagBytes.MAX_PARTS) {
                add(Severity.WARNING, "pages/" + page.getKey() + ".md", "",
                        "page names " + distinct.size() + " pieces, more than the " + PartTagBytes.MAX_PARTS
                                + " one data request can carry; the rest are never asked for");
            }
        }
    }

    private static String canonicalArgs(String args) {
        if (args == null || args.isBlank()) {
            return "";
        }
        List<String> tokens = new ArrayList<>();
        for (String token : args.trim().split("\\s+")) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        Collections.sort(tokens);
        return String.join(" ", tokens);
    }

    private void checkReferences() {
        for (Chapter chapter : data.chapters().values()) {
            String file = fileOf("chapters/" + chapter.name());
            for (Item item : chapter.items().values()) {
                String itemPath = "chapters." + chapter.name() + ".items." + item.id();
                check(item.visible(), Context.VISIBLE, itemPath + ".visible", chapter, file);
                check(item.reachedWhen(), Context.OPENS, itemPath + ".reached_when", chapter, file);
                for (Stage stage : item.stages()) {
                    String stagePath = itemPath + ".stages[" + stage.index() + "]";
                    check(stage.opens(), Context.OPENS, stagePath + ".opens", chapter, file);
                    if (stage.page() != null && !pageExists(stage.page(), chapter)) {
                        add(Severity.WARNING, file, stagePath + ".page",
                                "page " + quote(stage.page()) + " does not exist");
                    }
                    if (stage.summary() != null && !pageExists(stage.summary(), chapter)) {
                        add(Severity.WARNING, file, stagePath + ".summary",
                                "summary " + quote(stage.summary()) + " does not exist");
                    }
                    for (int i = 0; i < stage.cost().size(); i++) {
                        JsonObject cost = stage.cost().get(i);
                        if (!"value".equals(cost.has("type") && cost.get("type").isJsonPrimitive()
                                ? cost.get("type").getAsString() : "")) {
                            add(Severity.ERROR, file, stagePath + ".cost[" + i + "]",
                                    "cost cannot be paid by the guide state, so this stage stays closed");
                        }
                    }
                    for (int i = 0; i < stage.tasks().size(); i++) {
                        conditions(stage.tasks().get(i), Context.TASK,
                                stagePath + ".tasks[" + i + "].conditions", chapter, file);
                    }
                    for (int i = 0; i < stage.rewards().size(); i++) {
                        conditions(stage.rewards().get(i), Context.REWARD,
                                stagePath + ".rewards[" + i + "].conditions", chapter, file);
                    }
                }
            }
        }
    }

    private void conditions(JsonObject o, Context context, String path, Chapter chapter, String file) {
        JsonArray a = JsonHelp.arr(o, "conditions");
        if (a == null) {
            return;
        }
        for (JsonElement e : a) {
            check(Condition.of(e), context, path, chapter, file);
        }
    }

    /** A type another mod registered (a condition type or a state reader) is answered by the game, not unknown. */
    private static boolean registered(String type) {
        return !type.isEmpty() && (com.kuronami.guide.api.GuideApi.conditionTypeRegistered(type)
                || com.kuronami.guide.api.GuideApi.stateReaderRegistered(type));
    }

    private void check(Condition condition, Context context, String path, Chapter chapter, String file) {
        if (condition == null) {
            return;
        }
        for (Condition c : condition.flatten()) {
            if (Condition.isInvalid(c)) {
                add(Severity.ERROR, file, path, "condition is broken, so its gate stays closed");
                continue;
            }
            if (c.op() != Condition.Op.LEAF || c.leaf() == null) {
                continue;
            }
            Condition.Leaf leaf = c.leaf();
            String leafType = leaf.type() == null ? "" : leaf.type();
            String localType = leafType.substring(leafType.lastIndexOf(':') + 1);
            if (!KNOWN_CONDITIONS.contains(localType) && !registered(leafType)) {
                add(Severity.WARNING, file, path, "unknown condition type " + quote(leafType)
                        + " stays unsatisfied until the game answers it");
            }
            if ("item_stage".equals(leaf.type())) {
                String ref = leaf.item();
                Item target = ref == null || ref.isEmpty() ? null : data.items().get(resolve(ref, chapter));
                if (leaf.min() != null && leaf.min() != Math.floor(leaf.min())
                        || leaf.max() != null && leaf.max() != Math.floor(leaf.max())) {
                    add(Severity.WARNING, file, path, "item_stage " + quote(String.valueOf(ref))
                            + " has a fractional bound, which truncates to a whole stage: write a whole number");
                }
                int min = leaf.min() == null ? 0 : leaf.min().intValue();
                boolean bad = target == null || min > target.stages().size();
                if (bad) {
                    Severity severity = context == Context.TASK ? Severity.ERROR
                            : context == Context.REWARD ? Severity.WARNING : gateSeverity(condition);
                    add(severity, file, path, "item_stage " + quote(String.valueOf(ref))
                            + " does not name an item and stage that exist, so this gate is gone");
                }
            } else if ("value".equals(leaf.type()) || "spent_value".equals(leaf.type())) {
                Book book = data.books().get(chapter.bookId());
                String name = leaf.value();
                if (name == null || name.isEmpty() || book == null
                        || !book.values().containsKey(name)
                        && !book.values().containsKey(chapter.namespace() + ":" + name)) {
                    add(Severity.ERROR, file, path, "value " + quote(String.valueOf(name))
                            + " is not declared in book " + quote(chapter.bookId()));
                }
            }
        }
    }

    private static Severity gateSeverity(Condition c) {
        if (c.op() == Condition.Op.LEAF) {
            return Severity.ERROR;
        }
        if (c.op() == Condition.Op.ALL && (c.threshold() == null || c.threshold() <= 0)) {
            return Severity.ERROR;
        }
        return Severity.WARNING;
    }

    /** The shared resolution the reader also applies at load, so a checked ref is the ref the runtime opens. */
    private static String resolve(String ref, Chapter chapter) {
        return Condition.resolveItemRef(ref, chapter.namespace(), chapter.id());
    }

    private boolean pageExists(String page, Chapter chapter) {
        return pages.contains(page) || pages.contains(chapter.name() + "/" + page)
                || pages.contains(chapter.id() + "/" + page);
    }

    private String fileOf(String sourceKey) {
        GuideData.Source source = data.sources().get(sourceKey);
        return source == null ? sourceKey : source.file();
    }

    private void checkReachability() {
        for (Item item : data.items().values()) {
            Chapter chapter = data.chapters().get(item.chapterId());
            for (Stage stage : item.stages()) {
                liveOpens.put(stageKey(item, stage), live(stage.opens(), chapter));
            }
        }
        Set<String> reached = new LinkedHashSet<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            counts.clear();
            for (Item item : data.items().values()) {
                int n = 0;
                for (Stage stage : item.stages()) {
                    if (reached.contains(stageKey(item, stage))) {
                        n++;
                    }
                }
                counts.put(item.key(), n);
            }
            for (Item item : data.items().values()) {
                for (Stage stage : item.stages()) {
                    String key = stageKey(item, stage);
                    if (reached.contains(key)) {
                        continue;
                    }
                    if (satisfied(liveOpens.get(key), counts, reached)) {
                        reached.add(key);
                        changed = true;
                    }
                }
            }
        }
        for (Item item : data.items().values()) {
            Chapter chapter = data.chapters().get(item.chapterId());
            String file = fileOf("chapters/" + (chapter == null ? item.id() : chapter.name()));
            for (Stage stage : item.stages()) {
                String key = stageKey(item, stage);
                if (!reached.contains(key)) {
                    result.unreachableStages.add(key);
                    add(Severity.ERROR, file,
                            "chapters." + (chapter == null ? item.id() : chapter.name()) + ".items." + item.id()
                                    + ".stages[" + stage.index() + "].opens",
                            "stage " + stage.index() + " can never be opened: its opens condition is never met");
                }
            }
        }
    }

    private Condition live(Condition c, Chapter chapter) {
        if (c == null) {
            return null;
        }
        if (c.op() == Condition.Op.LEAF) {
            Condition.Leaf leaf = c.leaf();
            if (leaf == null || !"item_stage".equals(leaf.type())) {
                return c;
            }
            String ref = leaf.item();
            String target = ref == null || ref.isEmpty() || chapter == null ? null : resolve(ref, chapter);
            Item item = target == null ? null : data.items().get(target);
            int min = leaf.min() == null ? 0 : leaf.min().intValue();
            if (item == null || min > item.stages().size()) {
                return null;
            }
            Condition.Leaf normalized = new Condition.Leaf(leaf.type(), target, leaf.value(), leaf.mod(),
                    leaf.min(), leaf.max(), leaf.raw());
            return new Condition(Condition.Op.LEAF, List.of(), null, normalized, c.raw());
        }
        List<Condition> children = new ArrayList<>();
        for (Condition child : c.children()) {
            Condition liveChild = live(child, chapter);
            if (liveChild != null) {
                children.add(liveChild);
            }
        }
        if (children.isEmpty()) {
            return null;
        }
        return new Condition(c.op(), List.copyOf(children), c.threshold(), c.leaf(), c.raw());
    }

    private static boolean satisfied(Condition c, Map<String, Integer> counts, Set<String> reached) {
        if (c == null) {
            return true;
        }
        return switch (c.op()) {
            case ALL -> {
                int met = 0;
                for (Condition child : c.children()) {
                    if (satisfied(child, counts, reached)) {
                        met++;
                    }
                }
                yield c.threshold() == null ? met == c.children().size() : met >= c.threshold();
            }
            case ANY -> {
                int met = 0;
                for (Condition child : c.children()) {
                    if (satisfied(child, counts, reached)) {
                        met++;
                    }
                }
                yield met >= Math.max(1, c.threshold() == null ? 1 : c.threshold());
            }
            case NOT -> c.children().isEmpty() || !satisfied(c.children().get(0), counts, reached);
            case LEAF -> leafSatisfied(c.leaf(), counts);
        };
    }

    private static boolean leafSatisfied(Condition.Leaf leaf, Map<String, Integer> counts) {
        if (leaf == null || !"item_stage".equals(leaf.type())) {
            return true;
        }
        String target = leaf.item();
        int n = target == null ? 0 : counts.getOrDefault(target, 0);
        int min = leaf.min() == null ? 0 : leaf.min().intValue();
        return n >= min && (leaf.max() == null || n <= leaf.max());
    }

    private static String stageKey(Item item, Stage stage) {
        return item.key() + "#" + stage.index();
    }

    private void add(Severity severity, String file, String path, String message) {
        result.problems.add(new Problem(severity, file, path, message));
    }

    private static String quote(String s) {
        return "\"" + s + "\"";
    }
}
