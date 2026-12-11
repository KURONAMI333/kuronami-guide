package com.kuronami.guide.importer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.kuronami.guide.data.FrontmatterParser;

/**
 * Converts a GuideME guide ({@code assets/<ns>/guides/<guide>/} or any folder of Markdown pages) into guide v2
 * books, chapters and markdown pages.
 * <p>
 * Everything a GuideME page already is maps directly: the page's folder becomes its chapter, {@code navigation.title}
 * and {@code navigation.icon} become the title and icon, {@code navigation.parent} becomes {@code requires}, and
 * {@code navigation.position} orders the items on the guide's map. MDX tags become guide tokens ({@code <ItemImage>}
 * and {@code <ItemLink>} an item, {@code <Recipe>} an embed) and relative page links become quest links. Tags the
 * guide cannot show are counted in the report instead of disappearing silently.
 * <p>
 * Localized copies live in folders such as {@code _ja_jp}; the unlocalized page (or {@code en_us} when a source has
 * only localized folders) is imported once, so a translated page never duplicates an item.
 */
public final class GuideMeImporter {

    /** Columns used by the guide's map, so a converted chapter lands on the same kind of grid. */
    private static final int COLUMNS = 4;

    private GuideMeImporter() {
    }

    /** Converts every page found under {@code root} (a guide folder, a {@code guides/} folder or a pack root). */
    public static void convert(Path root, ImportOutput out) throws IOException {
        convert(ImportOutput.readFiles(root), out);
    }

    /** Converts a map of pack-relative path to file text. */
    public static void convert(Map<String, String> files, ImportOutput out) {
        String relativePrefix = commonPrefix(files.keySet());
        Map<String, Page> chosen = new LinkedHashMap<>();
        for (Map.Entry<String, String> file : new TreeMap<>(files).entrySet()) {
            Source source = Source.of(file.getKey(), relativePrefix);
            if (source == null) {
                continue;
            }
            // an unlocalized page wins, then en_us, then any other locale; iteration order must not decide
            chosen.merge(source.bookRoot + '\u0000' + source.path, page(source, file.getValue(), out),
                    (kept, candidate) -> rankOf(candidate) < rankOf(kept) ? candidate : kept);
        }
        if (chosen.isEmpty()) {
            out.note("guideme: no pages found");
            return;
        }

        // one GuideME guide is one book: pages from different guide folders must not share chapters
        Map<String, List<Page>> byRoot = new TreeMap<>();
        for (Page page : chosen.values()) {
            if (page != null) {
                byRoot.computeIfAbsent(page.source.bookRoot, k -> new ArrayList<>()).add(page);
            }
        }
        Map<String, Page> rootIndexes = new HashMap<>();
        List<Page> pages = new ArrayList<>();
        for (Map.Entry<String, List<Page>> entry : byRoot.entrySet()) {
            for (Page page : entry.getValue()) {
                if (page.source.path.equals("index")) {
                    rootIndexes.putIfAbsent(entry.getKey(), page);
                } else {
                    pages.add(page);
                }
            }
        }
        if (pages.isEmpty()) {
            out.note("guideme: no pages found");
            return;
        }
        pages.sort(Comparator.comparing((Page p) -> p.source.bookRoot).thenComparing(p -> p.source.path));
        Map<String, String> bookIds = bookIds(byRoot.keySet());

        // a chapter id is global in the guide output, so only a name used by two books is prefixed
        Map<String, Set<String>> chapterOwners = new LinkedHashMap<>();
        for (Page page : pages) {
            page.bookId = bookIds.get(page.source.bookRoot);
            page.chapter = singleSegment(ImportOutput.slug(page.chapter));
            chapterOwners.computeIfAbsent(page.chapter, k -> new LinkedHashSet<>()).add(page.bookId);
        }
        Map<String, String> chapterKeys = new LinkedHashMap<>();
        Set<String> usedChapters = new LinkedHashSet<>();
        for (Page page : pages) {
            String key = page.bookId + '\u0000' + page.chapter;
            String chapterId = chapterKeys.get(key);
            if (chapterId == null) {
                chapterId = chapterOwners.get(page.chapter).size() > 1
                        ? page.bookId + "_" + page.chapter : page.chapter;
                String unique = chapterId;
                int n = 1;
                while (!usedChapters.add(unique)) {
                    n++;
                    unique = chapterId + "_" + n;
                }
                chapterId = unique;
                chapterKeys.put(key, chapterId);
            }
            page.chapter = chapterId;
        }

        Map<String, String> chapterTitles = new LinkedHashMap<>();
        Map<String, String> chapterIcons = new LinkedHashMap<>();
        Map<String, String> chapterBook = new LinkedHashMap<>();
        for (Page page : pages) {
            chapterBook.putIfAbsent(page.chapter, page.bookId);
            if (page.chapterTitle != null) {
                chapterTitles.putIfAbsent(page.chapter, page.chapterTitle);
            }
            if (page.icon != null) {
                chapterIcons.putIfAbsent(page.chapter, page.icon);
            }
        }

        Map<String, Integer> itemCounts = new HashMap<>();
        for (Page page : pages) {
            String base = page.item;
            int n = itemCounts.merge(page.chapter + '\u0000' + base, 1, Integer::sum);
            if (n > 1) {
                page.item = base + "_" + n;
            }
        }

        // a link or parent only means something inside its own guide, so each book resolves against its own paths
        Map<String, Map<String, Page>> byBookPath = new LinkedHashMap<>();
        for (Page page : pages) {
            Map<String, Page> byPath = byBookPath.computeIfAbsent(page.source.bookRoot, k -> new LinkedHashMap<>());
            byPath.put(page.source.path.toLowerCase(Locale.ROOT), page);
            byPath.putIfAbsent((page.chapter + "/" + page.item).toLowerCase(Locale.ROOT), page);
        }

        // a chapter's own index page names the chapter; without one, the first page's title stands in
        Map<String, Page> indexes = new LinkedHashMap<>();
        for (Page page : pages) {
            String path = page.source.path;
            String own = path.contains("/") ? path.substring(0, path.indexOf('/')) : page.source.path;
            if (path.equals(own) || path.equals(own + "/index")) {
                indexes.putIfAbsent(page.chapter, page);
            }
        }

        List<String> chapterIds = new ArrayList<>(new LinkedHashSet<>(pages.stream().map(p -> p.chapter).toList()));
        chapterIds.sort(Comparator.comparingInt((String id) -> order(indexes.get(id)))
                .thenComparing(id -> chapterTitles.getOrDefault(id, id)));

        Map<String, JsonArray> bookChapters = new TreeMap<>();
        for (String chapterId : chapterIds) {
            Page index = indexes.get(chapterId);
            JsonObject chapter = new JsonObject();
            chapter.addProperty("book", chapterBook.get(chapterId));
            String title = index != null && index.title != null ? index.title : chapterTitles.get(chapterId);
            chapter.addProperty("title", title == null || title.isBlank() ? pretty(chapterId) : title);
            String icon = index != null && index.icon != null ? index.icon : chapterIcons.get(chapterId);
            chapter.add("icon", icon(icon == null || icon.isBlank() ? "minecraft:book" : icon));
            if (index != null && index.position != null) {
                chapter.add("order", index.position.deepCopy());
            }
            chapter.add("items", new JsonObject());
            out.chapters.put(chapterId, chapter);
            bookChapters.computeIfAbsent(chapterBook.get(chapterId), k -> new JsonArray()).add(chapterId);
            out.count("chapters", 1);
        }

        for (Map.Entry<String, String> entry : bookIds.entrySet()) {
            String root = entry.getKey();
            String id = entry.getValue();
            Page rootIndex = rootIndexes.get(root);
            JsonObject book = new JsonObject();
            if (rootIndex != null && rootIndex.title != null && !rootIndex.title.isBlank()) {
                book.addProperty("name", rootIndex.title);
                // the group's display title; "name" stays for the existing book read
                book.addProperty("title", rootIndex.title);
            }
            book.add("icon", icon(rootIndex == null || rootIndex.icon == null || rootIndex.icon.isBlank()
                    ? "minecraft:book" : rootIndex.icon));
            book.add("chapters", bookChapters.getOrDefault(id, new JsonArray()));
            book.addProperty("order", "free");
            JsonObject features = ImportOutput.readingFeatures();
            features.addProperty("page_layout", "column");
            features.addProperty("index_layout", "index");
            book.add("features", features);
            out.books.put(id, book);
            out.count("books", 1);
        }

        for (String chapterId : chapterIds) {
            List<Page> members = new ArrayList<>();
            for (Page page : pages) {
                if (page.chapter.equals(chapterId)) {
                    members.add(page);
                }
            }
            members.sort(Comparator.comparingInt(GuideMeImporter::order)
                    .thenComparing(p -> p.title == null ? p.item : p.title)
                    .thenComparing(p -> p.item));
            int index = 0;
            for (Page page : members) {
                String pageKey = page.chapter + "/" + page.item;
                JsonObject meta = new JsonObject();
                meta.addProperty("title", page.title == null || page.title.isBlank() ? pretty(page.item) : page.title);
                if (page.icon != null && !page.icon.isBlank()) {
                    meta.add("icon", icon(page.icon));
                } else {
                    meta.add("icon", icon("minecraft:book"));
                }
                if (page.explicitX != null && page.explicitY != null) {
                    meta.add("x", page.explicitX.deepCopy());
                    meta.add("y", page.explicitY.deepCopy());
                } else {
                    meta.addProperty("x", (index % COLUMNS) * 2);
                    meta.addProperty("y", (index / COLUMNS) * 2);
                }
                meta.addProperty("page", pageKey);
                Map<String, Page> byPath = byBookPath.get(page.source.bookRoot);
                Page parent = page.parent == null ? null : resolve(page.parent, page.source.path, byPath);
                if (parent != null && parent != page) {
                    JsonObject requires = new JsonObject();
                    JsonArray nodes = new JsonArray();
                    nodes.add(parent.chapter + "/" + parent.item);
                    requires.add("nodes", nodes);
                    meta.add("requires", requires);
                } else if (page.parent != null && !page.parent.isBlank()) {
                    out.unknown("guideme_parent", page.parent);
                    out.note("guideme: page '" + page.source.path + "' parent '" + page.parent + "' was not found");
                }
                String body = body(page, byPath, out);
                out.pages.put(pageKey, FrontmatterWriter.render(meta, body));
                out.count("nodes", 1);
                index++;
            }
        }
    }

    /**
     * A book's output id. A plain folder (no pack layout) keeps {@code default} so a copied-out guide still imports;
     * a pack guide is named after its folder, and only two guides with the same name add the namespace.
     */
    private static Map<String, String> bookIds(Set<String> roots) {
        Map<String, String> base = new TreeMap<>();
        Map<String, Integer> counts = new HashMap<>();
        for (String root : roots) {
            String id = bookBase(root);
            base.put(root, id);
            counts.merge(id, 1, Integer::sum);
        }
        Map<String, String> ids = new TreeMap<>();
        Set<String> used = new LinkedHashSet<>();
        for (String root : new TreeSet<>(roots)) {
            String id = base.get(root);
            if (counts.getOrDefault(id, 0) > 1 && !root.isEmpty()) {
                id = singleSegment(ImportOutput.slug(namespaceOf(root) + "_" + id));
            }
            String unique = id;
            int n = 1;
            while (!used.add(unique)) {
                n++;
                unique = id + "_" + n;
            }
            ids.put(root, unique);
        }
        return ids;
    }

    private static String bookBase(String root) {
        return root == null || root.isEmpty() ? "default" : singleSegment(ImportOutput.slug(root));
    }

    private static String namespaceOf(String root) {
        String[] parts = (root == null ? "" : root).replace('\\', '/').split("/");
        for (int i = 0; i + 1 < parts.length; i++) {
            if (parts[i].equals("assets") || parts[i].equals("data")) {
                return parts[i + 1];
            }
        }
        return "";
    }

    /**
     * Reads one Markdown file. A page with a broken frontmatter block is reported and skipped, because the rest of its
     * metadata cannot be trusted.
     */
    private static Page page(Source source, String raw, ImportOutput out) {
        FrontmatterParser.Result parsed = FrontmatterParser.parse(source.key, raw);
        if (!parsed.problems().isEmpty()) {
            for (var problem : parsed.problems()) {
                out.note("guideme: " + problem.file() + ": " + problem.message());
            }
            return null;
        }
        JsonObject meta = parsed.meta();
        JsonObject navigation = obj(meta, "navigation");
        String path = source.path;
        int slash = path.indexOf('/');
        String chapter;
        String item;
        String chapterTitle = null;
        if (slash < 0) {
            List<String> categories = strings(meta.get("categories"));
            chapter = categories.isEmpty() ? "general" : categories.get(0);
            chapterTitle = categories.isEmpty() ? null : categories.get(0);
            item = path;
        } else {
            chapter = path.substring(0, slash);
            item = path.substring(slash + 1).replace('/', '_');
        }
        String title = navigation == null ? null : text(str(navigation, "title"));
        if (title == null) {
            title = heading(parsed.body());
        }
        String icon = navigation == null ? null : text(str(navigation, "icon"));
        if (icon != null && !icon.contains(":")) {
            icon = (source.namespace == null ? "" : source.namespace + ":") + icon;
        }
        String parent = navigation == null ? null : text(str(navigation, "parent"));
        JsonElement position = navigation == null ? null : navigation.get("position");
        JsonElement explicitX = null;
        JsonElement explicitY = null;
        if (position != null && position.isJsonArray() && position.getAsJsonArray().size() == 2) {
            explicitX = position.getAsJsonArray().get(0);
            explicitY = position.getAsJsonArray().get(1);
            position = null;
        }
        return new Page(source, path, item, chapter, chapterTitle, title, icon, parent, position,
                explicitX, explicitY, parsed.body(), strings(meta.get("item_ids")));
    }

    /** The page body with MDX tags and page links turned into guide tokens. */
    private static String body(Page page, Map<String, Page> byPath, ImportOutput out) {
        String folder = page.source.path.contains("/")
                ? page.source.path.substring(0, page.source.path.lastIndexOf('/')) : "";
        String text = comments(page.body);
        text = links(text, folder, byPath, out);
        text = htmlLinks(text);
        text = tags(text, page.source.namespace, out);
        List<String> items = new ArrayList<>();
        for (String raw : page.itemIds) {
            String id = qualify(raw, page.source.namespace);
            if (id != null && !text.contains("{item:" + id + "}")) {
                items.add("{item:" + id + "}");
            }
        }
        if (!items.isEmpty()) {
            text = text + "\n\n" + String.join(" ", items);
        }
        return text.strip();
    }

    /** Removes {@code {/* ... *}{@code /}} MDX comments; their content is authoring notes, not page text. */
    private static String comments(String text) {
        int start;
        while ((start = text.indexOf("{/*")) >= 0) {
            int end = text.indexOf("*/}", start + 3);
            if (end < 0) {
                break;
            }
            text = text.substring(0, start) + text.substring(end + 3);
        }
        return text;
    }

    /** Turns a link to another page into a quest token; a link to a page that was not imported keeps its label. */
    private static String links(String text, String folder, Map<String, Page> byPath, ImportOutput out) {
        StringBuilder result = new StringBuilder();
        int i = 0;
        while (true) {
            int open = text.indexOf('[', i);
            if (open < 0) {
                result.append(text, i, text.length());
                break;
            }
            int close = text.indexOf(']', open + 1);
            if (close < 0 || close + 1 >= text.length() || text.charAt(close + 1) != '(') {
                result.append(text, i, open + 1);
                i = open + 1;
                continue;
            }
            int end = text.indexOf(')', close + 2);
            if (end < 0) {
                result.append(text, i, open + 1);
                i = open + 1;
                continue;
            }
            result.append(text, i, open);
            String label = text.substring(open + 1, close).strip();
            String target = text.substring(close + 2, end).strip();
            int anchor = target.indexOf('#');
            String path = anchor < 0 ? target : target.substring(0, anchor);
            String fragment = anchor < 0 ? null : target.substring(anchor + 1);
            if (path.isEmpty() && fragment != null) {
                // a same-page heading link stays on the page it stands on
                result.append("{quest:#").append(fragment);
                if (!label.isEmpty()) {
                    result.append(' ').append(label);
                }
                result.append('}');
            } else if (!path.endsWith(".md")) {
                result.append(text, open, end + 1);
            } else {
                Page resolved = resolve(path, folder + "/x", byPath);
                if (resolved == null) {
                    out.unknown("guideme_link", target);
                    result.append(label.isEmpty() ? target : label);
                } else {
                    result.append("{quest:").append(resolved.chapter).append('/').append(resolved.item);
                    if (fragment != null) {
                        result.append('#').append(fragment);
                    }
                    if (!label.isEmpty()) {
                        result.append(' ').append(label);
                    }
                    result.append('}');
                }
            }
            i = end + 1;
        }
        return result.toString();
    }

    /** Rewrites an HTML link ({@code <a href="...">label</a>}) as the guide's open_url token. */
    private static String htmlLinks(String text) {
        StringBuilder result = new StringBuilder();
        int i = 0;
        while (true) {
            int start = text.indexOf("<a ", i);
            if (start < 0) {
                result.append(text, i, text.length());
                break;
            }
            int openEnd = tagEnd(text, start + 1);
            int close = openEnd < 0 ? -1 : text.indexOf("</a>", openEnd + 1);
            if (openEnd < 0 || close < 0) {
                result.append(text, i, start + 1);
                i = start + 1;
                continue;
            }
            String href = attributes(text.substring(start + 2, openEnd)).get("href");
            String label = text.substring(openEnd + 1, close).strip();
            result.append(text, i, start);
            if (href == null || href.isBlank()) {
                result.append(label);
            } else {
                result.append("{open_url:").append(href.strip());
                if (!label.isEmpty()) {
                    result.append(' ').append(label);
                }
                result.append('}');
            }
            i = close + 4;
        }
        return result.toString();
    }

    /**
     * Replaces GuideME's custom tags. A tag with a guide equivalent becomes a token, a layout tag disappears but keeps
     * its content, and every other tag is counted in the report before its markup is removed.
     */
    private static String tags(String text, String namespace, ImportOutput out) {
        text = scenes(text, namespace, out);
        StringBuilder result = new StringBuilder();
        List<GuideSpan> open = new ArrayList<>();
        List<List<String>> gridItems = new ArrayList<>();
        List<String> gridCols = new ArrayList<>();
        int i = 0;
        while (true) {
            int start = text.indexOf('<', i);
            if (start < 0) {
                result.append(text, i, text.length());
                break;
            }
            result.append(text, i, start);
            int end = tagEnd(text, start + 1);
            if (end < 0) {
                result.append(text.substring(start));
                break;
            }
            String inner = text.substring(start + 1, end);
            i = end + 1;
            if (inner.startsWith("!") || inner.startsWith("?")) {
                continue;
            }
            boolean closing = inner.startsWith("/");
            String content = (closing ? inner.substring(1) : inner).strip();
            if (content.endsWith("/")) {
                content = content.substring(0, content.length() - 1).strip();
            }
            String name = name(content);
            if (name.isEmpty()) {
                result.append(text, start, end + 1);
                continue;
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (closing) {
                if (lower.equals("row")) {
                    result.append("\n:::\n");
                } else if (lower.equals("itemgrid") && !gridItems.isEmpty()) {
                    emitItemGrid(result, gridItems, gridCols);
                } else {
                    closeGuideTag(lower, result, open);
                }
                continue;
            }
            switch (lower) {
                case "br" -> result.append('\n');
                case "itemimage", "itemlink", "itemicon", "blockimage" -> {
                    String id = qualify(attributes(content.substring(name.length())).get("id"), namespace);
                    if (id == null) {
                        out.unknown("guideme_tag", name);
                    } else if (!gridItems.isEmpty()) {
                        gridItems.get(gridItems.size() - 1).add(id);
                    } else {
                        result.append("{item:").append(id).append('}');
                    }
                }
                case "row" -> {
                    String weights = attributes(content.substring(name.length())).get("weights");
                    result.append("\n:::row");
                    if (weights != null && weights.strip().matches("\\d+(:\\d+)*")) {
                        result.append(' ').append(weights.strip());
                    }
                    result.append('\n');
                }
                case "column" -> result.append("\n:::col\n");
                case "itemgrid" -> {
                    gridItems.add(new ArrayList<>());
                    gridCols.add(attributes(content.substring(name.length())).get("cols"));
                }
                case "image", "img" -> {
                    Map<String, String> attrs = attributes(content.substring(name.length()));
                    String src = attrs.get("src");
                    if (src == null || src.isBlank()) {
                        src = attrs.get("id");
                    }
                    String id = qualify(src, namespace);
                    if (id == null) {
                        out.unknown("guideme_tag", name);
                    } else {
                        result.append("{image:").append(id).append('}');
                    }
                }
                case "recipe", "recipefor", "recipesfor" -> {
                    Map<String, String> attrs = attributes(content.substring(name.length()));
                    String raw = attrs.get("id");
                    if (raw == null || raw.isBlank()) {
                        raw = attrs.get("ids");
                    }
                    List<String> ids = new ArrayList<>();
                    if (raw != null) {
                        for (String part : raw.split("[,\\s]+")) {
                            if (!part.isBlank()) {
                                String id = qualify(part, namespace);
                                if (id != null) {
                                    ids.add(id);
                                }
                            }
                        }
                    }
                    if (ids.isEmpty()) {
                        out.unknown("guideme_tag", name);
                    } else {
                        for (int k = 0; k < ids.size(); k++) {
                            if (k > 0) {
                                result.append('\n');
                            }
                            result.append("{embed:").append(ids.get(k)).append('}');
                        }
                    }
                }
                case "commandlink" -> {
                    String command = attributes(content.substring(name.length())).get("command");
                    if (command == null || command.isBlank()) {
                        out.unknown("guideme_tag", name);
                    } else {
                        open.add(new GuideSpan(null, command.strip(), result.length()));
                    }
                }
                case "categoryindex", "subpages" -> {
                    String category = attributes(content.substring(name.length())).get("category");
                    if (category == null || category.isBlank()) {
                        result.append("{subpages}");
                    } else {
                        result.append("{subpages:").append(category.strip()).append('}');
                    }
                }
                case "keybind" -> {
                    String id = attributes(content.substring(name.length())).get("id");
                    if (id == null || id.isBlank()) {
                        out.unknown("guideme_tag", name);
                    } else {
                        result.append("{key:").append(id.strip()).append('}');
                    }
                }
                case "strong", "b" -> {
                    open.add(new GuideSpan("**", null, 0));
                    result.append("**");
                }
                case "em", "i" -> {
                    open.add(new GuideSpan("*", null, 0));
                    result.append("*");
                }
                case "u" -> {
                    open.add(new GuideSpan("__", null, 0));
                    result.append("__");
                }
                case "s", "del" -> {
                    open.add(new GuideSpan("~~", null, 0));
                    result.append("~~");
                }
                case "code" -> {
                    open.add(new GuideSpan("`", null, 0));
                    result.append('`');
                }
                case "color", "optionalsection",
                        "a", "p", "span", "div", "pre", "sub", "sup" -> {
                    // layout tags: the tag goes, the content stays
                }
                default -> out.unknown("guideme_tag", name);
            }
        }
        closeGuideSpans(result, open, 0);
        while (!gridItems.isEmpty()) {
            emitItemGrid(result, gridItems, gridCols);
        }
        return result.toString();
    }

    private static final Pattern SCENE_TAG = Pattern.compile(
            "(?is)<(GameScene|MultiblockShape|ImportStructure)(\\s[^>]*)?/>"
                    + "|<(GameScene|MultiblockShape|ImportStructure)(\\s[^>]*)?>(.*?)</\\3\\s*>");

    /**
     * Lifts every scene element out of a page before the tag walk sees it ({@code <GameScene>} and
     * {@code <MultiblockShape>} holding {@code <Block>}, camera and annotation children, and
     * {@code <ImportStructure>} naming a structure template): each becomes the scene JSON in the output and a
     * {@code {scene:<ns>:<id>}} token in the body. A scene with no blocks (and no structure) is reported and
     * leaves no token.
     */
    private static String scenes(String text, String namespace, ImportOutput out) {
        Matcher matcher = SCENE_TAG.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String name = (matcher.group(1) != null ? matcher.group(1) : matcher.group(3))
                    .toLowerCase(Locale.ROOT);
            String attrsText = matcher.group(1) != null ? matcher.group(2) : matcher.group(4);
            String inner = matcher.group(1) != null ? "" : matcher.group(5);
            String token = sceneToken(name, attributes(attrsText == null ? "" : attrsText),
                    inner == null ? "" : inner, namespace, out);
            matcher.appendReplacement(result, Matcher.quoteReplacement(token));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** Builds one scene from its element and children, stores it in the output, and returns its page token. */
    private static String sceneToken(String name, Map<String, String> attrs, String inner, String namespace,
                                     ImportOutput out) {
        JsonArray blocks = new JsonArray();
        JsonArray annotations = new JsonArray();
        String projection = null;
        String structure = null;
        if (name.equals("importstructure")) {
            structure = qualify(firstAttr(attrs, "structure", "src", "template", "id"), namespace);
        }
        int i = 0;
        while (true) {
            int start = inner.indexOf('<', i);
            if (start < 0) {
                break;
            }
            int end = tagEnd(inner, start + 1);
            if (end < 0) {
                break;
            }
            String content = inner.substring(start + 1, end).strip();
            i = end + 1;
            if (content.isEmpty() || content.startsWith("/") || content.startsWith("!")
                    || content.startsWith("?")) {
                continue;
            }
            if (content.endsWith("/")) {
                content = content.substring(0, content.length() - 1).strip();
            }
            String tag = name(content).toLowerCase(Locale.ROOT);
            Map<String, String> child = attributes(content.substring(name(content).length()));
            switch (tag) {
                case "block" -> {
                    JsonObject block = blockJson(child, namespace);
                    if (block != null) {
                        blocks.add(block);
                    }
                }
                case "isometriccamera" -> projection = "isometric";
                case "perspectivecamera" -> projection = "perspective";
                case "boxannotation" -> {
                    JsonObject ann = spanJson(child);
                    if (ann != null) {
                        ann.addProperty("type", "box");
                        annotations.add(ann);
                    }
                }
                case "lineannotation" -> {
                    JsonObject ann = spanJson(child);
                    if (ann != null) {
                        ann.addProperty("type", "line");
                        annotations.add(ann);
                    }
                }
                case "diamondannotation" -> {
                    JsonObject ann = diamondJson(child);
                    if (ann != null) {
                        ann.addProperty("type", "diamond");
                        annotations.add(ann);
                    }
                }
                default -> {
                    // wrappers and unknown children inside a scene are not page tags
                }
            }
        }
        if (structure == null && blocks.size() == 0) {
            out.unknown("guideme_scene", name);
            return "";
        }
        String idAttr = attrs.get("id");
        String base = idAttr == null || idAttr.isBlank() ? "scene"
                : ImportOutput.slug(idAttr.contains(":") ? idAttr.substring(idAttr.indexOf(':') + 1) : idAttr);
        String key = base;
        int suffix = 1;
        while (out.scenes.containsKey(key)) {
            key = base + "_" + (++suffix);
        }
        String title = firstAttr(attrs, "title", "name");
        JsonObject scene = new JsonObject();
        scene.addProperty("title", title == null || title.isBlank() ? key.replace('_', ' ') : title.strip());
        if (structure != null) {
            scene.addProperty("structure", structure);
        }
        scene.add("blocks", blocks);
        if (annotations.size() > 0) {
            scene.add("annotations", annotations);
        }
        if (projection != null) {
            scene.addProperty("projection", projection);
        }
        scene.addProperty("static", true);
        out.scenes.put(key, scene);
        out.count("scenes", 1);
        return "{scene:" + out.namespace + ":" + key + "}";
    }

    /** One {@code <Block>} child as a scene block: its state (or qualified id) at x/y/z, or a {@code pos} triple. */
    private static JsonObject blockJson(Map<String, String> attrs, String namespace) {
        String state = attrs.get("state");
        if (state == null || state.isBlank()) {
            state = qualify(attrs.get("id"), namespace);
        }
        if (state == null || state.isBlank()) {
            return null;
        }
        double[] triple = triple(attrs.get("pos"));
        JsonArray pos = new JsonArray();
        pos.add(attrs.containsKey("x") ? intAttr(attrs, "x") : triple == null ? 0 : (int) Math.round(triple[0]));
        pos.add(attrs.containsKey("y") ? intAttr(attrs, "y") : triple == null ? 0 : (int) Math.round(triple[1]));
        pos.add(attrs.containsKey("z") ? intAttr(attrs, "z") : triple == null ? 0 : (int) Math.round(triple[2]));
        JsonObject block = new JsonObject();
        block.add("pos", pos);
        block.addProperty("state", state.strip());
        return block;
    }

    /** A box or line annotation: {@code from}/{@code to} triples, or the {@code x1..z2} attributes. */
    private static JsonObject spanJson(Map<String, String> attrs) {
        double[] from = endpoint(attrs, "from", "x1", "y1", "z1");
        double[] to = endpoint(attrs, "to", "x2", "y2", "z2");
        if (from == null || to == null) {
            return null;
        }
        JsonObject ann = new JsonObject();
        ann.add("from", point(from));
        ann.add("to", point(to));
        annotationWords(ann, attrs);
        return ann;
    }

    /** A diamond annotation at its {@code pos} triple, or its x/y/z attributes. */
    private static JsonObject diamondJson(Map<String, String> attrs) {
        double[] at = endpoint(attrs, "pos", "x", "y", "z");
        if (at == null) {
            at = endpoint(attrs, "at", "x", "y", "z");
        }
        if (at == null) {
            return null;
        }
        JsonObject ann = new JsonObject();
        ann.add("pos", point(at));
        annotationWords(ann, attrs);
        return ann;
    }

    /** The optional colour and hover words of an annotation, only when the element wrote them. */
    private static void annotationWords(JsonObject ann, Map<String, String> attrs) {
        String color = attrs.get("color");
        if (color != null && !color.isBlank()) {
            ann.addProperty("color", color.strip());
        }
        String tooltip = attrs.get("tooltip");
        if (tooltip != null && !tooltip.isBlank()) {
            ann.addProperty("tooltip", tooltip.strip());
        }
        String text = firstAttr(attrs, "text", "label");
        if (text != null && !text.isBlank()) {
            ann.addProperty("text", text.strip());
        }
    }

    /** One endpoint: the named {@code "x,y,z"} triple when written, else the three axis attributes. */
    private static double[] endpoint(Map<String, String> attrs, String single, String xKey, String yKey,
                                     String zKey) {
        double[] parsed = triple(attrs.get(single));
        if (parsed != null) {
            return parsed;
        }
        String x = attrs.get(xKey);
        String y = attrs.get(yKey);
        String z = attrs.get(zKey);
        if (x == null || y == null || z == null) {
            return null;
        }
        try {
            return new double[]{Double.parseDouble(x.strip()), Double.parseDouble(y.strip()),
                    Double.parseDouble(z.strip())};
        } catch (RuntimeException notNumber) {
            return null;
        }
    }

    /** A {@code "x,y,z"} (or space separated) triple as doubles, or null when it is not three numbers. */
    private static double[] triple(String value) {
        if (value == null) {
            return null;
        }
        String[] parts = value.strip().split("[,\\s]+");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new double[]{Double.parseDouble(parts[0]), Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2])};
        } catch (RuntimeException notNumber) {
            return null;
        }
    }

    private static JsonArray point(double[] xyz) {
        JsonArray point = new JsonArray();
        point.add(xyz[0]);
        point.add(xyz[1]);
        point.add(xyz[2]);
        return point;
    }

    private static int intAttr(Map<String, String> attrs, String key) {
        String value = attrs.get(key);
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (RuntimeException notInt) {
            try {
                return (int) Math.round(Double.parseDouble(value.strip()));
            } catch (RuntimeException notNumber) {
                return 0;
            }
        }
    }

    private static String firstAttr(Map<String, String> attrs, String... keys) {
        for (String key : keys) {
            String value = attrs.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    /** Writes one collected {@code <ItemGrid>} as an {@code {item_grid:...}} token and drops its capture. */
    private static void emitItemGrid(StringBuilder result, List<List<String>> gridItems, List<String> gridCols) {
        List<String> items = gridItems.remove(gridItems.size() - 1);
        String cols = gridCols.remove(gridCols.size() - 1);
        if (items.isEmpty()) {
            return;
        }
        result.append("{item_grid:").append(String.join(",", items));
        if (cols != null && cols.strip().matches("\\d+")) {
            result.append(" cols=").append(cols.strip());
        }
        result.append('}');
    }

    /** One open GuideME inline span: a formatting marker to repeat on close, or a command whose label is being read. */
    private record GuideSpan(String marker, String command, int start) {
    }

    private static void closeGuideTag(String lower, StringBuilder result, List<GuideSpan> open) {
        String marker = switch (lower) {
            case "strong", "b" -> "**";
            case "em", "i" -> "*";
            case "u" -> "__";
            case "s", "del" -> "~~";
            case "code" -> "`";
            default -> null;
        };
        if (marker != null) {
            for (int index = open.size() - 1; index >= 0; index--) {
                if (marker.equals(open.get(index).marker())) {
                    closeGuideSpans(result, open, index);
                    return;
                }
            }
        } else if (lower.equals("commandlink")) {
            for (int index = open.size() - 1; index >= 0; index--) {
                if (open.get(index).command() != null) {
                    closeGuideSpans(result, open, index);
                    return;
                }
            }
        }
    }

    /** Closes every span from the top of the stack down to {@code index} inclusive, innermost first. */
    private static void closeGuideSpans(StringBuilder result, List<GuideSpan> open, int index) {
        while (open.size() > index) {
            GuideSpan span = open.remove(open.size() - 1);
            if (span.marker() != null) {
                result.append(span.marker());
            } else if (span.command() != null) {
                String label = result.substring(span.start());
                result.setLength(span.start());
                result.append("{command:").append(span.command().replace('{', '(').replace('}', ')'))
                        .append('|').append(label.replace('{', '(').replace('}', ')')).append('}');
            }
        }
    }

    /** Resolves a page link; a relative link is tried from the page's own folder first, then from the guide root. */
    private static Page resolve(String target, String from, Map<String, Page> byPath) {
        String path = target.replace('\\', '/').strip();
        int hash = path.indexOf('#');
        if (hash >= 0) {
            path = path.substring(0, hash);
        }
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        while (path.startsWith("./")) {
            path = path.substring(2);
        }
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.endsWith(".md")) {
            path = path.substring(0, path.length() - 3);
        }
        int colon = path.indexOf(':');
        if (colon > 0 && !path.substring(0, colon).contains("/")) {
            path = path.substring(colon + 1);
        }
        String folder = from.contains("/") ? from.substring(0, from.lastIndexOf('/')) : "";
        if (!folder.isEmpty()) {
            Page relative = byPath.get((folder + "/" + path).toLowerCase(Locale.ROOT));
            if (relative != null) {
                return relative;
            }
        }
        return byPath.get(path.toLowerCase(Locale.ROOT));
    }

    /**
     * The longest leading directory shared by the Markdown files that do not sit in a pack guide layout. A key with
     * {@code guides}/{@code assets} is handled by {@link Source#of} itself, and letting it widen the prefix would strip
     * a plain guide folder down to the wrong depth, so it is left out here.
     */
    private static String commonPrefix(Set<String> keys) {
        List<String> prefix = null;
        for (String key : keys) {
            String normalized = key.replace('\\', '/');
            String[] parts = normalized.split("/");
            if (!parts[parts.length - 1].toLowerCase(Locale.ROOT).endsWith(".md")) {
                continue;
            }
            boolean layout = false;
            for (String part : parts) {
                if (part.equals("guides") || part.equals("assets")) {
                    layout = true;
                    break;
                }
            }
            if (layout) {
                continue;
            }
            List<String> dirs = List.of(parts).subList(0, parts.length - 1);
            if (prefix == null) {
                prefix = new ArrayList<>(dirs);
            } else {
                int n = 0;
                while (n < prefix.size() && n < dirs.size() && prefix.get(n).equals(dirs.get(n))) {
                    n++;
                }
                prefix = prefix.subList(0, n);
            }
        }
        return prefix == null ? "" : String.join("/", prefix);
    }

    private static int order(Page page) {
        if (page == null) {
            return Integer.MAX_VALUE;
        }
        return page.position == null ? Integer.MAX_VALUE : page.position.getAsInt();
    }

    private static int rankOf(Page page) {
        return page == null ? Integer.MAX_VALUE : rank(page.source.locale);
    }

    private static int rank(String locale) {
        if (locale == null) {
            return 0;
        }
        return locale.equals("en_us") ? 1 : 2;
    }

    private static String heading(String body) {
        if (body == null) {
            return null;
        }
        for (String line : body.split("\n")) {
            String stripped = line.strip();
            if (stripped.startsWith("# ")) {
                String title = stripped.substring(2).strip();
                return title.isEmpty() ? null : title;
            }
        }
        return null;
    }

    private static String qualify(String raw, String namespace) {
        if (raw == null) {
            return null;
        }
        String id = raw.strip();
        if (id.isEmpty() || id.startsWith("#")) {
            return null;
        }
        if (id.contains(":")) {
            return id;
        }
        return namespace == null ? id : namespace + ":" + id;
    }

    /** An item id, or a texture reference the guide draws as a texture. */
    private static JsonObject icon(String id) {
        String raw = id == null ? "" : id.strip();
        boolean texture = raw.startsWith("#") || raw.endsWith(".png") || raw.contains("/textures/");
        JsonObject icon = new JsonObject();
        if (texture) {
            icon.addProperty("type", "texture");
            icon.addProperty("texture", raw.startsWith("#") ? raw.substring(1) : raw);
        } else {
            icon.addProperty("id", raw.isEmpty() ? "minecraft:book" : raw);
        }
        return icon;
    }

    private static JsonObject obj(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static String str(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static List<String> strings(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (JsonElement e : element.getAsJsonArray()) {
            if (e.isJsonPrimitive()) {
                String value = e.getAsString().strip();
                if (!value.isEmpty()) {
                    values.add(value);
                }
            }
        }
        return values;
    }

    /** A slug used as one path segment; a nested page keeps its flattened name so the page base name matches. */
    private static String singleSegment(String slug) {
        int slash = slug.lastIndexOf('/');
        return slash < 0 ? slug : slug.substring(slash + 1);
    }

    private static String pretty(String id) {
        StringBuilder b = new StringBuilder();
        for (String word : id.split("[_-]+")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!b.isEmpty()) {
                b.append(' ');
            }
            b.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return b.isEmpty() ? id : b.toString();
    }

    private static int tagEnd(String text, int from) {
        char quote = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    private static String name(String content) {
        int i = 0;
        while (i < content.length()) {
            char c = content.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.') {
                i++;
            } else {
                break;
            }
        }
        return content.substring(0, i);
    }

    private static Map<String, String> attributes(String content) {
        Map<String, String> values = new HashMap<>();
        int i = 0;
        while (i < content.length()) {
            while (i < content.length() && Character.isWhitespace(content.charAt(i))) {
                i++;
            }
            int start = i;
            while (i < content.length() && (Character.isLetterOrDigit(content.charAt(i))
                    || content.charAt(i) == '_' || content.charAt(i) == '-')) {
                i++;
            }
            if (start == i) {
                i++;
                continue;
            }
            String key = content.substring(start, i);
            while (i < content.length() && Character.isWhitespace(content.charAt(i))) {
                i++;
            }
            if (i >= content.length() || content.charAt(i) != '=') {
                continue;
            }
            i++;
            while (i < content.length() && Character.isWhitespace(content.charAt(i))) {
                i++;
            }
            if (i >= content.length()) {
                break;
            }
            char open = content.charAt(i);
            char close = open == '"' ? '"' : open == '\'' ? '\'' : open == '{' ? '}' : 0;
            if (close == 0) {
                int valueStart = i;
                while (i < content.length() && !Character.isWhitespace(content.charAt(i))) {
                    i++;
                }
                values.put(key, content.substring(valueStart, i));
                continue;
            }
            int valueStart = i + 1;
            int end = content.indexOf(close, valueStart);
            if (end < 0) {
                break;
            }
            values.put(key, content.substring(valueStart, end));
            i = end + 1;
        }
        return values;
    }

    /** One parsed page and the source facts the guide output needs. */
    private static final class Page {
        private final Source source;
        private final String path;
        private String item;
        private String chapter;
        private String bookId;
        private final String chapterTitle;
        private final String title;
        private final String icon;
        private final String parent;
        private final JsonElement position;
        private final JsonElement explicitX;
        private final JsonElement explicitY;
        private final String body;
        private final List<String> itemIds;

        private Page(Source source, String path, String item, String chapter, String chapterTitle,
                     String title, String icon, String parent, JsonElement position,
                     JsonElement explicitX, JsonElement explicitY, String body, List<String> itemIds) {
            this.source = source;
            this.path = path;
            this.item = item;
            this.chapter = chapter;
            this.chapterTitle = chapterTitle;
            this.title = title;
            this.icon = icon;
            this.parent = parent;
            this.position = position;
            this.explicitX = explicitX;
            this.explicitY = explicitY;
            this.body = body;
            this.itemIds = itemIds;
        }
    }

    /**
     * One file's place in a guide. The guide root is {@code <ns>/guides/<guide>/} when the pack keeps that layout,
     * otherwise the folder below {@code assets/<ns>/}, otherwise the shared prefix of every page in the map.
     */
    private record Source(String key, String namespace, String bookRoot, String locale, String path) {

        private static Source of(String key, String relativePrefix) {
            String normalized = key.replace('\\', '/');
            String[] parts = normalized.split("/");
            int guides = indexOf(parts, "guides");
            int assets = indexOf(parts, "assets");
            int contentStart;
            String namespace = null;
            String root;
            // assets/<ns>/guides/<guide>/: the namespace sits before "guides", the guide folder after it
            if (guides >= 2 && guides + 2 < parts.length) {
                namespace = parts[guides - 1];
                contentStart = guides + 2;
                root = String.join("/", List.of(parts).subList(0, contentStart));
            } else if (assets >= 0 && assets + 3 < parts.length) {
                namespace = parts[assets + 1];
                contentStart = assets + 3;
                root = String.join("/", List.of(parts).subList(0, contentStart));
            } else {
                List<String> all = List.of(parts);
                List<String> prefix = relativePrefix.isEmpty() ? List.of() : List.of(relativePrefix.split("/"));
                contentStart = prefix.size();
                // a copied-out guide folder is one book whatever the folder is called; its index page names it
                root = "";
                if (all.size() <= contentStart) {
                    return null;
                }
            }
            List<String> rest = new ArrayList<>(List.of(parts).subList(contentStart, parts.length));
            String locale = null;
            if (rest.size() > 1 && locale(rest.get(0))) {
                locale = rest.remove(0).replaceFirst("^_", "").toLowerCase(Locale.ROOT);
            }
            if (rest.isEmpty()) {
                return null;
            }
            String path = String.join("/", rest);
            if (!path.toLowerCase(Locale.ROOT).endsWith(".md")) {
                return null;
            }
            path = path.substring(0, path.length() - 3);
            if (path.isEmpty()) {
                return null;
            }
            return new Source(key, namespace, root, locale, path);
        }

        private static boolean locale(String segment) {
            return segment.matches("_?[a-zA-Z]{2,3}_[a-zA-Z]{2,3}");
        }

        private static int indexOf(String[] parts, String value) {
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].equals(value)) {
                    return i;
                }
            }
            return -1;
        }
    }
}
