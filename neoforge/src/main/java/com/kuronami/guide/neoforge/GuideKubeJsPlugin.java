package com.kuronami.guide.neoforge;

import com.kuronami.guide.api.GuideConditionType;
import com.kuronami.guide.api.GuideRewardType;
import com.kuronami.guide.api.GuideTaskType;
import com.kuronami.guide.api.GuideApi;
import com.kuronami.guide.api.GuideTypeFields;
import com.kuronami.guide.api.ReaderSpec;
import com.kuronami.guide.api.StateReader;
import com.kuronami.guide.server.ProgressNotifier;
import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventGroupRegistry;
import dev.latvian.mods.kubejs.event.EventHandler;
import dev.latvian.mods.kubejs.event.KubeEvent;
import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptManager;
import net.minecraft.server.level.ServerPlayer;

/**
 * The KubeJS integration. KubeJS 7 is NeoForge-only on 1.21.1, so this class lives in {@code :neoforge}; the operations
 * it exposes are in {@code :common}'s {@link GuideApi} and name no KubeJS type.
 * <p>
 * KubeJS finds the class through {@code kubejs.plugins.txt} in this module's resources.
 * <h2>Scripts</h2>
 * <pre>{@code
 * GuideEvents.questCompleted(event => console.info(event.quest))
 *
 * Guide.registerTask('example:held_level', context => context.player().experienceLevel)
 * Guide.registerCondition('example:level_30', context => context.player().experienceLevel >= 30)
 * Guide.open(player, 'example:basics/start')
 * }</pre>
 * A registered condition joins the five built-in kinds in the same {@code conditions} array; no built-in kind needs
 * registering.
 * The handler ids are tracked by script type, so reloading one kind of script forgets exactly what that kind registered;
 * a Java addon's own registrations and the other script types' handlers are left alone.
 */
public final class GuideKubeJsPlugin implements KubeJSPlugin {

    private static final EventGroup EVENTS = EventGroup.of("GuideEvents");
    private static final EventHandler QUEST_COMPLETED = EVENTS.server("questCompleted", () -> QuestEvent.class);
    private static final EventHandler TASK_COMPLETED = EVENTS.server("taskCompleted", () -> TaskEvent.class);
    private static final EventHandler REWARD_CLAIMED = EVENTS.server("rewardClaimed", () -> QuestEvent.class);

    private static final GuideScriptTypes TYPES = new GuideScriptTypes();

    @Override
    public void init() {
        GuideApi.onProgress(event -> {
            switch (event.kind()) {
                case STAGE_ADVANCED -> QUEST_COMPLETED.post(
                        new QuestEvent(event.player(), String.valueOf(event.itemId()), event.stage()));
                case CLAIMED -> REWARD_CLAIMED.post(
                        new QuestEvent(event.player(), String.valueOf(event.itemId()), event.stage()));
                case EVENT_COUNTED -> {
                }
            }
        });
        ProgressNotifier.addLegacyTaskListener(task -> TASK_COMPLETED.post(
                new TaskEvent(task.player(), String.valueOf(task.itemId()), task.task())));
    }

    @Override
    public void registerEvents(EventGroupRegistry registry) {
        registry.register(EVENTS);
    }

    @Override
    public void registerBindings(BindingRegistry event) {
        event.add("Guide", new Bindings(event.type().name));
    }

    /** Reloading one kind of script forgets the handlers that kind registered, and nothing else. */
    @Override
    public void beforeScriptsLoaded(ScriptManager manager) {
        GuideScriptTypes.Cleared cleared = TYPES.clear(manager.scriptType.name);
        cleared.tasks().forEach(GuideApi::unregisterTaskType);
        cleared.rewards().forEach(GuideApi::unregisterRewardType);
        cleared.conditions().forEach(GuideApi::unregisterConditionType);
        cleared.readers().forEach(GuideApi::unregisterStateReader);
    }

    /** The object a script sees as {@code Guide}. */
    public static final class Bindings {

        private final String scriptType;

        Bindings(String scriptType) {
            this.scriptType = scriptType;
        }

        public boolean registerTask(String id, GuideTaskType handler) {
            if (GuideApi.registerTaskTypeById(id, handler)) {
                TYPES.task(scriptType, id);
                return true;
            }
            return false;
        }

        public boolean registerReward(String id, GuideRewardType handler) {
            if (GuideApi.registerRewardTypeById(id, handler)) {
                TYPES.reward(scriptType, id);
                return true;
            }
            return false;
        }

        public boolean registerCondition(String id, GuideConditionType handler) {
            if (GuideApi.registerConditionTypeById(id, handler)) {
                TYPES.condition(scriptType, id);
                return true;
            }
            return false;
        }

        /**
         * Registers a numeric state reader: a pack then writes its bounds next to the type and Guide compares.
         * {@code fieldsJson} declares the reader's argument fields like {@link #describeTask}'s; empty or null
         * means the reader takes no arguments.
         */
        public boolean registerReader(String id, String fieldsJson, StateReader reader) {
            ReaderSpec spec = fieldsJson == null || fieldsJson.isBlank() ? ReaderSpec.empty()
                    : new ReaderSpec(GuideTypeFields.parseFields(fieldsJson,
                            com.kuronami.guide.Constants.LOG::warn));
            if (GuideApi.registerStateReaderById(id, spec, reader)) {
                TYPES.reader(scriptType, id);
                return true;
            }
            return false;
        }

        /**
         * Declares the fields the editor shows for a task type, as the JSON array {@code _docs/API.md} describes
         * (2026-11-01); a type registered without one edits its own members as one JSON row.
         * <pre>{@code
         * Guide.describeTask('example:held_level', '[{"path":"level","kind":"int","label":"Example level"}]')
         * }</pre>
         * An empty array or string clears an earlier declaration.
         */
        public boolean describeTask(String id, String fieldsJson) {
            return GuideApi.describeTaskTypeById(id, GuideTypeFields.parseFields(fieldsJson, com.kuronami.guide.Constants.LOG::warn));
        }

        public boolean describeReward(String id, String fieldsJson) {
            return GuideApi.describeRewardTypeById(id, GuideTypeFields.parseFields(fieldsJson, com.kuronami.guide.Constants.LOG::warn));
        }

        /** Opens a quest or chapter for a player, e.g. from an NPC script. */
        public boolean open(ServerPlayer player, String target) {
            return GuideApi.open(player, target);
        }
    }

    /** A quest-level event; public fields are the shape KubeJS reads. {@code stage} is the stage the moment is
     *  about (the stage that advanced, or whose rewards were claimed). */
    public static final class QuestEvent implements KubeEvent {

        public final ServerPlayer player;
        public final String quest;
        public final int stage;

        QuestEvent(ServerPlayer player, String quest, int stage) {
            this.player = player;
            this.quest = quest;
            this.stage = stage;
        }
    }

    /** A task event. {@code task} is the index in the node. */
    public static final class TaskEvent implements KubeEvent {

        public final ServerPlayer player;
        public final String quest;
        public final int task;

        TaskEvent(ServerPlayer player, String quest, int task) {
            this.player = player;
            this.quest = quest;
            this.task = task;
        }
    }
}
