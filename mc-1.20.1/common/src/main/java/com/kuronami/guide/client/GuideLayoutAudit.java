package com.kuronami.guide.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.scene.SceneSpec;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Headless multi-language, narrow-viewport, and contrast layout audit ({@code kg_layout_audit}) for Kuronami's Guide
 * packs. Pure Java with zero Minecraft runtime dependencies so it executes both inside JUnit and as a standalone CLI
 * over any external mod's {@code data/<ns>/kuronami_guide/} directory.
 * <p>
 * Evaluates every entry across {@code ja_jp}, {@code en_us}, and a 1.4x expanded pseudo-locale ({@code pseudo_140})
 * at three viewports ({@code 640x360} guiScale=3, {@code 480x270} guiScale=4, and {@code 427x240} narrow), checking:
 * <ol>
 *   <li>Heading wrap >= 3 lines or excessive truncation ({@code ...}).</li>
 *   <li>CJK line-start kinsoku violations and 1-character dangling orphan lines.</li>
 *   <li>Heading or {@code {item_grid}} orphaned at a spread page foot away from its following explanation.</li>
 *   <li>Meaningless trailing blank spread pages.</li>
 *   <li>All built-in theme palettes' WCAG contrast lower bounds and unreached-node luminance lower bounds.</li>
 * </ol>
 */
public final class GuideLayoutAudit {

    /** Viewports audited in the standard matrix: guiScale=3, guiScale=4, and narrow 854x480@scale2. */
    public record Viewport(String id, int width, int height) {
    }

    public static final List<Viewport> MATRIX_VIEWPORTS = List.of(
            new Viewport("scale3_640x360", 640, 360),
            new Viewport("scale4_480x270", 480, 270),
            new Viewport("narrow_427x240", 427, 240));

    public static final List<String> MATRIX_LOCALES = List.of("ja_jp", "en_us", "pseudo_140");

    /** Leading punctuation prohibited at the start of a wrapped CJK line (JIS X 4051 gyoto kinsoku). */
    static final String CJK_LINE_START_FORBIDDEN =
            "、。，．！？：；）」』】〉》〕］｝・ー〜々ぁぃぅぇぉっゃゅょァィゥェォッャュョ";

    public enum CheckKind {
        HEADING_WRAP_OR_TRUNC,
        CJK_KINSOKU_OR_ORPHAN,
        ORPHAN_HEADING_OR_GRID_SPLIT,
        TRAILING_BLANK_PAGE,
        THEME_CONTRAST_OR_LUMINANCE,
        NAV_OVERLAP_OR_OVERFLOW,
        ANNOTATION_PIN_OVERLAP_OR_OVERFLOW,
        PARSE_ERROR
    }

    public record Finding(CheckKind kind, String severity, String entryKey, String locale,
                          String viewport, String detail) {
    }

    public record AuditReport(String sourceName, int booksScanned, int chaptersScanned,
                              int entriesScanned, int scenesScanned, int crashes,
                              List<Finding> findings) {
        public Map<CheckKind, Integer> countsByKind() {
            Map<CheckKind, Integer> counts = new LinkedHashMap<>();
            for (CheckKind k : CheckKind.values()) {
                counts.put(k, 0);
            }
            for (Finding f : findings) {
                counts.merge(f.kind(), 1, Integer::sum);
            }
            return counts;
        }
    }

    /** Deterministic pixel-width measurer modelling Minecraft's Mojang/Unifont glyph metrics (ASCII ~6px, CJK ~9px). */
    public static final GuidePageLayout.Measurer HEADLESS_MEASURER = new GuidePageLayout.Measurer() {
        @Override
        public String display(FtbText.Token token) {
            if (token == null) {
                return "";
            }
            if (token.text() != null && !token.text().isEmpty()) {
                return token.text();
            }
            return token.target() == null ? "" : token.target();
        }

        @Override
        public int width(String text, float scale) {
            if (text == null || text.isEmpty()) {
                return 0;
            }
            String stripped = text.replaceAll("§.", "");
            double sum = 0.0;
            for (int i = 0; i < stripped.length(); i++) {
                char c = stripped.charAt(i);
                if (c == ' ') {
                    sum += 4.0;
                } else if (c == 'i' || c == 'l' || c == '.' || c == ',' || c == ':' || c == ';' || c == '!') {
                    sum += 3.0;
                } else if (c <= 0x7F) {
                    sum += 6.0;
                } else {
                    sum += 9.0;
                }
            }
            return (int) Math.ceil(sum * Math.max(0.25f, scale));
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            return GuidePageLayout.wrapLines(text == null ? "" : text, firstWidth, width, s -> width(s, scale));
        }

        @Override
        public int lineHeight(float scale) {
            return Math.max(1, Math.round(9f * Math.max(0.25f, scale)));
        }

        @Override
        public int sceneHeight(String target, int width) {
            return 130;
        }

        @Override
        public int sceneControlsHeight(String target) {
            return com.kuronami.guide.scene.GuideScene.CONTROLS;
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredW, int declaredH, int maxWidth) {
            int w = declaredW > 0 ? Math.min(maxWidth, declaredW) : Math.min(maxWidth, 120);
            int h = declaredH > 0 ? declaredH : 80;
            return new GuidePageLayout.Size(Math.max(1, w), Math.max(1, h));
        }

        @Override
        public GuidePageLayout.EmbedLayout embedLayout(String target) {
            return new GuidePageLayout.EmbedLayout(116, 54, 1);
        }

        @Override
        public int partHeight(String target, Map<String, String> args, int width) {
            return 24;
        }

        @Override
        public int questCardHeight(String target, String title, int width) {
            return 34;
        }
    };

    private GuideLayoutAudit() {
    }

    /** Expands text by ~1.4x to simulate verbose languages (e.g. German/Russian) while preserving KG tokens. */
    public static String expandPseudo140(String text) {
        if (text == null || text.isBlank()) {
            return text == null ? "" : text;
        }
        StringBuilder out = new StringBuilder((int) (text.length() * 1.45) + 8);
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '{') {
                int end = FtbText.tokenEnd(text, i + 1);
                if (end > i) {
                    out.append(text, i, end + 1);
                    i = end + 1;
                    continue;
                }
            }
            if (c == ':' && i + 2 < text.length() && text.charAt(i + 1) == ':' && text.charAt(i + 2) == ':') {
                int nl = text.indexOf('\n', i);
                if (nl < 0) {
                    out.append(text.substring(i));
                    break;
                }
                out.append(text, i, nl + 1);
                i = nl + 1;
                continue;
            }
            out.append(c);
            if (Character.isLetter(c) && (i % 5 == 2)) {
                out.append(c > 0x7F ? '文' : 'e');
            }
            i++;
        }
        return out.toString();
    }

    /** Audits one entry across all 3 locales and 3 viewports using real {@link PageDoc} and {@link SpreadPageLayout}. */
    public static List<Finding> auditEntry(String entryKey, String chapterTitle, String title,
                                           String subtitle, String rawDescription, String locale) {
        List<Finding> findings = new ArrayList<>();
        String effChapter = "pseudo_140".equals(locale) ? expandPseudo140(chapterTitle) : chapterTitle;
        String effTitle = "pseudo_140".equals(locale) ? expandPseudo140(title) : title;
        String effSub = "pseudo_140".equals(locale) ? expandPseudo140(subtitle) : subtitle;
        String effDesc = "pseudo_140".equals(locale) ? expandPseudo140(rawDescription) : rawDescription;

        List<FtbText.Line> parsedLines = FtbText.descriptionLines(effDesc == null ? "" : effDesc);
        List<PageDoc.Block> blocks = PageDoc.parse(parsedLines);

        for (Viewport vp : MATRIX_VIEWPORTS) {
            BookAppearance.Metrics responsive = BookAppearance.responsive(
                    vp.width(), vp.height(), BookAppearance.Metrics.DEFAULT, false);
            ScrollUnrollMath.ScrollFrame scrollFrame = ScrollUnrollMath.computeFrame(vp.width(), vp.height());
            if (scrollFrame.innerW() <= 0 || scrollFrame.innerH() <= 0) {
                findings.add(new Finding(CheckKind.NAV_OVERLAP_OR_OVERFLOW, "FAIL", entryKey, locale, vp.id(),
                        "ScrollUnrollMath.computeFrame produced non-positive inner area: "
                                + scrollFrame.innerW() + "x" + scrollFrame.innerH()));
            }
            SpreadPageLayout.Input input = new SpreadPageLayout.Input(
                    effChapter == null ? "" : effChapter,
                    effTitle == null ? "" : effTitle,
                    effSub == null ? "" : effSub,
                    true, true, false, true, true, false, 0, 0,
                    blocks, null, null, List.of(), List.of(), 1f);
            SpreadPageLayout.Document doc = SpreadPageLayout.layout(
                    responsive, HEADLESS_MEASURER, vp.width(), vp.height(), input);

            // Check (1) Entry title wrap >= 3 lines or extreme single-line truncation risk
            if (!doc.spreads().isEmpty() && doc.spreads().get(0).left().header() != null) {
                SpreadPageLayout.Header hdr = doc.spreads().get(0).left().header();
                if (effTitle != null && !effTitle.isBlank()) {
                    List<String> titleLines = GuidePageLayout.wrapLines(effTitle, hdr.titleW(), hdr.titleW(),
                            s -> HEADLESS_MEASURER.width(s, hdr.titleScale()));
                    if (titleLines.size() >= 3) {
                        findings.add(new Finding(CheckKind.HEADING_WRAP_OR_TRUNC, "WARN", entryKey, locale, vp.id(),
                                "entry title wraps to " + titleLines.size() + " lines: \"" + effTitle + "\""));
                    }
                }
                if (hdr.breadcrumb() != null && effChapter != null && !effChapter.isBlank()) {
                    int cw = HEADLESS_MEASURER.width(effChapter, 1f);
                    if (hdr.breadcrumb().w() > 0 && cw > hdr.breadcrumb().w() * 2) {
                        findings.add(new Finding(CheckKind.HEADING_WRAP_OR_TRUNC, "INFO", entryKey, locale, vp.id(),
                                "breadcrumb heavily truncated (" + cw + "px > " + hdr.breadcrumb().w() + "px): \"" + effChapter + "\""));
                    }
                }
            }

            // Collect ordered non-null pages
            List<SpreadPageLayout.PageSide> orderedPages = new ArrayList<>();
            for (SpreadPageLayout.Spread sp : doc.spreads()) {
                orderedPages.add(sp.left());
                orderedPages.add(sp.right());
            }

            // Check (4) Meaningless trailing blank spread (last spread's left page completely empty while > 1 spread)
            if (doc.spreads().size() >= 2) {
                SpreadPageLayout.Spread last = doc.spreads().get(doc.spreads().size() - 1);
                boolean leftEmpty = last.left().blocks().isEmpty() && last.left().related() == null;
                boolean rightEmpty = last.right().blocks().isEmpty() && last.right().related() == null;
                if (leftEmpty && rightEmpty) {
                    findings.add(new Finding(CheckKind.TRAILING_BLANK_PAGE, "FAIL", entryKey, locale, vp.id(),
                            "trailing completely empty spread at spreadIndex=" + last.spreadIndex()));
                }
            }

            // Check (1), (2), (3) per page
            for (int p = 0; p < orderedPages.size(); p++) {
                SpreadPageLayout.PageSide side = orderedPages.get(p);
                List<GuidePageLayout.Placed> placed = side.blocks();
                if (placed.isEmpty()) {
                    continue;
                }
                for (GuidePageLayout.Placed b : placed) {
                    inspectBlockLines(b, entryKey, locale, vp.id(), findings);
                }
                // Check (3): heading or item_grid alone at the bottom of a page when next page starts with prose
                GuidePageLayout.Placed lastBlock = placed.get(placed.size() - 1);
                boolean hasNextPageContent = p + 1 < orderedPages.size()
                        && !orderedPages.get(p + 1).blocks().isEmpty();
                if (hasNextPageContent) {
                    GuidePageLayout.Placed nextFirst = orderedPages.get(p + 1).blocks().get(0);
                    boolean nextIsProse = nextFirst instanceof GuidePageLayout.PlacedParagraph
                            || nextFirst instanceof GuidePageLayout.PlacedBullet
                            || nextFirst instanceof GuidePageLayout.PlacedCallout;
                    if (lastBlock instanceof GuidePageLayout.PlacedHeading && nextIsProse) {
                        findings.add(new Finding(CheckKind.ORPHAN_HEADING_OR_GRID_SPLIT, "WARN", entryKey,
                                locale, vp.id(), "heading orphaned at bottom of page " + side.pageNumber()));
                    } else if (lastBlock instanceof GuidePageLayout.PlacedItemGrid && nextIsProse) {
                        findings.add(new Finding(CheckKind.ORPHAN_HEADING_OR_GRID_SPLIT, "INFO", entryKey,
                                locale, vp.id(), "item_grid separated from following prose at page " + side.pageNumber()));
                    }
                }
            }
        }
        return findings;
    }

    private static void inspectBlockLines(GuidePageLayout.Placed block, String entryKey,
                                          String locale, String vpId, List<Finding> findings) {
        if (block instanceof GuidePageLayout.PlacedHeading h) {
            if (h.lines().size() >= 3) {
                findings.add(new Finding(CheckKind.HEADING_WRAP_OR_TRUNC, "WARN", entryKey, locale, vpId,
                        "section heading (H" + h.level() + ") wraps to " + h.lines().size() + " lines"));
            }
            checkLinesForCjk(h.lines(), entryKey, locale, vpId, findings);
        } else if (block instanceof GuidePageLayout.PlacedParagraph p) {
            checkLinesForCjk(p.lines(), entryKey, locale, vpId, findings);
        } else if (block instanceof GuidePageLayout.PlacedBullet b) {
            checkLinesForCjk(b.lines(), entryKey, locale, vpId, findings);
        } else if (block instanceof GuidePageLayout.PlacedCallout c) {
            checkLinesForCjk(c.lines(), entryKey, locale, vpId, findings);
        } else if (block instanceof GuidePageLayout.PlacedCard card) {
            if (card.titleLines().size() >= 3) {
                findings.add(new Finding(CheckKind.HEADING_WRAP_OR_TRUNC, "WARN", entryKey, locale, vpId,
                        "card title wraps to " + card.titleLines().size() + " lines"));
            }
            for (GuidePageLayout.Placed child : card.blocks()) {
                inspectBlockLines(child, entryKey, locale, vpId, findings);
            }
        } else if (block instanceof GuidePageLayout.PlacedRow row) {
            for (GuidePageLayout.RowColumn col : row.columns()) {
                for (GuidePageLayout.Placed child : col.blocks()) {
                    inspectBlockLines(child, entryKey, locale, vpId, findings);
                }
            }
        }
    }

    /** Checks wrapped lines for CJK line-start kinsoku punctuation and 1-char dangling orphan final lines. */
    static void checkLinesForCjk(List<GuidePageLayout.Line> lines, String entryKey,
                                 String locale, String vpId, List<Finding> findings) {
        if (lines == null || lines.size() < 2) {
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            String plain = joinPlain(lines.get(i));
            if (plain.isEmpty()) {
                continue;
            }
            if (i > 0) {
                char first = plain.charAt(0);
                if (CJK_LINE_START_FORBIDDEN.indexOf(first) >= 0) {
                    findings.add(new Finding(CheckKind.CJK_KINSOKU_OR_ORPHAN, "WARN", entryKey, locale, vpId,
                            "CJK line-start kinsoku violation ('" + first + "') on wrapped line: \"" + plain + "\""));
                }
            }
            if (i == lines.size() - 1 && plain.length() == 1 && isCjkOrPunct(plain.charAt(0))) {
                findings.add(new Finding(CheckKind.CJK_KINSOKU_OR_ORPHAN, "INFO", entryKey, locale, vpId,
                        "1-char dangling CJK orphan line: \"" + plain + "\""));
            }
        }
    }

    private static String joinPlain(GuidePageLayout.Line line) {
        StringBuilder sb = new StringBuilder();
        for (GuidePageLayout.Piece p : line.pieces()) {
            if (p.text() != null) {
                sb.append(p.text().replaceAll("§.", ""));
            }
        }
        return sb.toString().strip();
    }

    private static boolean isCjkOrPunct(char c) {
        return c > 0x7F || CJK_LINE_START_FORBIDDEN.indexOf(c) >= 0;
    }

    /**
     * Audits every built-in theme palette ({@code default}, {@code paper}, {@code arcane}, {@code forge},
     * {@code verdant}) directly from bundled classpath resources for WCAG body/muted text contrast (>= 4.5 / >= 3.0)
     * and unreached-node luminance readability.
     */
    public static List<Finding> auditBuiltInThemes() {
        List<Finding> findings = new ArrayList<>();
        JsonObject base = loadClasspathJson("assets/kuronami_guide/gui/palette.json");
        if (base == null) {
            findings.add(new Finding(CheckKind.THEME_CONTRAST_OR_LUMINANCE, "FAIL", "theme:default",
                    "all", "all", "base gui/palette.json missing from classpath"));
            return findings;
        }
        for (String id : Themes.ids()) {
            JsonObject themeLayer = Themes.isDefault(id) ? null
                    : loadClasspathJson("assets/kuronami_guide/" + Themes.palette(id));
            JsonObject resolved = Themes.resolve(base, id, themeLayer, null);
            int panel = parseHex(resolved, "panel", 0xFF1F1D1B);
            int text = parseHex(resolved, "text", 0xFFE8E2D8);
            int heading = parseHex(resolved, "page_heading", text);
            int muted = parseHex(resolved, "text_muted", parseHex(resolved, "muted", 0xFFAAA094));
            int accent = parseHex(resolved, "accent", 0xFFD89A48);

            double textCr = TextContrast.contrast(text, panel);
            if (textCr < TextContrast.MIN_CONTRAST) {
                findings.add(new Finding(CheckKind.THEME_CONTRAST_OR_LUMINANCE, "FAIL", "theme:" + id,
                        "all", "all", String.format(Locale.ROOT,
                        "body text contrast %.2f < %.1f (text=#%06X panel=#%06X)",
                        textCr, TextContrast.MIN_CONTRAST, text & 0xFFFFFF, panel & 0xFFFFFF)));
            }
            double headCr = TextContrast.contrast(heading, panel);
            if (headCr < TextContrast.MIN_CONTRAST) {
                findings.add(new Finding(CheckKind.THEME_CONTRAST_OR_LUMINANCE, "FAIL", "theme:" + id,
                        "all", "all", String.format(Locale.ROOT,
                        "heading contrast %.2f < %.1f (heading=#%06X panel=#%06X)",
                        headCr, TextContrast.MIN_CONTRAST, heading & 0xFFFFFF, panel & 0xFFFFFF)));
            }
            double mutedCr = TextContrast.contrast(muted, panel);
            if (mutedCr < 3.0) {
                findings.add(new Finding(CheckKind.THEME_CONTRAST_OR_LUMINANCE, "WARN", "theme:" + id,
                        "all", "all", String.format(Locale.ROOT,
                        "muted text contrast %.2f < 3.0 (text_muted=#%06X panel=#%06X)",
                        mutedCr, muted & 0xFFFFFF, panel & 0xFFFFFF)));
            }
            int ground = parseHex(resolved, "ground", panel);
            int nodeFill = parseHex(resolved, "tile_open", parseHex(resolved, "tile_locked", panel));
            double nodeLum = TextContrast.luminance(nodeFill);
            double groundLum = TextContrast.luminance(ground);
            if (Math.abs(nodeLum - groundLum) < 0.005 && TextContrast.contrast(accent, panel) < 3.0) {
                findings.add(new Finding(CheckKind.THEME_CONTRAST_OR_LUMINANCE, "WARN", "theme:" + id,
                        "all", "all", "accent and unreached node luminance too close to ground"));
            }
        }
        return findings;
    }

    @Nullable
    private static JsonObject loadClasspathJson(String path) {
        try (InputStream in = GuideLayoutAudit.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            JsonElement el = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int parseHex(JsonObject o, String key, int fallback) {
        if (o == null || !o.has(key) || !o.get(key).isJsonPrimitive()) {
            return fallback;
        }
        Integer parsed = PageDoc.parseColorArg(o.get(key).getAsString());
        return parsed == null ? fallback : parsed;
    }

    /**
     * Audits a complete {@code data/<ns>/kuronami_guide/} directory (read-only), loading its {@code lang/*.json},
     * {@code books/*.json}, {@code chapters/*.json}, and {@code scenes/*.json}. Never modifies any file on disk.
     */
    public static AuditReport auditDirectory(Path guideDir, String sourceName) throws IOException {
        List<Finding> findings = new ArrayList<>();
        int books = 0;
        int chapters = 0;
        int entries = 0;
        int scenes = 0;
        int crashes = 0;

        Map<String, String> jaLang = loadLang(guideDir, "ja_jp");
        Map<String, String> enLang = loadLang(guideDir, "en_us");

        Path booksDir = guideDir.resolve("books");
        if (Files.isDirectory(booksDir)) {
            try (Stream<Path> stream = Files.list(booksDir)) {
                for (Path p : stream.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                    books++;
                    try {
                        JsonElement el = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
                        if (!el.isJsonObject()) {
                            findings.add(new Finding(CheckKind.PARSE_ERROR, "FAIL", p.getFileName().toString(),
                                    "all", "all", "book JSON is not an object"));
                        }
                    } catch (Exception ex) {
                        crashes++;
                        findings.add(new Finding(CheckKind.PARSE_ERROR, "FAIL", p.getFileName().toString(),
                                "all", "all", "book parse failed: " + ex.getMessage()));
                    }
                }
            }
        }

        Path scenesDir = guideDir.resolve("scenes");
        List<Map.Entry<String, SceneSpec>> parsedScenes = new ArrayList<>();
        if (Files.isDirectory(scenesDir)) {
            try (Stream<Path> stream = Files.list(scenesDir)) {
                for (Path p : stream.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                    scenes++;
                    try {
                        SceneSpec.Result res = SceneSpec.parse(Files.readString(p, StandardCharsets.UTF_8));
                        if (!res.ok()) {
                            findings.add(new Finding(CheckKind.PARSE_ERROR, "FAIL", p.getFileName().toString(),
                                    "all", "all", "scene parse errors: " + res.errors()));
                        } else if (res.spec() != null) {
                            parsedScenes.add(Map.entry(p.getFileName().toString(), res.spec()));
                        }
                    } catch (Exception ex) {
                        crashes++;
                        findings.add(new Finding(CheckKind.PARSE_ERROR, "FAIL", p.getFileName().toString(),
                                "all", "all", "scene parse exception: " + ex.getMessage()));
                    }
                }
            }
        }
        findings.addAll(auditSceneAnnotationPins(parsedScenes));

        String namespace = guideDir.getParent() != null ? guideDir.getParent().getFileName().toString() : "";
        Path chaptersDir = guideDir.resolve("chapters");
        Map<String, List<JsonObject>> bookChapterMeta = new LinkedHashMap<>();
        if (Files.isDirectory(chaptersDir)) {
            try (Stream<Path> stream = Files.list(chaptersDir)) {
                for (Path p : stream.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                    chapters++;
                    String chId = p.getFileName().toString().replaceFirst("\\.json$", "");
                    try {
                        JsonObject ch = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8))
                                .getAsJsonObject();
                        String bookKey = str(ch, "book", namespace + ":default");
                        JsonObject metaRec = new JsonObject();
                        metaRec.addProperty("id", chId);
                        metaRec.addProperty("title", str(ch, "title", ""));
                        metaRec.addProperty("section", str(ch, "section", ""));
                        bookChapterMeta.computeIfAbsent(bookKey, k -> new ArrayList<>()).add(metaRec);
                        String chTitleRaw = str(ch, "title", "");
                        JsonElement itemsEl = ch.has("nodes") ? ch.get("nodes") : ch.get("items");
                        if (itemsEl == null || !itemsEl.isJsonObject()) {
                            continue;
                        }
                        for (Map.Entry<String, JsonElement> itemEntry : itemsEl.getAsJsonObject().entrySet()) {
                            if (!itemEntry.getValue().isJsonObject()) {
                                continue;
                            }
                            entries++;
                            JsonObject item = itemEntry.getValue().getAsJsonObject();
                            String nodeId = itemEntry.getKey();
                            String key = chId + "/" + nodeId;
                            String titleRaw = str(item, "title", "");
                            String subRaw = str(item, "subtitle", "");
                            String descRaw = descriptionRaw(item);

                            for (String locale : MATRIX_LOCALES) {
                                Map<String, String> dict = "ja_jp".equals(locale) ? jaLang : enLang;
                                String trCh = !chTitleRaw.isEmpty() ? translate(chTitleRaw, dict)
                                        : firstPresent(dict, chId,
                                        "progression." + namespace + "." + chId + ".title",
                                        "chapter." + chId + ".title");
                                String trTitle = !titleRaw.isEmpty() ? translate(titleRaw, dict)
                                        : firstPresent(dict, nodeId,
                                        "progression." + namespace + "." + chId + "." + nodeId + ".title",
                                        "quest." + chId + "." + nodeId + ".title");
                                String trSub = !subRaw.isEmpty() ? translate(subRaw, dict)
                                        : firstPresent(dict, "",
                                        "progression." + namespace + "." + chId + "." + nodeId + ".subtitle",
                                        "quest." + chId + "." + nodeId + ".subtitle");
                                String trDesc = !descRaw.isEmpty() ? translateDescription(descRaw, dict)
                                        : firstPresent(dict, "",
                                        "progression." + namespace + "." + chId + "." + nodeId + ".desc",
                                        "progression." + namespace + "." + chId + "." + nodeId + ".description",
                                        "quest." + chId + "." + nodeId + ".desc",
                                        "quest." + chId + "." + nodeId + ".description");
                                findings.addAll(auditEntry(key, trCh, trTitle, trSub, trDesc, locale));
                            }
                        }
                    } catch (Exception ex) {
                        crashes++;
                        findings.add(new Finding(CheckKind.PARSE_ERROR, "FAIL", chId,
                                "all", "all", "chapter audit exception: " + ex.getMessage()));
                    }
                }
            }
        }

        findings.addAll(auditBookNavLayouts(bookChapterMeta, namespace, jaLang, enLang));
        findings.addAll(auditBuiltInThemes());
        return new AuditReport(sourceName, books, chapters, entries, scenes, crashes, List.copyOf(findings));
    }

    /** Audits {@link BookNavLayout} across every discovered book, locale, and viewport for overlap or screen overflow. */
    static List<Finding> auditBookNavLayouts(Map<String, List<JsonObject>> bookChapterMeta, String namespace,
                                             Map<String, String> jaLang, Map<String, String> enLang) {
        List<Finding> out = new ArrayList<>();
        for (Map.Entry<String, List<JsonObject>> entry : bookChapterMeta.entrySet()) {
            String bookKey = entry.getKey();
            List<JsonObject> rawChapters = entry.getValue();
            if (rawChapters.isEmpty()) {
                continue;
            }
            for (String locale : MATRIX_LOCALES) {
                Map<String, String> dict = "ja_jp".equals(locale) ? jaLang : enLang;
                List<BookNavLayout.ChapterItem> items = new ArrayList<>(rawChapters.size());
                for (JsonObject ch : rawChapters) {
                    String chId = str(ch, "id", "");
                    String titleRaw = str(ch, "title", "");
                    String secRaw = str(ch, "section", "");
                    String trTitle = !titleRaw.isEmpty() ? translate(titleRaw, dict)
                            : firstPresent(dict, chId,
                            "progression." + namespace + "." + chId + ".title",
                            "chapter." + chId + ".title");
                    String trSec = secRaw.isEmpty() ? null : translate(secRaw, dict);
                    if ("pseudo_140".equals(locale)) {
                        trTitle = expandPseudo140(trTitle);
                        trSec = trSec == null ? null : expandPseudo140(trSec);
                    }
                    items.add(new BookNavLayout.ChapterItem(chId, trTitle, trSec, false));
                }
                String indexLabel = "ja_jp".equals(locale) ? "目次" : "Index";
                for (Viewport vp : MATRIX_VIEWPORTS) {
                    BookAppearance.Metrics mt = BookAppearance.responsive(
                            vp.width(), vp.height(), BookAppearance.Metrics.DEFAULT, false);
                    int bookX = (vp.width() - mt.bookW()) / 2;
                    int bookY = (vp.height() - mt.bookH()) / 2;
                    int headerLeftX = bookX + mt.leftPage().x() + mt.padOuter();
                    int headerRightX = bookX + mt.rightPage().x() + mt.rightPage().w() - mt.padOuter();
                    int headerY = bookY + mt.leftPage().y() + mt.padTop() + 1;
                    BookNavLayout.HeaderPlan plan = BookNavLayout.layoutHeader(
                            "auto", items, 0, bookX, bookY, mt.bookW(), headerLeftX, headerRightX, headerY,
                            BookAppearance.sliceable(BookAppearance.Metrics.DEFAULT), true, true, true, true, true, indexLabel,
                            s -> HEADLESS_MEASURER.width(s, 1f));
                    if (BookNavLayout.hasOverlap(plan)) {
                        out.add(new Finding(CheckKind.NAV_OVERLAP_OR_OVERFLOW, "FAIL", bookKey, locale, vp.id(),
                                "BookNavLayout header elements or top tabs overlap"));
                    }
                    for (BookNavLayout.TopTab tab : plan.topTabs()) {
                        if (tab.y() < 0 || tab.x() < 0 || tab.x() + tab.w() > vp.width()) {
                            out.add(new Finding(CheckKind.NAV_OVERLAP_OR_OVERFLOW, "FAIL", bookKey, locale, vp.id(),
                                    "BookNavLayout top tab overflows viewport: " + tab));
                        }
                    }
                    int canvasY = headerY + 20;
                    int canvasH = Math.max(40, (bookY + mt.leftPage().y() + mt.leftPage().h() - mt.padBottom()) - canvasY);
                    BookNavLayout.DrawerPlan drawer = BookNavLayout.layoutDrawer(
                            items, headerLeftX, canvasY, Math.max(40, headerRightX - headerLeftX), canvasH, mt.bookW());
                    if (drawer.x() < 0 || drawer.x() + drawer.w() > headerRightX) {
                        out.add(new Finding(CheckKind.NAV_OVERLAP_OR_OVERFLOW, "FAIL", bookKey, locale, vp.id(),
                                "BookNavLayout drawer exceeds board inner bounds"));
                    }
                }
            }
        }
        return out;
    }

    /** Audits {@link com.kuronami.guide.scene.AnnotationPinLayout} across every scene and viewport for overlap/overflow. */
    static List<Finding> auditSceneAnnotationPins(List<Map.Entry<String, SceneSpec>> parsedScenes) {
        List<Finding> out = new ArrayList<>();
        for (Map.Entry<String, SceneSpec> entry : parsedScenes) {
            String sceneName = entry.getKey();
            SceneSpec spec = entry.getValue();
            List<SceneSpec.BoxAnnotation> boxes = new ArrayList<>();
            for (SceneSpec.Annotation ann : spec.annotations()) {
                if (ann instanceof SceneSpec.BoxAnnotation box && !box.hoverText().isEmpty()) {
                    boxes.add(box);
                }
            }
            if (boxes.isEmpty()) {
                continue;
            }
            int size = Math.max(1, spec.size());
            double cx = size / 2.0;
            double cy = Math.max(1.0, size / 2.0);
            double cz = size / 2.0;
            for (Viewport vp : MATRIX_VIEWPORTS) {
                BookAppearance.Metrics mt = BookAppearance.responsive(
                        vp.width(), vp.height(), BookAppearance.Metrics.DEFAULT, false);
                int frameW = Math.max(80, mt.leftPage().w() - mt.padOuter() - mt.padInner() + 8);
                int frameH = Math.max(80, mt.leftPage().h() - mt.padTop() - mt.padBottom() - 60);
                double scale = Math.min(frameW, frameH) * 0.72 / Math.max(1.5, size);
                com.kuronami.guide.scene.ScenePicker.View view = new com.kuronami.guide.scene.ScenePicker.View(
                        cx, cy, cz, spec.initialYaw(), spec.initialPitch(), scale, 0, 0, frameW, frameH);
                List<com.kuronami.guide.scene.AnnotationPinLayout.PinInput> inputs = new ArrayList<>(boxes.size());
                for (int i = 0; i < boxes.size(); i++) {
                    SceneSpec.BoxAnnotation box = boxes.get(i);
                    double mx = (box.from().x() + box.to().x()) * 0.5;
                    double topY = Math.max(box.from().y(), box.to().y()) + 0.15;
                    double mz = (box.from().z() + box.to().z()) * 0.5;
                    double[] proj = com.kuronami.guide.scene.ScenePicker.forwardProject(mx, topY, mz, view);
                    inputs.add(new com.kuronami.guide.scene.AnnotationPinLayout.PinInput(
                            i, proj[0], proj[1], 0xFF5EC4FF, box.useThemeColor()));
                }
                List<com.kuronami.guide.scene.AnnotationPinLayout.PlacedPin> placed =
                        com.kuronami.guide.scene.AnnotationPinLayout.resolveCollisions(inputs, 0, 0, frameW, frameH);
                if (com.kuronami.guide.scene.AnnotationPinLayout.hasOverlapOrOverflow(placed, 0, 0, frameW, frameH)) {
                    out.add(new Finding(CheckKind.ANNOTATION_PIN_OVERLAP_OR_OVERFLOW, "FAIL", sceneName,
                            "all", vp.id(), "AnnotationPinLayout pins overlap or overflow frame " + frameW + "x" + frameH));
                }
            }
        }
        return out;
    }

    private static Map<String, String> loadLang(Path guideDir, String locale) {
        Map<String, String> out = new LinkedHashMap<>();
        // 1. data/<ns>/kuronami_guide/lang/<locale>.json
        mergeLangFile(out, guideDir.resolve("lang").resolve(locale + ".json"));
        // 2. sibling assets/<ns>/lang/<locale>.json if present
        Path nsDir = guideDir.getParent();
        if (nsDir != null && nsDir.getParent() != null && nsDir.getParent().getParent() != null) {
            String ns = nsDir.getFileName().toString();
            Path assetsLang = nsDir.getParent().getParent().resolve("assets").resolve(ns)
                    .resolve("lang").resolve(locale + ".json");
            mergeLangFile(out, assetsLang);
        }
        return out;
    }

    private static void mergeLangFile(Map<String, String> out, Path file) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            JsonElement el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (el != null && el.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : el.getAsJsonObject().entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        out.put(e.getKey(), e.getValue().getAsString());
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String firstPresent(Map<String, String> dict, String fallback, String... keys) {
        for (String k : keys) {
            if (dict.containsKey(k)) {
                return dict.get(k);
            }
        }
        return fallback;
    }

    private static String translate(String raw, Map<String, String> dict) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return dict.getOrDefault(raw, raw);
    }

    private static String translateDescription(String raw, Map<String, String> dict) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        if (dict.containsKey(raw)) {
            return dict.get(raw);
        }
        String[] lines = raw.split("\n", -1);
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                sb.append('\n');
            }
            String trimmed = lines[i].strip();
            sb.append(dict.containsKey(trimmed) ? dict.get(trimmed) : lines[i]);
        }
        return sb.toString();
    }

    private static String descriptionRaw(JsonObject item) {
        JsonElement desc = item.get("description");
        if (desc == null) {
            return "";
        }
        if (desc.isJsonPrimitive()) {
            return desc.getAsString();
        }
        if (desc.isJsonArray()) {
            JsonArray arr = desc.getAsJsonArray();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.size(); i++) {
                if (i > 0) {
                    sb.append('\n');
                }
                if (arr.get(i).isJsonPrimitive()) {
                    sb.append(arr.get(i).getAsString());
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static String str(JsonObject o, String key, String fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    /** Formats a human-readable Markdown summary of one or more audit reports. */
    public static String formatMarkdownReport(List<AuditReport> reports) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Headless Layout Audit Report (`kg_layout_audit`)\n\n");
        sb.append("| Source | Books | Chapters | Entries | Scenes | Crashes | FAIL | WARN | INFO |\n");
        sb.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (AuditReport r : reports) {
            long fail = r.findings().stream().filter(f -> "FAIL".equals(f.severity())).count();
            long warn = r.findings().stream().filter(f -> "WARN".equals(f.severity())).count();
            long info = r.findings().stream().filter(f -> "INFO".equals(f.severity())).count();
            sb.append(String.format(Locale.ROOT, "| %s | %d | %d | %d | %d | %d | %d | %d | %d |\n",
                    r.sourceName(), r.booksScanned(), r.chaptersScanned(), r.entriesScanned(),
                    r.scenesScanned(), r.crashes(), fail, warn, info));
        }
        sb.append("\n## Breakdown by Check Kind\n\n");
        for (AuditReport r : reports) {
            sb.append("### ").append(r.sourceName()).append("\n");
            for (Map.Entry<CheckKind, Integer> e : r.countsByKind().entrySet()) {
                sb.append("- `").append(e.getKey()).append("`: ").append(e.getValue()).append("\n");
            }
            int shownWarn = 0;
            for (Finding f : r.findings()) {
                if ("FAIL".equals(f.severity())) {
                    sb.append("  - [").append(f.severity()).append("] `").append(f.entryKey())
                            .append("` (").append(f.locale()).append(" / ").append(f.viewport()).append("): ")
                            .append(f.detail()).append("\n");
                } else if ("WARN".equals(f.severity()) && shownWarn < 12) {
                    sb.append("  - [").append(f.severity()).append("] `").append(f.entryKey())
                            .append("` (").append(f.locale()).append(" / ").append(f.viewport()).append("): ")
                            .append(f.detail()).append("\n");
                    shownWarn++;
                }
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    /** Standalone CLI entry point: {@code java ... com.kuronami.guide.client.GuideLayoutAudit [--out report.md] <dir>...}. */
    public static void main(String[] args) throws Exception {
        Path outFile = null;
        List<Path> dirs = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if ("--out".equals(args[i]) && i + 1 < args.length) {
                outFile = Path.of(args[++i]);
            } else {
                dirs.add(Path.of(args[i]));
            }
        }
        List<AuditReport> reports = new ArrayList<>();
        if (dirs.isEmpty()) {
            List<Finding> themeFindings = auditBuiltInThemes();
            reports.add(new AuditReport("builtin-themes", 0, 0, 0, 0, 0, themeFindings));
        } else {
            for (Path d : dirs) {
                String label = d.getParent() != null ? d.getParent().getFileName().toString() : d.getFileName().toString();
                reports.add(auditDirectory(d, label));
            }
        }
        String md = formatMarkdownReport(reports);
        if (outFile != null) {
            if (outFile.getParent() != null) {
                Files.createDirectories(outFile.getParent());
            }
            Files.writeString(outFile, md, StandardCharsets.UTF_8);
        }
        System.out.println(md);
    }
}
