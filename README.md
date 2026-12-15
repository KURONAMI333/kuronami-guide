# Kuronami's Guide

Guide pages, quests and skill trees in one book, defined by data packs. Imports existing FTB Quests, Pufferfish's Skills, Patchouli, Modonomicon and GuideME books with one command.

- Minecraft 1.20.1 (Forge, Fabric), 1.21.1 (NeoForge, Fabric) and 26.1.2–26.4 (NeoForge, Fabric)
- Status: 2.1.0. Progress is shared with the team you are in and saved with the world; each player claims their own rewards.

## Addons

Task, reward and condition types can be registered from another mod, and progression events are available. See [_docs/API.md](_docs/API.md). KubeJS scripts can register the same handlers on NeoForge.

A book's own palette, backdrop, sounds, frame and layout (one column, a two-page spread, a navigation pane, or a free canvas of slots) are written in the book's JSON or in files under its own namespace, so several mods' books share one world without restyling each other. See [_docs/CUSTOMIZING_BOOKS.md](_docs/CUSTOMIZING_BOOKS.md).

A data pack can read progress too. The loot/predicate condition `kuronami_guide:progress` judges a guide condition for the player in the loot context (no player in the context means false; wrap it in `minecraft:inverted` to pass there):

```json
{"condition": "kuronami_guide:progress",
 "check": {"type": "item_stage", "item": "example:basics/start", "min": 1}}
```

The advancement trigger `kuronami_guide:item_stage` fires when an item's stage advances, for every online player sharing that item, and again at login for what is already done:

```json
{"trigger": "kuronami_guide:item_stage",
 "conditions": {"item": "example:basics/start", "min_stage": 1}}
```

## In the world

A guide book item opens the screen. A quest block opens one quest or chapter, a barrier block opens only after a quest or stage is reached, and a detector block turns a redstone pulse into progress for every player nearby. A loot crate rolls a reward table; a crate opener does the same from a hopper. Jade shows what a barrier asks for. JEI, REI and EMI open a quest from an item and show crate odds.

## Commands

Most commands need permission level 2. `migrate` needs level 4 (or the server console); `party` is open to every player.

| Command | |
|---|---|
| `/kguide import ftbquests [namespace]` | Convert `config/ftbquests/quests` into the world data pack `kguide_import` and reload |
| `/kguide import puffish [namespace]` | Convert every Pufferfish's Skills category found in data packs and `config/puffish_skills` |
| `/kguide import patchouli [namespace]` | Convert every Patchouli book found in data packs into the world data pack `kguide_import` and reload |
| `/kguide import modonomicon [namespace]` | Convert every Modonomicon book found in data packs into the world data pack `kguide_import` and reload |
| `/kguide import guideme [namespace]` | Convert every GuideME book found in data packs into the world data pack `kguide_import` and reload |
| `/kguide status` | Number of loaded chapters |
| `/kguide validate` | Errors, warnings and content this pack cannot complete, grouped by chapter |
| `/kguide reset <players> [chapter or node]` | Forget progress (everything, one chapter, or one node) |
| `/kguide complete <players> <node>` | Finish a quest's tasks; rewards stay claimable |
| `/kguide complete_all <players>` | Finish every quest; skill chapters are left alone |
| `/kguide progress <players> <node> <task> <value>` | Set one task's counter (the task counts from 1) |
| `/kguide book_lock <players> <on\|off>` | Close or reopen the book for a whole team |
| `/kguide respec <players> <chapter>` | Give back every point spent in a skill chapter |
| `/kguide lock <players> <chapter>` | Hide one chapter from those players |
| `/kguide unlock <players> <chapter>` | Show it again |
| `/kguide points <players> <chapter> <amount>` | Add (or remove) points to spend |
| `/kguide experience <players> <chapter> <amount>` | Add experience to a skill chapter |
| `/kguide edit [on|off]` | Turn the in-game editor on or off for yourself |
| `/kguide giver set <quest or chapter>` | Link the entity or quest block you look at to a quest or chapter |
| `/kguide giver list` | List the saved entity links (quest blocks are not listed) |
| `/kguide giver clear [uuid]` | Clear the link on what you look at, or one entity link by UUID |
| `/kguide export <namespace> [force]` | Write the edited book as the data pack `kguide_export_<namespace>` |
| `/kguide migrate ftbquests [namespace] [dry_run|apply [force]]` | Copy FTB Quests progress into the team records; see `_docs/MIGRATION.md` |
| `/kguide migrate puffish [namespace] [dry_run|apply [force]]` | Copy Pufferfish's Skills progress into the team records |
| `/kguide party <create\|invite <player>\|accept\|leave\|kick <player>\|disband\|info>` | Built-in party, used when FTB Teams is not installed |
| `/kguide block task <players> <node>` | Give a quest task block for that node |
| `/kguide block barrier node <players> <node>` | Give a barrier that opens while that quest is done |
| `/kguide block barrier stage <players> <stage>` | Give a barrier that opens while the stage is set |
| `/kguide rewards block <players>` | Stop those players from claiming rewards |
| `/kguide rewards unblock <players>` | Allow claims again |
| `/kguide rewards status <players>` | Report whether rewards are blocked |
| `/kguide team_stage add <players> <stage>` | Add a stage to the players' team progress |
| `/kguide team_stage remove <players> <stage>` | Remove a stage from the team progress |
| `/kguide open_book [<chapter or node>]` | Open the book for yourself, optionally at one target |
| `/kguide chapter generate creative\|inventory\|container <pos>` | Make a chapter with one quest per item in that source |
| `/kguide table export <table> [pos]` | Put a table's item rewards into a container (the one you look at by default) |
| `/kguide table import <name> [pos]` | Make a table from a container's stacks (item id and count only) |
| `/kguide table delete_empty` | Delete every reward table with no entries |
| `/kguide clear_display_cache` | Answer the FTB Quests command; this mod keeps no display cache |
| `/kguide cleanup_translations show\|execute` | List, or delete, language keys the book no longer reads |

Chapter ids are `<namespace>:<chapter>`, node ids `<namespace>:<chapter>/<node>`.

The original FTB Quests and Pufferfish's Skills files are only read. Settings that could not be carried over are listed in chat and in `import_report_<namespace>.json` next to the data pack.

## Teams

Progress is shared with the team a player is in. If FTB Teams is installed its parties are used. Otherwise players can
form a party with `/kguide party`; an invitation lasts five minutes, and the owner passes the party to the oldest
remaining member when they leave. Without a team a player progresses alone. Claimed rewards stay with the player who
claimed them.

Team progress is saved in `<world>/data/kuronami_guide.dat`.

## Data

`data/<namespace>/kuronami_guide/`:

| Path | |
|---|---|
| `chapters/<id>.json` | One chapter: nodes, decorations, and for skill chapters a `points` block |
| `reward_tables/<id>.json` | Weighted reward tables |
| `groups.json` | Chapter groups and their order |
| `lang/<locale>.json` | Text shipped with the data (titles, descriptions) |
| `patches/<id>.json` | Partial changes to a chapter another pack or mod ships (`"target": "<ns>:<chapter>"`) |

Description markup (colours, links, images) is in [_docs/DESCRIPTION_TEXT.md](_docs/DESCRIPTION_TEXT.md).

## Keys

| Key | |
|---|---|
| **K** | Open or close the screen |
| **J** | Show or hide pinned quests at the side of the game screen |
| **G** | Over an item in a recipe viewer or inventory, open that item's guide page |

All three can be rebound in Controls. The quest search also searches description text.

## Experience sources

Skill chapters take Pufferfish's Skills experience sources as they are (`variables` with `operations`, `experience` as an expression or a list of `condition`/`expression` cases). Supported now: `mine_block`, `kill_entity`, `craft_item`, `enchant_item`, `smelt_item`, `eat_food`, `fish_item`, `take_damage`, `deal_damage`, `heal`, `increase_stat`. An operation the mod does not know gives no experience and is logged once.
