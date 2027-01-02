# Changelog

## 4.0.0

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4 (JEI recipe-slot hover expansion applies to 1.20.1 and 1.21.1 where JEI integration is present).

- **Adaptive chapter navigation (`BookNavLayout` / `shell.chapter_nav`)**:
  - Replaced side-ribbon chapter overflow with a three-mode adaptive navigation system: outer-top protruding tabs above the top book edge for compact chapter counts, an inline chapter switcher with a collapsible (and wide-screen pinnable) full-chapter drawer for larger books, and explicit opt-in legacy side ribbons (`chapter_nav: "auto"|"top_tabs"|"drawer"|"ribbon"`).
- **Large-stage 3D scenes & numbered spatial callout pins (`AnnotationPinLayout`)**:
  - Expanded embedded `{scene:...}` stages in spreads and fullscreen views, added crisp rounded `13×13` numbered callout pins with automatic force-directed anti-overlap separation (`annotation_style: "pins"|"wireframe"|"hidden"`), consolidated playback/step/fullscreen controls into a single compact toolbar, and replaced the toolbar row in place with step captions so the 3D stage never shrinks.
  - Refined `GuideSceneScreen` with single-annotation hover/click highlight, interactive footer pips, and dimmed non-active callouts.
- **Adaptive gallery cards & wide scroll detail (`OverviewAdaptiveLayout` / `WideDetailLayout`)**:
  - Upgraded `overview: "gallery"` to automatically choose between full-width `ROW` cards (comfortable `62px` rows for compact 1–6 entry chapters, 2-column rows for larger lists, with live `{item_name:...}` summaries and guaranteed ellipsis truncation) and `SPECIMEN` portrait cards when a strict majority of entries showcase 3D entities/models (`overview.gallery_mode: "auto"|"row"|"specimen"`).
  - Upgraded `ScrollBookScreen` detail pages to a two-column split layout (42% pinned 3D hero stage + 58% scrolling prose/drops) on wide viewports (`>= 520px`), with framed single-column hero cards on narrower screens.
- **Reading typography, search live names & JEI slot hover polish**:
  - Removed vertical grid lines from Markdown tables for cleaner horizontal-rule book tables, distinguished H1/H2/H3 heading treatments, resolved `{item_name:...}` / `{item:...}` / `{tag:...}` tokens to live localized item names across full-text search haystacks, excerpts, card summaries, and node hover tooltips, and expanded JEI recipe-slot hover hitboxes to include outer slot margins (such as 26×26 crafting output frames).
- **Flow step cards & blueprint canvas for `book_tree` (`BookFlowCardLayout`)**:
  - Added automatic horizontal `48px` step cards for simple 2–4 node `book_tree` chapters (with 18px icons, live 1-line summaries, directional arrows, and soft-progress states; configurable via `tree.card_mode: "auto"|"cards"|"nodes"`).
  - Raised `BookTreeLayout.MAX_FIT_ZOOM` to `1.65`, added a two-tier blueprint grid (`24px` minor / `48px` major + corner reticles), 2-line wrapped permanent node labels, and full prerequisite-chain edge highlighting on hover.
- **Quest tree docking, smart focus & quick-card yield (`TreeSmartFocus`)**:
  - Upgraded `keep_rail_open` in `ProgressScreen` to a width-reserving docked chapter rail (auto-docked at `>= 640px` when unset, automatically scrolling the active chapter into view, drawing `2px` per-chapter progress bars, shifting the chapter header cleanly beside the rail, and temporarily yielding to its `24px` icon column whenever `NodeQuickCard` opens below `720px`).
  - Added `Space` / `[◎]` smart-focus toggle cycling between the `CLAIM → OPEN → ROOT` centroid (`zoom 0.90–1.35`) and full chapter fit across both quest and skill chapters, full `PathFinder` prerequisite-chain edge highlighting on hover, and a compact bottom-center `▸ Claimable` / `▸ Next` action chip.
- **Multi-book library hub refinement (`BookLibraryScreen` / `BookLibraryLayout`)**:
  - Removed left vertical accent bars across featured and handbook cards, promoted `24px` book icons inside `28×28` pedestals with subtle `2px` top-edge highlights reserved for books declaring an explicit `theme` or `accent`, placed the cross-book search trigger on its own `gridX`-aligned row below the header, and added a `"Continue"` bookmark tag for the most recently opened book.

## 3.0.2

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Fixed `BookSpreadIndexScreen` tree view buttons (cover CTA, header tree icon, and right-edge tree ribbon) silently doing nothing when the currently selected chapter uses `overview: "catalog"` or `"list"`; switching to board view now automatically selects the most relevant board-capable chapter (`tree` or `gallery`, preferring the last viewed board chapter, then the active soft-guide chapter, then the first `tree` or `gallery` chapter).
- Upgraded the spread index search field in `BookSpreadIndexScreen` to search across every visible chapter of the book (titles, subtitles, item names, chapter names, non-`unknown` body text, and CJK 2-gram fallback), rendering ranked list rows with chapter labels and syncing the active chapter on click while keeping `unknown_when` entries spoiler-safe.
- Added automatic line wrapping and viewport clamping to `Ui.tooltip`, `Ui.tooltipAt`, and `Ui.tooltipAboveRight` so long hover descriptions stay readable inside narrow viewports such as `427×240` without clipping off-screen.
- Suppressed the duplicate blue mod-name second line in `InventoryQuestButton` hover tooltips when the book title already matches the owning mod's display name (falling back to the book summary when provided, or a single clean title line).

## 3.0.1

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4 (EMI tooltip fix applies to 1.20.1 and 1.21.1 where EMI integration is present).

- Fixed garbled hover tooltips (`NUL`/`SOH`/control glyphs) on embedded EMI recipes (`{embed:...}`) caused by swapped `FormattedCharSink.accept(index, style, codePoint)` lambda parameters in `GuideEmiPlugin`.
- Improved top-left `<` back button and `Backspace` navigation on board overviews (`gallery` / `tree`) in `BookSpreadIndexScreen` to step up to the book cover/chapter index spread whenever the book has a cover or multiple chapters (`Esc` still closes immediately to the game).
- Forced `Ui.drawTooltip` backgrounds to full opacity (`0xFF` alpha while keeping each theme's RGB surface tint) so hovered 3D scene annotations, gallery tooltips, and recipe hints never bleed underlying page text through on light or dark themes.

## 3.0.0

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- **Book typography, readability & spread composition**:
  - Expanded open-book spread page widths and refined typographic hierarchy across paper, dark, and custom themes, adding a persistent running header (chapter and entry title) on Page 3+.
  - Refreshed `:::card` to default to a clean borderless `section` layout (with explicit `frame`, `box`, `bar`, and `callout` variants), replacing pill-boxed `tag=` badges with theme-contrasted plain subtitle typography and automatic 2-line wrapping for long titles.
  - Added explicit `{page_break}` and `:::spread` controls for deliberate two-page spread composition.
  - Harmonized embedded recipe panels (`{embed:...}`) with active book themes (`paper`, `dark`, `forge`, `arcane`, `verdant`, and custom palettes) and raised WCAG contrast and unreached-node luminance across dark built-in themes.
  - Added automatic staggered label placement in `book_tree` and per-book UI scale (`GuideUiScale`) applied consistently across every guide, search, library, and settings screen, with live locale switching on open books and inventory buttons.
- **Two-tier `overview` pattern system & new book shells (`scroll` / `sidebar`)**:
  - Added per-book and per-chapter `overview` configuration (`tree`, `gallery`, `catalog`, `list`) so a single book can mix progression trees, visual galleries, two-column catalogs, and compact lists across chapters while keeping full `v2.x` compatibility.
  - Added `shell.style: "scroll"` (`ScrollBookScreen`) with unrolling scroll geometry, rod/band/paper textures, ambient particle atmosphere (`GuideAtmosphere`), ink seal silhouettes for unknown entries, and stamp reveal effects (`GuideStampEffect`).
  - Added `shell.style: "sidebar"` (`SidebarBookScreen`) with a collapsible technical-manual navigation sidebar that folds cleanly on compact viewports (`427×240`).
  - Upgraded full-text search (`GuideSearch`) with CJK / N-gram tokenization so Japanese, Chinese, Korean, and partial-word queries match accurately across titles, headings, and body prose.
  - Replaced the shared library button icon with a dedicated bookshelf glyph (`textures/gui/icon/library.png`).
- **Universal 3D model exhibition, loot drops & spatial 3D scene annotations**:
  - Added `{model_view:...}` (`mode=item|armor_set|block|entity`) and the headless `GuideModelWidget` API with interactive orbit rotation, AABB-based auto-fit framing (`ModelStageMath`), and `EntityPreviewCustomizer` / `EntityPreviewContext` hooks for mod-specific entity preview customization.
  - Added `{drops:...}` for compact theme-aware drop chips with stack counts, chance labels, hover tooltips, and recipe-viewer lookup.
  - Added 3D spatial `annotations` to `{scene:...}` (`box`, `line`, `diamond` with `pos` / `from`+`to`, `color`, `label`, `text`, and pack language lookup), rendering depth-aware wireframes and interactive hover tooltips in both embedded and fullscreen scene views.
  - Added real pixel silhouettes for unknown item-backed cards in `OverviewCardRenderer`.
  - Extended `GuideApi` to v5 with one-line helper methods (`GuideApi.useGuideBook`, `GuideClientApi.openBook(bookId, chapterId)`, `GuideClientApi.openBookFromItem`) and added a headless multi-language / narrow-viewport layout audit utility (`GuideLayoutAudit`).

## 2.7.0

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Inline text decoration primitives across spread, single-page, and canvas layouts (automatically theme-aware across `paper`, `dark`, `high_contrast`, `glass`, and custom palettes with WCAG contrast protection):
  - **Inline badges**: `{badge:<text> [tone=neutral|accent|warn|ok]}` and Markdown backtick shorthand `` `<text>` `` (`neutral` tone), rendered as rounded chips matching `{key:...}` metrics. Unclosed backticks remain literal.
  - **Item chips**: `{item:<id> badge [tone=neutral|accent]}` (also supported on `{tag:<id> badge ...}` and counted stacks), wrapping a 12px item icon and live item name inside a single rounded badge with full-chip hover tooltips and JEI/EMI/REI recipe lookup on click.
  - **Notebook highlighters**: `==<text>==` (`accent`) and `{mark:<text> [tone=accent|warn]}`, painting a translucent lower-half marker band beneath the text without obscuring readability. Unclosed `==` remains literal.
  - **Subtle underlines**: `__<text>__`, rendered as a 1px heading-ink underline distinct from accent links, with strict ASCII identifier boundary checks so `foo__bar` and `a_b_c` never misfire while prose works naturally across languages.
- Atomic item card blocks (`:::card`):
  - Added fenced `:::card [icon=<item_id>] [title=...] [tag=...] [tone=default|accent|warn] [style=box|bar]` ... `:::` containers supporting nested paragraphs, bullet lists, tables, badges, markers, keys, and item tokens.
  - Automatically falls back to the live display name of `icon` when `title` is omitted, provides a clickable 12px header icon with item tooltips and recipe lookup, and displays `tag` as a right-aligned mini-badge.
  - Measures each card atomically during spread pagination (`SpreadPageLayout`) so cards move intact to the next page instead of splitting mid-card (falling back to safe multi-page chunking only when a single card exceeds a full page height).
- Plain-text extraction hygiene:
  - Updated hover auto-summaries (`ClientText`) and full-text search indexing (`GuideSearch`) to extract clean readable prose from badges, highlighters, underlines, and `:::card` headers/bodies without leaking raw markup tokens.
- `GuideSceneScreen` paper-theme contrast fix:
  - Fixed header titles, subtitles, and footer control hints blending into the dark ground scrim (`GROUND_SCRIM`) on `paper` and other light themes by switching scrim-mounted chrome text and chips to high-contrast light inks while keeping materials cards and tooltips on their own surfaces.
- Additional rendering & parity polish:
  - Unified `#tag` cycling resolution and tag hover tooltips in `GuidePageView` (embedded guide widgets / canvas screens) for item badges, card icons, and inline item/tag tokens.
  - Defaulted `{entity_view:... style=silhouette}` captions to `"???"` when `name=` is omitted so undiscovered entities never leak their display names (`name=` still overrides explicitly).
  - Hardened spread card pagination (sending cards at the start of a narrowed Page 1 whole to a taller Page 2, deduplicating `{item:... label}` / `{recipe:...}` icons during giant-card paragraph splits) and bold/scaled badge trimming.

## 2.6.1

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Changed `give_book_on_first_join` default in `config/kuronami_guide-server.json` from `true` to `false` so first-join starter book delivery is opt-in per pack (set `"give_book_on_first_join": true` explicitly when a pack wants the book handed out automatically).
- Fixed a crash (`NullPointerException` in `TaskScreenBlock.setPlacedBy`) when placing task screens on NeoForge (1.21.1, 26.1.2–26.4) and Forge (1.20.1) caused by missing `ModBlocks.setTaskScreenAux(...)` registration wiring, and hardened `TaskScreenBlock.setPlacedBy` / `TaskScreenBlockEntity.removeAux` against 1×1 screens and null aux block lookups.

## 2.6.0

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Multi-book library hub refresh (`BookLibraryScreen` & `BookLibraryLayout`):
  - Added optional pack-wide `settings.library` configuration (`title`, `subtitle`, `open_mode`, `inventory_button`, `icon`, `backdrop`, and `palette`) so multi-book packs can present a themed library hub over a translucent world scrim, with grid-aligned back and cross-book full-text search (`Ctrl+K`) buttons.
  - Added optional book metadata (`summary` with `progression.<ns>.book.<name>.summary` fallback, `role: "featured" | "handbook"`, `category` section grouping, and texture `icon` support), rendering featured books as full-width hero banners above a responsive 2–3 column handbook grid.
  - Removed quest green progress bars on `soft_progress: true` and `features.progress_bar: false` guidebooks in the library (showing only a quiet `✓ reached/total` count when reached entries exist).
- Consolidated single-slot library button in inventory (`settings.library.inventory_button: "library"`):
  - Multi-book packs can collapse the top-left inventory shelf into a single library hub button (with custom item/texture `icon` fallback and 2-line title/subtitle tooltip), updating JEI/EMI/REI exclusion bounds to match.
- First-open onboarding, permanent library navigation, and cross-book `{link:...}`:
  - Added lightweight client-side opening history (`config/kuronami_guide-history.json`) supporting `settings.library.open_mode` (`"library"`, `"last_or_library"`, `"featured_or_last"`) and per-book `first_open: "cover"` (opening `book_tree` books on their cover with a Chapter Tree button on first visit, then directly in `book_tree` thereafter).
  - Added a permanent Library button to both spread and single-page article headers whenever 2+ books are visible.
  - Added `{link:<target> [label]}` as a first-class alias for `{quest:...}` with three-stage resolution (entry with `#section` → chapter → book), full cross-book Back restoration, always-visible subtle accent underlines (solid on hover), and destination hover tooltips.
- `book_tree` milestone labels & automatic hover summaries:
  - Added optional `node_labels` (`"current"`, `"milestones"`, `"all"`) on books and chapters plus per-node `show_label`, placing quiet collision-free secondary labels at readable zoom (`>= 0.65`) while preserving the primary current-node pill.
  - Automatically extracts a clean one-line plain summary from an entry's description when `subtitle` is omitted (never leaking hidden text while `unknown_when` is active).
- Article goal hint bar & pixel-style icon sizing fix:
  - Added optional per-node `goal` (falling back to `progression.<ns>.<chapter>.<node>.goal`) and `features.show_goal_hint` (default `true`), rendering a subtle one-line goal bar under article headers in `soft_progress: true` books (`▸ Goal: ...` updating live to `✓ ...` when reached).
  - Fixed high-resolution fallback icons (e.g. 64×64 marks drawn at 9–12px) blowing up to 64×64px when `palette.pixel_style: true` is active.

## 2.5.0

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- `book_tree` soft-progress "Next" shortcut bar:
  - Added a dedicated bottom `Next: <entry>` shortcut bar below the `book_tree` canvas whenever `features.soft_progress` is enabled, reserving canvas height so auto-fit and the view-reset chip never overlap it.
  - Shows a subtle right-aligned chapter hint when the next recommended entry belongs to a different chapter, switches to that chapter on click, and opens the entry page directly.
  - Unified the `spread` view's bottom `Next` bar to match with the same accent edge bar and pixel chevron.
- One-click `book_tree` ↔ `spread` cover & index toggle:
  - Added a right-edge `Cover & Index` (`book`) ribbon on `book_tree` books that toggles cleanly into the `spread` cover (`landing_text` with multi-paragraph `\n` line breaks) and text chapter/entry index, while keeping the active view across resizes and page returns.
  - Placed a matching `Chapter Tree` (`tree`) ribbon at the exact same right-edge coordinate in `spread` view (and wired the header tree button to return to `book_tree` as well), capped right-edge bookmarks safely above the ribbons even on compact 854×480 screens, highlighted the active `i` cover toggle button, and displayed the selected chapter title on the right page beside the cover.
- Optional one-line chapter subtitles:
  - Chapters now resolve an optional one-line `subtitle` (inline JSON string/key first, falling back to `progression.<ns>.<chapter>.subtitle` across data-pack and resource-pack language files; an explicit empty string suppresses fallback) and expose it via `GuideDataView.chapterSubtitle(chapterId)`.
  - Displayed cleanly as a second muted header line in `book_tree` (expanding the header only when present, with hover tooltip on ellipsis) and as a two-line tooltip on left chapter ribbons and spread chapter rows.
- Three-tier lock-free visual hierarchy & current-node pill in `book_tree`:
  - Refined `soft_progress: true` nodes into three lock-free tiers: reached entries (calm ink rim and check), the single recommended entry (strong accent rim, gentle breathing halo, and a single floating label pill that keeps a 4px breathing margin and picks the wider open side around branching tiles), and unreached future entries (softly muted veil that immediately clears on hover, remaining freely clickable).
  - Matched requirement curves with three subtle ink tiers (reached-to-reached, reached-to-current accent guide, and muted future paths) and raised left chapter ribbon soft marks above 3D block icons.
- Topological entry ordering for 2D tree chapters:
  - Chapters with in-chapter dependency edges now sort entries topologically (breaking ties left-to-right by `(x, y, key)` and handling cycles safely) across `book_tree`, `spread` lists, and `soft_progress` guidance so upper branches never precede their entry root, while dependency-free catalog grids keep classic `(y, x, key)` order.

## 2.4.0

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Live advancement & soft-progress condition hooks (`B-1`):
  - Automatically extracts every `advancement:<ns:path>` referenced in page `:::if` blocks, inline `{button:... when=...}`, entry `unknown_when`, `stamp.when` / `stamps[].when`, canvas `frame.slots[].when`, and book-level `sync_advancements`, syncing only the satisfied subset live in `guide_advancements` on advancement grant/revoke with zero save growth, zero chat messages, and zero toasts.
  - Extended `PageConditions` (`:::if` / `:::else` / `:::`, including nested fences) with `reached:self`, `reached:<node>`, and `advancement:<ns:path>`.
  - Added conditional `"when"` expressions to canvas frame slots (`BookShell.SlotSpec`), skipping surface, contents, and hit-testing cleanly whenever false.
  - Added six read-only query helpers to `GuideDataView` (`isReached`, `isAdvancementDone`, `evalCondition`, `softGuideCurrent`, `isUnknownActive`, `activeStampTexture`) while keeping all existing record constructors backwards-compatible.
- Silhouette / sumi-ink 3D entity previews & headless widget (`B-2`):
  - Extended `{entity_view:...}` with `style=normal|silhouette|ink`, `silhouette=true`, and `tint=#RGB|#RRGGBB|#AARRGGBB` (vertex-tinted silhouettes and sumi-ink tones on 1.20.1 / 1.21.1; render-state light-masked silhouettes on 26.1.2–26.4 where `tint` is ignored). Canvas `body` slots now also render inline `{entity_view:...}` blocks (pair with `"exclude": ["entity"]` when placing a separate `kind: "entity"` slot).
  - Added headless `com.kuronami.guide.api.client.GuideEntityWidget` (drag-to-rotate with 3-second automatic resume, lazy revision reload, style/tint/scale/offset/NBT setters) and canvas slot `kind: "entity"` with `hide_when_empty`.
- Unknown entry placeholders & conditional stamps (`B-3`):
  - Added optional per-entry `unknown_icon` (item or `{"texture": "..."}`), `unknown_when` (default `not:reached:self`), `unknown_title`, and `stamp` / `stamps` (`texture`, `when`, `position`, `size`, `page_size`) applied consistently across spread/index lists, `book_tree`, entry pages, and canvas slots.
  - Added inline `{stamp:<tex> [size=N] [align=left|center|right]}` page blocks.
- Horizontal scroll-strip canvas navigation & API v4 (`B-4`):
  - Added `mode: "strip"` to canvas `kind: "nav"` (`scope=entries|chapters|all_entries`, `card_w`, `card_h`, `gap`, `show_labels`, `show_arrows`, wheel-to-horizontal scrolling, `<`/`>` buttons, drag scrolling with click threshold, automatic follow on selection, and full `unknown_*` / `stamp` / `soft_progress` integration).
  - Bumped `GuideApi.apiVersion()` to `4` and added `GuideApi.Feature.CODEX_HOOKS`.

## 2.3.0

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Top-left inventory book shelf & clean first join:
  - Displays icon-only buttons for every visible guide book along the top-left edge of survival and creative inventories, clearing the recipe book automatically when opened and registering exclusion zones with JEI, EMI, and REI (1.21.1).
  - Added `features.inventory_button` (boolean; defaults to `true` on `quest_tree` and `guidebook`, `false` on `minimal`) to control whether a book appears on the inventory shelf.
  - Stopped handing out a duplicate generic starter book on first join when standalone guidebooks handle their own access (`StarterBookRule`).
- Complete hiding of internal pack/editor items from player inventories and recipe viewers:
  - Removed all 11 internal items (`guide_book`, `quest_task_block`, `quest_barrier`, `quest_detector`, `task_screen_1/3/5/7`, `task_screen_configurator`, `loot_crate_opener`, `loot_crate`) from creative tabs (including Operator Utilities), tagged them with `c:hidden_from_recipe_viewers`, hid their plain stacks in JEI, EMI, and REI, and suppressed empty quest/crate categories and workstations when no quests or crates exist.
  - Removed the generic `guide_book` crafting recipe and recipe-unlock advancement so picking up a vanilla book never unlocks an unused guide book recipe.
  - Registry entries, existing worlds, `/give`, and `/kguide book` remain 100% intact; added OP command `/kguide admin_item <item>` (permission level 2, full MC 26.4 command validation support) for pack authors.
- Lock-free soft guidance (`features.soft_progress`):
  - Added opt-in `features.soft_progress` (default `false`) and per-entry `reached_when` conditions (reusing the existing condition schema, evaluated server-side and synced live on advancement grant/revoke via `guide_reached` with zero save growth, zero chat spam, and zero toasts).
  - Keeps every chapter and entry freely readable with no locks, no `0/N` progress bars, and no unread diamond noise, highlighting reached entries with a calm ink check (`✓`), the next recommended entry with a subtle accent bookmark (`▸`) and light row tint, and a one-click `▸ Next: <entry>` shortcut at the foot of the cover and left page.
  - Automatically lands on the newly active chapter when reopening the book after advancing, ignores reference chapters without `reached_when`, and integrates naturally with `book_tree` (subtle reached rim/tick and accent halo on the active node).
- Guidebook polish:
  - Fixed a duplicate ornamental separator line on the book cover (`introMode` and flat-index landing page).
  - Added inline texture icon support in tooltip tokens, angled centered `{entity_view:...}` rendering, improved table widths, 1.20.1 nine-slice rendering, and scene tooltip polish.

## 2.2.1

Minecraft 26.4 (NeoForge and Fabric) server compatibility hotfix. Minecraft 1.20.1, 1.21.1, and 26.1.2–26.3 remain on 2.2.0 with no changes.

- Fixed a dedicated server startup crash on Minecraft 26.4 (`UnsupportedOperationException` during command registration) by routing `/kguide` command arguments, server-only suggestions, and permission checks through Minecraft 26.4's `SerializableArgument`, `SuggestionProviders.serverOnly`, and `PermissionProviderCheck` APIs.

## 2.2.0

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- In-book 2D chapter tree (`features.index_layout: "book_tree"`):
  - Opens chapters as an interactive zoomable, pannable 2D progression map inside a seamless single-board book frame (preserving the leather border, corner fittings, and symmetric inner corner ornaments with no spine stitch), complete with a subtle blueprint dot grid, reset button, and single-click navigation into entry pages and back.
  - Moves chapter tabs to outer-left dovetail ribbon bookmarks (selected chapter stands out further; many chapters page vertically with arrows) and places search and settings on matching outer-right ribbons, freeing the full inner header width for chapter titles.
  - Renders book-tree node plates from each shape's Euclidean distance field so every shape — including non-convex gears — gets uniform sculpted bronze/charcoal or sepia/parchment rim bevels, recessed inner plates, and a clean uniformly dilated outer hover glow.
  - Draws dependency connections as smooth curved paths with symmetric antialiased arrowheads trimmed cleanly at the base, and guarantees vertical symmetry on 45-degree branches.
- Book-bound settings screen:
  - Opening settings from inside a book now keeps that book's leather binding, paper palette, and world backdrop instead of switching to a dark full-screen overlay, returning smoothly on `<`, outside click, `Esc`, or `Backspace`.
  - Pure reading books (`tasks: false` and `hud: false`) hide quest-only notification, tracker, rail, and auto-pin rows, keeping only reading-relevant preferences.
- Related-entry footer & 3D entity previews:
  - Added `features.related_links` (boolean) to control trailing "Next / Requires" pills on entry pages; defaults to off on `book_tree` books (where the chapter map already shows every neighbour) and on everywhere else, with tighter, cleaner spacing when shown.
  - `{entity_view:...}` 3D previews now smoothly resume automatic rotation from the hand-turned angle after 3 seconds without interaction instead of remaining frozen after a drag.

## 2.1.4

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Embedded JEI recipe slot lookup (`{embed:<recipe id>}`):
  - Left-clicking a slot opens its recipes (`R`), right-clicking opens its uses (`U`, matching JEI's input + catalyst focus), and pressing `R` or `U` while hovering any ingredient slot triggers the same lookup across spread, single-page, and canvas layouts (supports items, fluids, and other JEI ingredient types).
- Smarter `G` key item lookup priority (`GuideIndex`):
  - Pages whose own icon (excluding generic book icons) or `{spotlight:...}` matches the item now outrank overview/summary pages that only feature (`{item_grid:...}` / `{embed:...}`) or mention (`{item:...}` / `{item_name:...}`) the item in body text, while locked pages still fall back cleanly to lower tiers.

## 2.1.3

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Live item names in guide pages (single source of truth from `ItemStack.getHoverName()`):
  - `{item:<id> [count] label}` (also `{tag:<id> [count] label}`, `name`, or `label=true`): draws the live item name right beside the 12 px icon (with `x<count>` when a count is given), while plain `{item:<id>}` keeps drawing only the icon for existing books.
  - `{item_name:<id>}` (supports `#tag`): inserts the live item name inline without an icon, with hover tooltip, click-to-recipes, and `G` key item lookup support.
  - `{item_grid:<id>,... labels=true}` (alias `label=true`): displays each slot's live item name centered beneath its frame (1x crisp text, wrapping up to two lines with ellipsis), with hover and click support across the whole slot.

## 2.1.2

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Embedded recipe tooltips and slot overlays:
  - JEI recipe embed overlays now render after the page or canvas pane releases its scissor clip, so tooltips and slot highlights never get cut off at the spine, page edge, or narrow canvas bounds.
  - Raised guide screen tooltips to the vanilla tooltip depth layer (`Z = 400` on 1.20.1 and 1.21.1) so header and link tooltips always render in front of 3D items inside embedded recipes and slots.
- Single-book guidebook header cleanup:
  - Pure guidebook entry pages now default to a clean two-element header — the chapter breadcrumb (linking back to the index) and the `<` back button — while still honoring explicit `frame.chrome` overrides.
  - Added the settings gear button to the book cover and index header so client settings remain one click away without cluttering individual entry pages.
  - Reclaimed 12 px of duplicate right-side padding from spread page breadcrumbs so longer chapter names fit cleanly.
- Scalable item displays in pages:
  - `{spotlight:...}` and `{item_grid:...}` now accept `scale=<number>` or `size=<small|medium|large|xlarge|hero|px>` so featured items can be displayed larger while keeping existing pages unchanged at default scale.

## 2.1.1

All changes below apply to every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Controls cleanup: reduced global Minecraft key bindings from 20 down to 2 (`Open guide page from item [G]` and `Open Progress [K]`). All 18 book- and editor-local shortcuts now run directly inside book screens without colliding with vanilla movement or inventory keys, and tracker visibility continues to be toggled from the settings screen.
- Spread page typography and layout polish:
  - Entry page titles on standard spread books now render at 1.25× bold with balanced vertical spacing between the header utility row and the ornamental divider.
  - Bullet items that split across a page break no longer draw a duplicate bullet dot at the top of the continuation page.
  - Bullet parsing now recognizes leading indentation, formatting codes, and inline tokens such as `- {item:...}` while leaving italic/bold/horizontal-rule syntax untouched.
  - Spread page headers reclaim the space left when the tree button is hidden on pure guidebooks, and suppress ellipsis-only (`...`) breadcrumbs when space is too narrow to show any chapter text.
  - Pure guidebook chapter lists (`tasks: false` and `progress_bar: false`) no longer expose `0/N` completion counters on read chapters.
- Creative tab and block/item art polish:
  - Moved pack-author and operator blocks/items out of the vanilla Tools & Utilities tab into the Operator Utilities tab.
  - Replaced placeholder vanilla-derived models and textures on the Quest Task Block, Quest Barrier (with dedicated cutout transparency), Quest Detector (off and powered states), Task Screen (front, side and back), and Task Screen Configurator with original Kuronami's Guide artwork.

## 2.1.0

The feature set below is the same on every supported cell: Minecraft 1.20.1, 1.21.1 and 26.1.2–26.4.

- Book layouts: besides one scrolling column, a book can open as a two-page spread or as a navigation pane beside the page, and a book can lay its page out on a free canvas — text, scene, recipe, title, navigation, task, related-entry, search, control, image and text slots placed by the frame, with surfaces (solid, nine-slice, stretch, bracket corners, none), stacked layers and per-slot options.
- Per-book customization: palette, backdrop blur and scrim, sounds, frame shape and layout live in the book's own JSON or in files under the book's own namespace. Several mods' books share one world and one install unchanged — one book's frame, palette or pictures never restyle another book. See `_docs/CUSTOMIZING_BOOKS.md`.
- Headless parts API: an addon can register its own whole book screen (`BookScreenFactory`), read the synced books as records through `GuideDataView`, and draw one entry's page, scene or recipe into its own rectangle (`GuidePageWidget`, `GuideSceneWidget`, `GuideRecipeWidget`), turning and clicking included.
- Recipe embeds page through every matching recipe with a `< 1/N >` carousel instead of showing only the first.
- Full per-book, per-chapter, chrome and per-scene feature toggles (`preset`: `quest_tree` / `guidebook` / `minimal`, all 25 `features` flags, 12 `frame.chrome` switches, and 7 per-scene switches) so every capability turns on or off in one line.
- 3D page scenes render block entities and fluids in-place with solid-first block picking, honor NeoForge/Forge model `render_type` layers, scale depth clipping dynamically for large multiblocks and zoom, avoid duplicate `ENTITYBLOCK_ANIMATED` rendering, open into a full-screen zoomable viewer from the corner expand button, support single-layer inspection alongside stacked layers, and offer an opt-in required-blocks list (`materials`, off by default) with clean hover tooltips and R/U recipe lookup.
- Book navigation and spread polish: `GuideClientApi.openBook` / `openEntry` for custom mod book items, direct tree/index and settings buttons in page headers, creative-inventory guide button support, exact crosshair centering for the hold-key ring, centered spread index headings and cleaner unread marks without world-backdrop occlusion, natural inline wrapping for long links and item icons, one-press `Esc` to close books back to the game (`Backspace` or `<` steps back one screen, while search/lightbox/fullscreen-3D modals still dismiss on `Esc`), and synced last-visited chapter tracking across all book screens.
- The quest and loot-crate tabs in JEI, REI and EMI follow each viewer's own tab style.
- Fixed `/kguide export`, `/kguide cleanup_translations execute`, and `tools/guidebook_build.py` to target the `kuronami_guide/` v2 layout (preserving book settings, pages and scenes on export).

## 2.0.0

Kuronami's Quest Tree is now Kuronami's Guide (mod id `kuronami_guide`, command `/kguide`). Books and saved progress from 1.x are not read; FTB Quests and Pufferfish's Skills books come in through `/kguide import`.

- Guide-only chapters sit beside quest and skill chapters in one book, drawn as a tree, a research map, an index or a grid.
- Pages carry text, images, inline item and entity icons, links, and 3D block scenes that play step by step with captions and sounds.
- `{embed:<recipe id>}` draws the recipe with JEI, REI or EMI; with none installed, the line shows nothing.
- Hold the guide key (G) over a slot, the block you look at or your held item to open its page. Ctrl+K searches page text.
- The book opens without a book item by default; each entry (book item, guide key, sign) and feature switches per book.
- The J tracker lists pinned quests and the next quest beside the game screen, and task progress shows above the hotbar.
- `/kguide import` also reads Patchouli, Modonomicon and GuideME books.
- Other mods can register named events, state readers and page parts drawn on pages, in addition to task, reward and condition types.

## 1.1.0

- Descriptions can embed a recipe with `{embed:<recipe id>}`; the existing `{recipe:}` link stays an external-viewer link. Crafting grids and furnace-family recipes are drawn as slots, with an item row and viewer link for other types.
- Quest search also matches the text of descriptions, including Japanese substrings, and treats full-width and half-width letters alike.
- The G key (rebindable in Controls, toggle in the client settings) opens the guide page of an item hovered in JEI, EMI or REI, or in an inventory.
- A node's details have a "Read page" button; the page returns to the same node in the tree, and its quest links open other nodes.
- A Markdown manuscript can be converted into a chapter, its language file and a static web page with `tools/guidebook_build.py` in the source repository; the format and a worked example are in `_docs/GUIDEBOOK_SOURCE.md` there.

## 1.0.0

- First release.
- Quests and skill trees are drawn on one map, with dependencies, optional tasks, exclusive branches, repeatable quests, pins, search, zoom and a minimap.
- A large book stays light: a chapter draws only the part of the map that is on screen.
- Team progress: FTB Teams parties when the mod is installed, or the built-in party commands otherwise. Claimed rewards stay with the player who claimed them.
- In-game editor: add, move, link and delete nodes; edit tasks, rewards, conditions, chapters and reward tables; undo and restore deleted chapters and nodes; export the result as a data pack.
- Import from FTB Quests and Pufferfish's Skills, with a report of settings that could not be carried over. A task or reward of a type nothing handles (an add-on's kind, such as FTB Money) is kept as written, so a mod that registers that type can use it; until then it is neither counted nor shown, and the quest around it still works. Importing a book that is already loaded under another namespace (a KubeJS data pack, an earlier import) warns in chat with the namespace and the number of overlapping chapters, and `/quest_tree validate` reports the same overlap.
- Copy existing FTB Quests or Pufferfish's Skills player progress into the new team records. `dry_run` first, then `apply`; the progress file is backed up before it changes.
- A quest book item opens the screen. A quest block opens one quest, and a barrier block opens only after a quest or stage is reached.
- JEI, REI and EMI can open a quest from an item, and quest descriptions can open a recipe, another quest or a link.
- Item tooltips show which quests need the item.
- A paper theme in the settings screen: a light paper look for the map, panels and tiles. On a light ground, text and the colour codes in imported names and descriptions are darkened until they read; the chapter title sits on its own panel, so it reads over any background picture. High-contrast mode turns the theme off. Themes are resource-pack files, so a pack can restyle or replace one.
- Loot crates: a crate item and a crate block roll a reward table. The recipe viewers show the chance of each reward, and a table can guarantee an entry after a run of misses.
- Stage tasks and stage conditions count a stage the book itself granted on both loaders, not only through Pack Stages.
- A save whose main file is missing is restored from the backup instead of starting empty.
- Quest givers: right-click a linked entity or quest board to open the book on a quest or chapter. `/quest_tree giver set|clear`, `QuestTreeApi.open` and KubeJS `QuestTree.open` link one from a command, another mod or an NPC script.
- `/quest_tree validate` reports problems in overlay restriction rules, not only in the pack's own restrictions file.
- The rest of the FTB Quests operator commands: `/quest_tree book_lock` closes a team's book, `progress` sets one task counter, `complete_all` finishes every quest, `open_book` opens the book at a chapter or quest, `chapter generate` makes a chapter from the creative list, a player's inventory or a container, and `table export|import|delete_empty` moves reward tables in and out of containers and removes empty ones. `cleanup_translations` finds and deletes language keys the book no longer reads.
- Other mods can register task, reward and condition types, say how their rows look on the quest screen (icon, name, progress), and listen for progression events. KubeJS can do the same on NeoForge. A registered type can describe the fields the in-game editor shows for it; a type that does not is edited as one JSON row.
- Restrictions on the `attack` action are enforced on the held item, and a build layout never loads chunks from the placement tick.
- A progress payload over the network limit now tells the player and online operators that the book is out of date instead of only writing a log line.
- Reward tables roll the same entries the editor and the recipe viewers show: an unreadable weight can no longer win in a crate while looking impossible elsewhere. A crate whose whole table is unreadable is no longer consumed for nothing, and the ceiling check reads such an entry as unpayable.
- Daily and weekly rounds still end while a team's book is locked, and the detector block no longer moves tasks while it is locked.
