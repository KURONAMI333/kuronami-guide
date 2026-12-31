# Customizing a book

A book's look comes from its own JSON, in four levels. Everything is optional: a book that writes none of it keeps
the screens exactly as they are.

## Sharing a world with other mods

Several mods' books can live in one world and one Guide install. Each mod must stay inside its own namespace:

- Its data is `data/<modid>/kuronami_guide/books/<id>.json` and `data/<modid>/kuronami_guide/chapters/<chapter>.json`;
  the book id becomes `<modid>:<id>`.
- Its pictures, palettes and frame files are `assets/<modid>/kuronami_guide/...`.
- Never ship `assets/kuronami_guide/gui/palette.json`. That file is Guide's own default for every book; a mod that
  overrides it restyles every other mod's book too. Give your book its own `palette` instead (Lv.1) or a palette file
  in your namespace.
- Do not reuse another mod's book or chapter ids. A book's frame, palette, backdrop and sounds apply only while that
  book is open, so two books with different looks never leak into each other.

## Lv.0: a plain book

The smallest book is a book file and one chapter. It uses the player's theme and the default screens.

```json
{
  "title": "My Guide",
  "icon": {"id": "minecraft:book"},
  "chapters": ["basics"],
  "features": {"open_without_book": true}
}
```

```json
{
  "book": "mymod:guide",
  "title": "Basics",
  "items": {
    "start": {
      "x": 0, "y": 0,
      "icon": {"id": "minecraft:crafting_table"},
      "title": "Start here",
      "description": "Two lines of body text.\n\n{embed:minecraft:crafting_table}"
    }
  }
}
```

## Lv.1: this book's palette, backdrop, sounds

Write these at the top level of the book JSON or inside `settings`. Colours are `#RRGGBB` or `#AARRGGBB`.

```json
{
  "palette": {"panel": "#F0121826", "accent": "#FF48D1FF", "corner_radius": 4, "recipe_panel": "#FF1A2438"},
  "backdrop": {"blur": false, "scrim": "none"},
  "sounds": {"open": "mymod:book_open", "close": "mymod:book_close", "flip": "mymod:page_flip", "click": "mymod:ui_click"},
  "recipe_panel": "#FF1A2438",
  "recipe_panel_edge": "#33FFFFFF"
}
```

| Key | What it changes |
|---|---|
| `palette` | Any key from `assets/kuronami_guide/gui/palette.json` (`panel`, `accent`, `text`, `hairline`, `page_header`, `page_heading`, `recipe_panel`, ...) plus `corner_radius` and `pixel_style`. A string is a palette file id instead of inline colours. |
| `backdrop.blur` | Whether the world behind the book is blurred. Default `true`. |
| `backdrop.scrim` | The dimming colour over the world; `"none"` (or `"transparent"`) leaves the world fully visible. |
| `sounds.open` / `close` / `flip` / `click` | Sound ids for opening, closing, turning a page and pressing anything on the book's screens. A missing sound keeps the screen's own. |
| `recipe_panel`, `recipe_panel_edge` | The fill and hairline behind an embedded recipe. `"native"` keeps the viewer's panel, `"none"`/`"transparent"` draws no fill. `recipe_panel_texture` names a picture instead. |
| `screen` | A Java book screen id registered by an addon (`"mymod:holo_screen"`). When it is registered, every way into the book opens that screen instead of the standard page; an unregistered id keeps the standard one. |

The old top-level `open_sound` and `flip_sound` still work; `sounds.open` and `sounds.flip` win when both are written.

## Lv.2: a frame in JSON

The `frame` object replaces the book's usual sheet with a vessel of your own shape. It can also be a file id:
`"frame": "mymod:guide/frame.json"`, or `"frame": {"resource": "mymod:guide/frame.json", ...}` with inline values
winning over the file. If a book's `features.page_layout` says `spread`, a frame `layout` of `single` or `split` wins.

```json
{
  "frame": {
    "layout": "split",
    "width": {"min": 360, "max": 560, "share": 0.84},
    "height": {"min": 220, "max": 340, "share": 0.86},
    "aspect": 1.6,
    "nav_width": 148,
    "padding": {"top": 6, "bottom": 6, "left": 8, "right": 8},
    "surface": {"kind": "solid", "fill": "#F2201C17", "edge": "#33E8A438", "corner": 6},
    "layers": [
      {"stage": "after_content", "texture": "kuronami_guide:textures/gui/shape/rsquare_ring.png",
       "mode": "stretch", "tint": "#1438F2FF", "pulse_speed": 1.2, "pulse_min": 0.4, "pulse_max": 1.0}
    ],
    "chrome": {"bookmarks": false, "page_numbers": false, "search": false},
    "renderer": "mymod:terminal"
  }
}
```

| Key | Values | Meaning |
|---|---|---|
| `layout` | `single`, `column`, `spread`, `split`, `canvas` | One page, one scrolling column, two pages, a navigation pane plus a page, or a free canvas of slots. |
| `width`, `height` | `{"min": int, "max": int, "share": 0..1}` | A share of the screen, kept between `min` and `max`. Unwritten fields keep the layout's defaults. |
| `aspect` | number | The frame's width divided by its height. The box shrinks to this ratio and stays centred. |
| `nav_width`, `nav_share` | int, 0..1 | The split view's navigation pane, fixed pixels or a share of the frame. |
| `padding` | `{"top", "bottom", "left", "right"}` | Inner margins for the page, in GUI pixels. |
| `surface.kind` | `solid`, `nine_slice`, `stretch`, `spread_sheet`, `none`, `brackets` | `solid` draws `fill` and `edge`; the texture kinds draw `texture` (`corner` is the nine-slice corner); `brackets` draws four corner marks (`corner` is their length, `fill` a wash inside, `edge` the line colour); `none` draws no frame at all. |
| `layers` | array, at most 16 | Pictures stacked around the frame (see below). |
| `chrome` | booleans | `bookmarks`, `page_numbers`, `arrows`, `header`, `search`, `size_toggle`, `library_button`, `back_button`, `breadcrumb`, `tree_button`, `settings_button`, `viewer_buttons`. A written `false` hides that piece and gives its room back; an omitted key keeps the layout's default. `viewer_buttons` covers the recipe, uses and Ponder buttons. |
| `renderer` | id | A Java frame renderer registered under this id (Lv.3). |

One layer:

```json
{"stage": "after_frame", "texture": "mymod:textures/gui/scanlines.png", "mode": "tile",
 "tint": "#33FFFFFF", "scroll_x": 0, "scroll_y": 12, "pulse_speed": 0.6, "pulse_min": 0.5, "pulse_max": 1.0}
```

`stage` is `before_frame`, `after_frame` or `after_content`; `mode` is `stretch`, `tile`, `center` or `nine_slice`;
`scroll_x`/`scroll_y` drift a tiled layer in pixels per second; `pulse_*` breathes its alpha. A layer without a
`texture` is skipped.

### Canvas slots

With `"layout": "canvas"` the frame's contents are its `slots` array (at most 32). Each slot says what it holds and
where; both the frame and an external frame file may write them, and inline slots replace the file's. A canvas
frame with `"surface": {"kind": "none"}` has no outer box at all: every slot is the whole picture.

```json
{"frame": {"layout": "canvas", "surface": {"kind": "none"}, "slots": [
  {"id": "hero", "kind": "scene", "x": 0.3, "y": 0.1, "w": 0.4, "h": 0.7,
   "anchor": "screen", "surface": {"kind": "none"}, "target": "mymod:gear", "index": 0},
  {"id": "title", "kind": "title", "x": "3%", "y": 12, "w": "25%", "h": 30,
   "surface": {"kind": "brackets", "corner": 10, "fill": "#70041C28", "edge": "#EE38F2FF"},
   "props": {"show_icon": "true", "show_subtitle": "true"}},
  {"id": "text", "kind": "body", "x": 0.03, "y": 0.25, "w": 0.25, "h": 0.54, "exclude": ["scene", "embed"]},
  {"id": "tabs", "kind": "nav", "x": 0.22, "y": 0.85, "w": 0.56, "h": 0.1, "mode": "tabs",
   "props": {"scope": "entries"}}
]}}
```

**Coordinates.** `x`, `y`, `w`, `h` are `Coord`s. A number above 0 and at most 1 is a ratio of the parent
(`0.5` is half), a number above 1 is GUI pixels (`16`), and `0` is zero either way. A string may say it outright:
`"50%"` is a ratio (held to 100%), `"16px"` is pixels. A slot is resolved against the frame (default) or the whole
screen (`"anchor": "screen"`), clamped into the screen so it never draws or clicks outside it, and then padded by
`padding` (`top`/`bottom`/`left`/`right`). A slot with no size draws nothing.

**Slot kinds** (13): `body` (the page text), `scene` (a 3D scene), `entity` (a 3D entity preview), `recipe` (a recipe embed), `title` (the entry's
name), `nav` (chapter/entry navigation), `tasks` (quest-card tasks and rewards), `related` (related entries),
`search` (a search box), `controls` (buttons), `image` (a picture), `text` (a plain line) and `part` (a page piece).
An unknown kind drops the slot instead of guessing.

| Option | Kinds | Values |
|---|---|---|
| `when` | all | A `PageConditions` expression (`advancement:<ns:path>`, `reached:self`, `done:`, `not:`, `&&`, `\|\|`). When false, the entire slot (surface, contents and clicks) is skipped. |
| `exclude` | `body` | Block kinds left out of the text column: `scene`, `entity`, `embed`, `part`, `image`, `items`, `stamp`, ... |
| `mode` | `title`, `text`, `nav`, `image` | `title`: `center` or left. `text`: `center`, `right` or left. `nav`: a nav mode below. `image`: `stretch`, `nine_slice` or centred at its native size. |
| `index` | `scene`, `entity`, `recipe` | Which scene, entity view or embed of the page to show (0 when there is one). |
| `target` | all | An explicit target: a scene file, an entity id/spec, a recipe spec, a text template, an image id, a part's arguments. |
| `buttons` | `controls` | Any of `back`, `library`, `search`, `close`, `prev`, `next`, `tree`. |
| `props` | all | A string map: `true`/`false` flags and numbers are read per kind (`entity` accepts `style`, `silhouette`, `tint`, `scale`, `offset`, `rotate`, `nbt`, `hide_when_empty`). |

**Nav modes** (`kind: "nav"`, `mode`): `tree_list` (default: chapters that fold open into their entries), `chapters`
(one row per chapter), `entries` (one row per entry of the open chapter), `grid` (icon cells), `tabs` (a row of
tabs) and `strip` (a horizontal scroll strip). `grid` and `tabs` read `props.scope`: `"chapters"` for chapters,
otherwise entries (`tabs` defaults to chapters, `grid` to entries). `strip` supports `scope` (`"entries"` default,
`"chapters"`, or `"all_entries"`), `card_w` (default 56, clamped 28..160), `card_h` (optional, fits slot height),
`gap` (default 6, clamped 0..32), `show_labels` (default true) and `show_arrows` (default true), with mouse-wheel
horizontal scrolling, left/right buttons, drag-to-scroll and automatic follow on entry selection.

**Multi-book library hub & onboarding (v2.6.0).**
- **Pack-wide `settings.library`**: `settings.json` accepts an optional `"library"` object (`title`, `subtitle`, `open_mode`: `"library"` | `"last_or_library"` | `"featured_or_last"`, `inventory_button`: `"books"` | `"library"`, `icon`, `backdrop`, and `palette`) so multi-book packs can showcase a themed translucent library hub, consolidate the top-left inventory shelf into a single library button when 2+ books exist, and control whether repeat opens return to the last book or the library.
- **Book metadata & first-open welcome**: individual `books/<id>.json` files accept optional `summary` (falling back to `progression.<ns>.book.<name>.summary`), `role` (`"featured"` hero banner or `"handbook"` grid card), `category` (groups handbooks under section headings), `first_open` (`"default"` or `"cover"` — opens a `book_tree` book on its cover once with a Chapter Tree button, then opens `book_tree` on repeat visits), and `node_labels` (`"current"` | `"milestones"` | `"all"`).
- **Article goal hints & permanent library return**: nodes accept an optional `"goal"` line (falling back to `progression.<ns>.<chapter>.<node>.goal`) shown under article headers in `soft_progress: true` books unless `features.show_goal_hint` is `false`, and article headers include a permanent library button whenever 2+ books are visible.

**Chapter tree guidebook mode (v2.5.0).**
`features.index_layout: "book_tree"` combines the 2D chapter progression map with a one-click right-edge toggle to the
`spread` cover (`landing_text` with multi-paragraph `\n` breaks) and chapter/entry index, optional one-line chapter
`subtitle` headers and hover tooltips, and (with `features.soft_progress: true`) a dedicated bottom `Next` bar,
three-tier lock-free visual hierarchy (reached, current with floating pill, muted future), and bookmark capping above
the right-edge ribbons.

**Codex discovery hooks (v2.4.0).**
- **Synced advancements**: any `advancement:<ns:path>` referenced inline in `:::if`, `unknown_when`, `stamp.when`, `stamps[].when`, canvas `slots[].when`, or a book's `"sync_advancements": [...]` array is evaluated server-side and synced live on grant/revoke without save bloat, chat messages or toasts. Because server-side extraction scans inline book/chapter JSON only, list any advancement IDs referenced inside external `"frame": "mod:..."` files or translation keys (lang files) in the book's `"sync_advancements"` array.
- **Entity preview styles**: `{entity_view:<id> style=normal|silhouette|ink silhouette=true tint=#RRGGBB}` and `kind: "entity"` slots render dark silhouette or sumi-ink previews alongside standard full-colour models (vertex-tinted on 1.20.1/1.21.1; render-state lighting on 26.1.2–26.4 where `tint` is ignored). Canvas `body` slots also render inline `{entity_view:...}` blocks; add `"exclude": ["entity"]` on `body` when placing a dedicated `kind: "entity"` slot beside it.
- **Unknown placeholders and conditional stamps**: entries accept optional `unknown_icon` (item or `{"texture": "..."}`), `unknown_when` (default `not:reached:self`), `unknown_title`, and `stamp` / `stamps` (`texture`, `when`, `position`, `size`, `page_size`), plus inline `{stamp:<tex> size=N align=left|center|right}` blocks inside page text.

**Surfaces.** `surface.kind` is `solid`, `nine_slice`, `stretch`, `spread_sheet`, `none` or `brackets`. `brackets`
draws four corner marks: `corner` is their length in pixels, `edge` the line colour and `fill` a wash inside them.
It is the cheapest way to make a floating HUD panel without a box. `none` draws nothing.

**Title, text and image props.** `title`: `show_icon` (default true), `show_subtitle` (default true),
`show_chapter` (default false), `scale` (default 1.1, held to 0.5..3). `text`: `scale` and `color`. `image`:
`corner` (nine-slice), `tint` and `scale`.

**Templates.** A `text` slot's `target` expands `{book}`, `{chapter}`, `{title}` (the entry) and `{time}` (the world
clock, `HH:MM`). An unknown placeholder stays as written.

```json
{"kind": "text", "target": "SYS {time} // {chapter}", "mode": "center"}
```

**Hiding an empty slot.** `props.hide_when_empty: "true"` skips a slot whole (surface included) when it has nothing
to show. It applies to `scene` (no scene or not available), `entity` (no entity or not available), `recipe` (no recipe or not available), `tasks` (no
tasks or rewards) and `related` (nothing related); other kinds ignore it.

### Headless screens

A book can hand its whole screen to a Java screen (`"screen": "mymod:holo_screen"` in its settings, Lv.1). The
screen is built from the same pieces the standard page uses, so it can mix a canvas idea with its own drawing:

```java
GuideClientApi.registerBookScreen(ResourceLocation.fromNamespaceAndPath("mymod", "holo_screen"),
        ctx -> new HoloScreen(ctx.parent(), ctx.bookId(), ctx.nodeKey()));

// inside HoloScreen
GuideDataView.books();                          // the synced books, as records
GuidePageWidget page = GuidePageWidget.forEntry(nodeKey)
        .excludeKinds(Set.of("scene", "embed"))  // the scene and recipe get their own corners
        .showHeader(false);
GuideSceneWidget scene = GuideSceneWidget.forEntry(nodeKey, 0);
GuideRecipeWidget recipe = GuideRecipeWidget.forEntry(nodeKey, 0);

page.render(g, textX, textY, textW, textH, mouseX, mouseY, partialTick);
scene.render(g, sceneX, sceneY, sceneW, sceneH, mouseX, mouseY, partialTick);
recipe.render(g, recipeX, recipeY, recipeW, recipeH, mouseX, mouseY, partialTick);
```

`GuideDataView` is a read-only snapshot with a few actions (`openBook`, `openEntry`, `openLibrary`, `markRead`,
`toggleBookmark`, `claimRewards`); the widgets read their data lazily, so one made before the guide data arrives
starts drawing once it has. See [_docs/API.md](API.md) for each piece.

## Lv.3: a frame renderer in Java

When JSON cannot draw it, register a renderer on the client and name it in the book's `frame.renderer`.

```java
public final class MyFrames {
    public static final ResourceLocation TERMINAL =
            ResourceLocation.fromNamespaceAndPath("mymod", "terminal");

    public static void register() {
        GuideClientApi.registerFrameRenderer(TERMINAL, new BookFrameRenderer() {
            @Override
            public void renderBackdrop(FrameRenderContext ctx) {
                // under everything, after the world blur and scrim
            }

            @Override
            public boolean renderFrame(FrameRenderContext ctx) {
                ctx.graphics().fill(ctx.frameX(), ctx.frameY(), ctx.frameRight(), ctx.frameBottom(), 0xCC061018);
                return true; // true: the book skips its own surface
            }

            @Override
            public void renderForeground(FrameRenderContext ctx) {
                // over the page, clipped to the frame
            }

            @Override
            public boolean mouseClicked(FrameRenderContext ctx, double mouseX, double mouseY, int button) {
                return false;
            }
        });
    }
}
```

`FrameRenderContext` carries the drawing surface (`graphics()`), the book id, the layout and screen kind, the
screen and frame rectangles, the mouse position, the partial tick and `elapsedSeconds()` for animation. Everything
is in GUI coordinates, so drawing and presses agree. Register once from your client setup before a book opens;
`GuideClientApi.unregisterFrameRenderer(id)` removes it for a reload.

A renderer that throws is dropped for the session after one warning, and the book draws its own frame again.

## On/off switches

Three switch sets, smallest scope last. A preset (`quest_tree`, `guidebook`, `minimal`) in the book JSON picks the
base `features` values; individual keys always win over it. Materials (`scene_materials`) are off in every preset;
everything else follows the table in [DATA_MODEL.md](DATA_MODEL.md) §Books.

- `features` (25 keys): `open_without_book`, `book_item`, `lookup_key`, `sign`, `hud`, `quest_with_text`, `reveal`,
  `auto_claim`, `tasks`, `rewards`, `points`, `item_tooltips`, `viewer_tabs`, `progress_bar`, `recipe_embeds`,
  `scene_controls`, `scene_materials`, `scene_layers`, `scene_reset`, `scene_tooltip`, `scene_rotate`,
  `scene_expand`, `unread_marks`, `page_layout`, `index_layout`. `index_layout` takes `tree`, `spread`, `index` or
  `book_tree` (a pannable, zoomable 2D map of the chapter on the spread). `progress_bar: false` hides the progress bars and counts on the
  library, index and progress screens; `recipe_embeds: false` reserves no room for embedded recipes.
- `frame.chrome` (12 keys): `bookmarks`, `page_numbers`, `arrows`, `header`, `search`, `size_toggle`,
  `library_button`, `back_button`, `breadcrumb`, `tree_button`, `settings_button`, `viewer_buttons`. Snake_case
  and camelCase spellings both read. Each `false` takes its piece out of the layout, not just the drawing.
- A scene file's own keys (7): `controls`, `materials`, `layers`, `reset`, `tooltip`, `rotate`, `expand`. A written
  value wins over the book's `features.scene_*`; omitted keys fall through to the book, then to the defaults
  (materials off, the rest on). `controls: false` draws no control row at all, and a scene with nothing for the row
  to draw reserves no empty row (a lone reset chip sits in the frame corner). `expand: false` turns off the
  full-screen scene view.

## Recipes from one mechanism

These are combinations of the same fields, not special cases.

- **Tall phone**: `layout: "single"`, `aspect: 0.56`, width `{min: 180, max: 230, share: 0.45}`, height
  `{min: 240, max: 330, share: 0.88}`, a small `corner_radius`, `chrome: {bookmarks: false, page_numbers: false}`.
- **Two-pane tablet**: `layout: "split"`, a wide frame, `nav_width: 148`, `chrome: {header: false}` if the navigation
  pane already names the chapter.
- **Stone slab**: `layout: "single"`, `surface: {kind: "nine_slice", texture: "mymod:textures/gui/slab.png", corner: 6}`,
  a low `aspect` and a muted palette.
- **Transparent hologram**: `backdrop: {blur: false, scrim: "none"}`, `surface: {kind: "solid", fill: "#8806202C",
  edge: "#CC38F2FF"}`, a translucent palette, and an `after_content` layer with a cyan tint and `pulse_speed`.
