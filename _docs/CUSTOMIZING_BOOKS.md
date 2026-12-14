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
| `chrome` | booleans | `bookmarks`, `page_numbers`, `arrows`, `header`, `search`, `size_toggle`, `library_button`, `back_button`. A written `false` hides that piece; an omitted key keeps the layout's default. |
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
where; both the frame and an external frame file may write them, and inline slots replace the file's.

```json
{"frame": {"layout": "canvas", "slots": [
  {"id": "hero", "kind": "scene", "x": "4%", "y": 12, "w": "60%", "h": 180,
   "anchor": "frame", "surface": {"kind": "brackets", "corner": 12, "edge": "#38F2FF"},
   "padding": {"top": 2, "left": 4}, "target": "mymod:gear", "index": 0},
  {"id": "text", "kind": "body", "x": 0.66, "w": 0.3, "h": "80%", "exclude": ["scene", "embed"]}
]}}
```

A coordinate is a ratio when it is above 0 and at most 1 (or written `"50%"`), and GUI pixels when it is above 1
(or written `"16px"`); `0` is zero either way. `anchor` is `frame` (default) or `screen`, which lets a slot float
anywhere over the whole screen. `kind` is one of `body`, `scene`, `recipe`, `title`, `nav`, `tasks`, `related`,
`search`, `controls`, `image`, `text`, `part`. Optional per kind: `exclude` (body: block kinds left out of the text),
`mode` (nav and title), `index` (scene and recipe: which one on the page), `target` (an explicit target), `buttons`
(controls: `back`, `library`, `search`, `close`, `prev`, `next`, `tree`) and `props` (a string map of further
options such as `show_icon` or `scale`).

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
