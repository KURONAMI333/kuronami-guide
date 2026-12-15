---
name: guidebook-source
description: How one per-language Markdown manuscript becomes both the in-game KQT chapter (data pack plus lang) and a static web page. Prototype converter and sample under _docs/guidebook_sample/.
updated: 2026-12-09
---

# Guidebook source

A guidebook chapter is written once per language as a Markdown file. The converter reads that file and writes two
outputs from the same text: a KQT progression data pack (chapter JSON plus its language file) and a standalone HTML
page. The manuscript is the source; both outputs are generated and are not edited by hand.

## Manuscript format

The file starts with a small YAML-like frontmatter block (`key: value` lines between `---` markers):

| Key | Meaning |
|---|---|
| `namespace` | Data pack namespace, e.g. `kqt_guide` |
| `chapter` | Chapter file name and id suffix, e.g. `intro` |
| `locale` | Minecraft locale name, e.g. `ja_jp` |
| `title` | Chapter title; a following `# ` heading wins |

Body rules:

- `# Title` sets the chapter title and is not copied into a node.
- `## <id>: Title` starts a node. `<id>` must match `[a-z0-9_]+`; KQT node ids cannot contain other characters.
  Everything until the next `##` is that node's description.
- Lines are joined with `\n`, the separator KQT already uses for description lines. Word wrapping is the game's job.
  A blank line between paragraphs is kept as one blank line, which the game draws as a gap; runs of blank lines and
  blank lines at either end are dropped.
- Text between the `# Title` and the first `##` is the chapter's lead-in. The game has no chapter-level text, so it
  opens the first node's description, followed by a blank line; the web page shows it above the first section.
- `!recipe[<recipe id>]` becomes `{embed:<recipe id>}`, KQT's inline recipe token. The old `{recipe:}` link is never
  generated: embedded recipes are the point of this format.
- `[[<node key>|<label>]]` becomes `{quest:<node key> <label>}`, the tree/page link token. Without a `|` the target is
  the label. A bare node name is resolved by KQT against the current chapter.
- `&a` colour codes and `{item:...}` / `{image:...}` tokens may be written directly; they pass through unchanged.
- Markdown emphasis is deliberately not interpreted. The description renderer reads KQT markup, not CommonMark.

## Outputs

Given `--out <dir>`, the converter writes:

```
<dir>/game/data/<namespace>/kuronami_guide/chapters/<chapter>.json
<dir>/game/data/<namespace>/kuronami_guide/lang/<locale>.json
<dir>/web/<namespace>-<chapter>-<locale>.html
```

The chapter JSON has one node per `##` section with an empty task and reward list: the guidebook is a reading path,
not a quest line. Nodes are laid out in one row on the map; pack authors can move them in the in-game editor.
Language keys follow the existing data model:

- `progression.<namespace>.<chapter>.title`
- `progression.<namespace>.<chapter>.<node>.title`
- `progression.<namespace>.<chapter>.<node>.desc`

Several chapters of one namespace and locale share one lang file. Building a chapter replaces only the keys under
its own `progression.<namespace>.<chapter>.` prefix, so an edited or removed section leaves nothing stale and other
chapters' keys are kept. The lang file is read and merged before any output is written.

Copy the `game/` tree into a data pack's `data/` folder. The HTML page is self-contained: no scripts, no external CSS,
no remote images. A recipe marker becomes a 3×3 crafting grid or a furnace input→result pair drawn as labelled cells;
a recipe the converter does not know falls back to an item row. `{item:}` is shown by item name with its short id.
A node link becomes an in-page anchor to the matching section. Both `!recipe[...]` and a literal `{embed:...}` are
read on the web side, and escaping is applied once to surrounding text only.

Namespace, chapter, locale and section ids must be lower-case `[a-z0-9_.-]`, cannot be empty or contain `..`, and a
section id cannot be repeated, so generated paths stay below the output directory.

Converter tests: `python3 -m unittest tools.test_guidebook_build` (stdlib only).

## Running it

```bash
python3 tools/guidebook_build.py \
  --source _docs/guidebook_sample/ja_jp/01-intro.md \
  --out _docs/guidebook_sample/generated
```

The sample manuscript and the files generated from it are kept under `_docs/guidebook_sample/` as a worked example.
To add a language, copy the manuscript directory, translate the body and change only `locale` in the frontmatter.

## Why this shape

- One source per language keeps translations independent while the node ids stay identical, so links do not break.
- Game and web outputs share node ids, so a web link can point at the same section the game shows.
- The converter uses only the Python standard library; it runs without a Gradle build or a Minecraft client.
- Inline recipes use the same `{embed:}` token the game renders. In the game an installed recipe viewer (JEI / REI /
  EMI) draws the recipe; with none installed the line shows nothing. The web page always draws its own grid, so a
  preview can show a recipe the game would leave out when no viewer is installed.
