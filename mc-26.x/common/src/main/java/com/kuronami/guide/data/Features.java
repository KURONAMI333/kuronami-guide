package com.kuronami.guide.data;

import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

/** What a book, chapter or item offers. A pure reading book turns tasks, rewards and points off. */
public record Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                       boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                       boolean tasks, boolean rewards, boolean points,
                       boolean itemTooltips, boolean viewerTabs, boolean progressBar,
                       boolean recipeEmbeds, boolean sceneControls, boolean sceneMaterials,
                       boolean sceneLayers, boolean sceneReset, boolean sceneTooltip,
                       boolean sceneRotate, boolean sceneExpand, boolean unreadMarks, String pageLayout,
                       String indexLayout, @Nullable Boolean relatedLinks, boolean inventoryButton,
                       boolean softProgress, boolean showGoalHint) {

    public static final Features DEFAULT = new Features(true, true, true, true, true, true, "same_tier", true,
            true, true, true, true, true, true, true, true, false, true, true, true, true, true, true,
            "column", "tree", null, true, false, true);

    /** 既定のプリセットとして対外に公開する名。 */
    public static final String PRESET_QUEST_TREE = "quest_tree";
    public static final String PRESET_GUIDEBOOK = "guidebook";
    public static final String PRESET_MINIMAL = "minimal";

    /** ガイドブック型プリセットのベース値（個別キーが上書きする）。 */
    public static final Features GUIDEBOOK = new Features(
            false, true, true, true, false, false, "same_tier", false, false, false, false,
            false, false, false, true, true, false, true, true, true, true, true, true,
            "spread", "spread", null, true, false, true);
    /** 最小構成プリセットのベース値（個別キーが上書きする）。 */
    public static final Features MINIMAL = new Features(
            false, true, false, false, false, false, "same_tier", false, false, false, false,
            false, false, false, true, false, false, false, false, false, false, false, false,
            "spread", "spread", null, false, false, true);

    /** The form before page and index layouts existed: a plain column page and a tree index. */
    public Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                    boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                    boolean tasks, boolean rewards, boolean points) {
        this(openWithoutBook, bookItem, lookupKey, sign, hud, questWithText, reveal, autoClaim,
                tasks, rewards, points, true, true, true, true, true, false, true, true, true, true,
                true, true, "column", "tree", null, true, false, true);
    }

    /** The form before the feature switches existed: the new switches default on. */
    public Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                    boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                    boolean tasks, boolean rewards, boolean points, String pageLayout,
                    String indexLayout) {
        this(openWithoutBook, bookItem, lookupKey, sign, hud, questWithText, reveal, autoClaim,
                tasks, rewards, points, true, true, true, true, true, false, true, true, true, true,
                true, true, pageLayout, indexLayout, null, true, false, true);
    }

    /** The form before {@code scene_expand} existed: the expanded scene view defaults on. */
    public Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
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
    public Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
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

    /** The form before {@code soft_progress} existed: soft progress guidance defaults off. */
    public Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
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
    public Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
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
    public Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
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

    /**
     * Whether a page shows its related items ("next" and "requires") at its foot: {@code related_links} when
     * written, else on unless the index is the book-tree map, which already shows the neighbours.
     */
    public boolean showRelatedLinks() {
        if (relatedLinks != null) {
            return relatedLinks;
        }
        return !"book_tree".equals(indexLayout);
    }

    public Features {
        // "single" is the old name for a one-page column: keep the value the screens know
        if ("single".equals(pageLayout)) {
            pageLayout = "column";
        }
    }

    public static Features defaults() {
        return DEFAULT;
    }

    /** プリセット名からベース値を作る。未知の名前は {@code null}。 */
    public static Features presetFeatures(String name) {
        if (name == null) {
            return null;
        }
        return switch (name.trim().toLowerCase(java.util.Locale.ROOT)) {
            case PRESET_QUEST_TREE -> DEFAULT;
            case PRESET_GUIDEBOOK -> GUIDEBOOK;
            case PRESET_MINIMAL -> MINIMAL;
            default -> null;
        };
    }

    private static Features presetBase(JsonObject json) {
        if (json == null || !json.has("preset") || json.get("preset").isJsonNull()) {
            return null;
        }
        return presetFeatures(JsonHelp.str(json, "preset"));
    }

    public Features overlay(JsonObject json) {
        if (json == null) {
            return this;
        }
        // preset is an absolute base: individual keys in this same object always win over it
        Features base = presetBase(json);
        Features effective = base != null ? base : this;
        return new Features(
                JsonHelp.boolOr(json, "open_without_book", effective.openWithoutBook),
                JsonHelp.boolOr(json, "book_item", effective.bookItem),
                JsonHelp.boolOr(json, "lookup_key", effective.lookupKey),
                JsonHelp.boolOr(json, "sign", effective.sign),
                JsonHelp.boolOr(json, "hud", effective.hud),
                JsonHelp.boolOr(json, "quest_with_text", effective.questWithText),
                JsonHelp.strOr(json, "reveal", effective.reveal),
                JsonHelp.boolOr(json, "auto_claim", effective.autoClaim),
                JsonHelp.boolOr(json, "tasks", effective.tasks),
                JsonHelp.boolOr(json, "rewards", effective.rewards),
                JsonHelp.boolOr(json, "points", effective.points),
                JsonHelp.boolOr(json, "item_tooltips", effective.itemTooltips),
                JsonHelp.boolOr(json, "viewer_tabs", effective.viewerTabs),
                JsonHelp.boolOr(json, "progress_bar", effective.progressBar),
                JsonHelp.boolOr(json, "recipe_embeds", effective.recipeEmbeds),
                JsonHelp.boolOr(json, "scene_controls", effective.sceneControls),
                JsonHelp.boolOr(json, "scene_materials", effective.sceneMaterials),
                JsonHelp.boolOr(json, "scene_layers", effective.sceneLayers),
                JsonHelp.boolOr(json, "scene_reset", effective.sceneReset),
                JsonHelp.boolOr(json, "scene_tooltip", effective.sceneTooltip),
                JsonHelp.boolOr(json, "scene_rotate", effective.sceneRotate),
                JsonHelp.boolOr(json, "scene_expand", effective.sceneExpand),
                JsonHelp.boolOr(json, "unread_marks", effective.unreadMarks),
                layoutOr(json, "page_layout", effective.pageLayout, "column", "spread", "split", "single", "canvas"),
                layoutOr(json, "index_layout", effective.indexLayout, "tree", "spread", "index", "book_tree"),
                json.has("related_links") && !json.get("related_links").isJsonNull()
                        ? Boolean.valueOf(JsonHelp.boolOr(json, "related_links", true))
                        : effective.relatedLinks,
                JsonHelp.boolOr(json, "inventory_button", effective.inventoryButton),
                JsonHelp.boolOr(json, "soft_progress", effective.softProgress),
                JsonHelp.boolOr(json, "show_goal_hint", effective.showGoalHint));
    }

    /** A layout name the screen knows, or the value already in force: an unknown name never moves the book. */
    private static String layoutOr(JsonObject json, String key, String current, String... known) {
        String value = JsonHelp.str(json, key);
        if (value != null) {
            String named = value.trim();
            for (String candidate : known) {
                if (candidate.equals(named)) {
                    return named;
                }
            }
        }
        return current;
    }

    public static Features of(JsonObject json) {
        return DEFAULT.overlay(json);
    }

    /**
     * 本の features を、トップレベルの preset（{@code bookJson.preset}）→
     * features オブジェクト内の preset → features 個別キーの順で合成する。
     * features オブジェクト自身の preset は絶対ベースとして扱われる。
     */
    public static Features ofBookJson(JsonObject bookJson) {
        if (bookJson == null) {
            return DEFAULT;
        }
        Features base = DEFAULT;
        if (bookJson.has("preset") && !bookJson.get("preset").isJsonNull()) {
            Features named = presetFeatures(JsonHelp.str(bookJson, "preset"));
            if (named != null) {
                base = named;
            }
        }
        JsonObject features = JsonHelp.obj(bookJson, "features");
        return base.overlay(features);
    }
}
