Open guide pages, quests and skill trees in one book, and share team progress while you play.

Quest books, skill trees and guidebooks usually come from separate mods and separate screens. Kuronami's Guide reads all three from data packs and draws them together, with the same search, pins and item tooltips across chapters, tasks, rewards and reading pages.

## Features

- **Quests, skills and pages together** — quest, skill and guide-only chapters live in one book with dependencies, optional tasks, exclusive branches, repeatable quests and point costs. Each chapter chooses its own overview (`tree`, `gallery`, `catalog` or `list`), with adaptive gallery cards (`ROW` / `SPECIMEN`), horizontal step cards for concise `book_tree` flows, a width-reserving docked chapter rail with per-chapter progress bars, and `Space` / `[◎]` smart-focus navigation.
- **Pages that follow the game** — descriptions carry text, horizontal-rule tables, images, links to quests, recipes and browser pages, drop tables (`{drops:...}`), atomic cards (`:::card`), and inline item and entity icons whose localized names also expand in full-text search excerpts and hover summaries. `{embed:<recipe id>}` draws the recipe with JEI, REI or EMI when one is installed, styled to match the book theme with full slot-margin tooltips and `< 1/N >` carousels; with none installed, the line shows nothing.
- **3D scenes and model exhibition on the page** — `{scene:...}` plays a block-built scene step by step with block entities, captions, sounds and interactive 3D spatial annotations rendered as numbered callout pins with anti-overlap placement and fullscreen single-point focus, while `{model_view:...}` presents interactive rotating 3D stages for items, full armor sets, blocks and auto-framed entities.
- **Open the page for what you look at** — hold the guide key (G by default, rebindable) for about half a second over an inventory or viewer slot, a block you look at, or your held item, to open its page. Ctrl+K searches titles, headings, live item names and page text with CJK and partial-word N-gram matching across the multi-book library hub.
- **No book item needed by default** — the book opens without carrying a book item. Entries (book item, guide key, sign) and other features switch per book, and an author can instead require the item.
- **Multiple shells and adaptive navigation** — open books as a two-page spread with outer-top chapter tabs or a collapsible chapter drawer, an unrolling scroll (`shell.style: "scroll"`) with wide two-column hero detail, a collapsible technical sidebar (`shell.style: "sidebar"`), a single column, or a free canvas, all respecting per-book UI scale and narrow viewports.
- **Each book keeps its own look** — palette, backdrop, sounds, frame and layout are written in the book's own JSON or in files under its own namespace, so several mods' books live in one world and one install without restyling each other. A book that writes none of it draws exactly as before.
- **Progress while you play** — press J for the tracker beside the game screen, listing pinned quests and the next quest in the open chapter. A notice above the hotbar reports task progress as it moves.
- **Team progress** — use the FTB Teams party a pack already has, or `/kguide party` when it is not installed. A team shares completion; claimed rewards stay with the player who claimed them.
- **In-game authoring** — turn edit mode on, add and move nodes, edit tasks, rewards, conditions, chapters, tables, restrictions and translations, then export the book as a data pack. Edits validate before writing and stale revisions are refused.
- **One-time import** — `/kguide import ftbquests|puffish|patchouli|modonomicon|guideme [namespace]` converts an existing book into a separate data pack and reloads. FTB Quests and Pufferfish's Skills progress migrates with `dry_run` then `apply`; settings that cannot carry over are listed, and unhandled add-on task types are kept without blocking the quest.
- **Recipe viewers and tooltips** — JEI, REI and EMI show quests and loot crates in tabs styled to match each viewer, listing chapter, state, needed or rewarded items and crate odds. Viewers open a quest from an item, and item tooltips show which quests need it.
- **Restrictions and themes** — a pack can hold an item or block shut until a quest, stage, score, item, advancement or party size says otherwise, with the reason above the hotbar. The settings screen switches the look, and resource packs can restyle palette, pictures and sounds.
- **Extension points for other mods** — register task, reward and condition types, named events, state readers and page parts other mods draw on pages; choose quest-screen rows, declare editor fields, and listen for stage, claim and task events. KubeJS can do the same on NeoForge; types without declared fields edit as JSON.
- **Headless page parts & addon API v5** — an addon can open its book item in one call (`GuideApi.useGuideBook`), register its own whole book screen or entity preview customizer, or draw one entry's page, 3D model, scene or recipe into its own rectangle with the client widgets, reading the synced books, entries and search hits as plain records.

A book item still opens the book from the inventory. In the world, a quest block opens one quest, a barrier gates progress, a detector turns a redstone pulse into progress nearby, and task screens take item, fluid and energy hand-ins. Loot crates roll their reward table on use (or sneak for the stack), a crate opener rolls crates from a hopper, and Jade's overlay on a barrier shows what it asks for.

## Data and commands

Books, chapters, Markdown pages, reward tables, patches and translations live under `data/<namespace>/kuronami_guide/`. A pack can ship its own book, or patch a chapter another pack ships without copying the whole file.

- `/kguide import ftbquests|puffish|patchouli|modonomicon|guideme [namespace]` — convert a book into the world's `kguide_import` data pack and reload.
- `/kguide migrate ftbquests|puffish [namespace] dry_run`, then `apply` — copy existing progress into the team records.
- `/kguide edit` — turn the in-game editor on or off.
- `/kguide validate` — list errors and warnings by chapter.

The original FTB Quests and Pufferfish's Skills files are only read, and migration backs up the progress file before it changes anything.

## Dependencies and limits

- Kuronami's Quest Tree 1.x books and saved progress are not read: the old `progression/` tree is no longer read, and there is no conversion for it. FTB Quests or Pufferfish's Skills books come in through the import above.
- FTB Teams is optional: without it, `/kguide party` works, and without a party a player progresses alone.
- Optional integrations stay optional: a `currency` reward needs an FTB Library economy provider, a `trophy` reward needs Kuronami's Trophies, stages set by other mods are read through Pack Stages, and energy tasks need NeoForge's energy API or Team Reborn Energy on Fabric.
- Importing, migrating and editing write into the world. Copy the world first before using them on a pack people already play.

<p><a href="https://www.patreon.com/KURONAMI333"><img src="https://media.forgecdn.net/attachments/description/1564253/description_0b5d69f3-bf0d-4a38-8894-6883abaa65e9.png" width="250" height="100" alt="Support my mods on Patreon"></a> <a href="https://x.com/kuronami333"><img src="https://media.forgecdn.net/attachments/description/1564253/description_0ed421f9-f6e1-4334-8e1e-fac25c804fe6.png" width="250" height="100" alt="Follow @kuronami333 on X"></a> <a href="https://www.youtube.com/channel/UCoimycJCVZmxNKyX9Vr7Apg"><img src="https://media.forgecdn.net/attachments/description/1564253/description_b953be14-e0c1-4290-b5d3-5ae75107ce90.png" width="250" height="100" alt="Watch KURONAMI on YouTube"></a></p>

<p><img src="https://media.forgecdn.net/attachments/description/1537959/description_582d8b5a-1840-40ee-b403-c361b7f74006.png" alt="Need a custom mod?" width="776" height="95"></p>

<p align="center" style="text-align: center;">Paid commissions for videos, streams and servers. Send me your idea: <a href="mailto:kuronami.mods@gmail.com">kuronami.mods@gmail.com</a></p>

<p><img src="https://media.forgecdn.net/attachments/description/1537959/description_a7712950-22d2-40cb-94f6-b8edc51870b9.png" alt="" width="776" height="56"></p>

All Rights Reserved. Free to put in any modpack, on any platform, monetised or not - no permission needed, no credit required. Other mods may use the public API to build addons; do not bundle this mod's jar inside them. Data packs, resource packs, guide books, translations, configs and KubeJS scripts for this mod may be made and shared, including in paid packs. Source is published so you can read exactly what it does.

Bugs and questions: comment on the CurseForge page, or DM [@kuronami333 on X](https://x.com/kuronami333).

Source: https://github.com/KURONAMI333/kuronami-guide
