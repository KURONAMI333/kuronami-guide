package com.kuronami.guide.server;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.bridge.GuidePackMerge;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.GuideDataValidator;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.Constants;
import com.kuronami.guide.network.SyncPayload;
import com.kuronami.guide.platform.Services;
import com.kuronami.guide.progress.RestrictionRules;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

/**
 * Server-side holder of the v1 bundle written from {@code data/<ns>/kuronami_guide/} (DATA_SPEC.md).
 * Rebuilt on every data pack reload, then sent to players as one compressed JSON bundle.
 * <p>
 * The bundle keeps the files as JSON instead of decoding them into records here: the client is the only reader in
 * this version, and keeping unknown keys intact lets new fields reach the screen without a server-side change.
 */
public final class ProgressData {

    private static final String GUIDE_ROOT = "kuronami_guide";
    private static final Gson GSON = new Gson();

    /** Bundle without translations, plus translations per locale; a player gets their locale and en_us only. */
    private static JsonObject base = new JsonObject();
    private static Map<String, JsonObject> langs = new TreeMap<>();
    /** The pack's own text, before the writable overlay; {@link #langs} is this plus the overlay each rebuild. */
    private static Map<String, JsonObject> packLangs = new TreeMap<>();
    private static final Map<String, byte[]> COMPRESSED = new java.util.concurrent.ConcurrentHashMap<>();
    private static int generation;
    private static int chapterCount;
    /** The v2 records and rules of the last reload (STAGE1C2_DESIGN §7-1). They live here so the same reload that
     *  installs the v1 bundle also installs the state layer, avoiding an order mismatch between the two. */
    private static GuideData guide = new GuideData(Map.of(), Map.of(), Map.of(), Map.of());
    private static GuideRules guideRules = new GuideRules(guide, Set.of(),
            new ServerGameConditions(GuideProgressStore::current));
    /** The v2 data of the last pack load, before the writable overlay and validation prune it. */
    private static GuideData packGuide = guide;
    private static Set<String> packMods = Set.of();
    /** Markdown page bodies of the last reload, keyed {@code <namespace>:<chapter/id>}; kept for {@code /kguide export}. */
    private static Map<String, String> mdPages = Map.of();

    public static GuideData guide() {
        return guide;
    }

    public static GuideRules guideRules() {
        return guideRules;
    }
    /** Pack-wide settings from {@code progression/settings.json}; empty when the pack has none. */
    public static JsonObject settings() {
        return base.has("settings") && base.get("settings").isJsonObject()
                ? base.getAsJsonObject("settings") : new JsonObject();
    }

    /** Emergency item definitions, normalised to the reward shape the item payout reads. */
    public static List<JsonObject> emergencyItems() {
        JsonObject settings = settings();
        JsonObject emergency = settings.has("emergency") && settings.get("emergency").isJsonObject()
                ? settings.getAsJsonObject("emergency") : settings;
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : arr(emergency, "items")) {
            if (e.isJsonPrimitive()) {
                JsonObject rw = new JsonObject();
                rw.addProperty("item", e.getAsString());
                out.add(rw);
            } else if (e.isJsonObject()) {
                JsonObject rw = e.getAsJsonObject().deepCopy();
                if (!rw.has("item") && rw.has("id")) {
                    rw.add("item", rw.get("id"));
                }
                if (rw.has("item")) {
                    out.add(rw);
                }
            }
        }
        return out;
    }

    public static long emergencyCooldownMs() {
        JsonObject settings = settings();
        JsonObject emergency = settings.has("emergency") && settings.get("emergency").isJsonObject()
                ? settings.getAsJsonObject("emergency") : settings;
        return com.kuronami.guide.progress.PackNumbers.cooldownMs(emergency, "cooldown_seconds", 3600);
    }

    private static JsonArray arr(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    /** What the last rebuild found wrong (DATA_MODEL.md "Validation"), for the log, {@code /kguide validate} and the join hint. */
    private static List<ProgressValidator.Problem> problems = List.of();
    /**
     * Existence findings from the post-start pass (unknown tags, biomes, structures, dimensions, advancements and
     * recipes): they need the levels and bound tags, so they are found after the data is already published. They are
     * always WARNINGs and never remove a node.
     */
    private static List<ProgressValidator.Problem> achievableProblems = List.of();
    private static boolean achievablePending;
    /** Where the last report was written, for the command's "full report" line. */
    private static Path lastReport;
    private static int errorCount;
    private static int warningCount;
    /**
     * The pack side, kept between rebuilds: chapters after patches, reward tables, groups, raw text for validator
     * lines, and the chapters whose file would not parse. The overlay is applied on top of a copy of this, so an edit
     * costs one merge and one validation instead of a data pack reload (2026-10-20).
     */
    private static JsonObject packBundle = new JsonObject();
    private static Map<String, ProgressValidator.Source> packSources = new LinkedHashMap<>();
    private static Set<String> packUnreadable = new LinkedHashSet<>();
    private static List<ProgressValidator.Problem> packProblems = List.of();
    /** Node keys ({@code chapter/node}) the validator dropped in the last rebuild, for the export report. */
    private static Set<String> droppedNodes = Set.of();
    /** The open world's root; null before a server has told us which world it is. */
    private static Path overlayRoot;
    /** Reward indices that moved in the last edit, for the store to move saved claims once (2026-10-22). */
    private static Map<String, Map<Integer, Integer>> rewardRemap = Map.of();
    /**
     * The registry the data is checked against. It is a field so that a unit test can use
     * {@link ProgressValidator.Registry#NONE}: the game-side one asks the platform for loaded mods, and a test has
     * none.
     */
    static ProgressValidator.Registry registry = GameRegistry.INSTANCE;

    private ProgressData() {
    }

    /**
     * Reads data/{@code <ns>/kuronami_guide/} with the v2 reader and validator, writes the v1 bundle with
     * {@link GuideBundleMapper}, then follows the existing rebuild path. The old {@code progression/} tree is no
     * longer read: there is no KQT 1.x compatibility (owner's decision, STAGE1C 1c-1).
     */
    public static void reload(ResourceManager rm) {
        Map<String, Map<String, String>> byNamespace = new LinkedHashMap<>();
        List<ProgressValidator.Problem> readProblems = new ArrayList<>();
        // chapters whose file would not parse: a reference into one cannot be called missing (DATA_MODEL.md "検査")
        Set<String> unreadable = new LinkedHashSet<>();
        for (Map.Entry<ResourceLocation, Resource> e : rm.listResources(GUIDE_ROOT,
                id -> id.getPath().startsWith(GUIDE_ROOT + "/") && id.getPath().endsWith(".json")).entrySet()) {
            String path = e.getKey().getPath();
            String relative = path.substring(GUIDE_ROOT.length() + 1);
            String file = "data/" + path;
            String text = readText(e.getValue());
            if (text == null) {
                continue;
            }
            try {
                JsonParser.parseString(text);
            } catch (RuntimeException ex) {
                readProblems.add(ProgressValidator.parseError(file, text, ex));
                unreadable.add(e.getKey().getNamespace() + ":" + nameOf(relative));
                Constants.LOG.error("Could not read guide file {}: {}", e.getKey(), ex.getMessage());
                continue;
            }
            byNamespace.computeIfAbsent(e.getKey().getNamespace(), k -> new LinkedHashMap<>()).put(relative, text);
        }

        Set<String> pages = new LinkedHashSet<>();
        Map<String, Map<String, String>> mdByNamespace = new LinkedHashMap<>();
        String pagesRoot = GUIDE_ROOT + "/pages/";
        for (Map.Entry<ResourceLocation, Resource> e : rm.listResources(GUIDE_ROOT + "/pages",
                p -> p.getPath().startsWith(pagesRoot) && p.getPath().endsWith(".md")).entrySet()) {
            String relative = e.getKey().getPath()
                    .substring(pagesRoot.length(), e.getKey().getPath().length() - 3);
            pages.add(relative);
            pages.add(relative.substring(relative.lastIndexOf('/') + 1));
            String text = readText(e.getValue());
            if (text != null) {
                mdByNamespace.computeIfAbsent(e.getKey().getNamespace(), k -> new LinkedHashMap<>())
                        .put(relative, text);
            }
        }

        List<GuideData> parts = new ArrayList<>();
        Set<String> namespaces = new LinkedHashSet<>(byNamespace.keySet());
        namespaces.addAll(mdByNamespace.keySet());
        for (String namespace : namespaces) {
            Map<String, String> books = new LinkedHashMap<>();
            Map<String, String> chapters = new LinkedHashMap<>();
            for (Map.Entry<String, String> f : byNamespace.getOrDefault(namespace, Map.of()).entrySet()) {
                if (f.getKey().startsWith("books/")) {
                    books.put(f.getKey(), f.getValue());
                } else if (f.getKey().startsWith("chapters/")) {
                    chapters.put(f.getKey(), f.getValue());
                }
            }
            try {
                GuideDataReader.ReadResult read = GuideDataReader.readWithPages(namespace, books, chapters,
                        mdByNamespace.getOrDefault(namespace, Map.of()));
                parts.add(read.data());
                for (GuideDataValidator.Problem p : read.problems()) {
                    readProblems.add(new ProgressValidator.Problem(severityOf(p.severity()), p.file(),
                            p.path(), p.message(), 0));
                }
            } catch (RuntimeException ex) {
                readProblems.add(new ProgressValidator.Problem(ProgressValidator.Severity.ERROR, GUIDE_ROOT,
                        namespace, "guide data could not be read: " + ex, 0));
                Constants.LOG.error("Could not read guide data for {}", namespace, ex);
            }
        }
        GuideData guide = merge(parts);
        Map<String, String> pageTexts = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> ns : mdByNamespace.entrySet()) {
            for (Map.Entry<String, String> page : ns.getValue().entrySet()) {
                pageTexts.put(ns.getKey() + ":" + page.getKey(), page.getValue());
            }
        }
        mdPages = Map.copyOf(pageTexts);
        GuideDataValidator.Result checked;
        try {
            checked = GuideDataValidator.validate(guide, pages, pageTexts);
        } catch (RuntimeException ex) {
            checked = new GuideDataValidator.Result();
            checked.problems.add(new GuideDataValidator.Problem(GuideDataValidator.Severity.ERROR, GUIDE_ROOT, "",
                    "guide data could not be checked: " + ex));
        }
        for (GuideDataValidator.Problem p : checked.problems) {
            readProblems.add(new ProgressValidator.Problem(severityOf(p.severity()), p.file(), p.path(), p.message(), 0));
        }

        JsonObject tables = new JsonObject();
        JsonObject patches = new JsonObject();
        Map<String, JsonObject> byLocale = new TreeMap<>();
        for (Map.Entry<String, Map<String, String>> e : byNamespace.entrySet()) {
            for (Map.Entry<String, String> f : e.getValue().entrySet()) {
                String relative = f.getKey();
                String name = nameOf(relative);
                String id = e.getKey() + ":" + name;
                try {
                    JsonElement el = JsonParser.parseString(f.getValue());
                    if (relative.startsWith("reward_tables/") && el.isJsonObject()) {
                        tables.add(id, el);
                    } else if (relative.startsWith("patches/") && el.isJsonObject()) {
                        patches.add(id, el);
                    } else if (relative.startsWith("lang/") && el.isJsonObject()) {
                        JsonObject target = byLocale.computeIfAbsent(name, k -> new JsonObject());
                        el.getAsJsonObject().entrySet().forEach(kv -> target.add(kv.getKey(), kv.getValue()));
                    }
                } catch (RuntimeException ex) {
                    readProblems.add(ProgressValidator.parseError(
                            "data/" + GUIDE_ROOT + "/" + relative, f.getValue(), ex));
                }
            }
        }

        // The pack's own chapter groups and book-wide settings live as their own files. The mapper only knows books,
        // so this is the only place the pack's group ids and order reach the bundle (2026-12-06 ATM10 import).
        JsonArray packGroups = new JsonArray();
        JsonObject packSettings = new JsonObject();
        for (Map.Entry<String, Map<String, String>> e : byNamespace.entrySet()) {
            for (Map.Entry<String, String> f : e.getValue().entrySet()) {
                if (!"groups.json".equals(f.getKey()) && !"settings.json".equals(f.getKey())) {
                    continue;
                }
                try {
                    JsonElement el = JsonParser.parseString(f.getValue());
                    if ("groups.json".equals(f.getKey())) {
                        JsonArray fromFile = el.isJsonArray() ? el.getAsJsonArray()
                                : el.isJsonObject() && el.getAsJsonObject().has("groups")
                                && el.getAsJsonObject().get("groups").isJsonArray()
                                ? el.getAsJsonObject().getAsJsonArray("groups") : null;
                        if (fromFile != null) {
                            fromFile.forEach(packGroups::add);
                        }
                    } else if (el.isJsonObject()) {
                        for (Map.Entry<String, JsonElement> kv : el.getAsJsonObject().entrySet()) {
                            packSettings.add(kv.getKey(), kv.getValue());
                        }
                    }
                } catch (RuntimeException ex) {
                    // the first walk already reported the parse error; a second report would name the same file twice
                }
            }
        }

        GuideBundleMapper.Result mapped;
        try {
            mapped = GuideBundleMapper.map(guide, tables);
        } catch (RuntimeException ex) {
            Constants.LOG.error("Could not write the v2 guide data to the v1 bundle", ex);
            readProblems.clear();
            readProblems.add(new ProgressValidator.Problem(ProgressValidator.Severity.ERROR, GUIDE_ROOT, "",
                    "guide data could not be written to the v1 bundle: " + ex, 0));
            installPack(packBundle, packSources, packUnreadable, List.copyOf(readProblems), packLangs);
            return;
        }
        for (GuideDataValidator.Problem p : mapped.problems()) {
            readProblems.add(new ProgressValidator.Problem(ProgressValidator.Severity.WARNING,
                    p.file(), p.path(), p.message(), 0));
        }
        JsonObject bundle = mapped.bundle();
        bundle.add("groups", GuidePackMerge.mergeGroups(packGroups,
                bundle.has("groups") && bundle.get("groups").isJsonArray()
                        ? bundle.getAsJsonArray("groups") : new JsonArray()));
        bundle.add("settings", GuidePackMerge.mergeSettings(packSettings,
                bundle.has("settings") && bundle.get("settings").isJsonObject()
                        ? bundle.getAsJsonObject("settings") : new JsonObject()));
        // Scene files cannot be listed from the client's own resources: the guide data reaches clients as one bundle,
        // so the scenes travel with it (ClientModel#sceneJson).
        JsonObject scenes = scenesOf(byNamespace);
        if (!scenes.entrySet().isEmpty()) {
            bundle.add("scenes", scenes);
        }
        applyPatches(bundle.getAsJsonObject("chapters"), patches);
        Set<String> mods = new LinkedHashSet<>();
        for (var chapter : guide.chapters().values()) {
            collectMods(chapter.raw(), mods);
        }
        for (var item : guide.items().values()) {
            collectMods(item.raw(), mods);
        }
        installGuide(guide, mods);
        installPack(bundle, Map.of(), unreadable, List.copyOf(readProblems), byLocale);
        // The v2 records and rules were staged above and published by that rebuild together with the bundle.
    }

    private static void collectMods(JsonElement el, Set<String> mods) {
        if (el == null) {
            return;
        }
        if (el.isJsonArray()) {
            for (JsonElement one : el.getAsJsonArray()) {
                collectMods(one, mods);
            }
            return;
        }
        if (!el.isJsonObject()) {
            return;
        }
        JsonObject o = el.getAsJsonObject();
        JsonElement type = o.get("type");
        if (type != null && type.isJsonPrimitive() && "mod_loaded".equals(type.getAsString())) {
            JsonElement mod = o.get("mod");
            if (mod != null && mod.isJsonPrimitive() && Services.PLATFORM.isModLoaded(mod.getAsString())) {
                mods.add(mod.getAsString());
            }
        }
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            if (e.getValue().isJsonObject() || e.getValue().isJsonArray()) {
                collectMods(e.getValue(), mods);
            }
        }
    }

    /** The v1 bundle shape, kept as a helper for tests that install a pack without a resource manager. */
    static JsonObject packOf(JsonObject chapters, JsonObject tables, JsonArray groups, JsonObject settings,
                             JsonArray restrictions) {
        JsonObject pack = new JsonObject();
        pack.add("chapters", chapters);
        pack.add("reward_tables", tables);
        pack.add("groups", groups);
        pack.add("settings", settings);
        pack.add("restrictions", restrictions);
        return pack;
    }

    /**
     * Combines the per-namespace reads. A book id carried by two parts merges instead of replacing, and a book whose
     * {@code extend} names a book of another part folds into that target (its chapters follow), so an extending book
     * never stands on its own. A missing extend target only warns and keeps the book as written.
     */
    static GuideData merge(List<GuideData> parts) {
        return BookMerge.merge(parts);
    }

    private static ProgressValidator.Severity severityOf(GuideDataValidator.Severity severity) {
        return severity == GuideDataValidator.Severity.ERROR
                ? ProgressValidator.Severity.ERROR : ProgressValidator.Severity.WARNING;
    }

    private static String nameOf(String relative) {
        String s = relative;
        int slash = s.lastIndexOf('/');
        if (slash >= 0) {
            s = s.substring(slash + 1);
        }
        return s.endsWith(".json") ? s.substring(0, s.length() - 5) : s;
    }

    /** Stages the v2 records of a pack load for the next rebuild; nothing is published until the bundle builds. */
    static void installGuide(GuideData data, Set<String> mods) {
        packGuide = data;
        packMods = Set.copyOf(mods);
    }

    /** The bundle, its model and the v2 records must always describe the same set of items in one generation. */
    private static GuideData fitGuide(JsonObject builtChapters, Set<String> dropped) {
        Map<String, com.kuronami.guide.data.Book> books = new LinkedHashMap<>(packGuide.books());
        Map<String, com.kuronami.guide.data.Chapter> chapters = new LinkedHashMap<>();
        Map<String, com.kuronami.guide.data.Item> items = new LinkedHashMap<>();
        Map<String, GuideData.Source> sources = new LinkedHashMap<>(packGuide.sources());
        for (Map.Entry<String, com.kuronami.guide.data.Chapter> e : packGuide.chapters().entrySet()) {
            if (builtChapters.has(e.getKey())) {
                chapters.put(e.getKey(), e.getValue());
            }
        }
        for (Map.Entry<String, com.kuronami.guide.data.Item> e : packGuide.items().entrySet()) {
            if (!dropped.contains(e.getKey()) && chapters.containsKey(e.getValue().chapterId())) {
                items.put(e.getKey(), e.getValue());
            }
        }
        return new GuideData(Map.copyOf(books), Map.copyOf(chapters), Map.copyOf(items), Map.copyOf(sources));
    }

    /** Keeps a pack as if {@link #reload} had read it, then rebuilds. A test needs this: it has no resource manager. */
    static void installPack(JsonObject pack, Map<String, ProgressValidator.Source> sources, Set<String> unreadable,
                            List<ProgressValidator.Problem> problems, Map<String, JsonObject> locales) {
        packBundle = pack;
        packSources = sources;
        packUnreadable = unreadable;
        packProblems = problems;
        packLangs = locales;
        langs = locales;
        rebuild(true);
    }

    /**
     * Rebuilds the bundle from the packs and the writable overlay, validates it, and publishes a new generation.
     * <p>
     * This is the only path an edit takes to the clients. It reads no resource manager: the pack side is kept from the
     * last reload, so a save costs one read of the overlay chapters and one validation, not a Minecraft reload.
     *
     * @param deepCheck whether to schedule the post-start achievability pass. Only a pack load (startup or
     *                  {@code /reload}) asks for it; an editor save must not turn every save into a full check and a
     *                  report write (2026-10-22 review, L2)
     * @return whether a new bundle was published (validation can reject it and leave the loaded one in place)
     */
    private static boolean rebuild(boolean deepCheck) {
        JsonObject bundle = packBundle.deepCopy();
        if (!bundle.has("chapters") || !bundle.get("chapters").isJsonObject()) {
            bundle.add("chapters", new JsonObject());
        }
        if (!bundle.has("reward_tables") || !bundle.get("reward_tables").isJsonObject()) {
            bundle.add("reward_tables", new JsonObject());
        }
        if (!bundle.has("groups") || !bundle.get("groups").isJsonArray()) {
            bundle.add("groups", new JsonArray());
        }
        JsonObject chapters = bundle.getAsJsonObject("chapters");
        JsonObject revisions = new JsonObject();
        bundle.add("revisions", revisions);
        JsonObject deleted = emptyDeleted();
        bundle.add("deleted", deleted);
        Map<String, ProgressValidator.Source> sources = new LinkedHashMap<>(packSources);
        Set<String> unreadable = new LinkedHashSet<>(packUnreadable);
        List<ProgressValidator.Problem> found = new ArrayList<>(packProblems);

        Map<String, JsonObject> mergedLangs = new TreeMap<>(packLangs);
        if (overlayRoot != null) {
            try {
                ProgressionOverlay.Overlay overlay = ProgressionOverlay.read(overlayRoot.resolve(ProgressionOverlay.DIR));
                found.addAll(overlay.problems);
                overlay.applyTo(chapters, sources);
                JsonObject tables = bundle.getAsJsonObject("reward_tables");
                overlay.applyTablesTo(tables, sources);
                overlay.applyRestrictionsTo(bundle);
                overlay.applySettingsTo(bundle);
                overlay.applyLangsTo(mergedLangs);
                // editors learn each chapter's current revision from the bundle, without spending a request
                revisions = overlay.revisionsJson();
                bundle.add("revisions", revisions);
                bundle.add("table_revisions", overlay.tableRevisionsJson());
                bundle.add("lang_revisions", overlay.langRevisionsJson());
                bundle.add("deleted", overlay.deletedJson());
            } catch (RuntimeException ex) {
                Constants.LOG.error("Could not read the progression overlay", ex);
                found.add(new ProgressValidator.Problem(ProgressValidator.Severity.ERROR, ProgressionOverlay.DIR, "",
                        "the progression overlay could not be read: " + ex, 0));
            }
        }

        // the merged langs are published together with the bundle below, never before it: a rebuild that fails
        // here must keep the old langs next to the old base (2026-12-09 review)

        // the sync key belongs to the copy sent to clients: nothing the server decides from may carry it
        com.kuronami.guide.progress.UnmappedTypes.strip(bundle);

        // check the data before it becomes a model: a broken node is dropped, the rest of the pack keeps working
        ProgressValidator.Result result;
        try {
            result = ProgressValidator.validate(bundle, sources, registry, unreadable);
        } catch (RuntimeException ex) {
            // the check must never take a rebuild down with it: keep the data as it is and report that it happened
            Constants.LOG.error("Could not check the progression data", ex);
            result = new ProgressValidator.Result();
            result.problems.add(new ProgressValidator.Problem(ProgressValidator.Severity.ERROR, "", "",
                    "the progression data could not be checked: " + ex, 0));
        }
        found.addAll(result.problems);
        droppedNodes = Set.copyOf(result.droppedNodes);
        prune(chapters, result.droppedNodes);

        // The model build is the last reader of the bundle, and the pruning above is what makes it safe. If something
        // still gets through, keep the data that is already loaded: publishing a bundle the server cannot model would
        // leave the client holding progression the server does not have.
        com.kuronami.guide.data.ProgressModel built;
        try {
            built = com.kuronami.guide.data.ProgressModel.of(bundle);
        } catch (RuntimeException ex) {
            Constants.LOG.error("Could not build the progression model", ex);
            found.add(new ProgressValidator.Problem(ProgressValidator.Severity.ERROR, "", "",
                    "the progression data could not be read as a model: " + ex, 0));
            built = null;
        }

        problems = List.copyOf(found);
        errorCount = 0;
        warningCount = 0;
        for (ProgressValidator.Problem p : problems) {
            if (p.severity() == ProgressValidator.Severity.ERROR) {
                errorCount++;
            } else {
                warningCount++;
            }
        }
        if (!problems.isEmpty()) {
            Constants.LOG.warn("{} errors, {} warnings in progression data", errorCount, warningCount);
            for (ProgressValidator.Problem p : problems) {
                Constants.LOG.warn("{}", p.format());
            }
        }
        // the deeper pass needs the levels and bound tags; it runs on the next tick, after this reload has finished
        if (deepCheck) {
            achievableProblems = List.of();
            achievablePending = true;
        }
        if (built == null) {
            return false;
        }

        GuideData nextGuide = fitGuide(chapters, result.droppedNodes);
        GuideRules nextRules = new GuideRules(nextGuide, packMods,
                new ServerGameConditions(GuideProgressStore::current));
        base = bundle;
        langs = mergedLangs;
        COMPRESSED.clear();
        builtRegistryVersion = com.kuronami.guide.api.GuideApi.registryVersion();
        guide = nextGuide;
        guideRules = nextRules;
        model = built;
        com.kuronami.guide.progress.ProgressRules.applyPersonalNodes(built);
        restrictions = RestrictionRules.of(bundle);
        Restrictions.reload(restrictions);
        generation++;
        chapterCount = chapters.size();
        Constants.LOG.info("Loaded {} progression chapters ({} KB for en_us, {} locales)", chapterCount,
                bundleFor("en_us", false).length / 1024, langs.size());
        return true;
    }

    /** Called once the server knows which world is open; the overlay lives inside it. */
    public static void setOverlayRoot(Path root) {
        overlayRoot = root;
        rebuild(true);
    }

    /**
     * The server stopped: the next world must not keep reading this one's overlay, or compare its chapters with this
     * one's when it computes a reward move (2026-10-22 review).
     */
    public static void clearOverlayRoot() {
        overlayRoot = null;
        base = new JsonObject();
        rewardRemap = Map.of();
        achievableProblems = List.of();
        achievablePending = false;
        lastReport = null;
        GameRegistry.INSTANCE.detach();
    }

    /** The reward moves of the last rebuild, cleared once the store has applied them. */
    public static Map<String, Map<Integer, Integer>> takeRewardRemap() {
        Map<String, Map<Integer, Integer>> out = rewardRemap;
        rewardRemap = Map.of();
        return out;
    }

    /**
     * Rebuilds after an edit (the editor asks for this at most once per server tick).
     * <p>
     * Only this rebuild may move a saved reward index (2026-10-22 review). A pack reload or a world change also
     * rebuilds, but it is not an edit: charging its difference to the saved claims would shift them onto a different
     * reward, and a reward the overlay deleted would become claimable again.
     */
    public static void rebuildOverlay() {
        JsonObject oldChapters = chaptersOf(base);
        if (!rebuild(false)) {
            return;
        }
        rewardRemap = com.kuronami.guide.progress.RewardIndexRemap.between(oldChapters, chaptersOf(base));
    }

    private static JsonObject chaptersOf(JsonObject bundle) {
        return bundle.has("chapters") && bundle.get("chapters").isJsonObject()
                ? bundle.getAsJsonObject("chapters") : new JsonObject();
    }

    /** The bundle's restore list: no deleted chapters, no deleted nodes. */
    private static JsonObject emptyDeleted() {
        JsonObject deleted = new JsonObject();
        deleted.add("chapters", new JsonArray());
        deleted.add("nodes", new JsonObject());
        return deleted;
    }

    /** The pack chapters after patches, without the overlay: what an edit is applied against. */
    public static JsonObject packChapters() {
        return packBundle.has("chapters") && packBundle.get("chapters").isJsonObject()
                ? packBundle.getAsJsonObject("chapters").deepCopy() : new JsonObject();
    }

    /** The pack reward tables; the writable table overlay is applied on top in {@link #rebuild(boolean)}. */
    public static JsonObject packTables() {
        return packBundle.has("reward_tables") && packBundle.get("reward_tables").isJsonObject()
                ? packBundle.getAsJsonObject("reward_tables").deepCopy() : new JsonObject();
    }

    public static Map<String, ProgressValidator.Source> packSources() {
        return new LinkedHashMap<>(packSources);
    }

    public static Set<String> packUnreadable() {
        return new LinkedHashSet<>(packUnreadable);
    }

    /** The validated book the clients see, for {@code /kguide export}. */
    public static JsonObject mergedBundle() {
        return base.deepCopy();
    }

    /** The namespace's translations as the readers hold them, for {@code /kguide export}. */
    public static Map<String, JsonObject> langs() {
        Map<String, JsonObject> out = new TreeMap<>();
        langs.forEach((locale, entries) -> out.put(locale, entries.deepCopy()));
        return out;
    }

    /** Node keys ({@code chapter/node}) the validator dropped in the last rebuild. */
    public static Set<String> droppedNodes() {
        return droppedNodes;
    }

    /** Markdown page bodies of the last reload ({@code <namespace>:<chapter/id>} to body), for {@code /kguide export}. */
    public static Map<String, String> pages() {
        return mdPages;
    }

    /** Removes the nodes the validator marked as ERROR, so one bad node cannot take the whole pack down. */
    private static void prune(JsonObject chapters, Set<String> dropped) {
        if (dropped.isEmpty()) {
            return;
        }
        for (Map.Entry<String, JsonElement> c : chapters.entrySet()) {
            if (!c.getValue().isJsonObject()) {
                continue;
            }
            JsonElement nodesElement = c.getValue().getAsJsonObject().get("nodes");
            // a "nodes" that is not an object holds nothing to remove: the readers read it with obj(...), which hands
            // back an empty object, and the validator reports it
            if (nodesElement == null || !nodesElement.isJsonObject()) {
                continue;
            }
            JsonObject nodes = nodesElement.getAsJsonObject();
            List<String> remove = new ArrayList<>();
            for (String id : nodes.keySet()) {
                if (dropped.contains(c.getKey() + "/" + id)) {
                    remove.add(id);
                }
            }
            remove.forEach(nodes::remove);
        }
    }

    /** Problems the last reload found (DATA_MODEL.md "Validation"), newest first is not needed: the order is the walk order. */
    public static List<ProgressValidator.Problem> problems() {
        if (achievableProblems.isEmpty()) {
            return problems;
        }
        List<ProgressValidator.Problem> all = new ArrayList<>(problems);
        all.addAll(achievableProblems);
        return List.copyOf(all);
    }

    public static int errorCount() {
        return errorCount;
    }

    public static int warningCount() {
        return warningCount + achievableProblems.size();
    }

    /** Where the last validation report was written, or null when there was none (no world, no problems, config off). */
    public static Path lastReport() {
        return lastReport;
    }

    /** Runs the post-start validation on the tick after a reload, once the levels and tags are ready. */
    public static void runPendingAchievability(MinecraftServer server) {
        if (achievablePending) {
            refreshAchievability(server);
        }
    }

    /**
     * The post-start validation: asks the dynamic registries, the advancement and recipe managers, and the bound tags.
     * It runs after the data was published, so it never drops a node; findings it did not already have become
     * WARNINGs, and the grouped report goes to the log and (when enabled) the world folder.
     */
    public static void refreshAchievability(MinecraftServer server) {
        achievablePending = false;
        achievableProblems = List.of();
        lastReport = null;
        if (registry != GameRegistry.INSTANCE) {
            // a test has replaced the registry; there is no game to ask
            return;
        }
        GameRegistry.INSTANCE.attach(server);
        ProgressValidator.Result result;
        try {
            result = ProgressValidator.validate(base, packSources, registry, packUnreadable);
        } catch (RuntimeException ex) {
            Constants.LOG.error("Could not check the progression data against the loaded world", ex);
            return;
        } finally {
            GameRegistry.INSTANCE.detach();
        }
        Set<String> known = new java.util.HashSet<>();
        for (ProgressValidator.Problem p : problems) {
            known.add(problemKey(p));
        }
        List<ProgressValidator.Problem> added = new ArrayList<>();
        for (ProgressValidator.Problem p : result.problems) {
            // only WARNINGs: this pass must never change what the model contains
            if (p.severity() == ProgressValidator.Severity.WARNING && known.add(problemKey(p))) {
                added.add(p);
            }
        }
        achievableProblems = List.copyOf(added);
        if (!added.isEmpty()) {
            logAchievability(added);
        }
        writeReport();
    }

    private static String problemKey(ProgressValidator.Problem p) {
        return p.path() + "\u0000" + p.message();
    }

    /** A grouped line for each chapter instead of the whole list, which the report file carries. */
    private static void logAchievability(List<ProgressValidator.Problem> added) {
        Constants.LOG.warn("{} quests cannot be completed in this pack (run /kguide validate for the list)",
                added.size());
        for (Map.Entry<String, List<ProgressValidator.Problem>> e : groups(added).entrySet()) {
            List<ProgressValidator.Problem> ps = e.getValue();
            Constants.LOG.warn("{}: {} problem(s)", e.getKey(), ps.size());
            for (int i = 0; i < Math.min(REPORT_LINES_PER_GROUP, ps.size()); i++) {
                Constants.LOG.warn("  {}", ps.get(i).format());
            }
            if (ps.size() > REPORT_LINES_PER_GROUP) {
                Constants.LOG.warn("  ...and {} more", ps.size() - REPORT_LINES_PER_GROUP);
            }
        }
    }

    private static final int REPORT_LINES_PER_GROUP = 5;

    /** Problems grouped by chapter, in the order the command prints them (groups with errors first). */
    public static Map<String, List<ProgressValidator.Problem>> groups(List<ProgressValidator.Problem> all) {
        Map<String, List<ProgressValidator.Problem>> out = new LinkedHashMap<>();
        for (ProgressValidator.Problem p : all) {
            out.computeIfAbsent(ProgressValidator.chapterOfPath(p.path()), k -> new ArrayList<>()).add(p);
        }
        out.values().forEach(ps -> ps.sort(Comparator
                .comparing(ProgressValidator.Problem::severity)
                .thenComparing(ProgressValidator.Problem::file)
                .thenComparing(ProgressValidator.Problem::path)));
        List<String> keys = new ArrayList<>(out.keySet());
        keys.sort(Comparator
                .comparing((String k) -> out.get(k).get(0).severity() == ProgressValidator.Severity.ERROR ? 0 : 1)
                .thenComparing(k -> k));
        Map<String, List<ProgressValidator.Problem>> sorted = new LinkedHashMap<>();
        keys.forEach(k -> sorted.put(k, out.get(k)));
        return sorted;
    }

    /** Writes the grouped report into the world folder; a server owner reads what the chat shortened. */
    private static void writeReport() {
        if (overlayRoot == null || !com.kuronami.guide.config.ServerConfig.validationReport()) {
            return;
        }
        List<ProgressValidator.Problem> all = problems();
        if (all.isEmpty()) {
            return;
        }
        StringBuilder b = new StringBuilder();
        b.append("Kuronami's Guide validation\n");
        b.append(errorCount()).append(" errors, ").append(warningCount()).append(" warnings\n\n");
        for (Map.Entry<String, List<ProgressValidator.Problem>> e : groups(all).entrySet()) {
            List<ProgressValidator.Problem> ps = e.getValue();
            long errors = ps.stream().filter(p -> p.severity() == ProgressValidator.Severity.ERROR).count();
            b.append('[').append(e.getKey()).append("] ").append(errors).append(" errors, ")
                    .append(ps.size() - errors).append(" warnings\n");
            for (ProgressValidator.Problem p : ps) {
                b.append("  ").append(p.format()).append('\n');
            }
            b.append('\n');
        }
        Path file = overlayRoot.resolve("kguide_validation.txt");
        try {
            java.nio.file.Files.writeString(file, b.toString(), StandardCharsets.UTF_8);
            lastReport = file;
        } catch (IOException ex) {
            Constants.LOG.warn("Could not write the validation report to {}", file, ex);
        }
    }

    /** Patch files carry {"target": "<ns>:<chapter>", ...fields}; nodes merge by id, other fields replace. */
    private static void applyPatches(JsonObject chapters, JsonObject patches) {
        for (Map.Entry<String, JsonElement> p : patches.entrySet()) {
            if (!p.getValue().isJsonObject()) {
                continue;
            }
            JsonObject patch = p.getValue().getAsJsonObject();
            JsonElement targetElement = patch.get("target");
            if (targetElement != null
                    && !(targetElement.isJsonPrimitive() && targetElement.getAsJsonPrimitive().isString())) {
                Constants.LOG.warn("Progression patch {} has a target that is not a string", p.getKey());
                continue;
            }
            String target = targetElement == null ? null : targetElement.getAsString();
            JsonElement base = target == null ? null : chapters.get(target);
            if (base == null || !base.isJsonObject()) {
                Constants.LOG.warn("Progression patch {} targets missing chapter {}", p.getKey(), target);
                continue;
            }
            JsonObject b = base.getAsJsonObject();
            for (Map.Entry<String, JsonElement> f : patch.entrySet()) {
                if (f.getKey().equals("target")) {
                    continue;
                }
                if (f.getKey().equals("nodes") && f.getValue().isJsonObject() && b.has("nodes") && b.get("nodes").isJsonObject()) {
                    JsonObject nodes = b.getAsJsonObject("nodes");
                    for (Map.Entry<String, JsonElement> n : f.getValue().getAsJsonObject().entrySet()) {
                        JsonElement old = nodes.get(n.getKey());
                        if (old != null && old.isJsonObject() && n.getValue().isJsonObject()) {
                            n.getValue().getAsJsonObject().entrySet().forEach(kv -> old.getAsJsonObject().add(kv.getKey(), kv.getValue()));
                        } else {
                            nodes.add(n.getKey(), n.getValue());
                        }
                    }
                } else {
                    b.add(f.getKey(), f.getValue());
                }
            }
        }
    }

    /**
     * The scene files of every namespace's guide data, keyed {@code <namespace>:<scene id>} the way a guide page
     * names them ({@code {scene:ns:id}}). They are data, not client resources, so they are sent in the bundle; the
     * parse of each file already happened when the guide data was read.
     */
    static JsonObject scenesOf(Map<String, Map<String, String>> byNamespace) {
        JsonObject scenes = new JsonObject();
        String prefix = "scenes/";
        for (Map.Entry<String, Map<String, String>> namespace : byNamespace.entrySet()) {
            for (Map.Entry<String, String> file : namespace.getValue().entrySet()) {
                String relative = file.getKey();
                if (!relative.startsWith(prefix) || !relative.endsWith(".json")) {
                    continue;
                }
                JsonElement scene = JsonParser.parseString(file.getValue());
                if (scene.isJsonObject()) {
                    scenes.add(namespace.getKey() + ":" + relative.substring(prefix.length(), relative.length() - 5),
                            scene);
                }
            }
        }
        return scenes;
    }

    private static String readText(Resource res) {
        try (Reader r = res.openAsReader()) {
            StringBuilder b = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) >= 0) {
                b.append(buf, 0, n);
            }
            return b.toString();
        } catch (Exception ex) {
            Constants.LOG.error("Could not read progression file: {}", ex.getMessage());
            return null;
        }
    }

    private static byte[] gzip(byte[] raw) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 4 + 64);
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(raw);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return out.toByteArray();
    }

    /**
     * The bundle for one client. A reader gets English and its own language; an editor gets every locale, because the
     * translation screen edits any of them with the rest as fallback (2026-10-22, p6-editor).
     */
    private static byte[] bundleFor(String locale, boolean allLocales) {
        String loc = langs.containsKey(locale) ? locale : "en_us";
        return COMPRESSED.computeIfAbsent((allLocales ? "all:" : "") + loc, key -> {
            JsonObject b = base.deepCopy();
            // the server knows which imported types nothing registered; a client learns it from this copy
            com.kuronami.guide.progress.UnmappedTypes.markSkipped(b);
            if (allLocales) {
                // an editor's type list and field rows come from this server, whose add-ons the client may not have
                b.add("addon_types", com.kuronami.guide.api.GuideTypeFields.toJson());
            }
            JsonObject lang = new JsonObject();
            if (langs.containsKey("en_us")) {
                lang.add("en_us", langs.get("en_us"));
            }
            if (allLocales) {
                langs.forEach((name, entries) -> {
                    if (!lang.has(name)) {
                        lang.add(name, entries);
                    }
                });
            } else if (langs.containsKey(loc)) {
                lang.add(loc, langs.get(loc));
            }
            b.add("lang", lang);
            return gzip(GSON.toJson(b).getBytes(StandardCharsets.UTF_8));
        });
    }

    /** {@link com.kuronami.guide.api.GuideApi#registryVersion} when the cached bundles were built. */
    private static volatile long builtRegistryVersion = -1;

    /**
     * Server tick: when a type was registered or removed since the cached bundles were built (a script reload does
     * both after the book loaded), drops the cache and sends the new bundle to everyone connected. One long compare
     * per tick; the rebuild happens only after a change.
     */
    public static void resyncIfRegistryChanged(MinecraftServer server) {
        long now = com.kuronami.guide.api.GuideApi.registryVersion();
        if (now == builtRegistryVersion) {
            return;
        }
        builtRegistryVersion = now;
        COMPRESSED.clear();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sync(player);
        }
    }

    private static RestrictionRules restrictions = RestrictionRules.empty();

    /** The item and block restrictions of the loaded data (DATA_MODEL.md "制限"), rebuilt with the model. */
    public static RestrictionRules restrictions() {
        return restrictions;
    }

    private static com.kuronami.guide.data.ProgressModel model = com.kuronami.guide.data.ProgressModel.of(new JsonObject());

    /** The parsed model of the loaded data, for progress checks. */
    public static com.kuronami.guide.data.ProgressModel model() {
        return model;
    }

    // 1.20.1 vanilla ServerPlayer has no client language accessor; Forge adds getLanguage(), Fabric does not.
    private static String playerLocale(ServerPlayer player) {
        try {
            Object lang = player.getClass().getMethod("getLanguage").invoke(player);
            if (lang instanceof String s && !s.isEmpty()) {
                return s.toLowerCase(java.util.Locale.ROOT);
            }
        } catch (ReflectiveOperationException ignored) {
            // fall through to the default bundle
        }
        return "en_us";
    }

    public static void sync(ServerPlayer player) {
        String locale = playerLocale(player);
        boolean editor = EditorService.isEditing(player) && player.hasPermissions(2);
        byte[] data = bundleFor(locale, editor);
        int total = Math.max(1, (data.length + SyncPayload.MAX_PART - 1) / SyncPayload.MAX_PART);
        for (int i = 0; i < total; i++) {
            int from = i * SyncPayload.MAX_PART;
            byte[] part = Arrays.copyOfRange(data, from, Math.min(data.length, from + SyncPayload.MAX_PART));
            Services.PLATFORM.sendToPlayer(player, new SyncPayload(generation, i, total, part));
        }
    }

    public static int chapterCount() {
        return chapterCount;
    }
}
