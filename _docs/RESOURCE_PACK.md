# Restyling Kuronami's Guide with a resource pack

Everything the progression screen draws comes from files a resource pack can replace. Nothing visual is fixed in code.

Quest text is different: a pack's titles and descriptions live in its data pack under `data/<namespace>/kuronami_guide/lang/`, not in a resource pack. See `DATA_MODEL.md`, "Translating a guide book".

## Colours: `assets/kuronami_guide/gui/palette.json`

One JSON object of colour names to `"#RRGGBB"` or `"#AARRGGBB"`. A pack only needs the keys it changes; the rest keep
the mod's values. The shipped file lists every key with its default. The screen reads the palette when the book
arrives and every time it opens, so after `F3 + T` reopen the screen to see a change.

| Keys | What they colour |
|---|---|
| `text`, `text_muted`, `text_dim`, `text_bright`, `text_error` | Text, from main to quietest; the selected row; a search with no match |
| `ground`, `ground_scrim`, `panel`, `panel_translucent`, `rail_closed`, `floating` | The map behind the tree; the ground as drawn, which is `ground` at 65% alpha (`#A6`) so the world shows behind the book, and can be set on its own to change how much; the chapter list and detail panel; the closed chapter list; tooltips |
| `accent` | The selected chapter's mark and the button that spends skill points |
| `badge`, `badge_text` | Count badges (rewards waiting, points to spend) |
| `overlay`, `overlay_hover`, `overlay_selected`, `overlay_pressed`, `hairline`, `divider`, `focus`, `disabled` | `overlay` is the resting fill of rows and chips; the next three brighten it under the pointer, on selection and while pressed. Panel edges, separators, the focused search field, disabled buttons |
| `tile_locked`, `tile_open`, `tile_white`, `progress`, `progress_dark`, `done`, `done_dark`, `done_bright`, `done_settled`, `done_text`, `reward`, `excluded`, `ink` | Quest and skill tiles by state: not yet, can start, in progress, done, rewards waiting, shut by an exclusive choice; dark text on light tiles. `progress_surface` (not in the shipped file) sets the waterline of a quest in progress; without it the line is a lighter `progress` |
| `line_open`, `line_closed` | Dependency lines (walked lines use `done`); every line has a dark edge in the `ground` colour |
| `line_requires`, `line_unlocks` | Around the quest under the pointer (or the selected one): the lines into it (what it needs) and out of it (what it opens); the other lines fade |
| `selection`, `optional_outline`, `mark`, `flash`, `scrollbar`, `scrollbar_hover`, `minimap_view`, `minimap_open` | Selection ring, optional quests' dashed outline, small marks on tiles, state-change flash, scrollbars, minimap |
| `glass_regular`, `glass_clear`, `glass_tint` | Liquid Glass: the tone the blurred picture behind the chapter list, details, search, zoom buttons and tooltips is pulled towards (alpha = how far); the minimap's dimming layer (alpha = how much) and its tint. With glass turned off (`"glass": false` in `config/kuronami_guide-client.json`) the flat `panel_translucent`, `rail_closed` and `floating` are used instead |
| `hud_back`, `hud_text`, `hud_muted`, `toast_track`, `toast_fill`, `toast_edge` | The pinned-quest overlay over the world; the experience toast's bar, its body and its 1-pixel frame (the advancement toast's own sprite is fixed at a 2-pixel corner, so the mod draws the frame from these) |
| `hud_tracker`, `hud_tracker_edge`, `hud_tracker_edge_bottom` | The tracker card's frame. The defaults match Jade's dark tooltip at its default 0.7 alpha: `#B1131313` inside, `#B1383838` at the top and sides, `#B1242424` at the bottom |
| `recipe_panel`, `recipe_panel_edge` | The panel behind an embedded recipe's viewer drawing (JEI, EMI, REI) and its hairline. A book can override both, and name a picture, in its book JSON (below and DATA_MODEL.md) |

### Per-chapter and per-quest colours: `assets/kuronami_guide/gui/theme.json`

FTB Quests lets a pack restyle one chapter or one quest through theme selectors; the same idea is here as a small
file beside the palette. It can override the tile colours for one chapter, one quest, or both:

```json
{
  "chapters": {
    "mypack:magic": { "done_settled": "#FF7A4FC8", "progress": "#FF9B6BE0" },
    "mypack:deep/ruins": { "tile_locked": "#FF4A4A55" }
  },
  "quests": {
    "mypack:magic/the_first_spell": { "done_settled": "#FFFF9B4F", "done_bright": "#FFFFC46B" }
  }
}
```

Chapter keys are chapter ids (`namespace:path`), quest keys are node keys (`chapter id/node id`), both as written in
the chapter JSON. The keys inside are palette names: the done tile's `done_settled` and its rewards-waiting
`done_bright`, the open and in-progress tile's `tile_open`, a skill's affordable `tile_white`, not-yet `tile_locked`,
the progress water's `progress`, and its top line's `progress_surface`; others are ignored for now. Values are
`"#RRGGBB"` or `"#AARRGGBB"`.

Resolution is the palette default, then the quest's chapter, then the quest itself, so a chapter recolours all of its
quests and a quest entry wins over its chapter's. A key no entry sets keeps the palette's colour, so a pack that only
wants one chapter coloured does not need to copy the palette. `progress_surface` follows the resolved `progress`
unless it is set too. High contrast (`ClientConfig.highContrast()`) ignores these overrides, as it does the palette,
because it is a readability switch.

The file is read when the book arrives and every time the screen opens, like the palette, so after `F3 + T` reopen the
screen. A missing file means no overrides. Chapter icons, sounds and shapes stay in their own files above; this file
only changes tile colours.

## Themes: `assets/kuronami_guide/themes/<id>/`

A theme is a whole look selected in the mod's settings screen (Settings, then the Theme row; it cycles and is saved to
`config/kuronami_guide-client.json`). The ids are `default`, `paper`, `arcane`, `forge` and `verdant`. `default` reads no theme files at all and
draws exactly what the mod always drew. `paper` ships a light paper palette (`ground #DCCDB0`, `panel #F2E9D2`, dark
text, corner radius 1) plus a 64-pixel paper ground and a 32-pixel tile face, so the map, panels and tiles read as
paper; it is the example of a theme that replaces both colours and pictures. Each of the other themes also ships its
own book sheet (`textures/gui/book_spread.png`, next section).

A theme puts the same files under its own folder, in the mod's namespace:

```
assets/kuronami_guide/themes/<id>/palette.json
assets/kuronami_guide/themes/<id>/textures/gui/<path>.png
```

The palette is the file described above, with the same keys. The pictures are the GUI files listed below, at the same
paths (`ground.png`, `patch/tile.png`, `shape/rsquare.png`, `shape/rsquare_edge.png`, `glass_mask.png`, …). A theme only
needs the files it changes; anything it leaves out keeps the mod's file.

Resolution is, lowest priority first, the mod's own file, then the selected theme's, then a resource pack's. A pack
therefore still wins over a theme, as it always won over the mod's palette, and a theme can replace pictures the mod
ships (`shape/rsquare.png`, `glass_mask.png`) as well as the optional `ground.png` and `patch/tile.png`. A theme that
replaces a mask has to keep its size and corners: `shape/rsquare.png` and `glass_mask.png` are 128 pixels with 23-pixel
corners, `shape/rsquare_edge.png` is 32 with 12. A picture nobody supplies draws the flat colour, as before.

The palette and pictures are read when the book arrives and every time the screen opens (and when the Theme row is
clicked), so after `F3 + T` reopen the screen. A pack can also supply files for `themes/paper/`; adding a new id needs a
code change for now.

### Corner radius: `corner_radius`

`corner_radius` is the palette's one non-colour key: a whole number of GUI pixels, default `2`, and `0` draws square
corners. Every surface and edge on the screen follows it — panels, the chapter list, buttons, rows, fields, chips,
count badges, scrollbars, the HUD tracker and the toasts. The white masks keep their 23-pixel (fill) and 12-pixel
(edge) corners and are nine-sliced to the requested radius, so any value from 0 up works. Quest tile shapes and the
belt's chevrons are content, not chrome, and keep the shape drawn in their own pictures.

## Ground and tile face: `assets/kuronami_guide/textures/gui/`

Two optional pictures carry the two largest flat surfaces, and both are tinted like everything else. A pack without
them keeps the screen exactly as it is: the palette's `ground` fill and each tile's flat state colour.

- `ground.png`: the map background, drawn in place of the flat `ground` colour. One picture pixel is one GUI pixel; the
  picture is repeated from the top-left corner across the whole screen, and tinted by `ground`, so draw it white or grey
  and let the palette (or high contrast) choose the hue. The picture has to meet itself at its edges, because it tiles.
- `patch/tile.png`: the face of a quest or skill tile, inside the shape's rim. It is scaled once to fit each tile and
  tinted by that tile's state colour — the palette's `tile_locked`, `tile_open`, `done_settled`, `done_bright` or
  `tile_white`, including any `gui/theme.json` override — so draw it white or grey and let the state choose the hue.
  Its transparency lets the rim show through. It is clipped to the shape's own face, so every shape works, and the
  progress water stays flat: only the face above it takes the picture.

Both are read when the book arrives and every time the screen opens, like the palette, so after `F3 + T` reopen the
screen. Like the shapes, they are pictures, not colours: high contrast still ignores the palette and theme overrides,
not these files.

## Recipe panel: `assets/kuronami_guide/textures/gui/recipe_panel.png`

The optional picture behind an embedded recipe (JEI, EMI or REI): a nine-slice with 4-pixel corners, stretched to the recipe's box, so it has to be at least 9×9. A theme carries its copy at `themes/<id>/textures/gui/recipe_panel.png`. Without the picture the palette's `recipe_panel` fill and `recipe_panel_edge` hairline are drawn instead; both transparent draws nothing. A book may set `recipe_panel`, `recipe_panel_edge` and `recipe_panel_texture` in its book JSON (see DATA_MODEL.md, "Books"): `"native"` keeps the viewer's own panel, `"transparent"` draws no fill (and no edge unless one is named), and a colour or texture replaces the palette's.

## The book sheet: `assets/kuronami_guide/textures/gui/book_spread.png`

The wide guidebook view (spread layout) draws on one 512×256 sheet. Where text may go on it — the two page
rectangles, the padding inside them, the bookmark tabs, the page-turn arrows and the separator — is a sidecar JSON,
`assets/kuronami_guide/gui/book_spread.json`, listing `sheet_w`/`sheet_h`, `book_w`/`book_h`, `left_page` /
`right_page` (`x`/`y`/`w`/`h`), `pad_top`/`pad_bottom`/`pad_outer`/`pad_inner`, `bookmark_x`/`y`/`gap`, and UV
rectangles for `arrow_left`, `arrow_right`, `bookmarks` and `separator`. A book may name its own sheet with
`book_texture` in its book JSON (see DATA_MODEL.md); its metrics then come from a `gui/book_spread.json` beside that
picture, in the picture's namespace. A theme carries its own copy at `themes/<id>/textures/gui/book_spread.png`. A book's
`book_model` value (a positive integer in its book JSON) is put on the bound book item as CustomModelData, so a pack
can give each book its own item model.

## Shapes and icons: `assets/kuronami_guide/textures/gui/`

- `shape/<name>.png` and `shape/<name>_ring.png`: white masks for tiles (`square`, `rsquare`, `circle`, `diamond`,
  `octagon`, `pentagon`, `gear`, `heart`) and their outlines. They are tinted by the palette, so draw them white,
  square, at least 16 pixels (128 is used). The tile's rim, its light and shade bands, the box its item icon fits in
  and where lines meet its edge are all worked out from the shape's own picture, so a replaced shape gets all of
  them without anything else to supply.
  `rsquare.png` is also nine-sliced for every rounded panel (corners take 23 of its 128 pixels); `rsquare_edge.png` is
  the 1-pixel panel edge (corners 12 of 32).
- `glass_mask.png`: what lies outside the glass minimap's rounded corners, opaque outside and clear inside (corners 23
  of 128, nine-sliced).
- `line/belt.png`: one tile of the conveyor belt the lines are drawn with, 32 pixels along the line and 64 across it. It
  is repeated along each line and moves towards the later quest (only around the node under the pointer or selected):
  one chevron pointing right whose arms reach both long edges, over a faint band, with its shading in the picture
  itself, white, tinted by the line's colour. One tile covers the belt's full width across and half of it along the
  line, so the arms meet the edges and the period is half the belt width. It repeats left to right, so its left and
  right edges must meet.
- 章アイコンは、章 JSON の `icon` にテクスチャを指すと `renderItem` の代わりに 16×16 で描く。
  `"icon": "mypack:textures/gui/chapter.png"`、`"icon": "#mypack:gui/chapter"`、または
  `{"icon": {"type": "texture", "texture": "mypack:gui/chapter"}}`。名前空間を省くとパックの名前空間。
  テクスチャはファイルの大きさにかかわらず 16×16 の枠いっぱいに縮小して描く（16×16 でなくても切れない）。
- `icon/<name>.png`: small white glyphs (`fold` the group fold mark in the chapter list, drawn pointing right and turned down while the group is open;
  `dot` the badge, `search` the search at the top of the chapter list, `pin`, `lock`, `tick`, `cross`, `link`, `plus`, `minus`, `center`, `tree` the tree-layout mark in a book's chapter index).

## Page templates

Text files a page includes with `{template:}` (see DESCRIPTION_TEXT.md) live in the resource pack at
`assets/<namespace>/kuronami_guide/templates/<path>.md` (a `.txt` file is read when no `.md` has that path).

## Sounds

`assets/kuronami_guide/sounds.json` names every interface sound (`ui.claim`, `ui.unlock`, `ui.open`, …); a pack
can point them at its own files.
