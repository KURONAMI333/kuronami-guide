package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.block.TaskScreenBlockEntity;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Development only: a scripted walk through the screens that saves a screenshot of each, so the UI can be checked
 * without sending keyboard or mouse input to the machine. Runs only when the JVM property
 * {@code kguide.devTour} is set (the {@code clientTest} run in neoforge/build.gradle sets it); never in a normal game.
 */
final class DevTour {

    static final boolean ENABLED = Boolean.getBoolean("kguide.devTour");

    /** The dev pack's chapter the gallery photos use: real item icons and English text, ten nodes in a tree. */
    private static final String GALLERY_CHAPTER = "kguide_test:start";
    /** The dev pack's reward table the gallery's crate card shows. */
    private static final String GALLERY_CRATE = "showcase:loot_crate";
    /** The dev pack's skill chapter: vanilla icons only, so no node is a red slash on a store page. */
    private static final String GALLERY_SKILLS = "showcase:skills";

    private record Step(int at, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static int ticks = -1;
    private static int next;
    private static ProgressScreen screen;

    private DevTour() {
    }

    private static int idle;
    private static String lastScreen = "";
    /** The quest this tour pinned for the tracker photo, so the pin can be put back at the end. */
    private static String tourPin;
    /** The cores this run placed; the world photos wait until their block entities have arrived. */
    private static final List<BlockPos> PLACED_CORES = new ArrayList<>();
    /** Set once the task screen photo has been taken, so the next step can move the camera. */
    private static boolean screensShot;

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED) {
            return;
        }
        if (mc.player == null || ClientProgress.model() == null) {
            // not in the world yet: say which screen holds it up, and grab it once
            String screen = mc.screen == null ? "none" : mc.screen.getClass().getName();
            if (!screen.equals(lastScreen) || ++idle % 200 == 0) {
                lastScreen = screen;
                Constants.LOG.info("Dev tour waiting: player={} model={} screen={}", mc.player != null, ClientProgress.model() != null, screen);
                if (idle > 0 && idle % 200 == 0) {
                    Screenshot.grab(mc.gameDirectory, "kguide_00_waiting.png", mc.getMainRenderTarget(), msg -> { });
                }
            }
            return;
        }
        // a death screen would replace the screen a photo is waiting for; respawn and keep the tour on its rail.
        // anything that wants to see the death screen itself belongs after the last shot.
        if (respawnIfDead()) {
            return;
        }
        if (FPS_TAG != null && !fpsReady(mc)) {
            return;
        }
        if (ticks < 0) {
            if (FPS_TAG != null) {
                fpsBuild();
            } else {
                build();
            }
        }
        ticks++;
        while (next < STEPS.size() && STEPS.get(next).at <= ticks) {
            try {
                STEPS.get(next).run.run();
            } catch (RuntimeException ex) {
                Constants.LOG.error("Dev tour step {} failed", next, ex);
            }
            next++;
        }
    }

    private static void build() {
        ticks = 0;
        PLACED_CORES.clear();
        screensShot = false;
        ClientModel m = ClientProgress.model();
        ClientModel.Chapter quests = first(m, false);
        ClientModel.Chapter skills = gallerySkills(m);
        List<ClientModel.Node> nodes = quests == null ? List.of() : new ArrayList<>(quests.nodes.values());
        ClientConfig.TrackerMode trackerModeBefore = ClientConfig.trackerMode();
        chatVisibilityBefore = Minecraft.getInstance().options.chatVisibility().get();
        Minecraft.getInstance().options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.HIDDEN);
        int t = 100;
        // a run starts from nothing: the dev world keeps progress between runs, and a level or a count left by an
        // earlier run reads as test data in a photo (2026-10-25)
        cmd(t++, "kguide reset @s");
        // progress to look at: a few completed (claimable), one claimed, one half done, experience and points
        for (int i = 0; i < Math.min(4, nodes.size()); i++) {
            cmd(t++, "kguide complete @s " + nodes.get(i).key);
        }
        if (nodes.size() > 4) {
            give(t++, nodes.get(4), 0.5);
        }
        if (skills != null) {
            cmd(t++, "kguide experience @s " + skills.id + " 30");
        }
        at(t + 20, () -> {
            if (!nodes.isEmpty()) {
                ClientProgress.send("claim", nodes.get(0).key, -1);
            }
        });
        // one open quest part done, so a blue (in progress) tile is in the photos
        at(t + 30, () -> {
            ClientModel.Node open = openItemQuest();
            if (open != null) {
                giveNow(open, 0.4);
            }
        });
        t += 60;
        at(t - 4, DevTour::parkMouse);
        // no chapter asked for: the screen opens on the first one in the list, fitted
        at(t, () -> open(-1));
        shot(t + 20, "01_first_open");
        at(t + 30, () -> selectFirst(State.PROGRESS));
        shot(t + 50, "02_detail");
        if (quests != null) {
            at(t + 60, () -> open(m.chapters.indexOf(quests)));
            shot(t + 80, "03_chapter");
            at(t + 90, () -> selectFirst(State.CLAIM));
            shot(t + 110, "04_chapter_claim");
            // a selected open node: its lines in and out are coloured, with arrows running along them
            at(t + 112, () -> selectFirst(State.OPEN));
            shot(t + 118, "12_lines");
        }
        ClientModel.Chapter big = m.chapters.stream().filter(c -> !c.skills).max((a, b) -> a.nodes.size() - b.nodes.size()).orElse(null);
        if (big != null && big != quests) {
            at(t + 120, () -> open(m.chapters.indexOf(big)));
            shot(t + 140, "05_big_chapter");
            // a node under the pointer in the big chapter: its lines in cyan and yellow, the rest stepped back
            at(t + 142, () -> onScreen("22_big_hover", ProgressScreen::tourHoverBusiest));
            shot(t + 146, "22_big_hover");
            at(t + 148, () -> ProgressScreen.tourHover(null));
        }
        if (skills != null) {
            // a skill chapter reads as a tree only when some nodes are taken: points are capped by the chapter
            at(t + 145, () -> {
                take(skills, "crafting");
                take(skills, "mining");
                take(skills, "smelting");
            });
            at(t + 150, () -> open(m.chapters.indexOf(skills)));
            shot(t + 170, "06_skills");
            at(t + 180, () -> selectFirst(State.OPEN));
            shot(t + 200, "07_skills_take");
            // a skill tree's lines (two-way in the data) with a node selected: arrows run outward only
            at(t + 202, () -> selectFirst(State.OPEN));
            shot(t + 208, "13_skill_lines");
        }
        at(t + 210, () -> Minecraft.getInstance().setScreen(null));
        // a task that moves while playing: the HUD line, then the quest-complete toast
        // an open quest with an item task (picked when the step runs; the dev world keeps progress between runs):
        // its task moves, so the HUD line shows, then the toast when it completes
        at(t + 220, () -> {
            ClientModel.Node open = openItemQuest();
            if (open != null) {
                giveNow(open, 0.3);
                at(ticks + 20, () -> shot("08_hud_notice"));
                at(ticks + 40, () -> giveNow(open, 1.0));
                at(ticks + 70, () -> shot("09_toast"));
            }
        });
        // a known tracker state: the mode is saved between runs, so cycling it left some tours hidden or pinned-empty
        at(t + 380, () -> {
            ClientModel.Node pin = trackerPin();
            if (pin == null) {
                Constants.LOG.warn("Dev tour: no unfinished quest to pin for the tracker");
            } else if (!Pins.has(pin.key)) {
                Pins.toggle(pin.key);
                tourPin = pin.key;
            }
            ProgressHud.tourTracker(pin == null ? null : pin.key);
        });
        shot(t + 400, "10_tracker");
        int pt = t + 420;
        // every shape in every look, in the game's renderer
        at(pt, () -> Minecraft.getInstance().setScreen(new DevShapes()));
        shot(pt + 10, "11_shapes");
        pt += 20;
        at(pt, () -> Minecraft.getInstance().setScreen(null));
        pt += 5;
        // a chapter with rewards waiting: the gold gift and its count on the title's plate
        // looked up when the step runs: the progress is only known once the tour is under way
        at(pt, () -> m.chapters.stream().filter(c -> !c.skills && c.nodes.values().stream()
                .anyMatch(n -> ClientProgress.state(n.key) == State.CLAIM && !n.needsChoice()))
                .findFirst().ifPresent(c -> open(m.chapters.indexOf(c))));
        at(pt + 2, DevTour::parkMouse);
        shot(pt + 18, "04b_title_claim");
        pt += 25;
        if (big != null) {
            // the zoom buttons and the minimap (it shows while the map moves), then the search over the whole book,
            // with everything it does not match sunk into the ground
            at(pt + 10, () -> open(m.chapters.indexOf(big)));
            at(pt + 14, () -> onScreen("14_minimap_zoom", ProgressScreen::tourZoom));
            shot(pt + 18, "14_minimap_zoom");
            at(pt + 24, () -> onScreen("15_search_none", s -> s.tourSearch("qqqzzz")));
            shot(pt + 30, "15_search_none");
        }
        // the recipe viewer both ways: an item a quest wants opens that quest; the quest's item opens its recipes
        at(pt + 34, () -> Minecraft.getInstance().setScreen(null));
        at(pt + 36, () -> {
            net.minecraft.world.item.ItemStack item = net.minecraft.world.item.ItemStack.EMPTY;
            String quest = null;
            for (ClientModel.Node n : ClientProgress.model().nodesByKey.values()) {
                for (ClientModel.Task task : n.tasks) {
                    if (!task.item.isEmpty() && (quest = ItemTooltips.questFor(task.item)) != null) {
                        item = task.item;
                        break;
                    }
                }
                if (quest != null) {
                    break;
                }
            }
            Constants.LOG.info("Dev tour: recipe viewer {}, item {} wanted by {}", RecipeViewer.Holder.get() != null, item, quest);
            if (quest != null) {
                ProgressScreen.openAt(quest);
            }
        });
        shot(pt + 46, "16_item_to_quest");
        at(pt + 50, () -> {
            ClientModel.Node want = openItemQuest();
            RecipeViewer viewer = RecipeViewer.Holder.get();
            if (viewer != null && want != null) {
                viewer.showRecipes(want.tasks.get(0).item);
            }
        });
        shot(pt + 60, "17_quest_to_recipes");
        // the pinned block at the top of the chapter list, held open for the photo
        at(pt + 62, () -> open(-1));
        // the developer's own pins and glass setting are put back at the end, so the tour leaves the config as it found it
        List<String> pinsBefore = new ArrayList<>(ClientConfig.railPinned());
        boolean glassBefore = ClientConfig.glass();
        List<String> foldsBefore = new ArrayList<>(ClientConfig.railFolded);
        at(pt + 64, () -> {
            onScreen("18_rail_pins", s -> s.tourPin(2));
            // and the first titled group folded shut, so the fold mark is in the same photo both ways
            for (ClientModel.Chapter c : m.chapters) {
                if (c.group != null && m.groupTitle(c) != null) {
                    if (!ClientConfig.railFolded(c.group)) {
                        ClientConfig.toggleRailFold(c.group);
                    }
                    break;
                }
            }
            ProgressScreen.tourRailOpen(true);
        });
        shot(pt + 68, "18_rail_pins");
        at(pt + 69, () -> ProgressScreen.tourRailOpen(false));
        at(pt + 70, () -> {
            // the glass minimap, over a dense part of the map. The same view is shot without and with the glass so the
            // two can be put side by side
            if (big != null) {
                open(m.chapters.indexOf(big));
                onScreen("20_glass_on", s -> {
                    s.tourZoom();
                    s.tourZoom();
                });
            }
        });
        at(pt + 76, () -> ClientConfig.glass = false);
        shot(pt + 78, "19_glass_off");
        at(pt + 80, () -> ClientConfig.glass = true);
        shot(pt + 82, "20_glass_on");
        // the open chapter list over the light tiles of the same map: the text on the glass has to stay legible there
        at(pt + 84, () -> ProgressScreen.tourRailOpen(true));
        shot(pt + 88, "21_rail_over_tiles");
        // the compact footer: one row of icons, with the hover label that replaced the row text
        at(pt + 89, () -> onScreen("21_rail_footer", s -> {
            int[] foot = s.tourRailFoot(0);
            if (foot != null) {
                ProgressScreen.tourPointer(foot[0], foot[1]);
            }
        }));
        shot(pt + 90, "21_rail_footer");
        at(pt + 91, () -> {
            ProgressScreen.tourPointerClear();
            ProgressScreen.tourRailOpen(false);
        });
        at(pt + 92, () -> {
            ClientConfig.glass = glassBefore;
            for (String id : new ArrayList<>(ClientConfig.railPinned())) {
                ClientConfig.setRailPin(id, pinsBefore.contains(id));
            }
            pinsBefore.forEach(id -> ClientConfig.setRailPin(id, true));
            ClientConfig.setRailFolded(foldsBefore);
            ClientConfig.write();
        });
        // ATM10's own chapters, to put next to the player's screenshots: Chapter 1 and the ATM Star, then the star's
        // pentagon under the pointer (it drew lines along its top until 2026-10-20)
        for (String[] c : new String[][]{{"mainquestline_part_1", "23_atm_chapter1"}, {"chapter_2_the_star", "24_atm_star"}}) {
            ClientModel.Chapter atm = m.chapters.stream().filter(x -> x.id.endsWith(":" + c[0])).findFirst().orElse(null);
            if (atm != null) {
                int base = c[1].startsWith("23") ? pt + 96 : pt + 104;
                at(base, () -> open(m.chapters.indexOf(atm)));
                shot(base + 4, c[1]);
            }
        }
        at(pt + 110, () -> onScreen("25_star_pentagon_hover", s -> {
            ClientModel.Chapter ch = m.chapters.stream().filter(x -> x.id.endsWith(":chapter_2_the_star")).findFirst().orElse(null);
            if (ch != null) {
                ch.nodes.values().stream().filter(n -> "pentagon".equals(n.shape)).findFirst().ifPresent(n -> {
                    ProgressScreen.tourHover(n.key);
                    s.tourZoomTo(n, 2.5f);
                });
            }
        }));
        shot(pt + 116, "25_star_pentagon_hover");
        at(pt + 118, () -> ProgressScreen.tourHover(null));
        float textScaleBefore = ClientConfig.textScale();
        boolean contrastBefore = ClientConfig.highContrast();
        boolean editorAllowedBefore = EditorSession.allowed();
        int et = pt + 130;
        // the client preferences at 120% text: the list from its top, then from its bottom, then the keys
        at(et, () -> {
            screen = null;
            ClientConfig.textScale = 1.2f;
            Ui.textScale = 1.2f;
            Minecraft.getInstance().setScreen(new SettingsScreen(null));
        });
        shot(et + 3, "26_settings_top");
        at(et + 5, () -> {
            if (Minecraft.getInstance().screen instanceof SettingsScreen s) {
                s.tourScrollBottom();
            }
        });
        shot(et + 9, "27_settings_bottom");
        at(et + 11, () -> {
            ClientConfig.textScale = textScaleBefore;
            Ui.textScale = textScaleBefore;
            Minecraft.getInstance().setScreen(new KeyReferenceScreen(null));
        });
        shot(et + 15, "28_key_reference");
        // editing: the mode on, a node selected, then the screens a player reaches from it
        at(et + 17, () -> {
            EditorSession.setAllowed(true);
            openId("showcase:showcase");
        });
        at(et + 19, () -> EditorSession.setActive(true));
        at(et + 21, () -> onScreen("29_editor_map", ProgressScreen::tourEditSelectFirst));
        shot(et + 25, "29_editor_map");
        at(et + 27, () -> onScreen("30_node_edit", s -> s.tourOpenNodeEditor("showcase:showcase", "rich")));
        at(et + 29, () -> {
            if (Minecraft.getInstance().screen instanceof EditorScreen s) {
                s.tourUnfocus();
            }
        });
        shot(et + 33, "30_node_edit");
        // the same screen's lower half: the task and reward cards, which is the authoring this photo is for
        at(et + 34, () -> {
            if (Minecraft.getInstance().screen instanceof EditorScreen s) {
                s.tourScrollEnd();
            }
        });
        shot(et + 36, "30b_node_edit_tasks");
        at(et + 38, () -> onScreen("31_chapter_settings", s -> s.tourOpenChapterEditor("showcase:showcase")));
        shot(et + 41, "31_chapter_settings");
        at(et + 43, () -> onScreen("32_reward_table", ProgressScreen::tourOpenTableEditor));
        shot(et + 49, "32_reward_table");
        at(et + 51, () -> onScreen("33_restore", ProgressScreen::tourOpenRestore));
        shot(et + 57, "33_restore");
        at(et + 59, () -> onScreen("34_party", ProgressScreen::tourOpenParty));
        shot(et + 65, "34_party");
        // a skill chapter: the respec card, then the exchange chip the same header shows
        at(et + 67, () -> openId("showcase:skills"));
        at(et + 71, () -> onScreen("35_respec_confirm", s -> s.tourAskRespec("showcase:skills")));
        shot(et + 75, "35_respec_confirm");
        at(et + 77, () -> onScreen("36_exchange", ProgressScreen::tourClearConfirm));
        shot(et + 81, "36_exchange");
        // a locked chapter in the rail, with the pack's own hint under the pointer
        at(et + 83, () -> {
            ProgressScreen.tourResting(false);
            openId("showcase:showcase");
        });
        at(et + 85, () -> ProgressScreen.tourRailOpen(true));
        at(et + 87, () -> onScreen("37_locked_chapter_hint", s -> {
            int[] row = s.tourRailRow("showcase:locked");
            if (row == null) {
                Constants.LOG.warn("Dev tour: the locked chapter has no rail row");
            } else {
                ProgressScreen.tourPointer(row[0], row[1]);
            }
        }));
        shot(et + 93, "37_locked_chapter_hint");
        // the reward toast is a HUD toast, so the screen is closed for it
        at(et + 95, () -> {
            ProgressScreen.tourRailOpen(false);
            ProgressScreen.tourPointerClear();
            Minecraft.getInstance().setScreen(null);
        });
        at(et + 97, () -> {
            // closing the screen released the toasts it had queued while the tour completed quests: the reward toast
            // would wait behind them, off the right edge, and the photo showed only the ground (2026-10-22 review)
            Minecraft.getInstance().getToasts().clear();
            RewardToast.show(
                    List.of(new ItemStack(Items.DIAMOND, 4), new ItemStack(Items.EMERALD, 4)),
                    List.of(Component.literal("Diamond x4"), Component.literal("Emerald x4")));
            // take the photo relative to the toast, after it has slid in (12 ticks): a death just before this point
            // delays steps, and a fixed tick would then grab the frame from before the toast was drawn
            at(ticks + 13, () -> {
                boolean shown = Minecraft.getInstance().getToasts().getToast(RewardToast.class, null) != null;
                Constants.LOG.info("Dev tour: reward toast {}", shown ? "shown" : "not shown");
                shot("38_reward_toast");
            });
        });
        // a description with a picture and both link kinds (the dev pack)
        at(et + 114, () -> openId("showcase:showcase"));
        at(et + 116, () -> onScreen("39_description_image_links", s -> s.tourSelect("showcase:showcase/rich")));
        shot(et + 124, "39_description_image_links");
        // the emergency row, the chapter list open with the pointer on it, its items in the tooltip
        at(et + 126, () -> ProgressScreen.tourRailOpen(true));
        at(et + 128, () -> onScreen("40_emergency_items", s -> {
            int[] row = s.tourEmergencyRow();
            if (row == null) {
                Constants.LOG.warn("Dev tour: the pack has no emergency items");
            } else {
                ProgressScreen.tourPointer(row[0], row[1]);
            }
        }));
        shot(et + 134, "40_emergency_items");
        // the same sheet at 120% text, then the high-contrast palette
        at(et + 136, () -> {
            ProgressScreen.tourRailOpen(false);
            ProgressScreen.tourPointerClear();
            ClientConfig.textScale = 1.2f;
            openId("showcase:showcase");
        });
        at(et + 139, () -> onScreen("41_text_120", s -> s.tourSelect("showcase:showcase/rich")));
        shot(et + 148, "41_text_120");
        at(et + 150, () -> {
            ClientConfig.highContrast = true;
            Ui.loadPalette(Minecraft.getInstance().getResourceManager());
        });
        shot(et + 155, "42_high_contrast");
        // the item and block restrictions, as the editor's own screen
        at(et + 157, () -> onScreen("43_restrictions", ProgressScreen::tourOpenRestrictions));
        shot(et + 163, "43_restrictions");
        at(et + 165, () -> {
            Minecraft.getInstance().setScreen(null);
            ProgressScreen.tourPointerClear();
        });
        // a quest giver: link the first chapter to a villager, then right-click it and photograph the opened book
        if (quests != null) {
            // clear an earlier run without the "No entity was found" line, then put the villager in the direction the
            // player faces at the same height, so it is in view whatever the camera pitch is
            cmd(et + 166, "execute if entity @e[type=minecraft:villager,tag=kguide_tour_giver] "
                    + "run kill @e[type=minecraft:villager,tag=kguide_tour_giver]");
            Minecraft client = Minecraft.getInstance();
            String at = "~ ~ ~";
            if (client.player != null) {
                net.minecraft.core.Direction dir = client.player.getDirection();
                at = String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f",
                        client.player.getX() + dir.getStepX() * 3.0, client.player.getY(),
                        client.player.getZ() + dir.getStepZ() * 3.0);
            }
            cmd(et + 167, "summon minecraft:villager " + at
                    + " {Tags:[\"kguide_tour_giver\"],NoAI:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b}");
            cmd(et + 168, "tp @s ~ ~ ~ facing " + at);
            cmd(et + 169, "kguide giver set " + quests.id);
            at(et + 172, () -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player == null || mc.level == null || mc.gameMode == null) {
                    return;
                }
                Entity giver = mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(8),
                        e -> e.getTags().contains("kguide_tour_giver")).stream().findFirst().orElse(null);
                if (giver == null) {
                    Constants.LOG.warn("Dev tour: the giver villager is gone");
                    return;
                }
                mc.gameMode.interact(mc.player, giver, InteractionHand.MAIN_HAND);
            });
            shot(et + 178, "44_giver_chapter");
            cmd(et + 182, "kill @e[type=minecraft:villager,tag=kguide_tour_giver]");
        } else {
            Constants.LOG.warn("Dev tour: no chapter for the quest giver photo");
        }
        // the corner theme at both ends of its range, on the screen and on the HUD (2026-10-22)
        at(et + 184, () -> {
            ClientConfig.highContrast = contrastBefore;
            Ui.loadPalette(Minecraft.getInstance().getResourceManager());
            Ui.setCornerRadius(0);
            ProgressScreen.tourRailOpen(true);
            openId("showcase:showcase");
        });
        at(et + 186, () -> onScreen("45_corners_0", s -> s.tourSelect("showcase:showcase/rich")));
        shot(et + 190, "45_corners_0");
        at(et + 192, () -> {
            Minecraft.getInstance().setScreen(null);
            ProgressScreen.tourPointerClear();
            ProgressHud.tourTracker(tourPin);
        });
        shot(et + 196, "45_corners_0_hud");
        at(et + 198, () -> {
            Ui.setCornerRadius(2);
            openId("showcase:showcase");
        });
        at(et + 200, () -> onScreen("46_corners_2", s -> s.tourSelect("showcase:showcase/rich")));
        shot(et + 204, "46_corners_2");
        at(et + 206, () -> {
            Minecraft.getInstance().setScreen(null);
            ProgressScreen.tourPointerClear();
            ProgressHud.tourTracker(tourPin);
        });
        shot(et + 210, "46_corners_2_hud");
        // the guide book button above the player preview (2026-10-22)
        at(et + 211, () -> Minecraft.getInstance().setScreen(
                new net.minecraft.client.gui.screens.inventory.InventoryScreen(Minecraft.getInstance().player)));
        shot(et + 213, "47_inventory_button");
        // the recipe viewer's quest category: uses of a diamond, which the showcase quest asks for (2026-10-22)
        at(et + 214, () -> {
            Minecraft.getInstance().setScreen(null);
            RecipeViewer v = RecipeViewer.Holder.get();
            if (v != null) {
                v.showQuestUses(new ItemStack(Items.DIAMOND));
            } else {
                Constants.LOG.warn("Dev tour: no recipe viewer for the quest category photo");
            }
        });
        shot(et + 217, "48_viewer_uses");
        // the tools FTB Quests has and the book shows only in their own places (2026-10-22, pack-tool photos):
        // a loot crate, the crate category in the viewer, the task screens, the detector, then the pack-side rows
        // the editor draws. The world photos build their own platform in the sky and put the world back afterwards.
        int qt = et + 219;
        cmd(qt, "item replace entity @s weapon.mainhand with "
                + "kuronami_guide:loot_crate[kuronami_guide:loot_crate=\"showcase:loot_crate\"]");
        at(qt + 4, () -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.gameMode == null) {
                Constants.LOG.warn("Dev tour: no player to open the crate with");
                return;
            }
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        });
        shot(qt + 8, "49_crate_loot");
        // the crate in the recipe viewer's own category: the crate, its table and every reward it can roll
        at(qt + 10, () -> {
            Minecraft.getInstance().setScreen(null);
            RecipeViewer viewer = RecipeViewer.Holder.get();
            if (viewer == null) {
                Constants.LOG.warn("Dev tour: no recipe viewer for the crate category photo");
                return;
            }
            viewer.showCrates(GALLERY_CRATE);
        });
        shot(qt + 18, "50_viewer_crates");
        at(qt + 20, () -> Minecraft.getInstance().setScreen(null));
        at(qt + 24, DevTour::worldBuild);
        at(qt + 34, DevTour::worldReturn);
        // the blocks are placed by commands and the faces are drawn from the block entities, so the photo waits for
        // the client to have them: on a slower run the first tick after the teleport still shows an empty world
        shotWhenReady(qt + 44, qt + 90, "51_task_screens");
        at(qt + 46, DevTour::worldApproachConfigurator);
        at(qt + 50, DevTour::worldUseConfigurator);
        shot(qt + 58, "52_screen_picker");
        at(qt + 60, () -> Minecraft.getInstance().setScreen(null));
        at(qt + 62, DevTour::worldPlaceDetector);
        at(qt + 66, DevTour::worldPowerDetector);
        shot(qt + 106, "53_detector");
        at(qt + 108, DevTour::worldCleanup);
        // the pack's own guide address, the row the settings screen adds from settings.json
        at(qt + 112, () -> {
            ClientConfig.textScale = 1.2f;
            Ui.textScale = 1.2f;
            Minecraft.getInstance().setScreen(new SettingsScreen(null));
        });
        shot(qt + 116, "54_settings_guide");
        at(qt + 118, () -> {
            ClientConfig.textScale = textScaleBefore;
            Ui.textScale = textScaleBefore;
            Minecraft.getInstance().setScreen(null);
            openId("showcase:parity");
        });
        // a closed quest's lock mark, next to the per-quest switch that hides it
        at(qt + 120, () -> ProgressScreen.tourRailOpen(false));
        shot(qt + 122, "55_lock_icons");
        // a quest with guide_page: its details sheet carries the guide button
        at(qt + 124, () -> onScreen("56_guide_button", s -> s.tourSelect("showcase:parity/guided")));
        shot(qt + 130, "56_guide_button");
        // the map's changelog of the edits other operators made in this session
        at(qt + 132, () -> {
            EditorChangelog.clear();
            openId("showcase:showcase");
        });
        at(qt + 134, () -> {
            long now = net.minecraft.Util.getMillis();
            EditorChangelog.add("create_node", "showcase:showcase", "second", 1, "", "delete_node", now);
            EditorChangelog.add("link", "showcase:showcase", "second", 1, "unlink", "", now);
            EditorChangelog.add("delete_node", "showcase:showcase", "", 3, "restore_node", "", now);
            EditorChangelog.add("move_node", "showcase:showcase", "rich", 2, "move_node", "move_node", now);
        });
        shot(qt + 136, "57_editor_changelog");
        // one size for a whole selection
        at(qt + 138, () -> Minecraft.getInstance().setScreen(
                new BulkSizeScreen(null, "showcase:parity", List.of("screens", "guided", "guarded", "blocked"))));
        shot(qt + 142, "58_bulk_size");
        // a reward table's screen: its fields up top, then the quests that roll it
        at(qt + 144, () -> Minecraft.getInstance().setScreen(new TableEditScreen(null, "showcase:loot_crate", false)));
        shot(qt + 148, "59_table_used_by");
        // a chapter's image card, at the bottom of its settings
        at(qt + 150, () -> Minecraft.getInstance().setScreen(new ChapterEditScreen(null, "showcase:parity")));
        at(qt + 152, () -> {
            if (Minecraft.getInstance().screen instanceof EditorScreen s) {
                s.tourScrollEnd();
            }
        });
        shot(qt + 156, "60_chapter_image");
        // the picker behind the map's "link to" entry
        at(qt + 158, () -> {
            Minecraft.getInstance().setScreen(null);
            openId("showcase:parity");
        });
        at(qt + 160, () -> onScreen("61_link_picker", s -> s.tourOpenLinkPicker("showcase:parity", "screens")));
        shot(qt + 164, "61_link_picker");
        // a locale's translation screen: every key the pack's English file has, unset in this one
        at(qt + 166, () -> Minecraft.getInstance().setScreen(new TranslationEditScreen(null, "ja_jp")));
        shot(qt + 170, "62_translation");
        // the world section has taken its set down by now, and the notice photo wants daylight and open sky rather
        // than the cave the player was left in (2026-10-25). The client's own clock follows the server's a second
        // later, so the day is asked for early and again below until the client agrees
        at(qt + 140, () -> cmdNow("time set day"));
        at(qt + 171, () -> {
            cmdNow("time set day");
            cmdNow("weather clear");
            cmdNow("fill " + (tourCx - 3) + " " + TOUR_FLOOR_Y + " " + (tourCz - 15) + " "
                    + (tourCx + 3) + " " + TOUR_FLOOR_Y + " " + (tourCz - 11) + " minecraft:polished_deepslate");
            cmdNow("tp @s " + fmt(tourCx + 0.5) + " " + (TOUR_FLOOR_Y + 1) + " " + fmt(tourCz - 13.5) + " 0 20");
            cmdNow("item replace entity @s weapon.mainhand with minecraft:air");
            waitDay(qt + 177);
        });
        // the one-line notice above the hotbar, in the tracker card's frame (2026-10-23)
        at(qt + 174, () -> {
            Minecraft.getInstance().setScreen(null);
            ClientModel.Node n = trackerPin();
            // pins outlive a run, so the card would carry quests from earlier tours: the photo gets this one only
            for (String k : new ArrayList<>(Pins.all())) {
                Pins.toggle(k);
            }
            if (n != null) {
                Pins.toggle(n.key);
            }
            tourPin = n == null ? null : n.key;
            ClientConfig.setTrackerMode(ClientConfig.TrackerMode.QUESTS_ONLY);
            // the notice shows half of the target; the tracker row shows what is recorded, so write the same half
            if (n != null) {
                for (int i = 0; i < n.tasks.size(); i++) {
                    long need = n.tasks.get(i).count;
                    if (need > 0) {
                        cmdNow("kguide progress @s " + n.key + " " + (i + 1) + " " + Math.max(1, need / 2));
                        break;
                    }
                }
            }
            Constants.LOG.info("Dev tour: notice screen={} key={}", Minecraft.getInstance().screen,
                    n == null ? null : n.key);
            ProgressHud.tourNotice(n == null ? null : n.key);
        });
        shot(qt + 177, "63_hud_notice");
        // the store page's two map photos: the fixture chapter has real item icons and English text, the chapter list
        // is held open so its names are in the photo, and a node under the pointer carries one quest name
        at(qt + 177, EditorChangelog::clear);
        at(qt + 178, () -> {
            openId(GALLERY_CHAPTER);
            ProgressScreen.tourRailOpen(true);
        });
        at(qt + 178, () -> onScreen("70_gallery_tree", s -> s.tourZoomCentre(0.72f)));
        // three states on one map: two quests done, one half way, the rest open or closed behind them. Sent while the
        // screen is open, so the completion toasts queue instead of covering the photos.
        at(qt + 179, () -> cmdNow("kguide complete @s " + GALLERY_CHAPTER + "/logs"));
        at(qt + 180, () -> cmdNow("kguide complete @s " + GALLERY_CHAPTER + "/table"));
        at(qt + 181, () -> cmdNow("kguide complete @s " + GALLERY_CHAPTER + "/pick"));
        // the half-done quest, written rather than held: an item task of a repeatable quest counts what is submitted,
        // so a given stack never turns its tile blue (2026-10-25). A kill task keeps the count it is written with.
        at(qt + 182, () -> cmdNow("kguide progress @s " + GALLERY_CHAPTER + "/fight 1 2"));
        at(qt + 183, () -> onScreen("70_gallery_tree", ProgressScreen::tourHoverBusiest));
        shot(qt + 190, "70_gallery_tree");
        at(qt + 191, () -> ProgressScreen.tourHover(null));
        at(qt + 192, DevTour::selectGalleryNode);
        shot(qt + 198, "71_gallery_detail");
        at(qt + 199, () -> {
            ProgressScreen.tourRailOpen(false);
            if (skills != null) {
                open(m.chapters.indexOf(skills));
            }
        });
        // the skill tree photo: its own chapter, so no node depends on another mod's icon or a test level, and a
        // tooltip would only repeat a node name, so the tree is framed and left to speak
        at(qt + 200, () -> onScreen("72_gallery_skills", s -> s.tourZoomCentre(0.72f)));
        shot(qt + 207, "72_gallery_skills");
        // the same tree with a node open: its cost and its prerequisite are the point of a skill chapter
        at(qt + 209, () -> selectFirst(State.CLAIM));
        at(qt + 210, () -> onScreen("73_gallery_skill_take", s -> s.tourZoomCentre(0.68f, true)));
        shot(qt + 215, "73_gallery_skill_take");
        at(qt + 220, () -> Minecraft.getInstance().setScreen(null));
        at(qt + 222, () -> {
            worldCleanup();
            // the notice photo's own platform and its daylight
            cmdNow("fill " + (tourCx - 3) + " " + TOUR_FLOOR_Y + " " + (tourCz - 15) + " "
                    + (tourCx + 3) + " " + TOUR_FLOOR_Y + " " + (tourCz - 11) + " minecraft:air");
            cmdNow("time set " + tourHomeDayTime);
            cmdNow("tp @s " + fmt(tourHomeX) + " " + fmt(tourHomeY) + " " + fmt(tourHomeZ)
                    + " " + fmt(tourHomeYaw) + " " + fmt(tourHomePitch));
            Ui.clearCornerRadius();
            Minecraft.getInstance().setScreen(null);
            // leave the developer's own settings as they were found
            if (tourPin != null) {
                Pins.toggle(tourPin);
                tourPin = null;
            }
            ClientConfig.setTrackerMode(trackerModeBefore);
            Minecraft.getInstance().options.chatVisibility().set(chatVisibilityBefore);
            ClientConfig.textScale = textScaleBefore;
            ClientConfig.highContrast = contrastBefore;
            Ui.textScale = textScaleBefore;
            Ui.loadPalette(Minecraft.getInstance().getResourceManager());
            ClientConfig.write();
            EditorSession.setActive(false);
            EditorSession.setAllowed(editorAllowedBefore);
            ProgressScreen.tourPointerClear();
            ProgressScreen.tourRailOpen(false);
            ProgressScreen.tourResting(false);
            Constants.LOG.info("Dev tour finished");
        });
    }
    private static ClientModel.Node openItemQuest() {
        for (ClientModel.Node n : ClientProgress.model().nodesByKey.values()) {
            State s = ClientProgress.state(n.key);
            if ((s == State.OPEN || s == State.PROGRESS) && !n.tasks.isEmpty() && !n.tasks.get(0).item.isEmpty()
                    && ClientProgress.visible(n.key)) {
                return n;
            }
        }
        return null;
    }

    /** A visible unfinished quest to pin for the tracker photo: an item quest first, then anything open. */
    private static ClientModel.Node trackerPin() {
        ClientModel.Node own = galleryPin();
        if (own != null) {
            return own;
        }
        ClientModel.Node open = openItemQuest();
        if (open != null) {
            return open;
        }
        for (ClientModel.Chapter c : ClientProgress.model().chapters) {
            if (ClientProgress.chapterLocked(c.id)) {
                continue;
            }
            for (ClientModel.Node n : c.nodes.values()) {
                if (!n.tasks.isEmpty() && ClientProgress.visible(n.key) && ClientProgress.state(n.key) != State.DONE) {
                    return n;
                }
            }
        }
        return null;
    }

    /**
     * A quest of the gallery chapter to pin: its titles are English and its tasks real items.
     * <p>
     * A task whose count the notice reads back from what is recorded comes first (a kill, or a submitted item): the
     * tour writes that count, so the notice and the tracker row beside it agree. An inventory-checked item task would
     * show the held count instead, and the server does not take a written count for it, so the two numbers in one
     * photo would disagree (2026-10-25).
     */
    private static ClientModel.Node galleryPin() {
        ClientModel.Node agrees = null;
        ClientModel.Node item = null;
        ClientModel.Node any = null;
        for (ClientModel.Node n : ClientProgress.model().nodesByKey.values()) {
            if (!n.key.startsWith(GALLERY_CHAPTER + "/") || !ClientProgress.visible(n.key)) {
                continue;
            }
            State s = ClientProgress.state(n.key);
            if (s != State.OPEN && s != State.PROGRESS) {
                continue;
            }
            if (agrees == null && noticeAgrees(n)) {
                agrees = n;
            }
            if (!n.tasks.isEmpty() && !n.tasks.get(0).item.isEmpty()) {
                if (item == null) {
                    item = n;
                }
            } else if (any == null) {
                any = n;
            }
        }
        return agrees != null ? agrees : item != null ? item : any;
    }

    /** Whether the notice and the tracker read the same number for this quest: a counted task that is not held. */
    private static boolean noticeAgrees(ClientModel.Node n) {
        for (ClientModel.Task t : n.tasks) {
            if (t.count > 0) {
                return !t.type.equals("item") || t.consume;
            }
        }
        return false;
    }

    private static boolean respawnIfDead() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (!mc.player.isDeadOrDying() && !(mc.screen instanceof DeathScreen)) {
            return false;
        }
        Constants.LOG.info("Dev tour: respawned instead of photographing the death screen");
        mc.player.respawn();
        return true;
    }

    private static void giveNow(ClientModel.Node n, double share) {
        ClientModel.Task task = n.tasks.get(0);
        long count = Math.max(1, Math.round(task.count * share));
        Minecraft.getInstance().player.connection.sendCommand("give @s " + BuiltInRegistries.ITEM.getKey(task.item.getItem()) + " " + count);
    }

    // ---- the pack-tool photos' world side (2026-10-22, parity dev tour) ----
    // The task screens and the detector are blocks a photo has to stand in front of, so the tour builds a platform
    // high over the player's own chunk (nothing there to overwrite), teleports there for the shots and puts the
    // player, the world's time and every block it placed back when the tour leaves.

    private static final int TOUR_FLOOR_Y = 260;
    private static final int TOUR_DETECTOR_RADIUS = 16;

    private static double tourHomeX;
    private static double tourHomeY;
    private static double tourHomeZ;
    private static float tourHomeYaw;
    private static float tourHomePitch;
    private static long tourHomeDayTime;
    private static int tourCx;
    private static int tourCz;
    private static boolean tourHomeSet;

    private static void cmdNow(String command) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.connection.sendCommand(command);
        }
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** A player UUID as the four-int array the block entity's own {@code putUUID} writes. */
    private static String ownerTag(UUID id) {
        long hi = id.getMostSignificantBits();
        long lo = id.getLeastSignificantBits();
        return "[I;" + (int) (hi >> 32) + "," + (int) hi + "," + (int) (lo >> 32) + "," + (int) lo + "]";
    }

    /** Stands in front of the screen row, so the one at {@code dx} blocks across is centred with {@code dz} to look along. */
    private static void standAt(double dx, double dz, double targetX, double targetZ) {
        double px = tourCx + dx;
        double pz = tourCz + dz;
        double yaw = Math.toDegrees(Math.atan2(-(targetX - px), targetZ - pz));
        cmdNow("tp @s " + fmt(px) + " " + (TOUR_FLOOR_Y + 1) + " " + fmt(pz) + " " + fmt(yaw) + " 0.0");
    }

    /** Places one screen the way the block item does: the core plus every aux block of the face. */
    private static void placeScreen(int size, int coreX, int coreY, int coreZ, int taskIndex, String owner) {
        int half = size / 2;
        long coreLong = BlockPos.asLong(coreX, coreY, coreZ);
        PLACED_CORES.add(new BlockPos(coreX, coreY, coreZ));
        for (int dx = -half; dx <= half; dx++) {
            for (int dy = 0; dy < size; dy++) {
                boolean isCore = dx == 0 && dy == 0;
                int x = coreX + dx;
                int y = coreY + dy;
                // setblock with the NBT in one go: data merge afterwards would change only the server's block entity
                // and the client would keep an empty one, so the face would not draw
                String nbt = isCore
                        ? "{node:\"showcase:parity/screens\",task:" + taskIndex + ",owner:" + owner + "}"
                        : "{core:" + coreLong + "L}";
                cmdNow("setblock " + x + " " + y + " " + coreZ + " kuronami_guide:"
                        + (isCore ? "task_screen_" + size : "task_screen_aux") + "[facing=north]" + nbt);
            }
        }
    }

    private static void worldBuild() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (!tourHomeSet) {
            tourHomeX = mc.player.getX();
            tourHomeY = mc.player.getY();
            tourHomeZ = mc.player.getZ();
            tourHomeYaw = mc.player.getYRot();
            tourHomePitch = mc.player.getXRot();
            tourHomeDayTime = mc.level.getDayTime();
            tourCx = (int) Math.floor(tourHomeX);
            tourCz = (int) Math.floor(tourHomeZ);
            tourHomeSet = true;
        }
        int cx = tourCx;
        int cz = tourCz;
        int y = TOUR_FLOOR_Y;
        String owner = ownerTag(mc.player.getUUID());
        cmdNow("weather clear");
        cmdNow("time set day");
        cmdNow("fill " + (cx - 14) + " " + y + " " + (cz - 16) + " " + (cx + 13) + " " + y + " " + (cz + 2)
                + " minecraft:polished_deepslate");
        // one core per size, all with the bottom of the drawn face on the floor, so the sizes line up
        int[][] screens = {
                {cx - 11, y + 1, 1, 0, 3},
                {cx - 7, y + 1, 3, 1, 8},
                {cx - 1, y + 1, 5, 2, 20},
                {cx + 7, y + 1, 7, 3, 61},
        };
        for (int[] s : screens) {
            // setblock only places the core; the aux blocks are what a player's placement fills in, and the core is
            // the bottom-centre of the face (TaskScreenBlock.screenPositions), so they all stand on the floor
            placeScreen(s[2], s[0], s[1], cz, s[3], owner);
            cmdNow("kguide progress @s showcase:parity/screens " + (s[3] + 1) + " " + s[4]);
        }
        // setblock sends the block change before it loads the block entity's NBT, so the client would keep an empty
        // core and draw no face. Going far enough for the chunk to unload and coming back makes the client read the
        // chunk with the NBT in it; worldReturn stands in front of the row a few ticks later.
        cmdNow("tp @s " + (cx + 3000) + ".5 " + (y + 1) + " " + (cz + 3000) + ".5");
    }

    /** Takes the photo once every placed core has its binding, or at the deadline whatever the state. */
    private static void shotWhenReady(int tick, int deadline, String name) {
        at(tick, () -> {
            if (!screensReady() && tick < deadline) {
                shotWhenReady(tick + 1, deadline, name);
                return;
            }
            // a later step may already have moved the camera while this one waited; the shot is of the row
            worldReturn();
            // a few ticks, not two: the glyph atlas is rebaked while the row comes into view, and a grab in the
            // middle of that upload writes another texture's pixels into the photo (seen 2026-10-23)
            at(tick + 8, () -> {
                shot(name);
                screensShot = true;
            });
        });
    }

    private static boolean screensReady() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || PLACED_CORES.isEmpty()) {
            return false;
        }
        for (BlockPos pos : PLACED_CORES) {
            if (!(mc.level.getBlockEntity(pos) instanceof TaskScreenBlockEntity core) || core.node().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void worldReturn() {
        if (!tourHomeSet) {
            return;
        }
        standAt(0, -13, tourCx, tourCz);
    }

    private static void worldApproachConfigurator() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !tourHomeSet) {
            return;
        }
        if (!screensShot) {
            // the screen photo is still waiting for the block entities; walking away now would photograph the row
            // from the wrong place, so look again in a tick
            at(ticks + 2, DevTour::worldApproachConfigurator);
            return;
        }
        cmdNow("item replace entity @s weapon.mainhand with kuronami_guide:task_screen_configurator");
        standAt(-11, -3, tourCx - 11, tourCz);
    }

    private static void worldUseConfigurator() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null || mc.level == null || !tourHomeSet) {
            return;
        }
        BlockPos core = new BlockPos(tourCx - 11, TOUR_FLOOR_Y + 1, tourCz);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(core), Direction.NORTH, core, false));
    }

    private static void worldPlaceDetector() {
        if (!tourHomeSet) {
            return;
        }
        int cx = tourCx;
        int cz = tourCz;
        int y = TOUR_FLOOR_Y;
        // back to the start of the first task, so the detector's pulse is what completes it
        cmdNow("kguide progress @s showcase:parity/screens 1 0");
        cmdNow("setblock " + (cx - 9) + " " + (y + 1) + " " + cz + " kuronami_guide:quest_detector"
                + "{target:\"showcase:parity/screens#0\",radius:" + TOUR_DETECTOR_RADIUS + "}");
        standAt(-5, -6, cx - 9, cz);
    }

    private static void worldPowerDetector() {
        if (!tourHomeSet) {
            return;
        }
        cmdNow("setblock " + (tourCx - 9) + " " + (TOUR_FLOOR_Y + 2) + " " + tourCz + " minecraft:redstone_block");
    }

    /** Every block the photos placed, the world's time and the player's own place back. */
    private static void worldCleanup() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !tourHomeSet) {
            return;
        }
        cmdNow("fill " + (tourCx - 15) + " " + (TOUR_FLOOR_Y - 1) + " " + (tourCz - 17)
                + " " + (tourCx + 14) + " " + (TOUR_FLOOR_Y + 10) + " " + (tourCz + 3) + " minecraft:air");
        cmdNow("time set " + tourHomeDayTime);
        cmdNow("tp @s " + fmt(tourHomeX) + " " + fmt(tourHomeY) + " " + fmt(tourHomeZ)
                + " " + fmt(tourHomeYaw) + " " + fmt(tourHomePitch));
        tourHomeSet = false;
    }

    private static void shot(String name) {
        grab(name);
    }

    /** The player's chat setting, put back at the end of the tour. */
    private static net.minecraft.world.entity.player.ChatVisiblity chatVisibilityBefore = net.minecraft.world.entity.player.ChatVisiblity.FULL;

    /** Takes the photo with an empty chat: the tour's own commands would otherwise sit over the bottom of the screen. */
    /** The client's own day time follows the server's a tick or two later, so the photo waits for it. */
    private static void waitDay(int until) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long t = mc.level.getDayTime() % 24000L;
        if (t > 12000L && t < 23000L) {
            if (ticks < until) {
                cmdNow("time set day");
                at(ticks + 2, () -> waitDay(until));
            } else {
                Constants.LOG.warn("Dev tour: the notice photo is still at night");
            }
        }
    }

    private static void grab(String name) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.getChat().clearMessages(true);
        Screenshot.grab(mc.gameDirectory, "kguide_" + name + ".png", mc.getMainRenderTarget(),
                msg -> Constants.LOG.info("Dev tour screenshot {}", name));
    }

    /** Parks the pointer's idea of hovering: see {@link ProgressScreen#tourResting(boolean)}. */
    private static void parkMouse() {
        ProgressScreen.tourResting(true);
    }

    private static ClientModel.Chapter first(ClientModel m, boolean skills) {
        return m.chapters.stream().filter(c -> c.skills == skills).findFirst().orElse(null);
    }

    /** The dev pack's own skill chapter: the gallery must not photograph a pack whose icons need other mods. */
    private static ClientModel.Chapter gallerySkills(ClientModel m) {
        ClientModel.Chapter own = m.chapters.stream().filter(c -> c.id.equals(GALLERY_SKILLS)).findFirst().orElse(null);
        return own != null ? own : first(m, true);
    }

    private static void take(ClientModel.Chapter ch, String id) {
        ClientModel.Node n = ch == null ? null : ch.nodes.get(id);
        if (n != null) {
            ClientProgress.send("take", n.key, 0);
        }
    }

    private static void at(int tick, Runnable r) {
        int i = STEPS.size();
        while (i > 0 && STEPS.get(i - 1).at > tick) {
            i--;
        }
        STEPS.add(Math.max(i, next), new Step(tick, r));
    }

    private static void cmd(int tick, String command) {
        at(tick, () -> Minecraft.getInstance().player.connection.sendCommand(command));
    }

    /** Gives a share of the first item task of a node, so it shows progress. */
    private static void give(int tick, ClientModel.Node n, double share) {
        if (n.tasks.isEmpty() || n.tasks.get(0).item.isEmpty()) {
            return;
        }
        ClientModel.Task task = n.tasks.get(0);
        long count = Math.max(1, Math.round(task.count * share));
        String id = BuiltInRegistries.ITEM.getKey(task.item.getItem()).toString();
        cmd(tick, "give @s " + id + " " + count);
    }

    private static void open(int chapter) {
        screen = new ProgressScreen();
        screen.tourChapter(chapter);
        Minecraft.getInstance().setScreen(screen);
    }

    /** Opens a chapter by id; logs (and leaves the current screen) when the pack this world runs does not have it. */
    private static void openId(String id) {
        ClientModel m = ClientProgress.model();
        if (m == null) {
            return;
        }
        for (int i = 0; i < m.chapters.size(); i++) {
            if (m.chapters.get(i).id.equals(id)) {
                open(i);
                return;
            }
        }
        Constants.LOG.warn("Dev tour: no chapter {}", id);
        // the step that asked for the chapter has no screen to drive from here: null it so later steps skip too
        screen = null;
    }

    /**
     * Runs a step against the screen the tour opened. A step that arrives without one (the world's pack does not have
     * the chapter it asks for, or another step closed the screen) is skipped with one line instead of throwing from
     * the tick loop and losing every later photo.
     */
    private static void onScreen(String what, Consumer<ProgressScreen> step) {
        if (screen == null) {
            Constants.LOG.warn("Dev tour: {} skipped, no progress screen", what);
            return;
        }
        step.accept(screen);
    }

    private static void selectFirst(State state) {
        onScreen("select " + state, s -> s.tourSelectFirst(state));
    }

    /**
     * Selects a quest of the open chapter for the gallery's detail photo: its sheet then carries a title, a
     * description, a have/need count and the reward row. One already under way wins over a finished one, so the sheet
     * shows the count rather than 1/1 (2026-10-25); a kill task counts as well as an item one.
     */
    private static void selectGalleryNode() {
        ClientModel m = ClientProgress.model();
        if (m == null) {
            return;
        }
        ClientModel.Node pick = null;
        int best = Integer.MAX_VALUE;
        for (ClientModel.Node n : m.nodesByKey.values()) {
            ClientModel.Chapter c = m.chapterOf.get(n.key);
            State s = ClientProgress.state(n.key);
            if (c == null || !GALLERY_CHAPTER.equals(c.id) || !ClientProgress.visible(n.key)
                    || n.tasks.isEmpty()) {
                continue;
            }
            int rank = s == State.PROGRESS ? 0 : s == State.CLAIM ? 1 : s == State.OPEN ? 2 : 3;
            if (rank < best) {
                best = rank;
                pick = n;
            }
        }
        if (pick != null) {
            ClientModel.Node chosen = pick;
            onScreen("gallery select " + chosen.key, screen -> screen.tourSelect(chosen.key));
        }
    }

    // ------------------------------------------------------------------ frame-rate measurement (dev only)

    /**
     * Dev only: set the environment variable {@code KQT_FPS_TOUR} to a label (for example {@code head}) and the tour
     * measures the frame rate of the biggest chapter at four zooms instead of walking the screens. {@code KQT_FPS_IMPORT=1}
     * first imports the FTB Quests book of the game directory as namespace atm10; {@code KQT_FPS_OUT} is the folder
     * for the result file. Unset in normal play, so nothing here runs.
     */
    private static final String FPS_TAG = System.getenv("KQT_FPS_TOUR");
    private static final int FPS_WARM = 60;
    private static final int FPS_SAMPLE = 200;
    private static int fpsWaited;
    private static int fpsSettled;
    private static boolean fpsImportSent;
    private static final List<String> FPS_LINES = new ArrayList<>();
    private static final List<Integer> FPS_VALUES = new ArrayList<>();
    private static boolean fpsSampling;
    private static int fpsLimitBefore;
    private static boolean vsyncBefore;
    private static int renderDistanceBefore;

    /** Waits for the import (when asked for) and for the chapters to arrive; true when the measuring can start. */
    private static boolean fpsReady(Minecraft mc) {
        if (ticks >= 0) {
            return true;
        }
        if (System.getenv("KQT_FPS_IMPORT") != null && !fpsImportSent) {
            fpsImportSent = true;
            cmdNow("kguide import ftbquests atm10");
            fpsWaited = 0;
            return false;
        }
        int need = System.getenv("KQT_FPS_IMPORT") != null ? 60 : 0;
        long atm = ClientProgress.model().chapters.stream().filter(c -> c.id.startsWith("atm10:")).count();
        if (atm < need && fpsWaited++ < 1200) {
            return false;
        }
        // a few seconds for the resync and the world to settle
        return fpsSettled++ >= 100;
    }

    private static void fpsBuild() {
        ticks = 0;
        Minecraft mc = Minecraft.getInstance();
        ClientModel m = ClientProgress.model();
        ClientModel.Chapter big = m.chapters.stream()
                .max(java.util.Comparator.comparingInt(c -> c.nodes.size())).orElse(null);
        if (big == null) {
            Constants.LOG.error("KQT-FPS no chapter");
            return;
        }
        int idx = m.chapters.indexOf(big);
        long visible = big.nodes.values().stream().filter(n -> ClientProgress.visible(n.key)).count();
        Constants.LOG.info("KQT-FPS|{}|chapter={}|nodes={}|visible={}|chapters={}|window={}x{}|gui={}x{}|scale={}",
                FPS_TAG, big.id, big.nodes.size(), visible, m.chapters.size(),
                mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight(), mc.getWindow().getGuiScale());
        // the node nearest the middle of the chapter's nodes: the views centre on it
        double cx = big.nodes.values().stream().mapToDouble(n -> n.x).average().orElse(0);
        double cy = big.nodes.values().stream().mapToDouble(n -> n.y).average().orElse(0);
        ClientModel.Node centre = big.nodes.values().stream()
                .min(java.util.Comparator.comparingDouble(n -> Math.hypot(n.x - cx, n.y - cy))).orElseThrow();
        fpsLimitBefore = mc.options.framerateLimit().get();
        vsyncBefore = mc.options.enableVsync().get();
        chatVisibilityBefore = mc.options.chatVisibility().get();
        mc.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.HIDDEN);
        // the frame rate must not be capped at the display's refresh rate
        mc.options.framerateLimit().set(260);
        mc.options.enableVsync().set(false);
        // the world behind the screen costs far more than the map; a short view distance lets the map's cost show
        String rd = System.getenv("KQT_FPS_RD");
        renderDistanceBefore = mc.options.renderDistance().get();
        if (rd != null) {
            mc.options.renderDistance().set(Integer.parseInt(rd));
        }
        Object[][] views = {{"default", 0f}, {"zoomout", 0.3f}, {"zoomin", 1.5f}, {"mid", 1.0f}};
        int t = 20;
        for (Object[] v : views) {
            String name = (String) v[0];
            float zoom = (Float) v[1];
            final int base = t;
            at(base, () -> {
                if (name.equals("default")) {
                    open(idx);
                    ProgressScreen.tourResting(true);
                    ProgressScreen.tourRailOpen(false);
                } else {
                    onScreen(name, s -> s.tourZoomTo(centre, zoom));
                }
                ProgressScreen.tourHover(null);
                FPS_VALUES.clear();
                fpsSampling = false;
            });
            at(base + FPS_WARM, () -> {
                grab("fps_" + FPS_TAG + "_" + name);
                fpsSampling = true;
            });
            for (int i = 0; i < FPS_SAMPLE; i++) {
                at(base + FPS_WARM + 5 + i, () -> {
                    if (fpsSampling) {
                        FPS_VALUES.add(Minecraft.getInstance().getFps());
                    }
                });
            }
            at(base + FPS_WARM + 5 + FPS_SAMPLE, () -> {
                fpsSampling = false;
                double avg = FPS_VALUES.stream().mapToInt(Integer::intValue).average().orElse(0);
                int min = FPS_VALUES.stream().mapToInt(Integer::intValue).min().orElse(0);
                int max = FPS_VALUES.stream().mapToInt(Integer::intValue).max().orElse(0);
                java.util.Set<Integer> distinct = new java.util.TreeSet<>(FPS_VALUES);
                String line = String.format(Locale.ROOT, "%s|%s|avg_fps=%.1f|min=%d|max=%d|ticks=%d|distinct=%s",
                        FPS_TAG, name, avg, min, max, FPS_VALUES.size(), distinct);
                FPS_LINES.add(line);
                Constants.LOG.info("KQT-FPS|{}", line);
            });
            t += FPS_WARM + 5 + FPS_SAMPLE + 10;
        }
        // a quest hovered near the right edge of the screen, at zoom 1.0 (the tooltip must stay on screen)
        final int hb = t;
        at(hb, () -> onScreen("hover", s -> {
            int w = Minecraft.getInstance().getWindow().getGuiScaledWidth();
            int h = Minecraft.getInstance().getWindow().getGuiScaledHeight();
            // a pair: the view centres on a, the quest b then sits about 30 px from the right edge, mid-height
            ClientModel.Node a = centre;
            ClientModel.Node b = centre;
            double best = Double.MAX_VALUE;
            for (ClientModel.Node na : big.nodes.values()) {
                for (ClientModel.Node nb : big.nodes.values()) {
                    if (!ClientProgress.visible(nb.key)) {
                        continue;
                    }
                    double cost = Math.abs((nb.x - na.x) * 24 - (w / 2.0 - 30)) + 0.5 * Math.abs((nb.y - na.y) * 24);
                    if (cost < best) {
                        best = cost;
                        a = na;
                        b = nb;
                    }
                }
            }
            s.tourZoomTo(a, 1.0f);
            // the real pointer path (hit test included), not the forced hover key; resting would override the pointer
            ProgressScreen.tourResting(false);
            ProgressScreen.tourPointer((int) (w / 2.0 + (b.x - a.x) * 24), (int) (h / 2.0 + (b.y - a.y) * 24));
            Constants.LOG.info("KQT-FPS|{}|hover node={} at gui x={} of {}", FPS_TAG, b.key,
                    w / 2.0 + (b.x - a.x) * 24, w);
        }));
        shot(hb + FPS_WARM, "fps_" + FPS_TAG + "_hover_edge");
        at(hb + FPS_WARM + 20, () -> {
            ProgressScreen.tourHover(null);
            ProgressScreen.tourPointerClear();
            ProgressScreen.tourResting(false);
            mc.options.framerateLimit().set(fpsLimitBefore);
            mc.options.enableVsync().set(vsyncBefore);
            mc.options.renderDistance().set(renderDistanceBefore);
            mc.options.chatVisibility().set(chatVisibilityBefore);
            String out = System.getenv("KQT_FPS_OUT");
            try {
                java.nio.file.Path dir = java.nio.file.Path.of(out == null ? "." : out);
                java.nio.file.Files.createDirectories(dir);
                java.nio.file.Files.write(dir.resolve("fps_" + FPS_TAG + ".txt"), FPS_LINES);
            } catch (java.io.IOException ex) {
                Constants.LOG.error("KQT-FPS result file", ex);
            }
            Constants.LOG.info("KQT-FPS|{}|done", FPS_TAG);
            mc.stop();
        });
    }

    private static void shot(int tick, String name) {
        at(tick, () -> grab(name));
    }
}
