# API for other mods

The Guide API lives in `com.kuronami.guide.api` in `common` and has the same shape on NeoForge and Fabric. A mod that uses it references Guide as `compileOnly` and can keep it optional at runtime (when Guide is absent, the registration calls are simply never made).

## Registering a type

```java
ResourceLocation id = ResourceLocation.fromNamespaceAndPath("example", "level");
GuideApi.registerTaskType(id, context -> context.player().experienceLevel);
GuideApi.registerRewardType(id, context -> context.player().giveExperienceLevels(5));
GuideApi.registerConditionType(id, context -> context.player().experienceLevel >= 30);
```

Registering the same id again replaces the previous handler (a Java registration). `unregisterTaskType` / `unregisterRewardType` / `unregisterConditionType` also exist, for script reloads.

For description colours, links and images, see [_docs/DESCRIPTION_TEXT.md](DESCRIPTION_TEXT.md).

On the data side, write the registered id as-is.

```json
{
  "tasks": [
    { "type": "example:level", "count": 30,
      "conditions": [{ "type": "example:enabled" }] }
  ],
  "rewards": [
    { "type": "example:prize", "conditions": [{ "type": "example:enabled" }] }
  ]
}
```

- **Tasks**: on each server tick, `GuideTaskType.progress(TaskContext)` is called and the returned value is saved as progress. The task's target can be read through `context.maxProgress()`; `context.currentProgress()` is this task's current value.
- **Rewards**: `GuideRewardType.give(RewardContext)` is called when a claim is confirmed. Guide catches and logs exceptions. Permission, distance and similar checks are the handler's responsibility.
- **Conditions**: a task advances and a reward is given only when every entry in `conditions` is true. The five built-in types (`stage`, `score`, `item`, `advancement`, `party_size`) and registered types are evaluated by the same check. A type counts as built-in only when it has no namespace (`item`) or uses `kuronami_guide:item`; any other namespace (`example:item`) always looks in the registry even when the id matches a built-in. Registered types are matched by their full namespaced id, and a type found in neither place is false (fail closed).
- Registered types are excluded from `ProgressValidator`'s unknown-type warnings and errors. Conditions treat built-ins and registered types as known; anything else is a warning (the node is not dropped).

## Editing a registered type

The in-game editor draws a registered type beside the built-in ones. Without a declaration it shows the type's own members as one JSON row; describe the fields to get one row per member instead.

The editor's type list and field rows do not depend on the client having the mod. The server puts the type ids it registered (Java add-ons and KubeJS `server_scripts` alike) and their declared fields into the bundle it sends to an editor, and the client uses those together with its own registrations. A server-only add-on is therefore pickable and editable from a client that does not have it. The server also resends its bundle to connected clients when a registration changes after the book loaded (a script reload), checked once per server tick through `GuideApi.registryVersion()`, so which imported types are skipped never disagrees between server and client.

```java
ResourceLocation heldLevel = ResourceLocation.fromNamespaceAndPath("example", "held_level");

GuideApi.registerTaskType(heldLevel, context -> context.player().experienceLevel);
GuideApi.describeTaskType(heldLevel, List.of(
        GuideField.integer("level", "example.field.level"),
        GuideField.choice("scope", "example.field.scope", "self", "team")));

ResourceLocation prize = ResourceLocation.fromNamespaceAndPath("example", "prize");
GuideApi.registerRewardType(prize, context -> context.player().addItem(new ItemStack(Items.DIAMOND)));
GuideApi.describeRewardType(prize, List.of(GuideField.integer("count", "example.field.count")));
```

A path is written the same way Guide's own fields are: dotted, with array indexes in brackets (`level`, `item.id`, `drops[0].chance`). An empty value clears the member. `kind` picks the control:

| `kind` | Control |
|---|---|
| `text` / `multiline` | a single line / a paragraph box |
| `int` / `decimal` | a number; text that does not parse is not written and the row says so |
| `bool` | a toggle; off removes the member |
| `enum` | a value cycled from `options`; `""` means not written |
| `item`, `entity`, `dimension`, `biome`, `structure`, `advancement` | an id with a search list; typing an id the list lacks still works |
| `ids` | a JSON array of ids, as one comma-separated line |
| `json` | any JSON value as compact text; unreadable text is not written and the row says so |

`label` is a translation key; a blank label shows the path. The type's own name in the picker is `screen.kuronami_guide.editor.task.<id>` / `.reward.<id>` when a resource pack or lang file supplies it, and the id otherwise. Do not declare `type`, `title`, `icon`, `optional`, `text`, `conditions`, `toast` or `imported_unmapped` (and for a reward `team`, `auto` or `exclude_from_claim_all`); the editor already draws them for every type, and a declaration for one is ignored. `describeTaskType(id, List.of())` removes an earlier declaration, and a type that declares nothing (or only shared members) keeps the JSON row.

A type with no declaration edits every member except the shared ones as one compact JSON object; leaving a member out removes it. Changing a type drops the members only the old type owned, so switching from a registered type to a built-in one removes what the registered type's row held.

On KubeJS (NeoForge), a script passes the same list as JSON text:

```js
Guide.registerTask('example:held_level', context => context.player().experienceLevel)
Guide.describeTask('example:held_level', '[{"path":"level","kind":"int","label":"example.field.level"}]')
```

## Opening a quest or chapter

```java
GuideApi.open(player, "example:basics/start"); // one quest
GuideApi.open(player, "example:basics");       // one chapter
```

The target is a quest key (`<namespace>:<chapter>/<node>`) or a chapter id (`<namespace>:<chapter>`); a value that is not in the loaded book returns false and sends nothing. The player's client applies its own hidden and locked rules, so this is the same path a quest giver uses and cannot reveal a hidden quest or a locked chapter's map. Safe to call from a server-side interaction handler; an NPC mod can open its own dialogue this way without touching Guide's screens.

## Progression events

```java
GuideApi.onProgress(event -> {
    if (event.kind() == ProgressEvent.Kind.STAGE_ADVANCED) {
        // event.player(), event.itemId(), event.stage()
    }
});
```

| `Kind` | When |
|---|---|
| `STAGE_ADVANCED` | A stage was completed and the item advanced (or finished) |
| `CLAIMED` | A stage's rewards were claimed |
| `EVENT_COUNTED` | A named event's accumulated counter grew (see below); `valueId` is the counter's id |

`onProgress` returns an `AutoCloseable` handle; closing it (or `GuideApi.removeProgressListener(listener)`) unsubscribes. Listeners run on the server thread and are called once at that moment. `player` is the member whose action caused it. An exception — including a linkage error from a missing optional dependency — is logged and the next listener still runs.

## Named events

Another mod fires and counts its own moments under one id:

```java
ResourceLocation ritual = ResourceLocation.fromNamespaceAndPath("example", "ritual");
GuideApi.registerEvent(ritual, new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.TEAM, false));
GuideApi.event(player, ritual, 1);
```

`EventSpec` tunes the event: `mode` is how long firings count (LIVE: only while the task's stage is open; TOTAL: firings before it opened count too, read off the accumulated counter), `owner` is who the counter belongs to (one player, or the player's team), and `clientAllowed` lets a page part fire it from the client. A pack counts an event with the `kuronami_guide:event` task (`"mode"` optional; without it the task follows the spec, and an event with no spec counts live). Firing an unregistered event still accumulates — the spec only tunes it — and a non-positive amount never moves a counter. The first owner an event is registered with sticks for the session: re-registering it under the other owner warns once and keeps the first, and unregistering does not move the counter's home, so saved totals never change bucket mid-session. `GuideApi.eventSpec(id)` reads the current spec.

## Reading state

A numeric condition of your own is a state reader: it reports one number, and Guide compares it with the bounds the pack wrote:

```java
GuideApi.registerStateReader(id, ReaderSpec.empty(), context -> machineLevel(context.player(), context.args()));
```

```json
{ "type": "example:tank_level", "args": { "machine": "example:press" }, "min": 1000 }
```

Return `Double.NaN` when the number cannot be read now; the condition is then false. A throwing reader is treated the same way for that check, and the same `(player, type, args)` is read at most once per server tick. `ReaderSpec` today only carries the fields the editor draws for the type; the reader is stored either way.

For the outward read, `GuideApi.progress(player)` returns a live `GuideProgress` handle: `progress.item(itemId)` says where one item stands for that player, and `progress.value(valueId)` reads a named value as its conditions read it (an event counter reads under `kuronami_guide:event/<ns>/<path>`). Both are server-side only.

## Data-pack mouths

Two pieces of the API are JSON, for loot tables and advancements:

- The `kuronami_guide:progress` loot condition judges its `check` — one guide condition as written in a pack (`item_stage`, `value`, `all`/`any`/`not`, registered types) — with the same evaluator the book's own gates use. Anything that is not a condition object is false.
- The `kuronami_guide:item_stage` advancement trigger fires when an item's stage advances (with a login catch-up for stages completed while a player was offline), carrying the item id and how many of its stages are done.

## Replacing how a type looks (client)

`com.kuronami.guide.api.client.GuideClientApi` is the client half: a registered task or reward type keeps its built-in row unless the mod that registered it says what the row looks like. Register from the client side of your mod, once, before the book is opened.

```java
ResourceLocation level = ResourceLocation.fromNamespaceAndPath("example", "level");

GuideClientApi.registerTaskDisplay(level, task -> new GuideClientApi.Display(
        new ItemStack(Items.EXPERIENCE_BOTTLE),
        Component.translatable("task.example.level"),
        Component.literal((task.current() >= task.required() ? task.required() : task.current()) + "/" + task.required())));

GuideClientApi.registerRewardDisplay(level, reward -> new GuideClientApi.Display(
        new ItemStack(Items.DIAMOND), Component.translatable("reward.example.prize"), null));
```

| Field | Task row | Reward row |
|---|---|---|
| `icon` | the icon left of the name; empty keeps the built-in one | the icon in the slot; empty keeps the built-in one |
| `name` | the task's line; null keeps the built-in one | a line drawn under the icon row (where a reward table's name goes); null keeps the built-in one |
| `progress` | the right-aligned count; null keeps the built-in `have/count` | not drawn |

What arrives at the callback is what the pack wrote for that task or reward (`TaskView.json()`, `RewardView.json()`), plus `current()` / `required()` for a task. The JSON is already a copy: changing it changes nothing in the book.

```java
GuideClientApi.unregisterTaskDisplay(level.toString()); // back to the built-in row
```

Registering an id again replaces the handler. If a callback throws, that row falls back to the built-in look, the first failure of that type is logged once, and the type is not asked again for the rest of the session. The class is client-only: a dedicated server never loads it.

## Page parts

A page part is a piece of a guide page that another mod draws itself — a machine's slots, a tank's remaining amount, a pressable button. It has a client half (how tall it is, how it draws, how it answers a press) and a server half (the data snapshot the piece reads). Both halves are keyed by the same namespaced id.

```java
ResourceLocation slots = ResourceLocation.fromNamespaceAndPath("example", "machine_slots");

// Client: register once, before the book is opened.
GuideClientApi.registerPart(slots, new PagePart() {
    @Override public int measure(PartContext ctx, int maxWidth) { return 40; }
    @Override public void render(PartContext ctx, GuiGraphics g, int x, int y, int width,
                                 int mouseX, int mouseY) {
        int level = ctx.data().getInt("level");
        // draw slots...
    }
    @Override public boolean mouseClicked(PartContext ctx, double x, double y, int button) {
        GuideClientApi.sendEvent(ResourceLocation.fromNamespaceAndPath("example", "tap"));
        return true;
    }
});

// Server: the snapshot for one page opening.
GuideApi.registerPartData(slots, ctx -> {
    CompoundTag tag = new CompoundTag();
    tag.putInt("level", machineLevel(ctx.player(), ctx.arg("machine")));
    return tag;
});
```

A pack puts the piece on a page with one line. The arguments are `key=value` pairs; a double-quoted value may contain spaces (`\"` and `\\` escape). A repeated key keeps the last value. A line whose id or arguments do not parse stays ordinary text, and a piece with no client registration draws no row at all.

```
{part:example:machine_slots machine=example:press label="Iron press"}
```

What a piece sees is the `PartContext` (client) / `PartDataContext` (server): the page id, the piece id, the arguments (`arg(key)`, empty string when the line wrote none), and on the client the data snapshot (`ctx.data()`, a copy each read). Opening a page asks the server once for every piece on it; the provider runs on the server thread for the player who opened the page, and the snapshot (a plain `CompoundTag`) travels back. A piece that must stay current asks again explicitly with `GuideClientApi.requestPartData(ctx)`; the answer lands in the next call's context. Until an answer arrives the snapshot is an empty tag, which is not a failure.

Caps and failures, on both sides:

- A snapshot over 32 KiB is cut to an empty tag and logged once per piece; the args a line may carry are capped at 4 KiB and a page may ask for at most 16 pieces.
- A provider that returns null or throws answers an empty tag for that request; the first failure of that piece is logged once and the provider is asked again next time — it is never stopped for good.
- A piece whose `measure` throws keeps a frame-height row (18px) for that layout, a piece whose `render` throws draws as an empty frame for that frame; each is logged once per piece id and asked again next frame. A broken piece never stops the page.
- `GuideClientApi.sendEvent(id)` fires a named event from the client. The server accepts it only when the event's spec (`GuideApi.registerEvent`) allows a client origin, counts it as exactly 1, and caps a player at 5 accepted firings per tick; anything else is dropped. The payload carries no amount.
- `GuideClientApi.unregisterPart(String id)` / `GuideApi.unregisterPartData(String id)` remove a registration, for a reload. Pages naming a removed piece draw no row for it.

Page parts are API v2 (`GuideApi.apiVersion()` returns 3, `GuideApi.supports(GuideApi.Feature.PARTS)`); a build without them answers false, so an addon that needs them should stand down rather than crash.

Whole-page renderers are API v3 (`GuideApi.supports(GuideApi.Feature.CUSTOM_PAGES)`). Register one on the client with `GuideClientApi.registerPageRenderer(ResourceLocation id, GuidePageRenderer renderer)` and remove it with `GuideClientApi.unregisterPageRenderer(String id)`; a node then names the id in its `page_type` (or a page head writes `{page_type:<ns:id> key=value}`), and the page screen draws, presses and keys through that renderer while keeping its header and close button. The renderer receives a `PageRenderContext` on every call: the page id, the renderer id, the written arguments (`arg(key)`, empty string when none), whether the book opened on spreads, the body rectangle in screen coordinates, the right page's edge and width in spread mode, the block the guide key opened the page from (null when opened another way), and the page data tag (empty when the node carried none; every read is a copy). `GuidePageRenderer.render` draws the body; `mouseClicked`, `mouseDragged`, `mouseReleased`, `mouseScrolled` and `keyPressed` return whether they took the input. When no renderer is registered under the id, or a renderer throws, the page draws its ordinary body text and the renderer is asked again next frame; the first failure of one renderer type is logged once.

## Book frames (client)

A book frame renderer draws the vessel a book sits in: a backdrop under everything, a frame instead of the book's surface, decoration over the content, and presses on that decoration. It is the Lv.3 step of [_docs/CUSTOMIZING_BOOKS.md](CUSTOMIZING_BOOKS.md); a book names the id in its `frame.renderer` (or `"frame": "mymod:guide/frame.json"` for the JSON steps).

```java
ResourceLocation terminal = ResourceLocation.fromNamespaceAndPath("example", "terminal");

GuideClientApi.registerFrameRenderer(terminal, new BookFrameRenderer() {
    @Override public boolean renderFrame(FrameRenderContext ctx) {
        ctx.graphics().fill(ctx.frameX(), ctx.frameY(), ctx.frameRight(), ctx.frameBottom(), 0xCC061018);
        return true; // the book skips its own surface
    }
});

GuideClientApi.unregisterFrameRenderer(terminal.toString()); // back to the book's own frame
```

`BookFrameRenderer` has four optional methods, each a no-op by default:

| Method | When | Contract |
|---|---|---|
| `renderBackdrop(FrameRenderContext)` | after the world blur and scrim, before the frame and page | draw under the book |
| `renderFrame(FrameRenderContext)` | where the book's surface would be drawn | return true when it drew a frame; false (or a throw) lets the book draw its own |
| `renderForeground(FrameRenderContext)` | over the page content, clipped to the frame | decoration that must sit above the text |
| `mouseClicked(FrameRenderContext, double mouseX, double mouseY, int button)` | a press inside the screen | return true when it took the press |

`FrameRenderContext` is one draw, in screen (GUI) coordinates: `graphics()` (the drawing surface), `bookId()` (empty when the page is not inside a book), `layout()` (`single`, `spread` or `split`), `screenKind()` (`page`, `index` or `progress`), `screenWidth()` / `screenHeight()`, `frameX()` / `frameY()` / `frameW()` / `frameH()` (with `frameRight()`, `frameBottom()` and `insideFrame(x, y)`), `mouseX()` / `mouseY()`, `partialTick()`, and `elapsedSeconds()` since the screen opened (for drift and pulse).

Register once on the client before the book is opened; registering an id again replaces the renderer. The class is client-only: a dedicated server never loads it. When a renderer throws, that draw is dropped (the book draws its own frame), the first failure is logged once, and the renderer is not asked again for the rest of the session.

## Book screens, headless pages and the data view (client)

A book can hand its whole screen to an addon: write `"screen": "example:holo_screen"` in its settings and register a factory under that id. Every way into the book (item, guide key, library, index) then opens the factory's screen instead of the standard page.

```java
ResourceLocation holo = ResourceLocation.fromNamespaceAndPath("example", "holo_screen");

GuideClientApi.registerBookScreen(holo, ctx -> new HoloScreen(ctx.parent(), ctx.bookId(), ctx.nodeKey()));
GuideClientApi.unregisterBookScreen(holo); // back to the standard screens
```

### `BookScreenFactory`

```java
@FunctionalInterface
public interface BookScreenFactory {
    record Context(@Nullable Screen parent, @Nullable String bookId, @Nullable String chapterId,
                   @Nullable String nodeKey) {}
    @Nullable Screen create(Context context);
}
```

`Context` carries the parent screen (may be null), the book id, and the chapter and node the standard screen would have shown (either may be null). A factory that returns null keeps the standard screen. A factory that throws falls back to it, is logged once, and is not asked again for the session; registering the id again lets it retry. A factory that re-enters the standard opener gets the standard screen instead of recursing.

### `GuideDataView`

A read-only snapshot of the synced guide plus the few actions a foreign screen may take. `GuideClientApi.books()` is a shortcut to `books()`.

| Member | Gives |
|---|---|
| `books()` | Every book as a `BookView` (id, title, icon, layout, `openWithoutBook`, chapters). |
| `book(id)` / `entry(key)` | One book or entry as `Optional<BookView>` / `Optional<EntryView>`. |
| `search(bookId, query)` | Matching entries as `SearchHitView`s (case-insensitive; one book when `bookId` names one, every book otherwise; at most 200). |
| `openBook(id)` / `openEntry(key)` / `openLibrary()` | Open the guide's own screens. `openBook` goes to the book's index or tree (a null or blank id opens the library, or the only book); `openEntry` opens the entry as a page and does nothing for a null or blank key. |
| `markRead(key)` / `toggleBookmark(bookId, key)` / `claimRewards(key)` | Change the player's marks or ask the server to pay a finished entry. |
| `isReached(key)` / `isAdvancementDone(id)` | Live soft-progress (`reached_when`) and synced advancement (`guide_advancements`) checks. |
| `evalCondition(expr, nodeKey)` | Evaluates a `PageConditions` expression (`advancement:`, `reached:`, `done:`, `not:`, `&&`, `\|\|`). |
| `softGuideCurrent(bookId)` | The current soft-progress entry key for `bookId`, or empty when none is active. |
| `isUnknownActive(key)` / `activeStampTexture(key)` | Whether an entry's unknown placeholder is active, and the active conditional stamp texture id. |
| `chapterSubtitle(chapterId)` | Optional one-line subtitle for `chapterId`, or `""` when unset or unsynced (available alongside `ChapterView` without changing its constructor). |

The views are plain records copied out of the live model (books → chapters → entries), so holding one never keeps the guide's data alive or changes when the model reloads. With nothing synced every list is empty and every optional is empty.

### `GuidePageWidget`

One entry's page, laid out by the page screen's own engine (`GuidePageView`), drawn into any rectangle without a screen of its own.

```java
GuidePageWidget page = GuidePageWidget.forEntry("example:basics/start")
        .excludeKinds(Set.of("scene", "embed"))   // those blocks get their own widgets
        .showHeader(false);
page.render(g, x, y, w, h, mouseX, mouseY, partialTick);
page.mouseClicked(mouseX, mouseY, button);         // Dragged / Released / Scrolled too
page.onNavigate(key -> openEntry(key));            // links do not open screens by themselves
```

`setEntry(key)` points it at another entry, `showTasks`/`showFooter` turn the quest-card blocks and related footer off, and `isAvailable()` says whether there is data to draw.

### `GuideSceneWidget`

```java
GuideSceneWidget scene = GuideSceneWidget.forTarget("example:gear"); // or forEntry(key, index)
scene.render(g, x, y, w, h, mouseX, mouseY, partialTick);
scene.mouseClicked(mouseX, mouseY, button);       // Dragged / Released for turning
scene.resetView();
```

It draws the blocks (block entities included) without a frame into any rectangle, turns by dragging, cuts layers, and hovers for a block's name. `isAvailable()` is false until the scene loads.

### `GuideEntityWidget`

```java
GuideEntityWidget entity = GuideEntityWidget.forTarget("minecraft:iron_golem style=silhouette tint=#1A1715");
// or GuideEntityWidget.forEntity("minecraft:iron_golem") / GuideEntityWidget.forEntry(nodeKey, 0)
entity.setStyle("ink").setTint(0xFF4A423A).setScale(1.0f).setAutoRotate(true);
entity.render(g, x, y, w, h, mouseX, mouseY, partialTick);
entity.mouseClicked(mouseX, mouseY, button);      // Dragged / Released for turning (resumes after 3 s)
entity.resetView();
```

Draws a 3D entity preview into any rectangle without a chrome frame, supporting `normal`, `silhouette` and `ink` styles plus optional ARGB tinting, drag-to-rotate with automatic rotation resuming 3 seconds after release, and lazy reloading when synced data updates. On Minecraft 1.20.1 and 1.21.1, `silhouette`, `ink` and `tint` tint vertex colors directly; on Minecraft 26.1.2–26.4, `silhouette` and `ink` adjust `EntityRenderState.lightCoords` (`tint` is ignored on 26.x). Available from `GuideApi.apiVersion() >= 4` (`GuideApi.Feature.CODEX_HOOKS`).

### `GuideRecipeWidget`

```java
GuideRecipeWidget recipe = GuideRecipeWidget.forSpec("minecraft:torch"); // or forEntry(key, index)
recipe.render(g, x, y, w, h, mouseX, mouseY, partialTick);
recipe.mouseClicked(mouseX, mouseY, button);
if (recipe.count() > 1) recipe.next();            // wraps; prev() too
```

It is the installed viewer's own drawing with its `< 1/N >` carousel, slot clicks and tooltips, ticked at most once per 50 ms like the page's embed. `forSpec` takes what a `{embed:...}` token carries (a recipe id, an item, a `#tag` or `type:<category>`).

All of these are client-only, like the rest of `GuideClientApi`: a dedicated server never loads them. Widgets read their data lazily, so one made before the guide data arrives starts drawing once it has.

## KubeJS (NeoForge only)

KubeJS 7 is NeoForge-only on 1.21.1, so the integration class lives only in `:neoforge`. KubeJS reads `kubejs.plugins.txt` from the jar; without KubeJS the classes are never loaded.

```js
GuideEvents.questCompleted(event => console.info(event.quest))
GuideEvents.taskCompleted(event => console.info(event.quest + ' #' + event.task))

Guide.registerTask('example:held_level', context => context.player().experienceLevel)
Guide.registerCondition('example:level_30', context => context.player().experienceLevel >= 30)
Guide.open(player, 'example:basics/start')
```

A type registered with `Guide.registerCondition` is written in the same `conditions` array as the five built-in types (`stage`, `score`, `item`, `advancement`, `party_size`), using its namespaced id. Built-in types work without any script registration. The context's node is null when the condition is used by a restriction rather than by a task or a reward, so an implementation must not rely on it.

A reload removes only the ids registered by that script kind (startup / server / client). Registering an id that already exists from a script is refused and returns false. Register at the top level of the script.

## Recipe viewers

JEI / REI / EMI are all optional. Each viewer's plugin swaps in `RecipeViewer`, so "open the recipe" from the quest screen and opening a quest from an item in the viewer use the same path. All three are `compileOnly` and no dependency is written into the jar.
