package com.kuronami.guide.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.Amount;
import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.progress.PackNumbers;
import com.kuronami.guide.progress.ProgressRules;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * The client's read-only view of the synced bundle: chapters with their nodes, already resolved to item stacks and
 * text. Text lookup order: data pack translations for the selected language, then en_us, then resource pack
 * translations (I18n), then the first task's item name (FTB Quests behaviour; most DarkRPG quests rely on it).
 */
public final class ClientModel {

    public final List<Chapter> chapters = new ArrayList<>();
    /** Each book's own settings, keyed by book id ({@code book_settings}). */
    private final JsonObject bookSettings;
    /** Reward tables, used to show the options of a choice reward. */
    final JsonObject tables;
    /** Pack-wide settings ({@code progression/settings.json}): links, emergency items, text. */
    final JsonObject settingsJson;
    /** The same file read as FTB Quests' file settings (lock text, defaults, presets). */
    public final com.kuronami.guide.data.FileSettings file;
    /** Items the pack hands out from the emergency button, and how long it rests between uses. */
    public final List<ItemStack> emergencyItems = new ArrayList<>();
    public final long emergencyCooldownMs;
    /** Optional Wiki / Guide addresses from the pack; null when the pack sets none. */
    public final String wikiUrl;
    public final String guideUrl;
    /** Every node by global key. */
    public final Map<String, Node> nodesByKey = new LinkedHashMap<>();
    /** Chapter of every node, by node key. */
    public final Map<String, Chapter> chapterOf = new LinkedHashMap<>();
    /**
     * Nodes that require a node, by the required node's key (2026-10-20): the details sheet's "Leads to" list. Built
     * in the data's own order, so the list is stable between openings.
     */
    public final Map<String, List<Node>> dependants = new LinkedHashMap<>();
    private final Map<String, String> text = new LinkedHashMap<>();
    private final Map<String, String> fallback = new LinkedHashMap<>();
    private final JsonObject rawLang;
    private final Map<String, String> rawGroupTitles = new LinkedHashMap<>();
    private String activeLocale;
    /** Scene JSON by {@code ns:id}, sent with the bundle so datapack scenes render on clients without a resource pack. */
    private final Map<String, String> scenes = new LinkedHashMap<>();
    /** Inline titles written on {@code bundle.groups} entries (e.g. imported guide books whose group id is a book id). */
    private final Map<String, Component> groupTitles = new LinkedHashMap<>();

    public ClientModel(JsonObject bundle) {
        this.tables = obj(bundle, "reward_tables");
        this.bookSettings = obj(bundle, "book_settings");
        this.settingsJson = obj(bundle, "settings");
        for (Map.Entry<String, JsonElement> e : obj(bundle, "scenes").entrySet()) {
            if (e.getValue().isJsonObject()) {
                scenes.put(e.getKey(), e.getValue().toString());
            }
        }
        this.file = com.kuronami.guide.data.FileSettings.of(settingsJson);
        JsonObject emergency = settingsJson.has("emergency") && settingsJson.get("emergency").isJsonObject()
                ? settingsJson.getAsJsonObject("emergency") : settingsJson;
        this.emergencyCooldownMs = PackNumbers.cooldownMs(
                emergency, "cooldown_seconds", 3600);
        for (JsonElement e : arr(emergency, "items")) {
            ItemStack stack = e.isJsonObject() ? stack(e.getAsJsonObject().has("item")
                    ? e.getAsJsonObject().get("item") : e.getAsJsonObject()) : stack(e);
            if (stack.isEmpty()) {
                continue;
            }
            if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                int count = Math.max(1, PackNumbers.intOr(
                        o.get("count"), stack.getCount()));
                stack.setCount(Math.min(count, Math.max(1, stack.getMaxStackSize())));
            }
            emergencyItems.add(stack);
        }
        this.wikiUrl = url(settingsJson, "wiki_url");
        this.guideUrl = url(settingsJson, "guide_url");
        String locale = currentLocale();
        this.activeLocale = locale;
        JsonObject lang = obj(bundle, "lang");
        this.rawLang = lang;
        copyText(lang, "en_us", fallback);
        copyText(lang, locale, text);
        Map<String, Integer> groupOrder = new LinkedHashMap<>();
        SafeJson.each(arr(bundle, "groups"), g -> {
            if (g.isJsonObject() && g.getAsJsonObject().has("id")) {
                JsonObject go = g.getAsJsonObject();
                String gid = go.get("id").getAsString();
                groupOrder.put(gid, PackNumbers.intOr(go.get("order"), groupOrder.size()));
                String title = inlineText(go, "title");
                if (title != null) {
                    rawGroupTitles.put(gid, title);
                    groupTitles.put(gid, parseText(resolveKeyOrLiteral(title, this::translate)));
                }
            }
        }, ex -> com.kuronami.guide.Constants.LOG.warn("Skipping a progression group: {}", ex.toString()));
        for (Map.Entry<String, JsonElement> e : obj(bundle, "chapters").entrySet()) {
            if (!e.getValue().isJsonObject() || !e.getKey().contains(":")) {
                continue;
            }
            try {
                chapters.add(new Chapter(this, e.getKey(), e.getValue().getAsJsonObject(), groupOrder));
            } catch (RuntimeException ex) {
                // one malformed chapter must not hide the others
                com.kuronami.guide.Constants.LOG.warn("Skipping progression chapter {}: {}", e.getKey(), ex.toString());
            }
        }
        for (Chapter c : chapters) {
            for (Node n : c.nodes.values()) {
                nodesByKey.put(n.key, n);
                chapterOf.put(n.key, c);
            }
        }
        for (Node n : nodesByKey.values()) {
            for (String r : n.requireKeys) {
                dependants.computeIfAbsent(r, k -> new ArrayList<>()).add(n);
            }
        }
        chapters.sort(Comparator.comparingInt((Chapter c) -> c.groupOrder).thenComparingInt(c -> c.order).thenComparing(c -> c.id));
    }

    private static String url(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) {
            return null;
        }
        String v = o.get(key).getAsString();
        return v.startsWith("https://") || v.startsWith("http://") ? v : null;
    }

    private static void copyText(JsonObject lang, String locale, Map<String, String> into) {
        if (!lang.has(locale) || !lang.get(locale).isJsonObject()) {
            return;
        }
        for (Map.Entry<String, JsonElement> e : lang.getAsJsonObject(locale).entrySet()) {
            JsonElement v = e.getValue();
            into.put(e.getKey(), v.isJsonPrimitive() ? v.getAsString() : v.toString());
        }
    }

    private static String currentLocale() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getLanguageManager() == null || mc.getLanguageManager().getSelected() == null) {
            return "en_us";
        }
        return mc.getLanguageManager().getSelected().toLowerCase(Locale.ROOT);
    }

    /** Refreshes locale-dependent lookup tables when the player switches Minecraft's language. */
    public void ensureLocaleCurrent() {
        if (rawLang == null || text == null) {
            return;
        }
        String locale = currentLocale();
        if (locale.equals(activeLocale)) {
            return;
        }
        refreshLocale(locale);
    }

    /** Rebuilds bundle text and cached library/group titles for the current language (e.g. on resource reload). */
    public void refreshLocale() {
        if (rawLang == null || text == null) {
            return;
        }
        refreshLocale(currentLocale());
    }

    private void refreshLocale(String locale) {
        if (rawLang == null || text == null) {
            return;
        }
        activeLocale = locale;
        text.clear();
        copyText(rawLang, locale, text);
        cachedLibrarySettings = null;
        if (groupTitles != null && rawGroupTitles != null) {
            groupTitles.clear();
            for (Map.Entry<String, String> e : rawGroupTitles.entrySet()) {
                groupTitles.put(e.getKey(), parseText(resolveKeyOrLiteral(e.getValue(), this::translate)));
            }
        }
    }

    /** Translation from the synced data, or null. */
    public String lookup(String key) {
        ensureLocaleCurrent();
        String v = text.get(key);
        return v != null ? v : fallback.get(key);
    }

    /** The scene JSON sent with the bundle for {@code ns:id}, or null when the server sent none. */
    public String sceneJson(String id) {
        return scenes.get(id);
    }

    /** A book's own settings value, or null when the book or the key is not in the bundle. */
    public String bookSetting(String bookId, String key) {
        if (bookId == null || !bookSettings.has(bookId) || !bookSettings.get(bookId).isJsonObject()) {
            return null;
        }
        JsonObject book = bookSettings.getAsJsonObject(bookId);
        if (!book.has(key) || !book.get(key).isJsonPrimitive()) {
            return null;
        }
        return book.get(key).getAsString();
    }

    /** The stack a book's own {@code icon} names ({@code book_settings.<id>.icon}), or empty when it names none. */
    public ItemStack bookIcon(String bookId) {
        if (bookId == null || !bookSettings.has(bookId) || !bookSettings.get(bookId).isJsonObject()) {
            return ItemStack.EMPTY;
        }
        JsonElement iconEl = bookSettings.getAsJsonObject(bookId).get("icon");
        if (bookIconTexture(bookId) != null) {
            return ItemStack.EMPTY;
        }
        return stack(iconEl);
    }

    /** The texture a book's own {@code icon} names ({@code {"type":"texture","texture":"..."}}), or null. */
    public @Nullable Identifier bookIconTexture(String bookId) {
        if (bookId == null || !bookSettings.has(bookId) || !bookSettings.get(bookId).isJsonObject()) {
            return null;
        }
        int colon = bookId.indexOf(':');
        String ns = colon > 0 ? bookId.substring(0, colon) : "kuronami_guide";
        return textureIcon(bookSettings.getAsJsonObject(bookId).get("icon"), ns);
    }

    /**
     * Pack-wide library hub settings ({@code settings.json}'s {@code "library"} object): custom title, subtitle,
     * open mode ({@code "library"}, {@code "last_or_library"} or {@code "featured_or_last"}), inventory shelf mode
     * ({@code "books"} or {@code "library"}), optional custom icon, and optional palette / backdrop vessel.
     */
    public record LibrarySettings(@Nullable String title, @Nullable String subtitle, String openMode,
                                  BookShell shell, boolean hasExplicitLook,
                                  String inventoryButton, @Nullable JsonElement icon) {
        public static final LibrarySettings EMPTY = new LibrarySettings(null, null, "library",
                BookShell.EMPTY, false, "books", null);

        public LibrarySettings(@Nullable String title, @Nullable String subtitle, String openMode,
                               BookShell shell, boolean hasExplicitLook) {
            this(title, subtitle, openMode, shell, hasExplicitLook, "books", null);
        }

        public LibrarySettings {
            openMode = normalizeOpenMode(openMode);
            shell = shell == null ? BookShell.EMPTY : shell;
            inventoryButton = "library".equalsIgnoreCase(inventoryButton) ? "library" : "books";
        }

        public boolean isLibraryInventoryButton() {
            return "library".equals(inventoryButton);
        }

        static String normalizeOpenMode(@Nullable String raw) {
            if (raw == null) {
                return "library";
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "last_or_library" -> "last_or_library";
                case "featured_or_last" -> "featured_or_last";
                default -> "library";
            };
        }
        static LibrarySettings parse(@Nullable JsonObject settings,
                                     java.util.function.Function<String, String> lang) {
            if (settings == null || !settings.has("library") || !settings.get("library").isJsonObject()) {
                return EMPTY;
            }
            JsonObject lib = settings.getAsJsonObject("library");
            String rawTitle = strField(lib, "title");
            String rawSub = strField(lib, "subtitle");
            String title = rawTitle == null ? null : ClientText.resolveKeyOrLiteral(rawTitle, lang);
            String subtitle = rawSub == null ? null : ClientText.resolveKeyOrLiteral(rawSub, lang);
            String openMode = normalizeOpenMode(strField(lib, "open_mode"));
            BookShell shell = BookShell.fromJson(lib);
            boolean hasLook = !shell.palette().equals(BookShell.PaletteSpec.EMPTY)
                    || !shell.backdrop().equals(BookShell.BackdropSpec.EMPTY);
            String invBtn = strField(lib, "inventory_button");
            JsonElement icon = lib.has("icon") && !lib.get("icon").isJsonNull() ? lib.get("icon").deepCopy() : null;
            return new LibrarySettings(title, subtitle, openMode, shell, hasLook, invBtn, icon);
        }

        private static @Nullable String strField(@Nullable JsonObject o, String key) {
            if (o == null || !o.has(key) || !o.get(key).isJsonPrimitive()
                    || !o.get(key).getAsJsonPrimitive().isString()) {
                return null;
            }
            String v = o.get(key).getAsString().trim();
            return v.isEmpty() ? null : v;
        }
    }

    private @Nullable LibrarySettings cachedLibrarySettings;

    /** Parses and caches the optional {@code settings.library} object; returns {@link LibrarySettings#EMPTY} when absent. */
    public LibrarySettings librarySettings() {
        ensureLocaleCurrent();
        if (cachedLibrarySettings == null) {
            cachedLibrarySettings = LibrarySettings.parse(settingsJson, this::translate);
        }
        return cachedLibrarySettings;
    }

    /** Item stack icon for {@code settings.library.icon}, or empty when unset or texture-based. */
    public ItemStack libraryIconStack() {
        JsonElement el = librarySettings().icon();
        if (el == null || libraryIconTexture() != null) {
            return ItemStack.EMPTY;
        }
        return stack(el);
    }

    /** Texture icon for {@code settings.library.icon}, or null when unset or item-based. */
    public @Nullable Identifier libraryIconTexture() {
        JsonElement el = librarySettings().icon();
        return el == null ? null : textureIcon(el, "kuronami_guide");
    }

    /** Whether this book pays a finished stage without a claim click ({@code default_autoclaim_rewards}). */
    public boolean bookAutoClaim(String bookId) {
        return "enabled".equals(bookSetting(bookId, "default_autoclaim_rewards"));
    }

    /** The author's theme for the chapter's book ({@code books/*.json}'s {@code theme}), or null when it names none. */
    public String bookTheme(Chapter ch) {
        return ch == null ? null : bookSetting(ch.bookId, "theme");
    }

    /** The author's accent colour for the chapter's book ({@code accent}), or null when it names none. */
    public String bookAccent(Chapter ch) {
        return ch == null ? null : bookSetting(ch.bookId, "accent");
    }

    /**
     * One book's feature switches ({@code book_settings.<id>.features}), mirroring
     * {@link com.kuronami.guide.data.Features}. Every switch defaults on, so a book that wrote none behaves as before.
     */
    public record BookFeatures(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                               boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                               boolean tasks, boolean rewards, boolean points,
                               boolean itemTooltips, boolean viewerTabs, boolean progressBar,
                               boolean recipeEmbeds, boolean sceneControls, boolean sceneMaterials,
                               boolean sceneLayers, boolean sceneReset, boolean sceneTooltip,
                               boolean sceneRotate, boolean sceneExpand, boolean unreadMarks, String pageLayout,
                               String indexLayout, @Nullable Boolean relatedLinks, boolean inventoryButton,
                               boolean softProgress, boolean showGoalHint) {
        public static final BookFeatures DEFAULT = new BookFeatures(true, true, true, true, true, true,
                "same_tier", true, true, true, true, true, true, true, true, true, false, true, true,
                true, true, true, true, "column", "tree", null, true, false, true);

        /** The form before {@code scene_expand} existed: the expanded scene view defaults on. */
        public BookFeatures(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                            boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                            boolean tasks, boolean rewards, boolean points,
                            boolean itemTooltips, boolean viewerTabs, boolean progressBar,
                            boolean recipeEmbeds, boolean sceneControls, boolean sceneMaterials,
                            boolean sceneLayers, boolean sceneReset, boolean sceneTooltip,
                            boolean sceneRotate, String pageLayout, String indexLayout) {
            this(openWithoutBook, bookItem, lookupKey, sign, hud, questWithText, reveal, autoClaim,
                    tasks, rewards, points, itemTooltips, viewerTabs, progressBar, recipeEmbeds,
                    sceneControls, sceneMaterials, sceneLayers, sceneReset, sceneTooltip, sceneRotate,
                    true, true, pageLayout, indexLayout, null, true, false, true);
        }

        /** The form before {@code related_links} existed: the related items follow the index layout. */
        public BookFeatures(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                            boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                            boolean tasks, boolean rewards, boolean points,
                            boolean itemTooltips, boolean viewerTabs, boolean progressBar,
                            boolean recipeEmbeds, boolean sceneControls, boolean sceneMaterials,
                            boolean sceneLayers, boolean sceneReset, boolean sceneTooltip,
                            boolean sceneRotate, boolean sceneExpand, boolean unreadMarks, String pageLayout,
                            String indexLayout) {
            this(openWithoutBook, bookItem, lookupKey, sign, hud, questWithText, reveal, autoClaim,
                    tasks, rewards, points, itemTooltips, viewerTabs, progressBar, recipeEmbeds,
                    sceneControls, sceneMaterials, sceneLayers, sceneReset, sceneTooltip, sceneRotate,
                    sceneExpand, unreadMarks, pageLayout, indexLayout, null, true, false, true);
        }

        /** The form before {@code inventory_button} existed: the inventory shelf defaults on. */
        public BookFeatures(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                            boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                            boolean tasks, boolean rewards, boolean points,
                            boolean itemTooltips, boolean viewerTabs, boolean progressBar,
                            boolean recipeEmbeds, boolean sceneControls, boolean sceneMaterials,
                            boolean sceneLayers, boolean sceneReset, boolean sceneTooltip,
                            boolean sceneRotate, boolean sceneExpand, boolean unreadMarks, String pageLayout,
                            String indexLayout, @Nullable Boolean relatedLinks) {
            this(openWithoutBook, bookItem, lookupKey, sign, hud, questWithText, reveal, autoClaim,
                    tasks, rewards, points, itemTooltips, viewerTabs, progressBar, recipeEmbeds,
                    sceneControls, sceneMaterials, sceneLayers, sceneReset, sceneTooltip, sceneRotate,
                    sceneExpand, unreadMarks, pageLayout, indexLayout, relatedLinks, true, false, true);
        }

        /** The form before {@code soft_progress} existed: soft progress guidance defaults off. */
        public BookFeatures(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                            boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                            boolean tasks, boolean rewards, boolean points,
                            boolean itemTooltips, boolean viewerTabs, boolean progressBar,
                            boolean recipeEmbeds, boolean sceneControls, boolean sceneMaterials,
                            boolean sceneLayers, boolean sceneReset, boolean sceneTooltip,
                            boolean sceneRotate, boolean sceneExpand, boolean unreadMarks, String pageLayout,
                            String indexLayout, @Nullable Boolean relatedLinks, boolean inventoryButton) {
            this(openWithoutBook, bookItem, lookupKey, sign, hud, questWithText, reveal, autoClaim,
                    tasks, rewards, points, itemTooltips, viewerTabs, progressBar, recipeEmbeds,
                    sceneControls, sceneMaterials, sceneLayers, sceneReset, sceneTooltip, sceneRotate,
                    sceneExpand, unreadMarks, pageLayout, indexLayout, relatedLinks, inventoryButton, false, true);
        }

        /** The form before {@code show_goal_hint} existed: goal hints default on. */
        public BookFeatures(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                            boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                            boolean tasks, boolean rewards, boolean points,
                            boolean itemTooltips, boolean viewerTabs, boolean progressBar,
                            boolean recipeEmbeds, boolean sceneControls, boolean sceneMaterials,
                            boolean sceneLayers, boolean sceneReset, boolean sceneTooltip,
                            boolean sceneRotate, boolean sceneExpand, boolean unreadMarks, String pageLayout,
                            String indexLayout, @Nullable Boolean relatedLinks, boolean inventoryButton,
                            boolean softProgress) {
            this(openWithoutBook, bookItem, lookupKey, sign, hud, questWithText, reveal, autoClaim,
                    tasks, rewards, points, itemTooltips, viewerTabs, progressBar, recipeEmbeds,
                    sceneControls, sceneMaterials, sceneLayers, sceneReset, sceneTooltip, sceneRotate,
                    sceneExpand, unreadMarks, pageLayout, indexLayout, relatedLinks, inventoryButton,
                    softProgress, true);
        }

        public BookFeatures {
            if ("single".equals(pageLayout)) {
                pageLayout = "column";
            }
            if (reveal == null) {
                reveal = "same_tier";
            }
        }

        /**
         * Whether a page shows its related items ("next" and "requires") at its foot: {@code related_links}
         * when written, else on unless the index is the book-tree map, which already shows the neighbours.
         */
        public boolean showRelatedLinks() {
            if (relatedLinks != null) {
                return relatedLinks;
            }
            return !"book_tree".equals(indexLayout);
        }

        /** The switches a features object names, over the all-on defaults (a {@code preset} key applies first). */
        public static BookFeatures of(JsonObject features) {
            return fromFeatures(com.kuronami.guide.data.Features.of(features));
        }

        public static BookFeatures fromFeatures(com.kuronami.guide.data.Features f) {
            if (f == null) {
                return DEFAULT;
            }
            return new BookFeatures(f.openWithoutBook(), f.bookItem(), f.lookupKey(), f.sign(), f.hud(),
                    f.questWithText(), f.reveal(), f.autoClaim(), f.tasks(), f.rewards(), f.points(),
                    f.itemTooltips(), f.viewerTabs(), f.progressBar(), f.recipeEmbeds(), f.sceneControls(),
                    f.sceneMaterials(), f.sceneLayers(), f.sceneReset(), f.sceneTooltip(), f.sceneRotate(),
                    f.sceneExpand(), f.unreadMarks(), f.pageLayout(), f.indexLayout(), f.relatedLinks(),
                    f.inventoryButton(), f.softProgress(), f.showGoalHint());
        }

        public com.kuronami.guide.data.Features toFeatures() {
            return new com.kuronami.guide.data.Features(openWithoutBook, bookItem, lookupKey, sign, hud,
                    questWithText, reveal, autoClaim, tasks, rewards, points, itemTooltips, viewerTabs,
                    progressBar, recipeEmbeds, sceneControls, sceneMaterials, sceneLayers, sceneReset,
                    sceneTooltip, sceneRotate, sceneExpand, unreadMarks, pageLayout, indexLayout,
                    relatedLinks, inventoryButton, softProgress, showGoalHint);
        }

        /** These switches with another features object's named keys (and its preset, if any) laid over them. */
        public BookFeatures overlay(JsonObject features) {
            return fromFeatures(toFeatures().overlay(features));
        }
    }

    /**
     * One book's own form: how its pages and its index are laid out, and the sheet and sounds it carries. A field the
     * book never set stays null (the layouts read as the defaults), so a plain book needs nothing written. The
     * {@code shell} is the book's vessel (palette, backdrop, sounds, frame), {@code openWithoutBook} its
     * {@code features.open_without_book}, {@code hud} its {@code features.hud} (default true), and
     * {@code pauseGameOverride} its own {@code pause_game} when it wrote one.
     */
    public record BookMeta(String id, String title, String theme, String accent, String pageLayout,
                           String indexLayout, String bookTexture, String fillerTexture, String openSound,
                           String flipSound, String landingText, String bookModel,
                           Map<String, String> macros, String recipePanel, String recipePanelEdge,
                           String recipePanelTexture, BookShell shell, boolean openWithoutBook,
                           Boolean pauseGameOverride, boolean hud, BookFeatures features,
                           @Nullable String summary, String role, @Nullable String category,
                           String firstOpen, String nodeLabels,
                           @Nullable String overview, OverviewConfig.GallerySpec gallery) {
        public BookMeta {
            if (!"spread".equals(pageLayout) && !"split".equals(pageLayout) && !"canvas".equals(pageLayout)) {
                pageLayout = "column";
            }
            if (!"spread".equals(indexLayout) && !"index".equals(indexLayout) && !"book_tree".equals(indexLayout)
                    && !"gallery".equals(indexLayout) && !"catalog".equals(indexLayout)
                    && !"list".equals(indexLayout)) {
                indexLayout = "tree";
            }
            macros = com.kuronami.guide.data.Book.sanitizeMacros(macros);
            shell = shell == null ? BookShell.EMPTY : shell;
            features = features == null ? BookFeatures.DEFAULT : features;
            role = "featured".equalsIgnoreCase(role) ? "featured" : "handbook";
            firstOpen = "cover".equalsIgnoreCase(firstOpen) ? "cover" : "default";
            nodeLabels = normalizeNodeLabels(nodeLabels, "auto");
            overview = OverviewConfig.normalizeOverview(overview);
            gallery = gallery == null ? OverviewConfig.GallerySpec.DEFAULT : gallery;
            // the vessel's sounds and the old top-level fields are one thing to a caller: sounds.* wins
            if (shell.sounds().open() != null) {
                openSound = shell.sounds().open();
            }
            if (shell.sounds().flip() != null) {
                flipSound = shell.sounds().flip();
            }
        }

        /** Backwards-compatible constructor prior to v3.0.0 overview &amp; gallery specs. */
        public BookMeta(String id, String title, String theme, String accent, String pageLayout,
                        String indexLayout, String bookTexture, String fillerTexture, String openSound,
                        String flipSound, String landingText, String bookModel,
                        Map<String, String> macros, String recipePanel, String recipePanelEdge,
                        String recipePanelTexture, BookShell shell, boolean openWithoutBook,
                        Boolean pauseGameOverride, boolean hud, BookFeatures features,
                        @Nullable String summary, String role, @Nullable String category,
                        String firstOpen, String nodeLabels) {
            this(id, title, theme, accent, pageLayout, indexLayout, bookTexture, fillerTexture, openSound,
                    flipSound, landingText, bookModel, macros, recipePanel, recipePanelEdge,
                    recipePanelTexture, shell, openWithoutBook, pauseGameOverride, hud, features,
                    summary, role, category, firstOpen, nodeLabels, null, OverviewConfig.GallerySpec.DEFAULT);
        }

        /** Effective overview mode for a chapter in this book ({@code gallery}, {@code tree}, {@code catalog}, {@code list}). */
        public String effectiveOverview(@Nullable Chapter chapter) {
            return OverviewConfig.resolveChapterOverview(
                    chapter == null ? null : chapter.overview, overview, indexLayout, shell.style());
        }

        /** Effective gallery configuration for a chapter (chapter override layered over book defaults). */
        public OverviewConfig.GallerySpec effectiveGallery(@Nullable Chapter chapter) {
            return gallery.overlay(chapter == null ? null : chapter.gallery);
        }

        /** Effective {@code tree.card_mode} for a chapter ({@code auto}, {@code cards}, or {@code nodes}). */
        public String effectiveTreeCardMode(@Nullable Chapter chapter) {
            if (chapter != null && chapter.treeCardMode != null) {
                return chapter.treeCardMode;
            }
            return shell.treeCardMode();
        }

        static @Nullable String normalizeNodeLabels(@Nullable String raw, @Nullable String fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "auto" -> "auto";
                case "current" -> "current";
                case "milestones" -> "milestones";
                case "all" -> "all";
                default -> fallback;
            };
        }

        /** Whether this book is showcased as a hero card in the multi-book library hub. */
        public boolean isFeatured() {
            return "featured".equals(role);
        }

        /** Whether this book shows the one-line goal hint bar under article headers. */
        public boolean showGoalHint() {
            return features == null || features.showGoalHint();
        }


        /** The form before v2.6.0 library hub / onboarding metadata existed. */
        public BookMeta(String id, String title, String theme, String accent, String pageLayout,
                        String indexLayout, String bookTexture, String fillerTexture, String openSound,
                        String flipSound, String landingText, String bookModel,
                        Map<String, String> macros, String recipePanel, String recipePanelEdge,
                        String recipePanelTexture, BookShell shell, boolean openWithoutBook,
                        Boolean pauseGameOverride, boolean hud, BookFeatures features) {
            this(id, title, theme, accent, pageLayout, indexLayout, bookTexture, fillerTexture, openSound,
                    flipSound, landingText, bookModel, macros, recipePanel, recipePanelEdge,
                    recipePanelTexture, shell, openWithoutBook, pauseGameOverride, hud, features,
                    null, "handbook", null, "default", "auto");
        }

        /** A book's form written before page macros existed: no macros. */
        public BookMeta(String id, String title, String theme, String accent, String pageLayout,
                        String indexLayout, String bookTexture, String fillerTexture, String openSound,
                        String flipSound, String landingText, String bookModel) {
            this(id, title, theme, accent, pageLayout, indexLayout, bookTexture, fillerTexture, openSound,
                    flipSound, landingText, bookModel, Map.of());
        }

        /** A book's form written before the recipe panel settings existed. */
        public BookMeta(String id, String title, String theme, String accent, String pageLayout,
                        String indexLayout, String bookTexture, String fillerTexture, String openSound,
                        String flipSound, String landingText, String bookModel, Map<String, String> macros) {
            this(id, title, theme, accent, pageLayout, indexLayout, bookTexture, fillerTexture, openSound,
                    flipSound, landingText, bookModel, macros, null, null, null);
        }

        /** A book's form written before the vessel settings existed. */
        public BookMeta(String id, String title, String theme, String accent, String pageLayout,
                        String indexLayout, String bookTexture, String fillerTexture, String openSound,
                        String flipSound, String landingText, String bookModel, Map<String, String> macros,
                        String recipePanel, String recipePanelEdge, String recipePanelTexture) {
            this(id, title, theme, accent, pageLayout, indexLayout, bookTexture, fillerTexture, openSound,
                    flipSound, landingText, bookModel, macros, recipePanel, recipePanelEdge,
                    recipePanelTexture, BookShell.EMPTY, true, null, true, BookFeatures.DEFAULT);
        }

        /** A book's form written before the feature switches were carried: every switch on. */
        public BookMeta(String id, String title, String theme, String accent, String pageLayout,
                        String indexLayout, String bookTexture, String fillerTexture, String openSound,
                        String flipSound, String landingText, String bookModel, Map<String, String> macros,
                        String recipePanel, String recipePanelEdge, String recipePanelTexture,
                        BookShell shell, boolean openWithoutBook, Boolean pauseGameOverride, boolean hud) {
            this(id, title, theme, accent, pageLayout, indexLayout, bookTexture, fillerTexture, openSound,
                    flipSound, landingText, bookModel, macros, recipePanel, recipePanelEdge,
                    recipePanelTexture, shell, openWithoutBook, pauseGameOverride, hud, BookFeatures.DEFAULT);
        }

        // The feature switches, read straight off the carried {@link BookFeatures} (all on unless the book said otherwise).

        public boolean bookItem() {
            return features.bookItem();
        }

        public boolean lookupKey() {
            return features.lookupKey();
        }

        public boolean sign() {
            return features.sign();
        }

        /** Whether the book's icon may sit in the inventory shelf ({@code features.inventory_button}). */
        public boolean inventoryButton() {
            return features.inventoryButton();
        }

        /** Whether soft progress guidance without locks is enabled ({@code features.soft_progress}). */
        public boolean softProgress() {
            return features.softProgress();
        }

        public boolean questWithText() {
            return features.questWithText();
        }

        public String reveal() {
            return features.reveal();
        }

        public boolean autoClaim() {
            return features.autoClaim();
        }

        /** Alias for {@link #autoClaim()}. */
        public boolean autoClaimFeature() {
            return features.autoClaim();
        }

        public boolean tasks() {
            return features.tasks();
        }

        public boolean rewards() {
            return features.rewards();
        }

        public boolean points() {
            return features.points();
        }

        public boolean itemTooltips() {
            return features.itemTooltips();
        }

        public boolean viewerTabs() {
            return features.viewerTabs();
        }

        public boolean progressBar() {
            return features.progressBar();
        }

        public boolean recipeEmbeds() {
            return features.recipeEmbeds();
        }

        public boolean sceneControls() {
            return features.sceneControls();
        }

        public boolean sceneMaterials() {
            return features.sceneMaterials();
        }

        public boolean sceneLayers() {
            return features.sceneLayers();
        }

        public boolean sceneReset() {
            return features.sceneReset();
        }

        public boolean sceneTooltip() {
            return features.sceneTooltip();
        }

        public boolean sceneRotate() {
            return features.sceneRotate();
        }

        public boolean sceneExpand() {
            return features.sceneExpand();
        }

        public boolean unreadMarks() {
            return features.unreadMarks();
        }

        /** The written {@code related_links} switch, or null when the book leaves it to the index layout. */
        public Boolean relatedLinks() {
            return features.relatedLinks();
        }

        /** Whether a page of this book shows its related items at its foot. */
        public boolean showRelatedLinks() {
            return features.showRelatedLinks();
        }
    }

    /** Per-book views of {@link #file}, so two books on one client keep their own settings. */
    private final Map<String, com.kuronami.guide.data.FileSettings> fileSettingsByBook = new HashMap<>();

    /**
     * The pack-wide file settings as one book reads them: {@link #file} is the base, overridden key by key with
     * {@code book_settings.<bookId>} when that book wrote its own ({@code grid_scale}, {@code default_quest_shape},
     * {@code lock_message}, ...). A null id, or a book with no entry, is the whole file. Cached per book: the
     * screens ask every frame, and a bundle's settings never change in place.
     */
    public com.kuronami.guide.data.FileSettings fileSettingsFor(String bookId) {
        if (bookId == null || !bookSettings.has(bookId) || !bookSettings.get(bookId).isJsonObject()) {
            return file;
        }
        return fileSettingsByBook.computeIfAbsent(bookId,
                id -> com.kuronami.guide.data.FileSettings.of(settingsJson, bookSettings.getAsJsonObject(id)));
    }

    /** The form of one book ({@code book_settings.<id>}), for the screens that draw it as a book. */
    public BookMeta bookMeta(String bookId) {
        ensureLocaleCurrent();
        JsonObject book = bookId != null && bookSettings.has(bookId) && bookSettings.get(bookId).isJsonObject()
                ? bookSettings.getAsJsonObject(bookId) : null;
        Component titled = bookId == null ? null : groupTitles.get(bookId);
        BookMeta meta = bookMeta(bookId, book, titled != null ? titled.getString() : bookId);
        // an imported book writes its title and landing text as lang keys ($(key) / bare key): resolve them here so
        // the cover intro and the library title follow the reader's language like every page does
        String title = resolveKeyOrLiteral(meta.title(), this::translate);
        String landing = meta.landingText() == null ? null
                : resolveMarkdownLangKeys(resolveKeyOrLiteral(meta.landingText(), this::translate), this::translate);
        String summary = ClientText.resolveBookSummary(meta.summary(), bookId, this::translate);
        String category = meta.category() == null ? null : resolveKeyOrLiteral(meta.category(), this::translate);
        if (title == meta.title() && landing == meta.landingText()
                && java.util.Objects.equals(summary, meta.summary())
                && java.util.Objects.equals(category, meta.category())) {
            return meta;
        }
        return new BookMeta(meta.id(), title, meta.theme(), meta.accent(), meta.pageLayout(), meta.indexLayout(),
                meta.bookTexture(), meta.fillerTexture(), meta.openSound(), meta.flipSound(), landing,
                meta.bookModel(), meta.macros(), meta.recipePanel(), meta.recipePanelEdge(),
                meta.recipePanelTexture(), meta.shell(), meta.openWithoutBook(), meta.pauseGameOverride(),
                meta.hud(), meta.features(), summary, meta.role(), category, meta.firstOpen(), meta.nodeLabels(),
                meta.overview(), meta.gallery());
    }

    /**
     * The same reading from one book's settings object alone, so it can be checked without a client: the layouts come
     * from the {@code features} it carries (a top-level layout key is read too), the rest from its top level.
     */
    static BookMeta bookMeta(String bookId, JsonObject book, String title) {
        JsonObject features = book != null && book.has("features") && book.get("features").isJsonObject()
                ? book.getAsJsonObject("features") : null;
        String overview = OverviewConfig.parseOverviewMode(book == null ? null : book.get("overview"));
        if (overview == null && features != null) {
            overview = OverviewConfig.parseOverviewMode(features.get("overview"));
        }
        OverviewConfig.GallerySpec gallery = OverviewConfig.parseGalleryFrom(book);
        if (gallery == null && features != null) {
            gallery = OverviewConfig.parseGalleryFrom(features);
        }
        return new BookMeta(bookId, title, str(book, "theme"), str(book, "accent"),
                layout(features, book, "page_layout"), layout(features, book, "index_layout"),
                str(book, "book_texture"), str(book, "filler_texture"), str(book, "open_sound"),
                str(book, "flip_sound"), str(book, "landing_text"), str(book, "book_model"),
                macrosOf(book), str(book, "recipe_panel"), str(book, "recipe_panel_edge"),
                str(book, "recipe_panel_texture"), BookShell.fromJson(book),
                boolOr(features, book, "open_without_book", true), pauseGameOf(book),
                HudGate.hudFlag(features, book), BookFeatures.of(features),
                str(book, "summary"), str(book, "role"), str(book, "category"),
                str(book, "first_open"), str(book, "node_labels"),
                overview, gallery == null ? OverviewConfig.GallerySpec.DEFAULT : gallery);
    }

    /** One book's feature switches; a book the bundle never named keeps every switch on. */
    public BookFeatures bookFeatures(String bookId) {
        if (bookId == null) {
            return BookFeatures.DEFAULT;
        }
        return bookMeta(bookId).features();
    }

    /**
     * The features in force for a chapter: its book's switches with the chapter's own {@code features} object
     * laid over them, exactly as the server resolves them (all on when the chapter names no book).
     */
    public BookFeatures featuresForChapter(Chapter chapter) {
        if (chapter == null) {
            return BookFeatures.DEFAULT;
        }
        return chapter.features != null ? chapter.features : bookFeatures(chapter.bookId);
    }

    /** The features in force for a node: its chapter's book's switches; an unassigned node keeps every switch on. */
    public BookFeatures featuresFor(Node node) {
        if (node == null) {
            return BookFeatures.DEFAULT;
        }
        return featuresForChapter(chapterOf.get(node.key));
    }

    /** The features in force for the node with this global key; an unknown key keeps every switch on. */
    public BookFeatures featuresForNode(String nodeKey) {
        Node node = nodeKey == null ? null : nodesByKey.get(nodeKey);
        return node == null ? BookFeatures.DEFAULT : featuresFor(node);
    }

    /** The book's own {@code pause_game} when it wrote one, else null (the pack-wide setting applies). */
    private static Boolean pauseGameOf(JsonObject book) {
        if (book == null || !book.has("pause_game") || book.get("pause_game").isJsonNull()) {
            return null;
        }
        JsonElement value = book.get("pause_game");
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
            return value.getAsBoolean();
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            String text = value.getAsString().trim();
            if ("true".equalsIgnoreCase(text)) {
                return true;
            }
            if ("false".equalsIgnoreCase(text)) {
                return false;
            }
        }
        return null;
    }

    /** A boolean from the features object, then the book's top level, else the fallback. */
    private static boolean boolOr(JsonObject features, JsonObject book, String key, boolean fallback) {
        for (JsonObject source : new JsonObject[]{features, book}) {
            if (source == null || !source.has(key) || !source.get(key).isJsonPrimitive()
                    || !source.get(key).getAsJsonPrimitive().isBoolean()) {
                continue;
            }
            return source.get(key).getAsBoolean();
        }
        return fallback;
    }

    /** A book's page macros ({@code "macros": {"key": "value"}} in its settings); the record caps them. */
    private static Map<String, String> macrosOf(JsonObject book) {
        if (book == null || !book.has("macros") || !book.get("macros").isJsonObject()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : book.getAsJsonObject("macros").entrySet()) {
            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                out.put(e.getKey(), e.getValue().getAsString());
            }
        }
        return out;
    }

    private static String layout(JsonObject features, JsonObject book, String key) {
        String value = str(features, key);
        return value != null ? value : str(book, key);
    }

    private static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || !o.get(key).isJsonPrimitive()
                || !o.get(key).getAsJsonPrimitive().isString()) {
            return null;
        }
        String value = o.get(key).getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    Component component(String key, Component orElse) {
        String v = lookup(key);
        if (v != null) {
            return parseText(v);
        }
        if (net.minecraft.locale.Language.getInstance().has(key)) {
            return Component.translatable(key);
        }
        return orElse;
    }

    /** The title of the chapter's group, or null when it has no group or the group has no title. */
    public Component groupTitle(Chapter c) {
        if (c.group == null) {
            return null;
        }
        Component titled = component("progression." + c.namespace + ".group." + c.group + ".title", null);
        return titled != null ? titled : groupTitles.get(c.group);
    }

    /** A string, or page array, written directly into the node; null when the node has no inline text. */
    static String inlineText(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null) {
            return null;
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            String text = e.getAsString();
            return text.isBlank() ? null : text;
        }
        if (e.isJsonArray()) {
            StringBuilder joined = new StringBuilder();
            for (JsonElement page : e.getAsJsonArray()) {
                if (!page.isJsonPrimitive() || !page.getAsJsonPrimitive().isString()) {
                    continue;
                }
                if (!joined.isEmpty()) {
                    joined.append('\n');
                }
                joined.append(page.getAsString());
            }
            return joined.isEmpty() ? null : joined.toString();
        }
        return null;
    }

    /** 26.x replacement for the removed Component.Serializer: parse a JSON text component through its codec. */
    private static Component fromJsonComponent(String json, net.minecraft.core.HolderLookup.Provider provider) {
        return ComponentSerialization.CODEC.parse(provider.createSerializationContext(JsonOps.INSTANCE), JsonParser.parseString(json))
                .result().orElse(null);
    }

    /** Plain text with FTB colour codes, or a JSON text component (Pufferfish titles often are {"translate": ...}). */
    static Component parseText(String v) {
        String t = v.trim();
        if ((t.startsWith("{") && t.endsWith("}")) || (t.startsWith("[") && t.endsWith("]"))) {
            try {
                var level = Minecraft.getInstance().level;
                var provider = level != null ? level.registryAccess() : net.minecraft.core.RegistryAccess.EMPTY;
                Component c = fromJsonComponent(t, provider);
                if (c != null) {
                    return c;
                }
            } catch (RuntimeException ignored) {
                // not a component after all: show as text
            }
        }
        return Component.literal(FtbText.legacyColors(v));
    }

    /**
     * A string that is a translation key is resolved, and anything else is kept as written. Modonomicon and Patchouli
     * export entry names as keys ({@code patchouli.book.<ns>.<book>.<id>.name}); without this the guide showed the key
     * itself whenever the pack's lang file was not in the bundle. The rule itself is in {@link ClientText}.
     */
    static String resolveKeyOrLiteral(String text, Function<String, String> lang) {
        return ClientText.resolveKeyOrLiteral(text, lang);
    }

    /**
     * Resolves {@code $(key)} tokens written inside markdown text. Commands stay as written; a token block keeps
     * its shape and only a reference whose wording fits inside it is resolved. The rule itself is in {@link ClientText}.
     */
    static String resolveMarkdownLangKeys(String text, Function<String, String> lang) {
        return ClientText.resolveMarkdownLangKeys(text, lang);
    }

    /** Bundle text first (the pack's own lang), then the client's resource pack, or null when neither has the key. */
    String translate(String key) {
        String v = lookup(key);
        if (v != null) {
            return v;
        }
        return net.minecraft.locale.Language.getInstance().has(key)
                ? net.minecraft.client.resources.language.I18n.get(key) : null;
    }

    public static final class Chapter {
        public final String id;
        /** The book this chapter belongs to (the bundle's {@code book}), or null when the bundle names none. */
        public final String bookId;
        public final String namespace;
        public final String path;
        public final ItemStack icon;
        public final int order;
        public final int groupOrder;
        /** A texture icon ({@code icon.type = "texture"}), or null when the chapter uses an item. */
        public final Identifier iconTexture;
        /** The chapter's group id (as written by the pack, lower-cased), or null when it has none. */
        public final String group;
        public final boolean skills;
        /** {@code points.pool}: chapters naming the same pool share experience and points. */
        public final String pool;
        public final Component title;
        /** Optional one-line chapter subtitle / goal ({@code subtitle} or {@code progression.<ns>.<path>.subtitle}), or null. */
        public final @Nullable Component subtitle;
        /** Optional section label shown as a visual divider before this chapter in chapter lists and ribbons, or null. */
        public final @Nullable Component section;
        /** Optional explicit visual divider placed before this chapter even without a named section. */
        public final boolean groupDivider;
        /** Optional per-chapter overview override ({@code gallery}, {@code tree}, {@code catalog}, {@code list}), or null to inherit the book default. */
        public final @Nullable String overview;
        /** Optional per-chapter gallery options layered on top of the book's gallery settings, or null. */
        public final @Nullable OverviewConfig.GallerySpec gallery;
        public final Map<String, Node> nodes = new LinkedHashMap<>();
        public final List<Decoration> decorations = new ArrayList<>();
        /** The chapter's "defaults.shape"; null when unset, so each node takes the shape of its role. */
        public final String defaultShape;
        public final double defaultSize;
        final boolean defaultSizeSet;
        /** Chapter-wide "hide dependency lines" (FTB Quests chapter default). */
        public final boolean hideLines;
        public final boolean hideDetailsByDefault;
        /** Chapter-wide {@code require_sequential_tasks}, inherited by nodes that set no value of their own. */
        final boolean defaultSequentialTasks;
        /** The chapter's {@code defaults} object, for node values that fall back to it. */
        final JsonObject defaults;
        /** Tiles that stand for a quest of another chapter (FTB Quests quest links). */
        public final List<Link> links = new ArrayList<>();
        /** Pictures behind the map, bottom first (chapter {@code background}); empty = the plain ground. */
        public final List<BackgroundLayer> background = new ArrayList<>();
        /** {@code points.exchange.xp_levels}: vanilla levels for one point (0 = no exchange button). */
        public final int exchangeCost;
        /** {@code points.exchange.level_limit}: how many purchases the chapter allows. */
        public final int exchangeLimit;
        /** {@code points.respec.cost}: points charged by the screen's respec. */
        public final int respecCost;
        /** {@code visibility.lock_hint}: what the pack tells a player whose chapter is locked; null when unset. */
        public final Component lockHint;
        /** {@code autofocus}: the node the book centres on when this chapter opens, "" when unset. */
        public final String autofocus;
        /** {@code preset}: this chapter's default visual preset name, "" when unset. */
        public final String preset;
        /** {@code defaults.detail_width} (FTB Quests' {@code default_min_width}); 0 = no minimum. */
        public final int defaultDetailWidth;
        /** Optional chapter-level {@code node_labels} override ({@code current|milestones|all}), or null to inherit book. */
        public final @Nullable String nodeLabels;
        /** Optional chapter-level {@code tree.card_mode} override ({@code auto|cards|nodes}), or null to inherit book. */
        public final @Nullable String treeCardMode;
        /** The chapter's {@code features} over its book's switches, resolved as the server resolves them. */
        public final BookFeatures features;

        Chapter(ClientModel m, String id, JsonObject o, Map<String, Integer> groupOrder) {
            this.id = id;
            String book = o.has("book") && o.get("book").isJsonPrimitive() ? o.get("book").getAsString() : null;
            this.bookId = book == null || book.isBlank() ? null : book;
            this.nodeLabels = BookMeta.normalizeNodeLabels(str(o, "node_labels"), null);
            JsonObject treeObj = o.has("tree") && o.get("tree").isJsonObject() ? o.getAsJsonObject("tree") : null;
            String rawCardMode = treeObj != null ? str(treeObj, "card_mode") : null;
            this.treeCardMode = rawCardMode == null ? null : BookFlowCardLayout.normalizeCardMode(rawCardMode);
            JsonObject chapterFeatures = o.has("features") && o.get("features").isJsonObject()
                    ? o.getAsJsonObject("features") : null;
            this.features = m.bookFeatures(this.bookId).overlay(chapterFeatures);
            int colon = id.indexOf(':');
            this.namespace = id.substring(0, colon);
            this.path = id.substring(colon + 1);
            this.iconTexture = textureIcon(o.get("icon"), namespace);
            this.icon = iconTexture != null ? ItemStack.EMPTY : stack(o.get("icon"));
            this.order = PackNumbers.intOr(o.get("order"), 0);
            // no group, or FTB Quests' default group (an empty id), comes first and has no header, as in FTB Quests'
            // own list. ATM10's "Welcome", "Bounty Board" and "Building Tips" sorted last until 2026-10-20 because the
            // empty id was looked up as a group that does not exist
            String gid = o.has("group") && o.get("group").isJsonPrimitive() ? o.get("group").getAsString() : "";
            this.group = gid.isBlank() ? null : gid;
            this.groupOrder = group == null ? -1 : groupOrder.getOrDefault(group, 999);
            this.skills = o.has("points") && o.get("points").isJsonObject();
            JsonObject pointsJson = obj(o, "points");
            this.pool = pointsJson.has("pool") && pointsJson.get("pool").isJsonPrimitive() ? pointsJson.get("pool").getAsString() : null;
            // the server reads the same block through these helpers, so the exchange and respec rules cannot drift
            ProgressRules.Exchange exchange = ProgressRules.exchangeOf(pointsJson);
            this.exchangeCost = exchange.cost();
            this.exchangeLimit = exchange.limit();
            this.respecCost = ProgressRules.respecCost(pointsJson);
            JsonObject visibility = obj(o, "visibility");
            String hint = visibility.has("lock_hint") && visibility.get("lock_hint").isJsonPrimitive()
                    ? visibility.get("lock_hint").getAsString() : "";
            this.lockHint = hint.isBlank() ? null : m.component(hint, parseText(hint));
            this.autofocus = o.has("autofocus") && o.get("autofocus").isJsonPrimitive()
                    ? o.get("autofocus").getAsString() : "";
            this.preset = o.has("preset") && o.get("preset").isJsonPrimitive()
                    ? o.get("preset").getAsString() : "";
            JsonObject defaults = obj(o, "defaults");
            this.defaultDetailWidth = Math.max(0, PackNumbers.intOr(defaults.get("detail_width"), 0));
            this.defaults = defaults;
            this.defaultShape = defaults.has("shape") && defaults.get("shape").isJsonPrimitive()
                    && defaults.get("shape").getAsJsonPrimitive().isString()
                    && !defaults.get("shape").getAsString().isEmpty() ? defaults.get("shape").getAsString() : null;
            this.defaultSizeSet = defaults.has("size") && defaults.get("size").isJsonPrimitive()
                    && defaults.get("size").getAsJsonPrimitive().isNumber();
            this.defaultSize = defaultSizeSet ? PackNumbers.coordinate(defaults.get("size").getAsDouble()) : 1;
            this.hideDetailsByDefault = defaults.has("hide_details_until_startable") && defaults.get("hide_details_until_startable").isJsonPrimitive()
                    && defaults.get("hide_details_until_startable").getAsBoolean();
            this.hideLines = defaults.has("hide_lines") && defaults.get("hide_lines").isJsonPrimitive() && defaults.get("hide_lines").getAsBoolean();
            this.defaultSequentialTasks = ProgressModel.boolOf(defaults, "sequential_tasks");
            Component fallbackTitle = o.has("title") && o.get("title").isJsonPrimitive()
                    ? parseText(resolveKeyOrLiteral(o.get("title").getAsString(), m::translate))
                    : Component.literal(path);
            String inlineTitle = inlineText(o, "title");
            this.title = inlineTitle != null
                    ? parseText(resolveMarkdownLangKeys(resolveKeyOrLiteral(inlineTitle, m::translate), m::translate))
                    : m.component("progression." + namespace + "." + path + ".title", fallbackTitle);
            boolean explicitBlankSub = o.has("subtitle") && o.get("subtitle").isJsonPrimitive()
                    && o.get("subtitle").getAsJsonPrimitive().isString()
                    && o.get("subtitle").getAsString().isBlank();
            String resolvedSub = ClientText.resolveChapterSubtitle(inlineText(o, "subtitle"), explicitBlankSub,
                    namespace, path, m::translate);
            Component parsedSub = resolvedSub == null ? null : parseText(resolvedSub);
            this.subtitle = parsedSub != null && !parsedSub.getString().isBlank() ? parsedSub : null;
            String inlineSec = inlineText(o, "section");
            Component parsedSec = inlineSec != null
                    ? parseText(resolveMarkdownLangKeys(resolveKeyOrLiteral(inlineSec, m::translate), m::translate))
                    : null;
            this.section = parsedSec != null && !parsedSec.getString().isBlank() ? parsedSec : null;
            this.groupDivider = ProgressModel.boolOf(o, "group_divider");
            String chOverview = OverviewConfig.parseOverviewMode(o.get("overview"));
            if (chOverview == null && o.has("features") && o.get("features").isJsonObject()) {
                chOverview = OverviewConfig.parseOverviewMode(o.getAsJsonObject("features").get("overview"));
            }
            this.overview = chOverview;
            this.gallery = OverviewConfig.parseGalleryFrom(o);
            BackgroundLayer.read(o.get("background"), background);
            for (Map.Entry<String, JsonElement> n : obj(o, "nodes").entrySet()) {
                if (!n.getValue().isJsonObject()) {
                    continue;
                }
                try {
                    nodes.put(n.getKey(), new Node(m, this, n.getKey(), n.getValue().getAsJsonObject()));
                } catch (RuntimeException ex) {
                    com.kuronami.guide.Constants.LOG.warn("Skipping node {} in {}: {}", n.getKey(), id, ex.toString());
                }
            }
            SafeJson.each(arr(o, "decorations"), d -> {
                if (d.isJsonObject()) {
                    decorations.add(new Decoration(this, d.getAsJsonObject()));
                }
            }, ex -> com.kuronami.guide.Constants.LOG.warn("Skipping a decoration in {}: {}", id, ex.toString()));
            SafeJson.each(arr(o, "links"), l -> {
                if (l.isJsonObject() && l.getAsJsonObject().has("node")) {
                    links.add(new Link(this, l.getAsJsonObject()));
                }
            }, ex -> com.kuronami.guide.Constants.LOG.warn("Skipping a link in {}: {}", id, ex.toString()));
            decorations.sort(Comparator.comparingInt(d -> d.order));
        }

        /** Global node key for a reference written in this chapter: "node" or "otherchapter/node" (same namespace). */
        public String keyOf(String ref) {
            return ref.contains("/") ? namespace + ":" + ref : id + "/" + ref;
        }

        public ItemStack displayIcon() {
            if (!icon.isEmpty()) {
                return icon;
            }
            if (iconTexture != null) {
                return ItemStack.EMPTY;
            }
            return nodes.values().stream().map(n -> n.icon).filter(s -> !s.isEmpty()).findFirst().orElse(new ItemStack(Items.BOOK));
        }
    }

    /**
     * A chapter icon written as a texture: FTB Quests' {@code {"type": "texture", "id": "ns:textures/..."}} or a plain
     * path ending in {@code .png} (2026-10-22). Pack authors can then ship a drawn icon instead of an item.
     */
    static Identifier textureIcon(JsonElement e, String namespace) {
        String path = null;
        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            String s = e.getAsString();
            if (s.endsWith(".png") || s.startsWith("#")) {
                path = s;
            }
        } else if (e != null && e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            String type = o.has("type") && o.get("type").isJsonPrimitive()
                    && o.get("type").getAsJsonPrimitive().isString() ? o.get("type").getAsString() : "";
            if (type.equals("texture") || o.has("texture")) {
                for (String key : List.of("texture", "id", "path")) {
                    if (o.has(key) && o.get(key).isJsonPrimitive()
                            && o.get(key).getAsJsonPrimitive().isString()) {
                        path = o.get(key).getAsString();
                        break;
                    }
                }
            }
        }
        if (path == null || path.isBlank()) {
            return null;
        }
        Identifier rl = Identifier.tryParse(path.contains(":") ? path
                : namespace + ":" + path);
        if (rl == null) {
            return null;
        }
        String p = rl.getPath();
        if (!p.endsWith(".png")) {
            p = p + ".png";
            rl = Identifier.fromNamespaceAndPath(rl.getNamespace(), p);
        }
        if (!rl.getPath().startsWith("textures/")) {
            rl = Identifier.fromNamespaceAndPath(rl.getNamespace(), "textures/" + rl.getPath());
        }
        return rl;
    }

    /** Milestones are drawn larger unless the node or its chapter sets a size. */
    static final double MILESTONE_SIZE = 1.5;

    public static final class Node {
        public final String id;
        /** Global key {@code <chapter id>/<node id>}, as used by the progress data. */
        public final String key;
        /** Options of a choice reward (pick one), empty when the node has none. */
        public final List<ItemStack> choice = new ArrayList<>();
        public final double x;
        public final double y;
        public final double size;
        public final String shape;
        public final ItemStack icon;
        /** The task whose cycling icon the node shows (a smart filter and no icon of the node's own), or null. */
        public final Task iconTask;
        public final boolean optional;
        public final List<String> requires = new ArrayList<>();
        /** Requirements as global keys (may point into other chapters). */
        public final List<String> requireKeys = new ArrayList<>();
        /** A skill tree's starting node (Pufferfish's "root"); lines flow outward from these. */
        public final boolean root;
        /** FTB Quests' "hide dependency lines" / "hide dependent lines": authors thin out busy maps with these. */
        public final boolean hideLinesToRequired;
        /** FTB Quests: show only the title until the quest can be started / show the text only once done. */
        public final boolean hideDetailsUntilStartable;
        public final boolean hideTextUntilComplete;
        /** Whether a completion shows a toast: {@code toast} on the node or the chapter's {@code defaults.toast}. */
        public final boolean toast;
        public final boolean hideLinesToDependents;
        public final List<Task> tasks = new ArrayList<>();
        public final List<ItemStack> rewards = new ArrayList<>();
        /** Raw reward index of each entry in {@link #rewards} (per-reward claim, 2026-10-20). */
        public final List<Integer> rewardIndices = new ArrayList<>();
        /** One per entry in {@link #rewards}: the reward as the pack wrote it, for a client display addon. */
        private final List<JsonObject> rewardSource = new ArrayList<>();
        /** The same entries as copies, made only when an addon asks ({@link #rewardJson}). */
        private final List<JsonObject> rewardCopy = new ArrayList<>();
        public final List<String> rewardLines = new ArrayList<>();
        /** Stages after the first, read from {@code ranks}: each holds the tasks and rewards that stage asks for. */
        private final List<StageData> stages = new ArrayList<>();
        /** One side of a pick-one choice: {@code exclusive} or {@code exclusive_with} (hover tooltip, 2026-10-20). */
        public final boolean exclusive;
        /** Any reward asks "claim all" to leave this quest alone. */
        public final boolean excludeFromClaimAll;
        /** A reward is a choice table, so the server waits for a pick before it pays anything out. */
        public final boolean choiceReward;
        public final int cost;
        /** FTB Quests' "flexible" progression: tasks count before the requirements are met (see ProgressRules). */
        public final boolean flexible;
        /** Patchouli {@code read_by_default}: the entry counts as read until opened. */
        public final boolean readByDefault;
        /** FTB Quests' {@code require_sequential_tasks}: a task waits for the one before it (2026-10-20). */
        public final boolean sequentialTasks;
        /** A repeatable quest: the details header shows how often it was completed (2026-10-20). */
        public final boolean repeatable;
        public final Component title;
        /** FTB Quests' subtitle: one step under the title in the sheet and on the map's hover tooltip, or null. */
        public final Component subtitle;
        /** Optional one-line goal hint shown under article headers in soft-progress books, or null. */
        public final @Nullable Component goal;
        /** Whether this node is marked {@code milestone: true}. */
        public final boolean milestone;
        /** Optional per-node {@code show_label} override ({@code true}/{@code false}), or null to follow chapter/book. */
        public final @Nullable Boolean showLabel;
        /** Card flavour ({@code flavor}): the book's voice under the facts, or null. */
        public final Component flavor;
        /** Who the flavour is attributed to ({@code flavor_by}), or null. */
        public final Component flavorBy;
        /** {@code icon_scale}: how much of the tile the icon fills, 1 = FTB Quests' own size. */
        public final double iconScale;
        /** {@code detail_width} (FTB Quests' {@code min_width}); 0 = the sheet keeps its usual width. */
        public final int detailWidth;
        /** {@code visibility.hide_lock_icon}: this node draws no lock badge. */
        public final boolean hideLockIcon;
        /** Whether the server side attached a {@code reached_when} condition for soft progress guidance. */
        public final boolean hasReachedWhen;
        /** {@code hide_from_recipe_viewer}; null = follow the file's {@code default_quest_disable_jei}. */
        public final Boolean hideFromRecipeViewer;
        /** {@code guide_page}: the page a guide mod opens for this quest, "" when unset. */
        public final String guidePage;
        /** {@code page_type}: the whole-page renderer id ({@code <ns>:<id>}) this node routes to, "" when unset. */
        public final String pageType;
        /** {@code page_data}: the arguments handed to that renderer, or an empty tag when the node carries none. */
        public final CompoundTag pageData;
        /** {@code preset}: this node's visual preset name, "" when it follows the chapter. */
        public final String preset;
        /** A drawn icon ({@code icon.type = "texture"}), or null when the node shows an item. */
        public final Identifier iconTexture;
        /** An entity face icon ({@code icon.type = "entity"}), or null. */
        public final Identifier iconEntity;
        /** Optional unknown-state placeholder item icon ({@code unknown_icon}), empty when unset or texture-based. */
        public final ItemStack unknownIcon;
        /** Optional unknown-state placeholder texture icon ({@code unknown_icon.texture}), or null. */
        public final Identifier unknownIconTexture;
        /** Optional unknown-state placeholder entity icon ({@code unknown_icon.entity}), or null. */
        public final Identifier unknownIconEntity;
        /** Optional {@code PageConditions} expression deciding when the unknown appearance applies. */
        public final String unknownWhen;
        /** Optional replacement title shown while {@code unknown_when} holds, or null. */
        public final Component unknownTitle;
        /** Optional conditional stamps ({@code stamp} / {@code stamps}) evaluated in pack order (last true wins). */
        public final List<EntryCodex.StampSpec> stamps;
        public final List<FtbText.Line> description;
        /** The resolved markup before parsing, so the guide search can read the body text without rebuilding it. */
        public final String descriptionText;
        private String searchText;
        private String searchLanguage;

        Node(ClientModel m, Chapter ch, String id, JsonObject o) {
            this.id = id;
            this.key = ch.id + "/" + id;
            this.x = num(o, "x");
            this.y = num(o, "y");
            boolean milestone = ProgressModel.boolOf(o, "milestone");
            this.milestone = milestone;
            this.showLabel = o.has("show_label") && o.get("show_label").isJsonPrimitive()
                    && o.get("show_label").getAsJsonPrimitive().isBoolean()
                    ? Boolean.valueOf(o.get("show_label").getAsBoolean()) : null;
            this.root = ProgressModel.boolOf(o, "root");
            double size = o.has("size") && o.get("size").isJsonPrimitive()
                    && o.get("size").getAsJsonPrimitive().isNumber() ? Math.max(0.3, PackNumbers.coordinate(o.get("size").getAsDouble()))
                    : milestone && !ch.defaultSizeSet ? MILESTONE_SIZE : Math.max(0.3, ch.defaultSize);
            String sh = o.has("shape") && o.get("shape").isJsonPrimitive()
                    && o.get("shape").getAsJsonPrimitive().isString() ? o.get("shape").getAsString() : "";
            String frameShape = ProgressModel.frameShape(o.get("frame"));
            String shape = !sh.isEmpty() && !sh.equals("default") ? sh
                    : frameShape != null ? frameShape
                    : ch.defaultShape != null ? ch.defaultShape : ProgressModel.roleShape(o);
            // a named preset (node -> chapter -> file) sets the tile's shape and size, as in FTB Quests
            com.kuronami.guide.data.FileSettings bookFile = m.fileSettingsFor(ch.bookId);
            String presetName = !presetOf(o).isEmpty() ? presetOf(o)
                    : !ch.preset.isEmpty() ? ch.preset : bookFile.defaultPreset;
            com.kuronami.guide.data.FileSettings.Preset visual = bookFile.preset(presetName);
            if (visual != null) {
                if (visual.shape() != null && !visual.shape().isEmpty()) {
                    shape = visual.shape();
                }
                if (visual.size() > 0) {
                    size = Math.max(0.3, visual.size());
                }
            }
            this.shape = shape;
            this.size = size;
            this.optional = o.has("optional") && o.get("optional").isJsonPrimitive() && o.get("optional").getAsBoolean();
            this.readByDefault = ProgressModel.boolOf(o, "read_by_default");
            this.cost = PackNumbers.intOr(o.get("cost"), 0);
            this.flexible = flexible(o, ch);
            this.sequentialTasks = ProgressModel.boolOr(o, "sequential_tasks", ch.defaultSequentialTasks);
            this.repeatable = ProgressRules.repeatable(o);
            JsonObject ex = obj(o, "exclusive");
            this.exclusive = ex.has("group") || !arr(o, "exclusive_with").isEmpty();
            boolean excluded = false;
            for (JsonElement e : arr(o, "rewards")) {
                if (e.isJsonObject() && ProgressModel.boolOf(e.getAsJsonObject(), "exclude_from_claim_all")) {
                    excluded = true;
                    break;
                }
            }
            this.excludeFromClaimAll = excluded;
            JsonObject req = obj(o, "requires");
            for (JsonElement r : arr(req, "nodes")) {
                requires.add(r.getAsString());
                requireKeys.add(ch.keyOf(r.getAsString()));
            }
            JsonObject vis = obj(o, "visibility");
            this.hideDetailsUntilStartable = vis.has("hide_details_until_startable") ? vis.get("hide_details_until_startable").getAsBoolean()
                    : ch.hideDetailsByDefault;
            this.hideTextUntilComplete = vis.has("hide_text_until_complete") && vis.get("hide_text_until_complete").getAsBoolean();
            JsonObject lines = obj(o, "lines");
            this.hideLinesToRequired = lines.has("hide_to_deps") && lines.get("hide_to_deps").getAsBoolean();
            this.hideLinesToDependents = lines.has("hide_to_dependents") && lines.get("hide_to_dependents").getAsBoolean();
            boolean repeatFlag = o.has("repeat")
                    && !(o.get("repeat").isJsonPrimitive() && !o.get("repeat").getAsBoolean());
            boolean consumeFlag = ProgressModel.boolOf(ch.defaults, "consume_items")
                    || m.fileSettingsFor(ch.bookId).consumeItems;
            readTasks(m, arr(o, "tasks"), repeatFlag, consumeFlag, tasks);
            boolean[] hasChoiceReward = new boolean[1];
            readRewards(m, arr(o, "rewards"), rewards, rewardIndices, rewardSource, rewardCopy,
                    rewardLines, choice, hasChoiceReward);
            this.choiceReward = hasChoiceReward[0];
            readExtraStages(m, o, repeatFlag, consumeFlag, stages);
            IconSpec custom = iconSpec(o.get("icon"), ch.namespace);
            boolean drawn = custom.texture != null || custom.entity != null;
            ItemStack ic = drawn ? ItemStack.EMPTY : stack(o.get("icon"));
            // a task kept for a missing mod says nothing about the quest, so the icon and title come from a shown task
            Task first = firstShownTask();
            this.iconTask = ic.isEmpty() && !drawn && first != null && first.filter != null ? first : null;
            if (ic.isEmpty() && !drawn && this.iconTask == null && first != null) {
                ic = first.icon();
            }
            this.icon = ic;
            // B-3 codex unknown placeholder & conditional stamps
            JsonElement unkIconEl = o.get("unknown_icon");
            IconSpec unkCustom = unkIconEl == null ? IconSpec.NONE : iconSpec(unkIconEl, ch.namespace);
            boolean unkDrawn = unkCustom.texture != null || unkCustom.entity != null;
            this.unknownIconTexture = unkCustom.texture;
            this.unknownIconEntity = unkCustom.entity;
            this.unknownIcon = unkIconEl == null || unkDrawn ? ItemStack.EMPTY : stack(unkIconEl);
            String unkWhenStr = o.has("unknown_when") && o.get("unknown_when").isJsonPrimitive()
                    && o.get("unknown_when").getAsJsonPrimitive().isString()
                    ? o.get("unknown_when").getAsString().strip() : null;
            this.unknownWhen = unkWhenStr == null || unkWhenStr.isEmpty() ? null : unkWhenStr;
            String rawUnkTitle = inlineText(o, "unknown_title");
            this.unknownTitle = rawUnkTitle == null || rawUnkTitle.isBlank() ? null
                    : parseText(resolveMarkdownLangKeys(resolveKeyOrLiteral(rawUnkTitle, m::translate), m::translate));
            this.stamps = EntryCodex.parseStamps(o);
            // node "toast" overrides the chapter default; both default to on
            JsonElement toastFlag = o.has("toast") ? o.get("toast") : ch.defaults.get("toast");
            this.toast = !(toastFlag != null && toastFlag.isJsonPrimitive()
                    && toastFlag.getAsJsonPrimitive().isBoolean() && !toastFlag.getAsBoolean());
            String base = "progression." + ch.namespace + "." + ch.path + "." + id;
            Component fallbackTitle = o.has("title") && o.get("title").isJsonPrimitive()
                    ? parseText(resolveKeyOrLiteral(o.get("title").getAsString(), m::translate))
                    : first != null ? first.name() : Component.literal(id);
            // text written into the node wins over the translation key the overlay replaced it with: the editor keeps
            // the pack's key in the overlay but shows the text the author just typed
            String inlineTitle = inlineText(o, "title");
            this.title = inlineTitle != null
                    ? parseText(resolveMarkdownLangKeys(resolveKeyOrLiteral(inlineTitle, m::translate), m::translate))
                    : m.component(base + ".title", fallbackTitle);
            String inlineSubtitle = inlineText(o, "subtitle");
            String sub = inlineSubtitle != null ? inlineSubtitle : m.lookup(base + ".subtitle");
            this.subtitle = sub == null ? null
                    : parseText(resolveMarkdownLangKeys(resolveKeyOrLiteral(sub, m::translate), m::translate));
            boolean explicitBlankGoal = o.has("goal") && o.get("goal").isJsonPrimitive()
                    && o.get("goal").getAsJsonPrimitive().isString()
                    && o.get("goal").getAsString().isBlank();
            String resolvedGoal = ClientText.resolveNodeGoal(inlineText(o, "goal"), explicitBlankGoal,
                    ch.namespace, ch.path, id, m::translate);
            Component parsedGoal = resolvedGoal == null ? null : parseText(resolvedGoal);
            this.goal = parsedGoal != null && !parsedGoal.getString().isBlank() ? parsedGoal : null;
            String inlineFlavor = inlineText(o, "flavor");
            String flavorText = inlineFlavor != null ? inlineFlavor : m.lookup(base + ".flavor");
            Component parsedFlavor = flavorText == null || flavorText.isBlank() ? null
                    : parseText(resolveMarkdownLangKeys(resolveKeyOrLiteral(flavorText, m::translate), m::translate));
            this.flavor = parsedFlavor != null && !parsedFlavor.getString().isBlank() ? parsedFlavor : null;
            String inlineFlavorBy = inlineText(o, "flavor_by");
            String flavorByText = inlineFlavorBy != null ? inlineFlavorBy : m.lookup(base + ".flavor_by");
            Component parsedFlavorBy = flavorByText == null || flavorByText.isBlank() ? null
                    : parseText(resolveMarkdownLangKeys(resolveKeyOrLiteral(flavorByText, m::translate), m::translate));
            this.flavorBy = parsedFlavorBy != null && !parsedFlavorBy.getString().isBlank() ? parsedFlavorBy : null;
            String inlineDescription = inlineText(o, "description");
            String d = inlineDescription != null ? inlineDescription : m.lookup(base + ".desc");
            if (d != null) {
                d = resolveMarkdownLangKeys(resolveKeyOrLiteral(d, m::translate), m::translate);
            }
            // Pufferfish descriptions are JSON text components ({"translate": ..., "fallback": ...}) and FTB Quests
            // keeps one description as an array of lines: resolve each line that is entirely JSON on its own, so a
            // plain line next to a component line still reads as written and the component's clicks survive
            if (d != null) {
                d = FtbText.resolveJsonLines(d, line -> {
                    var level = Minecraft.getInstance().level;
                    Component c = fromJsonComponent(line,
                            level != null ? level.registryAccess() : net.minecraft.core.RegistryAccess.EMPTY);
                    return c == null ? null : FtbText.componentMarkup(c);
                });
            }
            if (d != null) {
                // the book's page macros first, then its templates; both are plain-text rewrites of the description
                d = PageMacros.expand(d, m.bookMeta(ch.bookId).macros());
                var resources = Minecraft.getInstance().getResourceManager();
                d = PageTemplates.expand(d, templateId -> TemplateFiles.load(resources, templateId));
            }
            this.descriptionText = d == null ? "" : d;
            this.description = d == null ? List.of() : FtbText.descriptionLines(d);
            double scale = o.has("icon_scale") && o.get("icon_scale").isJsonPrimitive()
                    && o.get("icon_scale").getAsJsonPrimitive().isNumber() ? o.get("icon_scale").getAsDouble() : 1;
            this.iconScale = clamp(scale, 0.25, 4);
            this.detailWidth = Math.max(0, PackNumbers.intOr(o.get("detail_width"), ch.defaultDetailWidth));
            this.hideLockIcon = vis.has("hide_lock_icon") && vis.get("hide_lock_icon").isJsonPrimitive()
                    && vis.get("hide_lock_icon").getAsBoolean();
            this.hasReachedWhen = ProgressModel.boolOf(o, "has_reached_when");
            JsonElement recipe = o.get("hide_from_recipe_viewer");
            this.hideFromRecipeViewer = recipe != null && recipe.isJsonPrimitive() && !recipe.getAsString().isBlank()
                    ? truth(recipe) : null;
            this.guidePage = o.has("guide_page") && o.get("guide_page").isJsonPrimitive()
                    ? o.get("guide_page").getAsString() : "";
            this.pageType = o.has("page_type") && o.get("page_type").isJsonPrimitive()
                    ? o.get("page_type").getAsString() : "";
            JsonElement pageDataJson = o.get("page_data");
            this.pageData = pageDataJson != null && pageDataJson.isJsonObject()
                    ? (CompoundTag) tagOf(pageDataJson) : new CompoundTag();
            this.preset = o.has("preset") && o.get("preset").isJsonPrimitive()
                    ? o.get("preset").getAsString() : "";
            this.iconTexture = custom.texture;
            this.iconEntity = custom.entity;
        }

        /** JSON to NBT for {@code page_data}: objects nest as compounds, arrays as one typed list, scalars as their
         *  own tag kinds (numbers keep int/long/double by width). Anything else becomes an empty string tag, so a
         *  malformed field never breaks the node. */
        private static Tag tagOf(JsonElement element) {
            return tagOf(element, 0);
        }

        private static Tag tagOf(JsonElement element, int depth) {
            if (element != null && !element.isJsonNull() && depth > 32) {
                return StringTag.valueOf("");
            }
            if (element == null || element.isJsonNull()) {
                return StringTag.valueOf("");
            }
            if (element.isJsonObject()) {
                CompoundTag compound = new CompoundTag();
                for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                    compound.put(entry.getKey(), tagOf(entry.getValue(), depth + 1));
                }
                return compound;
            }
            if (element.isJsonArray()) {
                JsonArray array = element.getAsJsonArray();
                ListTag list = new ListTag();
                boolean numbers = !array.isEmpty();
                boolean wide = false;
                boolean fractional = false;
                for (JsonElement child : array) {
                    if (!child.isJsonPrimitive() || !child.getAsJsonPrimitive().isNumber()) {
                        numbers = false;
                        break;
                    }
                    String raw = child.getAsString();
                    if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
                        fractional = true;
                    } else {
                        try {
                            long value = child.getAsLong();
                            if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
                                wide = true;
                            }
                        } catch (RuntimeException ignored) {
                            fractional = true;
                        }
                    }
                }
                for (JsonElement child : array) {
                    if (numbers) {
                        list.add(fractional ? DoubleTag.valueOf(child.getAsDouble())
                                : wide ? LongTag.valueOf(child.getAsLong())
                                : IntTag.valueOf(child.getAsInt()));
                    } else if (child.isJsonPrimitive() && child.getAsJsonPrimitive().isNumber()) {
                        list.add(StringTag.valueOf(child.getAsString()));
                    } else {
                        list.add(tagOf(child, depth + 1));
                    }
                }
                return list;
            }
            var primitive = element.getAsJsonPrimitive();
            if (primitive.isBoolean()) {
                return ByteTag.valueOf(primitive.getAsBoolean() ? (byte) 1 : (byte) 0);
            }
            if (primitive.isNumber()) {
                String raw = primitive.getAsString();
                if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
                    return DoubleTag.valueOf(primitive.getAsDouble());
                }
                try {
                    long value = primitive.getAsLong();
                    return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE
                            ? IntTag.valueOf((int) value) : LongTag.valueOf(value);
                } catch (RuntimeException ignored) {
                    return DoubleTag.valueOf(primitive.getAsDouble());
                }
            }
            return StringTag.valueOf(primitive.getAsString());
        }

        /**
         * Title, tasks, rewards, choice and body in one normalised string. Names are translated, so the string is kept
         * per language and built again after the player switches language, not on every key press.
         */
        public String searchText() {
            String language = Minecraft.getInstance().getLanguageManager().getSelected();
            if (searchText == null || !language.equals(searchLanguage)) {
                searchText = GuideSearch.nodeSearchText(title.getString(),
                        tasks.stream().filter(t -> !t.skipped).map(t -> t.name().getString()).toList(),
                        rewards.stream().map(r -> r.getHoverName().getString()).toList(),
                        choice.stream().map(r -> r.getHoverName().getString()).toList(),
                        descriptionText);
                String liveDesc = GuideSearch.flatten(descriptionText, PageTargets::resolveLiveItemName);
                if (!liveDesc.isEmpty()) {
                    searchText = searchText + " " + liveDesc;
                }
                if (flavor != null) {
                    searchText = searchText + " " + GuideSearch.flatten(flavor.getString(), PageTargets::resolveLiveItemName);
                }
                if (flavorBy != null) {
                    searchText = searchText + " " + GuideSearch.flatten(flavorBy.getString(), PageTargets::resolveLiveItemName);
                }
                searchLanguage = language;
            }
            return searchText;
        }

        /**
         * Whether the server asks for a pick before this node pays anything out (the same rule as choiceMissing).
         *
         * @return true when one of the node's rewards is a choice table
         */
        public boolean needsChoice() {
            return choiceReward;
        }

        /** The same rule as {@link ProgressRules#flexible}: node value, else the chapter default. */
        private static boolean flexible(JsonObject o, Chapter ch) {
            if (ProgressModel.boolOf(o, "tasks_ignore_requires")) {
                return true;
            }
            String mode = o.has("progression_mode") && o.get("progression_mode").isJsonPrimitive()
                    ? o.get("progression_mode").getAsString() : "default";
            if (mode.equals("default") && ch.defaults.has("progression_mode")
                    && ch.defaults.get("progression_mode").isJsonPrimitive()) {
                mode = ch.defaults.get("progression_mode").getAsString();
            }
            return mode.equals("flexible");
        }

        /** The first task the screen draws: one kept for a mod that is not here has nothing to say about the quest. */
        private Task firstShownTask() {
            for (Task t : tasks) {
                if (!t.skipped) {
                    return t;
                }
            }
            return null;
        }

        private static void readTasks(ClientModel m, JsonArray tasksJson, boolean repeat, boolean consume,
                                      List<Task> into) {
            for (JsonElement t : tasksJson) {
                if (t.isJsonObject()) {
                    into.add(new Task(m, t.getAsJsonObject(), repeat, consume));
                }
            }
        }

        /**
         * One stage's rewards as the strip draws them. {@code rewardSource} and {@code rewardCopy} are kept only for the
         * first stage (the node's own list); a later stage passes null and keeps its icons and lines alone.
         */
        private static void readRewards(ClientModel m, JsonArray rewardArray, List<ItemStack> rewards,
                                        List<Integer> rewardIndices, List<JsonObject> rewardSource,
                                        List<JsonObject> rewardCopy, List<String> rewardLines,
                                        List<ItemStack> choice, boolean[] hasChoiceReward) {
            for (int ri = 0; ri < rewardArray.size(); ri++) {
                JsonElement r = rewardArray.get(ri);
                if (!r.isJsonObject()) {
                    continue;
                }
                JsonObject ro = r.getAsJsonObject();
                if (com.kuronami.guide.progress.UnmappedTypes.rewardSkipped(ro)) {
                    // kept by an import for a mod that is not here: it pays nothing, so it is not listed either
                    continue;
                }
                String type = ro.has("type") ? ro.get("type").getAsString() : "";
                // a choice table is a pick before claim, not a reward of its own: an icon on it is only for display and
                // must not turn it into a plain item (2026-10-20 review)
                if (type.equals("table") && (ro.has("mode") ? ro.get("mode").getAsString() : "random").equals("choice")) {
                    hasChoiceReward[0] = true;
                    JsonObject table = ro.has("table") ? obj(m.tables, ro.get("table").getAsString()) : new JsonObject();
                    for (JsonElement en : arr(table, "entries")) {
                        JsonObject rw = en.isJsonObject() ? obj(en.getAsJsonObject(), "reward") : new JsonObject();
                        choice.add(rw.has("item") ? stack(rw.get("item")) : new ItemStack(Items.EXPERIENCE_BOTTLE));
                    }
                    continue;
                }
                // any reward may name its own icon (FTB Quests reward icons; command rewards have nothing else to show)
                ItemStack own = ro.has("icon") ? stack(ro.get("icon")) : ItemStack.EMPTY;
                if (!own.isEmpty()) {
                    addReward(own, ri, ro, rewards, rewardIndices, rewardSource, rewardCopy);
                    continue;
                }
                switch (type) {
                    case "trophy" -> {
                        ItemStack t = trophyPreview(ro.has("trophy") ? ro.get("trophy").getAsString() : "");
                        if (!t.isEmpty()) {
                            addReward(t, ri, ro, rewards, rewardIndices, rewardSource, rewardCopy);
                        }
                    }
                    case "item" -> addReward(stack(ro.get("item")), ri, ro, rewards, rewardIndices,
                            rewardSource, rewardCopy);
                    case "xp", "xp_levels" -> addReward(new ItemStack(Items.EXPERIENCE_BOTTLE, Math.max(1, Math.min(64,
                            PackNumbers.intOr(ro.get("amount"), 1)))), ri, ro, rewards, rewardIndices,
                            rewardSource, rewardCopy);
                    case "value" -> rewardLines.add(valueLine(ro.has("value") ? ro.get("value").getAsString() : "",
                            ro.get("amount")));
                    case "table" -> {
                        addReward(new ItemStack(Items.CHEST), ri, ro, rewards, rewardIndices, rewardSource, rewardCopy);
                        // the table's own title, unless the author hid it: the chest icon alone says nothing about
                        // which table this reward rolls (2026-10-22, p6-editor)
                        JsonObject table = ro.has("table") ? obj(m.tables, ro.get("table").getAsString())
                                : new JsonObject();
                        boolean hidden = table.has("hide_tooltip")
                                && table.get("hide_tooltip").getAsJsonPrimitive().isBoolean()
                                && table.get("hide_tooltip").getAsBoolean();
                        if (!hidden && table.has("title") && table.get("title").isJsonPrimitive()) {
                            String title = table.get("title").getAsString();
                            if (!title.isBlank()) {
                                // a title may be a lang key; the map reads it in the client's own language, and a title
                                // that is ordinary text comes back unchanged
                                String translated = m.lookup(title);
                                rewardLines.add(parseText(translated != null ? translated : title).getString());
                            }
                        }
                    }
                    case "attribute" -> rewardLines.add(attributeLine(ro));
                    default -> {
                        // a reward type another mod registered has no icon of its own: it gets a slot when that mod
                        // says how it looks (api/client), the paper standing in until the display names an icon
                        if (GuideClientApi.hasRewardDisplay(type)) {
                            addReward(new ItemStack(Items.PAPER), ri, ro, rewards, rewardIndices,
                                    rewardSource, rewardCopy);
                        }
                    }
                }
            }
        }

        private static void addReward(ItemStack stack, int index, JsonObject source, List<ItemStack> rewards,
                                      List<Integer> rewardIndices, List<JsonObject> rewardSource,
                                      List<JsonObject> rewardCopy) {
            rewards.add(stack);
            rewardIndices.add(index);
            if (rewardSource != null) {
                rewardSource.add(source);
                rewardCopy.add(null);
            }
        }

        /** The stages after the first, in order; {@code ranks[0]} only repeats stage 0's cost and rewards. */
        private static void readExtraStages(ClientModel m, JsonObject o, boolean repeat, boolean consume,
                                            List<StageData> into) {
            JsonArray ranks = arr(o, "ranks");
            for (int i = 1; i < ranks.size(); i++) {
                JsonElement e = ranks.get(i);
                if (!e.isJsonObject()) {
                    continue;
                }
                JsonObject rank = e.getAsJsonObject();
                StageData stage = new StageData();
                readTasks(m, arr(rank, "tasks"), repeat, consume, stage.tasks);
                boolean[] hasChoice = new boolean[1];
                readRewards(m, arr(rank, "rewards"), stage.rewards, stage.rewardIndices, null, null,
                        stage.rewardLines, stage.choice, hasChoice);
                stage.choiceReward = hasChoice[0];
                into.add(stage);
            }
        }

        /** One stage after the first: the tasks it asks for and the rewards it pays. */
        private static final class StageData {
            final List<Task> tasks = new ArrayList<>();
            final List<ItemStack> rewards = new ArrayList<>();
            final List<Integer> rewardIndices = new ArrayList<>();
            final List<String> rewardLines = new ArrayList<>();
            final List<ItemStack> choice = new ArrayList<>();
            boolean choiceReward;
        }

        /** How many stages this node has, at least 1. */
        public int stageCount() {
            return 1 + stages.size();
        }

        private StageData stageData(int stage) {
            return stage > 0 && stage <= stages.size() ? stages.get(stage - 1) : null;
        }

        /** The tasks the given stage asks for; stage 0, a v1 node and an out-of-range stage answer the node's own. */
        public List<Task> tasksForStage(int stage) {
            StageData extra = stageData(stage);
            return extra == null ? tasks : extra.tasks;
        }

        public List<ItemStack> rewardsForStage(int stage) {
            StageData extra = stageData(stage);
            return extra == null ? rewards : extra.rewards;
        }

        public List<Integer> rewardIndicesForStage(int stage) {
            StageData extra = stageData(stage);
            return extra == null ? rewardIndices : extra.rewardIndices;
        }

        public List<String> rewardLinesForStage(int stage) {
            StageData extra = stageData(stage);
            return extra == null ? rewardLines : extra.rewardLines;
        }

        public List<ItemStack> choiceForStage(int stage) {
            StageData extra = stageData(stage);
            return extra == null ? choice : extra.choice;
        }

        public boolean choiceRewardForStage(int stage) {
            StageData extra = stageData(stage);
            return extra == null ? choiceReward : extra.choiceReward;
        }

        /**
         * The reward as the pack wrote it, for a given stage. Only stage 0 keeps the original objects; the later stages
         * are read from their rank and their JSON is not kept, so they answer null (a later stage's fixed rewards show
         * by their item alone).
         *
         * @param stage  the stage, clamped by the caller
         * @param index  the entry's position in {@link #rewardsForStage(int)}
         * @return the copy for stage 0, or null
         */
        public JsonObject rewardJsonForStage(int stage, int index) {
            return stage == 0 ? rewardJson(index) : null;
        }

        /**
         * The reward as the pack wrote it, for {@link com.kuronami.guide.api.client.GuideClientApi}. The object
         * is a copy made the first time it is asked for, so a book no addon styles pays nothing for it, and changing
         * the copy changes nothing in the book.
         *
         * @param index the entry's position in {@link #rewards}
         * @return the copy, or null when no reward sits at that position
         */
        public JsonObject rewardJson(int index) {
            if (index < 0 || index >= rewardSource.size()) {
                return null;
            }
            JsonObject copy = rewardCopy.get(index);
            if (copy == null) {
                JsonObject source = rewardSource.get(index);
                copy = source == null ? new JsonObject() : source.deepCopy();
                rewardCopy.set(index, copy);
            }
            return copy;
        }

        private static String attributeLine(JsonObject ro) {
            String attr = ro.has("attribute") ? ro.get("attribute").getAsString() : "?";
            double v = num(ro, "value");
            String op = ro.has("operation") ? ro.get("operation").getAsString() : "addition";
            String name = attr.substring(attr.indexOf(':') + 1).replace('_', ' ').replace('.', ' ');
            boolean pct = !op.equals("addition") && !op.equals("add_value");
            String num = pct ? String.format(Locale.ROOT, "%+.0f%%", v * 100) : String.format(Locale.ROOT, "%+.1f", v).replace(".0", "");
            return num + " " + name;
        }

        /** A value reward as one line: {@code +3 insight}, or {@code +1-3 insight} when the amount is a range. */
        private static String valueLine(String name, JsonElement amount) {
            String label = name;
            int colon = label.lastIndexOf(':');
            if (colon >= 0) {
                label = label.substring(colon + 1);
            }
            label = label.replace('_', ' ');
            Amount a = Amount.of(amount);
            String num;
            if (a.ranged() && a.max() != Long.MAX_VALUE && a.max() > a.min()) {
                num = "+" + a.min() + "-" + a.max();
            } else if (a.ranged() && a.max() == Long.MAX_VALUE && a.min() > 0) {
                num = "+" + a.min() + "+";
            } else {
                num = "+" + a.min();
            }
            return label.isBlank() ? num : num + " " + label;
        }
    }

    /** A preset name written directly into the node, read before the final fields exist. */
    private static String presetOf(JsonObject o) {
        return o.has("preset") && o.get("preset").isJsonPrimitive() ? o.get("preset").getAsString() : "";
    }

    /**
     * A drawn or entity icon ({@code {"type": "texture", ...}} / {@code {"type": "entity", ...}}) written by the
     * importer for FTB Quests' custom icon item. {@code texture} wins when both are present.
     */
    record IconSpec(Identifier texture, Identifier entity) {
        static final IconSpec NONE = new IconSpec(null, null);

        static boolean isCustom(JsonElement e) {
            return e != null && e.isJsonObject()
                    && (e.getAsJsonObject().has("type") || e.getAsJsonObject().has("texture"));
        }

        static IconSpec of(JsonElement e, String namespace) {
            if (!isCustom(e)) {
                return NONE;
            }
            JsonObject o = e.getAsJsonObject();
            String type = o.has("type") && o.get("type").isJsonPrimitive() ? o.get("type").getAsString() : "";
            if (type.equals("texture") || (type.isEmpty() && o.has("texture"))) {
                return new IconSpec(texturePath(o, namespace), null);
            }
            if (type.equals("entity")) {
                String id = first(o, "entity", "id");
                Identifier rl = id.isEmpty() ? null : Identifier.tryParse(id);
                return new IconSpec(null, rl);
            }
            return NONE;
        }

        private static String first(JsonObject o, String... keys) {
            for (String key : keys) {
                if (o.has(key) && o.get(key).isJsonPrimitive()) {
                    return o.get(key).getAsString();
                }
            }
            return "";
        }

        private static Identifier texturePath(JsonObject o, String namespace) {
            String path = first(o, "texture", "id", "path");
            if (path.isBlank()) {
                return null;
            }
            Identifier rl = Identifier.tryParse(path.contains(":") ? path : namespace + ":" + path);
            if (rl == null) {
                return null;
            }
            String p = rl.getPath();
            if (!p.endsWith(".png")) {
                p = p + ".png";
            }
            if (!p.startsWith("textures/")) {
                p = "textures/" + p;
            }
            return Identifier.fromNamespaceAndPath(rl.getNamespace(), p);
        }
    }

    static IconSpec iconSpec(JsonElement e, String namespace) {
        return IconSpec.of(e, namespace);
    }

    /** A JSON true/false or their strings, as the overlay's tri-state enum writes them. */
    static boolean truth(JsonElement e) {
        return e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : Boolean.parseBoolean(e.getAsString());
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    /** One item every second from a list, the way FTB Quests steps through a filter's items. */
    static ItemStack cycle(List<ItemStack> items) {
        if (items.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return items.get((int) ((net.minecraft.util.Util.getMillis() / 1000L) % items.size()));
    }

    public static final class Task {
        public final String type;
        /** The item to collect for item tasks; empty for every other type and for smart filters (see {@link #filter}). */
        public final ItemStack item;
        /**
         * An FTB Filter System smart filter ("any log", "one of these three parts"), or null. FTB Quests shows such a
         * task and its quest with an icon that steps through the items the filter takes; so does {@link #icon()}.
         */
        public final com.kuronami.guide.progress.ItemFilter filter;
        /** The item (or tag/filter) plus the component check of FTB Quests' {@code match_components}. */
        private final com.kuronami.guide.progress.ItemRequirement requirement;
        public final long count;
        /** Item tasks that take the items (a Submit button) instead of checking the inventory. */
        public final boolean consume;
        public final boolean optional;
        /**
         * Kept by an import for a mod that is not here: the server neither counts it nor shows it, so the screen draws
         * no row for it (the row keeps its position, because the client sends the list index as the task index).
         */
        public final boolean skipped;
        /** What the row shows: the target (mob, advancement, biome...) rather than just the kind of task. */
        private ItemStack icon;
        private Component name;
        /** Advancements reach the client after the bundle (first server tick), so their text is looked up again later. */
        private final JsonObject source;
        /** A copy of {@link #source} for a display addon, made the first time one asks. */
        private JsonObject jsonCopy;
        private boolean resolved;
        private final boolean authorTitle;

        Task(ClientModel m, JsonObject o, boolean repeatable, boolean chapterConsume) {
            this.type = o.has("type") ? o.get("type").getAsString() : "";
            // same rule as ProgressRules.consumes: repeatable quests take their items, else quest -> chapter -> file
            boolean take = o.has("consume") && o.get("consume").isJsonPrimitive()
                    ? o.get("consume").getAsBoolean() : chapterConsume;
            this.consume = (type.equals("item") && (repeatable || take)) || type.equals("xp");
            this.optional = o.has("optional") && o.get("optional").isJsonPrimitive() && o.get("optional").getAsBoolean();
            this.skipped = com.kuronami.guide.progress.UnmappedTypes.taskSkipped(o);
            String fx = type.equals("item") && o.has("item") && o.get("item").isJsonObject()
                    ? com.kuronami.guide.progress.ItemFilter.filterExpression(o.getAsJsonObject("item")) : null;
            this.filter = fx == null ? null : com.kuronami.guide.progress.ItemFilter.parse(fx);
            this.requirement = com.kuronami.guide.progress.ItemRequirement.of(o);
            this.item = filter != null ? ItemStack.EMPTY : type.equals("item") && o.has("item") ? stack(o.get("item")) : ItemStack.EMPTY;
            JsonObject it = o.has("item") && o.get("item").isJsonObject() ? o.getAsJsonObject("item") : new JsonObject();
            this.count = ProgressRules.target(o);
            this.source = o;
            TaskText.Shown shown = TaskText.describe(type, o, item);
            ItemStack explicitIcon = o.has("icon") ? stack(o.get("icon")) : ItemStack.EMPTY;
            this.icon = !explicitIcon.isEmpty() ? explicitIcon : shown.icon();
            // a title written by the pack author wins (FTB Quests task titles, from the quest or its lang files)
            Component title = null;
            if (o.has("text")) {
                String t = m.lookup(o.get("text").getAsString() + ".title");
                title = t == null ? null : parseText(t);
            }
            if (title == null && o.has("title") && o.get("title").isJsonPrimitive()) {
                title = parseText(o.get("title").getAsString());
            }
            this.name = title != null ? title : shown.name();
            this.authorTitle = title != null;
            this.resolved = !type.equals("advancement") || shown.resolved();
        }

        public ItemStack icon() {
            resolve();
            if (filter != null && !source.has("icon")) {
                return shown();
            }
            return icon;
        }

        /** The item this task stands for right now: its item, or for a smart filter the one its icon is showing. */
        public ItemStack shown() {
            return filter == null ? item : cycle(filter.examples());
        }

        /** Whether a stack counts for this item task. */
        public boolean matches(ItemStack st) {
            var level = Minecraft.getInstance().level;
            return requirement.matches(st, level == null ? null : level.registryAccess());
        }

        public Component name() {
            resolve();
            return name;
        }

        /**
         * The task as the pack wrote it, for {@link com.kuronami.guide.api.client.GuideClientApi}. The object is
         * a copy made the first time it is asked for, and changing it changes nothing in the book.
         */
        public JsonObject json() {
            if (jsonCopy == null) {
                jsonCopy = source == null ? new JsonObject() : source.deepCopy();
            }
            return jsonCopy;
        }

        /** The item matcher as written ({@code id}, {@code #tag}, or {@code ~filter}); empty when the task names none. */
        public String itemSpec() {
            return requirement.spec();
        }

        /** The task's item JSON with its components, for the viewer's display stack. */
        public String viewerItemJson() {
            return requirement.itemJson();
        }

        /** The component mode of the task ({@code NONE}, {@code FUZZY}, {@code STRICT}). */
        public String viewerMatchMode() {
            return requirement.matchMode();
        }

        private void resolve() {
            if (resolved) {
                return;
            }
            TaskText.Shown shown = TaskText.describe(type, source, item);
            if (shown.resolved()) {
                resolved = true;
                if (!source.has("icon")) {
                    icon = shown.icon();
                }
                if (!authorTitle) {
                    name = shown.name();
                }
            }
        }
    }

    /**
     * One picture behind a chapter's map (2026-10-18, after Thaumaturge's research book). A chapter has any number,
     * drawn bottom first, so one picture gives a still backdrop and two or more give depth as the map moves.
     * <ul>
     *     <li>{@code texture}: the picture, a full texture path ({@code ns:textures/gui/backgrounds/x.png}).</li>
     *     <li>{@code speed}: how far it moves with the map, 1 = with the map, 0 = not at all (default 0.5, kept in -1..1).
     *     Zooming follows the same share.</li>
     *     <li>{@code tile}: repeat the picture to fill the view (default true); false stretches one copy over it.</li>
     *     <li>{@code size}: the picture's width on screen in GUI pixels at zoom 1 (default: its pixel width).</li>
     *     <li>{@code alpha}: 0..1 (default 1).</li>
     * </ul>
     * {@code "background": "ns:textures/..."} is short for one layer that stays still; {@code {"layers": [...]}} lists
     * them; a single {@code {"texture": ..., "fit": ...}} is one still layer. Pictures come from resources, so a resource pack can replace any of them.
     */
    public record BackgroundLayer(Identifier texture, float speed, boolean tile, float size, float alpha) {

        static void read(JsonElement e, List<BackgroundLayer> into) {
            if (e == null) {
                return;
            }
            if (e.isJsonPrimitive()) {
                Identifier id = Identifier.tryParse(e.getAsString());
                if (id != null) {
                    into.add(new BackgroundLayer(id, 0, true, 0, 1));
                }
                return;
            }
            if (!e.isJsonObject()) {
                return;
            }
            JsonObject single = e.getAsJsonObject();
            JsonElement layers = single.get("layers");
            if ((layers == null || !layers.isJsonArray()) && single.has("texture") && single.get("texture").isJsonPrimitive()) {
                // one still picture, as the Pufferfish's Skills import writes it ("fit": "tile" or a stretch)
                Identifier id = Identifier.tryParse(single.get("texture").getAsString());
                if (id != null) {
                    boolean tile = !single.has("fit") || !single.get("fit").isJsonPrimitive() || single.get("fit").getAsString().equals("tile");
                    into.add(new BackgroundLayer(id, 0, tile, 0, 1));
                }
                return;
            }
            if (layers == null || !layers.isJsonArray()) {
                return;
            }
            for (JsonElement l : layers.getAsJsonArray()) {
                if (!l.isJsonObject() || !l.getAsJsonObject().has("texture") || !l.getAsJsonObject().get("texture").isJsonPrimitive()) {
                    continue;
                }
                JsonObject o = l.getAsJsonObject();
                Identifier id = Identifier.tryParse(o.get("texture").getAsString());
                if (id == null) {
                    continue;
                }
                into.add(new BackgroundLayer(id, Math.max(-1, Math.min(1, num(o, "speed", 0.5f))), !o.has("tile") || !o.get("tile").isJsonPrimitive() || !o.get("tile").getAsJsonPrimitive().isBoolean() || o.get("tile").getAsBoolean(),
                        num(o, "size", 0), Math.max(0, Math.min(1, num(o, "alpha", 1)))));
            }
        }

        private static float num(JsonObject o, String key, float fallback) {
            return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isNumber()
                    ? (float) PackNumbers.coordinate(o.get(key).getAsFloat()) : fallback;
        }
    }

    public static final class Decoration {
        public final Identifier image;
        public final double x;
        public final double y;
        public final double w;
        public final double h;
        public final double rotation;
        public final int order;
        public final boolean dev;
        /** Shown only once this node (global key) is done; null = always. */
        public final String visibleAfter;
        /** Click: open this node (global key), or open this URL (after the vanilla confirm screen). */
        public final String clickNode;
        public final String clickUrl;
        /** FTB Quests' other click actions: a command, an addon event, or a recipe to look up. */
        public final String clickCommand;
        public final Identifier clickEvent;
        public final Identifier clickRecipe;
        /** Tint (0xRRGGBB) and opacity (0..1) from FTB Quests' color / alpha. */
        public final int color;
        public final float alpha;
        public final List<Component> hover = new ArrayList<>();
        /** FTB Quests' text_on_image: the hover text is drawn on the picture, aligned inside it. */
        public final boolean textOnImage;
        public final String textHAlign;
        public final String textVAlign;
        public final int textInset;
        public final boolean textShadow;

        Decoration(Chapter ch, JsonObject o) {
            Identifier img = null;
            if (o.has("image")) {
                String s = o.get("image").getAsString();
                Identifier rl = Identifier.tryParse(s);
                if (rl != null) {
                    // FTB Quests accepts "ns:block/x" (atlas sprite path) as well as full texture paths
                    img = rl.getPath().endsWith(".png") ? rl : Identifier.fromNamespaceAndPath(rl.getNamespace(), "textures/" + rl.getPath() + ".png");
                }
            }
            this.image = img;
            this.x = num(o, "x");
            this.y = num(o, "y");
            this.w = o.has("w") ? num(o, "w") : 1;
            this.h = o.has("h") ? num(o, "h") : 1;
            this.rotation = num(o, "rotation");
            this.order = PackNumbers.intOr(o.get("order"), 0);
            this.dev = o.has("dev") && o.get("dev").getAsBoolean();
            this.visibleAfter = o.has("visible_after") ? ch.keyOf(o.get("visible_after").getAsString()) : null;
            JsonObject click = obj(o, "click");
            String type = click.has("type") ? click.get("type").getAsString() : "";
            String target = click.has("target") ? click.get("target").getAsString() : "";
            String command = null;
            Identifier event = null;
            Identifier recipe = null;
            String node = type.equals("node") && !target.isEmpty() ? ch.keyOf(target) : null;
            String url = type.equals("url") && (target.startsWith("https://") || target.startsWith("http://")) ? target : null;
            // FTB Quests writes click_action as "type:data"; the imported older shape is {"type","target"}
            if (o.has("click_action") && o.get("click_action").isJsonPrimitive()) {
                String action = o.get("click_action").getAsString();
                int colon = action.indexOf(':');
                String actionType = colon < 0 ? "" : action.substring(0, colon);
                String data = colon < 0 ? "" : action.substring(colon + 1);
                switch (actionType) {
                    case "open_quest" -> node = !data.isEmpty() ? ch.keyOf(data.split("/", 2)[0]) : null;
                    case "open_uri" -> url = data.startsWith("https://") || data.startsWith("http://") ? data : null;
                    case "run_command" -> command = data;
                    case "custom_event" -> event = Identifier.tryParse(data);
                    case "show_recipe" -> recipe = Identifier.tryParse(data);
                    default -> { }
                }
            } else if (o.has("click_action") && o.get("click_action").isJsonObject()) {
                JsonObject a = o.getAsJsonObject("click_action");
                String at = a.has("type") ? a.get("type").getAsString() : "";
                String data = a.has("data") ? a.get("data").getAsString()
                        : a.has("target") ? a.get("target").getAsString() : "";
                switch (at) {
                    case "node", "open_quest" -> node = !data.isEmpty() ? ch.keyOf(data) : null;
                    case "url", "open_uri" -> url = data.startsWith("https://") || data.startsWith("http://") ? data : null;
                    case "run_command" -> command = data;
                    case "custom_event" -> event = Identifier.tryParse(data);
                    case "show_recipe" -> recipe = Identifier.tryParse(data);
                    default -> { }
                }
            } else if (o.has("click") && o.get("click").isJsonPrimitive()) {
                // a hand-written pack may still use the old string form: http(s), #node, custom:event, command:line
                String legacy = o.get("click").getAsString();
                if (legacy.startsWith("http://") || legacy.startsWith("https://")) {
                    url = legacy;
                } else if (legacy.startsWith("#")) {
                    node = ch.keyOf(legacy.substring(1));
                } else if (legacy.startsWith("custom:")) {
                    event = Identifier.tryParse(legacy.substring(7));
                } else if (legacy.startsWith("command:")) {
                    command = legacy.substring(8);
                }
            }
            this.clickNode = node;
            this.clickUrl = url;
            this.clickCommand = command;
            this.clickEvent = event;
            this.clickRecipe = recipe;
            this.color = PackNumbers.intOr(o.get("color"), 0xFFFFFF) & 0xFFFFFF;
            this.alpha = Math.max(0, Math.min(255,
                PackNumbers.intOr(o.get("alpha"), 255))) / 255f;
            this.textOnImage = ProgressModel.boolOf(o, "text_on_image");
            this.textHAlign = o.has("text_h_align") && o.get("text_h_align").isJsonPrimitive()
                    ? o.get("text_h_align").getAsString() : "middle";
            this.textVAlign = o.has("text_v_align") && o.get("text_v_align").isJsonPrimitive()
                    ? o.get("text_v_align").getAsString() : "middle";
            this.textInset = Math.max(0, PackNumbers.intOr(o.get("text_inset"), 0));
            this.textShadow = ProgressModel.boolOf(o, "text_shadow");
            for (JsonElement e : arr(o, "hover")) {
                if (e.isJsonPrimitive()) {
                    String text = e.getAsString();
                    // a pack can put the hover text in its lang file: a key that exists is translated, anything else
                    // stays exactly as written (2026-10-22)
                    hover.add(net.minecraft.locale.Language.getInstance().has(text)
                            ? Component.translatable(text) : parseText(text));
                }
            }
        }
    }

    /** A tile in one chapter that stands for a quest of another chapter; clicking it goes there. */
    public static final class Link {
        public final String node;
        public final double x;
        public final double y;
        public final double size;
        public final String shape;

        Link(Chapter ch, JsonObject o) {
            String ref = o.get("node").getAsString();
            this.node = ref.contains(":") ? ref : ch.keyOf(ref);
            this.x = num(o, "x");
            this.y = num(o, "y");
            this.size = o.has("size") ? Math.max(0.3, num(o, "size")) : ch.defaultSize;
            this.shape = o.has("shape") ? o.get("shape").getAsString() : "";
        }
    }

    /**
     * The trophy as Kuronami's Trophies draws it (its item with the trophy component), so the reward shows the actual
     * trophy before it is claimed. Empty when that mod is not installed.
     */
    static ItemStack trophyPreview(String id) {
        var level = Minecraft.getInstance().level;
        var player = Minecraft.getInstance().player;
        Identifier item = Identifier.fromNamespaceAndPath("kuronami_trophies", "trophy");
        if (id.isEmpty() || level == null || player == null || !BuiltInRegistries.ITEM.containsKey(item)) {
            return ItemStack.EMPTY;
        }
        JsonObject data = new JsonObject();
        data.addProperty("trophy", id);
        com.google.gson.JsonArray uuid = new com.google.gson.JsonArray();
        for (int v : net.minecraft.core.UUIDUtil.uuidToIntArray(player.getUUID())) {
            uuid.add(v);
        }
        data.add("recipient", uuid);
        data.addProperty("name", "");
        data.addProperty("date", "");
        JsonObject components = new JsonObject();
        components.add("kuronami_trophies:trophy", data);
        JsonObject json = new JsonObject();
        json.addProperty("id", item.toString());
        json.addProperty("count", 1);
        json.add("components", components);
        return ItemStack.CODEC.parse(level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE), json)
                .result().orElse(ItemStack.EMPTY);
    }

    static ItemStack stack(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return ItemStack.EMPTY;
        }
        String id = e.isJsonPrimitive() ? e.getAsString() : e.isJsonObject() && e.getAsJsonObject().has("id") ? e.getAsJsonObject().get("id").getAsString() : null;
        if (id == null) {
            return ItemStack.EMPTY;
        }
        Identifier rl = Identifier.tryParse(id);
        if (rl == null) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.getValue(rl);
        if (item == null || item == Items.AIR) {
            return missingStack(id);
        }
        int count = e.isJsonObject()
                ? PackNumbers.intOr(e.getAsJsonObject().get("count"), 1) : 1;
        return new ItemStack(item, Math.max(1, count));
    }

    /**
     * The one missing-content stand-in: an id the pack names but this game does not have (a mod it was written
     * for, or a typo) shows as a barrier named as missing, with the raw id underneath. Every surface that resolves
     * an id draws this instead of nothing, so a broken reference stays visible.
     */
    static ItemStack missingStack(String rawId) {
        ItemStack missing = new ItemStack(Items.BARRIER);
        missing.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                Component.translatable("item.kuronami_guide.missing"));
        missing.set(net.minecraft.core.component.DataComponents.LORE,
                new net.minecraft.world.item.component.ItemLore(List.of(Component.literal(rawId == null ? "" : rawId))));
        return missing;
    }

    /** The missing stand-in for an entity id; same barrier, kept separate so call sites read by what they asked for. */
    static ItemStack missingEntityStack(String rawId) {
        return missingStack(rawId);
    }

    /** Whether a stack is the {@link #missingStack} stand-in (a real barrier item never carries that name). */
    static boolean isMissingStack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.BARRIER)) {
            return false;
        }
        Component name = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        return name != null && name.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translatable
                && "item.kuronami_guide.missing".equals(translatable.getKey());
    }

    static JsonObject obj(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : new JsonObject();
    }

    static JsonArray arr(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray();
    }

    private static double num(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()
                ? PackNumbers.coordinate(e.getAsDouble()) : 0;
    }
}
