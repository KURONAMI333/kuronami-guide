# Writing quest descriptions

A quest description goes in the node JSON's `description` or in the language file key `progression.<namespace>.<chapter>.<node>.desc`. Lines wrap to the screen width, so there is no need to line-break by hand.

## Lines and colours

- `\n` starts a new line. Imported FTB Quests descriptions (an array of lines) are also treated as one line each.
- `{@pagebreak}` is a paragraph break, with space before and after.
- `{page_break}` forces a page break to the next spread page, and `:::spread` ... `:::` anchors paired content across a two-page spread.
- `&0` to `&f` set the colour; `&l` `&o` `&n` `&m` `&k` `&r` set formatting. Write `\&` for a literal `&`.
- Colour and formatting carry over to wrapped lines. A word longer than the width is broken mid-word.
- Markdown decoration also works: `**bold**`, `*italic*` and `_italic_`, `~~struck~~`, `` `badge` `` (neutral inline chip), `==highlight==` (translucent lower-half marker), and `__underline__` (subtle heading-ink underline; ASCII identifiers like `foo__bar` or `a_b_c` are left literal).
- Explicit inline decoration tokens are also supported: `{badge:<text> [tone=neutral|accent|warn|ok]}` and `{mark:<text> [tone=accent|warn]}`. All tones automatically adapt to the active theme with contrast protection.
- A line starting with `# `, `## ` or `### ` is a heading. Headings are the targets of `{toc}` (below) and of `{quest:...#heading}` links.
- A header row of `|`-separated cells, a separator row of dashes (with `:---`, `:---:` or `---:` for alignment), then `|` rows, draw a table.

```json
"description": "&6The journey begins\n&7Before leaving the village, bring an &eiron sword&7."
```

## Links

The form is `{kind:target display text}`. Without display text, the target is shown as-is. Links are drawn in the accent colour with a subtle underline (solid on hover, with a destination tooltip) and open when clicked.

| Form | What a click does |
|---|---|
| `{open_url:https://example.com Download page}` | Shows a confirmation, then opens the browser (`http` / `https` only) |
| `{link:ns:chapter/node Entry Name}` | First-class alias for `{quest:...}` resolving in three stages: **1. entry** (`ns:chapter/node` or bare `node` in this chapter, with optional `#heading`), **2. chapter** (`ns:chapter`), **3. book** (`ns:book`), preserving cross-book back navigation |
| `{quest:two/iron The Iron Age}` | Opens that entry, chapter, or book (same three-stage resolution as `{link:...}`) |
| `{quest:two/iron#Materials Materials}` | Opens that entry scrolled to the heading `Materials` (`#` plus the heading text; a near match still lands) |
| `{recipe:minecraft:iron_ingot Iron ingot}` | Opens that item's recipes in the recipe viewer (only when JEI / REI / EMI is installed) |

The target itself cannot contain spaces; the display text can. An embed's options such as `limit=` follow its target after a space.

```json
"description": "Materials: {recipe:minecraft:iron_ingot Iron ingot}. Next: {quest:two/iron The Iron Age}."
```

## Embedded recipes

`{embed:<recipe id>}` shows a recipe in the description instead of linking to a viewer. It takes a whole line. When JEI / REI / EMI is installed, that viewer draws the recipe itself, slots, tooltip and clicks included; the guide only places its picture in the column. With no viewer installed, or for an id the viewer does not have, nothing is shown and the line takes no space.

```json
"description": "Smelt it:\n{embed:minecraft:iron_ingot}"
```

Several recipes can share one row as a carousel the reader steps through with the buttons under it: comma-separate recipe ids, write `#<item tag>` (`{embed:#c:ingots/iron}`) to show an output recipe for each item of a tag, or `type:<category id>` (`{embed:type:minecraft:smelting}`, alias `category:`) to step through a whole recipe category. `limit=<1..16>` (default 8) caps how many candidates show. One candidate shows no buttons and takes no extra height.

```json
"description": "Pick one:\n{embed:minecraft:iron_pickaxe, minecraft:stone_pickaxe}\n{embed:#c:ingots/iron limit=4}"
```

Writing a chapter from one manuscript for both the game and the web is described in [GUIDEBOOK_SOURCE.md](GUIDEBOOK_SOURCE.md).

## Inline items

`{item:<id>}` draws the item's icon in the sentence, and hovering it shows the vanilla item tooltip (name, line, mod). Click it to open its recipes when JEI / REI / EMI is installed.

```json
"description": "Bring {item:minecraft:diamond} and {item:minecraft:iron_ingot 4}."
```

- The id may leave out `minecraft:`; an id this pack does not have is shown as written, so a typo stays visible.
- A second word is the stack size (`4` or `x4`); it is shown as `x4` beside the icon and is only a label.
- `label` (alias `name`) draws the item's live name beside the icon: `{item:minecraft:iron_ingot 4 label}` shows the icon and "Iron Ingot x4". `{item_name:<id>}` draws the name alone, with no icon, and keeps the same hover and click.
- `badge` wraps the 12px icon and live item name together in a rounded chip with full-chip hover tooltips and click-to-recipes: `{item:minecraft:iron_ingot badge}` or `{item:minecraft:iron_ingot 4 badge tone=accent}` (also supported on `{tag:<id> badge [tone=neutral|accent]}`).
- The icon is 10px and wraps with the line; a line holding only an item is not a paragraph break.
- An id starting with `#` shows an item from that tag, turning over once a second (`{item:#minecraft:planks}`). `{tag:<id>}` is the same thing written another way.

## Inline entities

`{entity:<id>}` draws the entity's spawn egg in the sentence, and hovering it shows that egg's vanilla tooltip (the mob's name). An entity without a spawn egg (the ender dragon, a mod's boss) uses a spawner instead. Clicking does nothing, because an entity has no recipe page.

```json
"description": "Clear the camp of {entity:minecraft:zombie} and {entity:minecraft:skeleton}."
```

- The id may leave out `minecraft:`; an id this pack does not have is shown as written, so a typo stays visible.
- The icon is the same 10px as an inline item, so a sentence may mix both.

## Keys, tips and commands

- `{key:<key name>}` draws a keybind chip for that key, resolved against the player's current key settings. Hovering it shows the key name.
- `{tip:<label>|<hover text>}` draws the label underlined, with the hover text in its tooltip.
- `{command:<command>|<label>}` draws the label (or, without `|`, the command as written); clicking asks for confirmation, then runs the command as the player.

```json
"description": "Press {key:key.jump} to jump; {tip:this works|Only over water}."
```

## Images

```json
"description": "{image:example:textures/gui/map.png width:180 height:120}"
```

- The target must be a `<namespace>:<path>` texture path. `https://...`, file paths, paths starting with `/`, and paths containing capitals are not images and are shown as written.
- `width` and `height` are optional (default 64). The image is fitted to the screen width when drawn.
- `caption="..."` (alias `title="..."`) draws the text below the image. `border=true` draws a frame; `zoom=false` turns off click-to-enlarge.
- A comma-separated list of paths in one `{image:...}` (or its synonym `{gallery:...}`) cycles through them on click.

## Blocks

These take a whole line of their own, and may not be nested inside a sentence.

- `{toc}` lists this page's headings, each linking to its place on the page.
- `{subpages:<chapter>}` and `{category_index:<chapter>}` list the subpages of a chapter (without `:`, the chapter this page belongs to).
- `{template:<namespace>:<path> key=value ...}` inserts the text file `assets/<namespace>/kuronami_guide/templates/<path>.md` (then `.txt`), with `{{key}}` replaced by the given value and `{{key|fallback}}` falling back when the key is absent. Templates may include templates, up to 4 deep.
- `{spotlight:<item>,<item>... title="..." text="..." link_recipe=true scale=1.0}` shows the items turning over once a second under a title, with `text` below (items may be `#tag`s). `scale` (0.5 to 3) or `size=small|medium|large|xlarge|<px>` sets the item size.
- `{entity_view:<entity> scale=1.0 offset=0 rotate=true rotation=-45 name="..." height=100 style=normal|silhouette|ink tint=#RRGGBB}` draws the entity standing in the page. `name` labels it; when `name` is omitted, `style=silhouette` defaults to `"???"` so undiscovered mobs never leak their display name, while `normal` and `ink` show the entity's display name.
- `{model_view:<target> mode=item|armor_set|block|entity rotate=true height=110 style=normal|silhouette|ink tint=#RRGGBB name="..."}` displays an interactive 3D exhibition stage with automatic AABB framing and drag-to-orbit rotation for items, full armor sets (comma-separated equipment slots), blocks/blockstates, or entities.
- `{drops:<item>[*count][@chance%],... title="..."}` renders compact loot-drop chips with item icons, optional stack counts, chance percentages, item tooltips, and click-to-recipes.
- `{item_grid:<id>*count,<id>... cols=N scale=1.0}` lays items in a grid (at most 64 cells); `cols` sets the column count. `scale` (0.75 to 3) or `size=small|medium|large|xlarge|<px>` sets the cell size. `labels=true` (alias `label=true`) draws each item's live name under its cell, two lines at most.
- `{quest_card:<chapter/node> title="..."}` draws a card for one quest.
- `{button:event=<ns:event_id> label="..." done_label="..." when="..."}` draws a button that fires the named event. While the `when` condition holds, the button shows `done_label` instead of `label` and does not fire.
- `{page_type:<ns:id> key=value ...}` at the head of a page hands the whole page to another mod's renderer. The rest of the description is ignored.
- `{scene:<ns:id>}` draws an interactive 3D scene with a compact single-row playback/step toolbar (replaced in place by step captions so the 3D stage stays full height) and fullscreen viewer. Scene JSONs are declared in the data (see DATA_MODEL.md); `"projection": "isometric"` opens at the isometric angle, and spatial `annotations` (`box` with `from`/`to`, `line` with `from`/`to`, `diamond` with `pos`, each with optional `color`, `label`, `tooltip`, `text`) render numbered `13×13` callout pins with automatic separation (`annotation_style: "pins"|"wireframe"|"hidden"`) and interactive hover/click callouts in both embedded and fullscreen views.

```json
"description": "{toc}\n# Materials\n{spotlight:minecraft:iron_ingot,minecraft:coal title=\"Needed\"}"
```

Four fences group lines instead:

- `:::card [icon=<item_id|#tag>] [title="..."] [tag="..."] [tone=default|accent|warn] [style=section|frame|box|bar|callout]` ... `:::` groups a heading and body blocks into an atomic item card that moves whole to the next page instead of splitting mid-card across spreads (falling back to safe chunking only when taller than a full page). `style` defaults to clean borderless `section` formatting, `tag` renders as theme-contrasted subtitle text (never boxed pills), and when `title` is omitted with `icon` set, the item's live name is used.
- `:::spread` ... `:::` groups content for two-page spread composition (pairs cleanly with `{page_break}`).
- `:::row 1:2` ... `:::col` ... `:::` lays the columns side by side (the numbers are widths; a plain `:::row` divides evenly).
- `:::if <expression>` ... `:::else` ... `:::` shows one branch only. An expression is atoms joined by `&&`, `||` and `not:`; an atom is `done:`, `claimed:`, `unlocked:` or `read:` before a chapter/node key (or a bare node name in this chapter, or `self`), or `stage:<node>>=<n>`. A malformed expression is false, so the block hides instead of breaking the page. An unclosed `:::if` runs to the end of the page.

```text
:::row 2:1
:::col
Wide column
:::col
Narrow
:::
:::if done:chapter/node
Already done
:::
```

## JSON text components

JSON descriptions written by FTB Quests or Pufferfish's Skills are also read. A line is interpreted as a text component only when the **whole line** is `{...}` or `[...]`; that line's `clickEvent` (`open_url` / `change_page`) is treated like the links above. Plain text and JSON may be mixed in one description. When only part of a line is JSON, the line is shown as written.
