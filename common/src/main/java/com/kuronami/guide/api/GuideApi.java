package com.kuronami.guide.api;

import com.kuronami.guide.Constants;
import com.kuronami.guide.server.ConditionGauge;
import com.kuronami.guide.server.ProgressNotifier;
import com.kuronami.guide.server.ProgressService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * What another mod talks to: register a task, reward, condition or state-reader type, fire and listen to named
 * events, read one player's standing, and nothing else. Everything here names only public values
 * ({@link ResourceLocation} ids, plain numbers, the records and enums in this package); Guide's internal book
 * model never appears in a signature, so an addon can be written against this class alone.
 * <h2>Adding a type</h2>
 * <pre>{@code
 * ResourceLocation id = ResourceLocation.fromNamespaceAndPath("example", "level");
 * GuideApi.registerTaskType(id, context -> context.player().experienceLevel);
 * GuideApi.registerRewardType(id, context -> context.player().giveExperienceLevels(5));
 * GuideApi.registerConditionType(id, context -> context.player().experienceLevel >= 30);
 * GuideApi.registerStateReader(id, ReaderSpec.empty(),
 *         context -> machineLevel(context.player().serverLevel(), context.args()));
 * }</pre>
 * A pack then writes {@code "type": "example:level"} and the server consults the handler on its tick (tasks), at
 * claim time (rewards), or wherever a condition of that type is judged (conditions and readers). Java registration
 * replaces a type with the same id, so a reload can update one without a restart; a script's register call never
 * replaces one, so the next script reload cannot take a Java handler with it. Every register call has its
 * unregister pair, so a script reload ({@code unregister*ById}) leaves nothing behind.
 * <p>
 * Conditions and state readers share one registry under one id: a boolean condition is the 0/1 special shape of a
 * reader. Registering either under an id the other holds replaces it; the later registration wins. Bounds
 * ({@code "min"}/{@code "max"}) next to either kind are compared by Guide in one place.
 * <h2>Named events</h2>
 * <pre>{@code
 * GuideApi.registerEvent(ResourceLocation.fromNamespaceAndPath("example", "ritual"),
 *         new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.TEAM, false));
 * GuideApi.event(player, ResourceLocation.fromNamespaceAndPath("example", "ritual"), 1);
 * }</pre>
 * Firing an event accumulates its counter (in its owner scope: the owner its first registration this session
 * named, team when it never had one) and counts it on the {@code kuronami_guide:event} tasks that are open for
 * that player right now. An event with no registration still accumulates and counts live; the spec only tunes it.
 * <h2>Reading one player</h2>
 * <pre>{@code
 * GuideProgress progress = GuideApi.progress(player);
 * StageView view = progress.item(ResourceLocation.fromNamespaceAndPath("example", "basics/start"));
 * double points = progress.value(ResourceLocation.fromNamespaceAndPath("example", "insight"));
 * }</pre>
 * <h2>Progress moments</h2>
 * <pre>{@code
 * AutoCloseable handle = GuideApi.onProgress(event -> {
 *     if (event.kind() == ProgressEvent.Kind.STAGE_ADVANCED) { ... }
 * });
 * }</pre>
 * Listeners run on the server thread once per moment; {@code player} is the member whose action caused it.
 * <h2>Editor fields</h2>
 * <pre>{@code
 * GuideApi.describeTaskType(id, List.of(
 *         GuideField.integer("count", "example.field.count"),
 *         GuideField.choice("scope", "example.field.scope", "self", "team")));
 * }</pre>
 * A registered type is offered in the in-game editor's type list by its id. The server sends the ids it registered and
 * their declared fields to an editor with its bundle, and the editor uses those together with the client's own
 * registrations, so a type that exists only on the server (a Java add-on or a KubeJS server script) is offered too. A description gives it one row per
 * {@link GuideField}; without one the editor shows the task's or reward's own members as one compact JSON row, so a
 * type whose shape the editor does not know is still editable. A description is optional and is replaced as a whole.
 * <h2>Threads and versions</h2>
 * Registration is mod-init work and may be called from anywhere. {@link #event} and {@link #progress} read server
 * state and must be called on the server thread; off-thread they throw {@link IllegalStateException} rather than
 * racing a tick. Whether this build carries a feature is answered by {@link #supports(Feature)} and
 * {@link #apiVersion()} (a method, not a constant: a constant would be inlined into callers at compile time and a
 * new Guide would look old).
 * <p>
 * Nothing here is required at runtime: without an addon the registries stay empty, and the JSON types shipped in
 * DATA_MODEL.md work as before. This class is safe to call from common code on either loader.
 */
public final class GuideApi {

    /** Where one item stands for one player: the screen's six tile states, mirrored from the internal view 1:1
     *  (never collapsed into a negative number). */
    public enum State {
        DONE, CLAIM, PROGRESS, OPEN, LOCKED, EXCLUDED
    }

    /** A capability of this API build, answered by {@link #supports(Feature)}. */
    public enum Feature {
        /** Named events: {@link #registerEvent}, {@link #event} and {@code kuronami_guide:event} tasks. */
        EVENTS,
        /** Numeric state readers judged beside conditions: {@link #registerStateReader}. */
        STATE_READERS,
        /** The outward read: {@link #progress(ServerPlayer)} and {@link #onProgress}. */
        PROGRESS_READ,
        /** Page pieces: {@link #registerPartData} on the server and {@code GuideClientApi.registerPart} on the client. */
        PARTS,
        /** Whole custom pages: {@code GuideClientApi.registerPageRenderer} on the client. */
        CUSTOM_PAGES,
        /** Codex and world-immersion hooks (v2.4.0): advancement sync, entity styles/widget, unknown/stamps, strip nav. */
        CODEX_HOOKS,
        /** Universal 3D model stage ({@code {model_view}} / {@code GuideModelWidget}), entity customizers, drops block (v3.0.0). */
        MODEL_STAGE
    }

    private static final Map<String, GuideTaskType> TASKS = new ConcurrentHashMap<>();
    private static final Map<String, GuideRewardType> REWARDS = new ConcurrentHashMap<>();
    private static final Map<String, EventSpec> EVENTS = new ConcurrentHashMap<>();
    /** The owner each event id was first registered with this session: an event's counter bucket never moves
     *  within a session, so a re-registration that names another owner keeps this one (warned once), and
     *  {@link #unregisterEvent} forgets the spec but not this. */
    private static final Map<String, EventSpec.Owner> EVENT_OWNERS = new ConcurrentHashMap<>();
    private static final java.util.Set<String> EVENT_OWNER_WARNED = ConcurrentHashMap.newKeySet();
    private static final Map<String, PartDataProvider> PART_DATA = new ConcurrentHashMap<>();
    static final java.util.Set<String> PART_DATA_LOGGED = ConcurrentHashMap.newKeySet();
    private static final AtomicLong CONDITION_CHANGES = new AtomicLong();

    private GuideApi() {
    }

    /** The API version of this build. A method on purpose (see the class doc): callers must not bake it in. */
    public static int apiVersion() {
        return 5;
    }

    /** Whether this build carries {@code feature}. An addon that needs one it lacks should stand down, not crash. */
    public static boolean supports(Feature feature) {
        return feature != null;
    }

    /**
     * One-line {@code Item#use} helper for mod-provided guide book items: opens {@code bookId} on the client side
     * (respecting {@code features.book_item}) and returns {@code InteractionResultHolder.success(stack)} safely on
     * both physical client and dedicated server without any loader-specific boilerplate.
     */
    public static net.minecraft.world.InteractionResultHolder<net.minecraft.world.item.ItemStack> useGuideBook(
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.player.Player player,
            net.minecraft.world.InteractionHand hand,
            @org.jetbrains.annotations.Nullable String bookId) {
        net.minecraft.world.item.ItemStack stack = player.getItemInHand(hand);
        if (level != null && level.isClientSide) {
            String id = bookId == null || bookId.isBlank() ? null : bookId.strip();
            if (com.kuronami.guide.item.GuideBookItem.allowsItemOpen(id)) {
                com.kuronami.guide.platform.Services.PLATFORM.openBookScreen(id);
            }
        }
        return net.minecraft.world.InteractionResultHolder.success(stack);
    }

    // ------------------------------------------------------------------ tasks and rewards

    public static void registerTaskType(ResourceLocation id, GuideTaskType type) {
        if (id == null || type == null) {
            Constants.LOG.warn("Task type registration needs an id and a handler (id {}, handler {})", id, type);
            return;
        }
        TASKS.put(key(id), type);
        GuideTypeFields.registerTask(key(id));
    }

    public static void registerRewardType(ResourceLocation id, GuideRewardType type) {
        if (id == null || type == null) {
            Constants.LOG.warn("Reward type registration needs an id and a handler (id {}, handler {})", id, type);
            return;
        }
        REWARDS.put(key(id), type);
        GuideTypeFields.registerReward(key(id));
    }

    /**
     * String form, for a script bridge. The name carries {@code ById} so a null first argument cannot make the call
     * ambiguous with the {@link ResourceLocation} form. An id that is not a resource location is ignored and logged. A
     * script never replaces an existing type: that would overwrite a Java addon's handler, and the next script reload
     * would remove both. The existing handler is kept and false is returned.
     */
    public static boolean registerTaskTypeById(String id, GuideTaskType type) {
        String key = key(id);
        if (key == null) {
            Constants.LOG.warn("Not a task type id: '{}'", id);
            return false;
        }
        if (type == null) {
            Constants.LOG.warn("Task type '{}' has no handler", key);
            return false;
        }
        if (TASKS.putIfAbsent(key, type) != null) {
            Constants.LOG.warn("Task type '{}' is already registered; the existing handler is kept", key);
            return false;
        }
        GuideTypeFields.registerTask(key);
        return true;
    }

    public static boolean registerRewardTypeById(String id, GuideRewardType type) {
        String key = key(id);
        if (key == null) {
            Constants.LOG.warn("Not a reward type id: '{}'", id);
            return false;
        }
        if (type == null) {
            Constants.LOG.warn("Reward type '{}' has no handler", key);
            return false;
        }
        if (REWARDS.putIfAbsent(key, type) != null) {
            Constants.LOG.warn("Reward type '{}' is already registered; the existing handler is kept", key);
            return false;
        }
        GuideTypeFields.registerReward(key);
        return true;
    }

    /** Removes a type an addon registered, for a script reload. Returns whether one was there. */
    public static boolean unregisterTaskType(String id) {
        String key = key(id);
        boolean removed = key != null && TASKS.remove(key) != null;
        if (removed) {
            GuideTypeFields.unregisterTask(key);
        }
        return removed;
    }

    public static boolean unregisterRewardType(String id) {
        String key = key(id);
        boolean removed = key != null && REWARDS.remove(key) != null;
        if (removed) {
            GuideTypeFields.unregisterReward(key);
        }
        return removed;
    }

    // ------------------------------------------------------------------ conditions and readers (one table)

    public static void registerConditionType(ResourceLocation id, GuideConditionType type) {
        if (id == null || type == null) {
            Constants.LOG.warn("Condition type registration needs an id and a handler (id {}, handler {})", id, type);
            return;
        }
        ConditionGauge.registerCondition(key(id), type);
        CONDITION_CHANGES.incrementAndGet();
    }

    /** The script form of {@link #registerConditionType}: refuses to replace whatever holds the id, reader included. */
    public static boolean registerConditionTypeById(String id, GuideConditionType type) {
        String key = key(id);
        if (key == null) {
            Constants.LOG.warn("Not a condition type id: '{}'", id);
            return false;
        }
        if (type == null) {
            Constants.LOG.warn("Condition type '{}' has no handler", key);
            return false;
        }
        if (ConditionGauge.registered(key)) {
            Constants.LOG.warn("Condition type '{}' is already registered; the existing handler is kept", key);
            return false;
        }
        ConditionGauge.registerCondition(key, type);
        CONDITION_CHANGES.incrementAndGet();
        return true;
    }

    /** Registers a numeric reader. {@code spec} may be null (a reader with no arguments). Replaces a condition
     *  registered under the same id, and the other way round: the later registration wins. */
    public static void registerStateReader(ResourceLocation id, @Nullable ReaderSpec spec, StateReader reader) {
        if (id == null || reader == null) {
            Constants.LOG.warn("State reader registration needs an id and a reader (id {}, reader {})", id, reader);
            return;
        }
        ConditionGauge.registerReader(key(id), spec, reader);
        CONDITION_CHANGES.incrementAndGet();
    }

    /** The script form of {@link #registerStateReader}: refuses to replace whatever holds the id. */
    public static boolean registerStateReaderById(String id, @Nullable ReaderSpec spec, StateReader reader) {
        String key = key(id);
        if (key == null) {
            Constants.LOG.warn("Not a state reader id: '{}'", id);
            return false;
        }
        if (reader == null) {
            Constants.LOG.warn("State reader '{}' has no reader", key);
            return false;
        }
        if (ConditionGauge.registered(key)) {
            Constants.LOG.warn("State reader '{}' is already registered; the existing handler is kept", key);
            return false;
        }
        ConditionGauge.registerReader(key, spec, reader);
        CONDITION_CHANGES.incrementAndGet();
        return true;
    }

    /** Removes the boolean condition under an id, for a script reload. A reader under the same id is left alone:
     *  only what the matching register call put there is removed. Returns whether one was there. */
    public static boolean unregisterConditionType(String id) {
        String key = key(id);
        boolean removed = key != null && ConditionGauge.unregisterCondition(key);
        if (removed) {
            CONDITION_CHANGES.incrementAndGet();
        }
        return removed;
    }

    /** Removes the reader under an id, for a script reload. A boolean condition under the same id is left alone. */
    public static boolean unregisterStateReader(String id) {
        String key = key(id);
        boolean removed = key != null && ConditionGauge.unregisterReader(key);
        if (removed) {
            CONDITION_CHANGES.incrementAndGet();
        }
        return removed;
    }

    /** The registered boolean condition type, or null for a built-in kind, a reader, or one whose addon is absent. */
    public static @Nullable GuideConditionType conditionType(String id) {
        String key = key(id);
        return key == null ? null : ConditionGauge.condition(key);
    }

    /** The registered state reader, or null when the id holds a boolean condition or nothing. */
    public static @Nullable StateReader stateReader(ResourceLocation id) {
        return id == null ? null : ConditionGauge.reader(key(id));
    }

    public static boolean conditionTypeRegistered(String id) {
        String key = key(id);
        return key != null && ConditionGauge.condition(key) != null;
    }

    /** Whether a state reader is registered under this id (the string form a validator asks with). */
    public static boolean stateReaderRegistered(String id) {
        String key = key(id);
        return key != null && ConditionGauge.reader(key) != null;
    }

    /** The argument fields a reader declared, or an empty list when it declared none or is absent. */
    public static List<GuideField> stateReaderFields(ResourceLocation id) {
        if (id == null) {
            return List.of();
        }
        ReaderSpec spec = ConditionGauge.readerSpec(key(id));
        return spec == null ? List.of() : spec.fields();
    }

    // ------------------------------------------------------------------ named events

    /** Declares how one named event counts and who its counter belongs to. A null spec means the defaults
     *  (live, team-owned, not client-fireable). Replaces an earlier registration under the same id — except the
     *  owner, which is fixed at the first registration this session: a later spec naming another owner keeps the
     *  first and is warned about once, so an event's counter never changes bucket mid-session. */
    public static void registerEvent(ResourceLocation id, @Nullable EventSpec spec) {
        if (id == null) {
            Constants.LOG.warn("Event registration needs an id");
            return;
        }
        String key = key(id);
        EVENTS.put(key, withRememberedOwner(key, spec == null ? EventSpec.defaults() : spec));
        CONDITION_CHANGES.incrementAndGet();
    }

    /** The script form of {@link #registerEvent}: refuses to replace an existing registration. The owner rule is
     *  the same: a first registration after an unregister still keeps the owner remembered this session. */
    public static boolean registerEventById(String id, @Nullable EventSpec spec) {
        String key = key(id);
        if (key == null) {
            Constants.LOG.warn("Not an event id: '{}'", id);
            return false;
        }
        EventSpec wanted = withRememberedOwner(key, spec == null ? EventSpec.defaults() : spec);
        if (EVENTS.putIfAbsent(key, wanted) != null) {
            Constants.LOG.warn("Event '{}' is already registered; the existing spec is kept", key);
            return false;
        }
        CONDITION_CHANGES.incrementAndGet();
        return true;
    }

    /** Remembers (or recalls) an event id's session owner. The first registration fixes it; a later spec naming
     *  a different owner gets the first one back, warned once per id. */
    private static EventSpec withRememberedOwner(String key, EventSpec spec) {
        EventSpec.Owner remembered = EVENT_OWNERS.get(key);
        if (remembered == null) {
            EVENT_OWNERS.put(key, spec.owner());
            return spec;
        }
        if (remembered != spec.owner()) {
            if (EVENT_OWNER_WARNED.add(key)) {
                Constants.LOG.warn("Event '{}' was first registered as {}-owned this session; the owner stays {}"
                        + " (the new spec's mode and clientAllowed still apply)", key, remembered, remembered);
            }
            return new EventSpec(spec.mode(), remembered, spec.clientAllowed());
        }
        return spec;
    }

    /** Removes an event's spec, for a script reload. The counter itself is kept, in the bucket it has always
     *  used this session: the owner this id was first registered with is remembered until the session ends, so
     *  firing the id afterwards still accumulates where it did, it just loses its tuned mode and client
     *  allowance. Returns whether a spec was there. */
    public static boolean unregisterEvent(String id) {
        String key = key(id);
        boolean removed = key != null && EVENTS.remove(key) != null;
        if (removed) {
            CONDITION_CHANGES.incrementAndGet();
        }
        return removed;
    }

    /** The spec registered for an event, or null when none was: an unregistered event still fires and accumulates,
     *  with the defaults (live counting), in the owner it was first registered with this session (team-owned when
     *  it never was). */
    public static @Nullable EventSpec eventSpec(ResourceLocation id) {
        return id == null ? null : EVENTS.get(key(id));
    }

    /** Who an event's accumulated counter belongs to this session: the owner its first registration named, kept
     *  across re-registrations and unregistrations; {@link EventSpec.Owner#TEAM} when the id was never registered. */
    public static EventSpec.Owner eventOwner(@Nullable ResourceLocation id) {
        if (id == null) {
            return EventSpec.Owner.TEAM;
        }
        return EVENT_OWNERS.getOrDefault(key(id), EventSpec.Owner.TEAM);
    }

    /**
     * Fires a named event for a player: the event's accumulated counter grows by {@code amount} in its spec's
     * owner scope, and every {@code kuronami_guide:event} task open for this player that names the event counts
     * the firing (total tasks read the counter, live tasks take the delta). One firing cannot finish two
     * sequential tasks, because which tasks may move is read before anything is written.
     *
     * @return whether the event was recorded. A fake player, a player whose book is locked, or a non-positive
     * {@code amount} records nothing and returns false; an event with no registration still records (in the owner
     * it was first registered with this session, live counting).
     * @throws IllegalStateException when called off the server thread
     */
    public static boolean event(ServerPlayer player, ResourceLocation event, long amount) {
        requireServerThread(player, "event");
        return ProgressService.guideEvent(player, event, amount);
    }

    // ------------------------------------------------------------------ page-part data

    /**
     * Registers the server half of one page piece (see {@link PartDataProvider}): when a client opens a page
     * holding the piece, this provider is evaluated for that player and its snapshot travels back to the piece.
     * Registering an id again replaces the provider. The size cap and the per-tick request cap are Guide's, applied
     * on the wire.
     */
    public static void registerPartData(ResourceLocation id, PartDataProvider provider) {
        if (id == null || provider == null) {
            Constants.LOG.warn("Part data registration needs an id and a provider (id {}, provider {})", id, provider);
            return;
        }
        PART_DATA.put(key(id), provider);
    }

    /** Removes a part-data provider, for a script reload. Returns whether one was there. */
    public static boolean unregisterPartData(String id) {
        String key = key(id);
        if (key == null) {
            return false;
        }
        PART_DATA_LOGGED.remove(key);
        return PART_DATA.remove(key) != null;
    }

    /** The registered part-data provider, or null when the piece has none on this side. */
    public static @Nullable PartDataProvider partDataProvider(String id) {
        String key = key(id);
        return key == null ? null : PART_DATA.get(key);
    }

    /**
     * Evaluates one piece's provider for one page opening and returns its snapshot: an empty tag when the piece
     * has no provider, the provider returned null, or the provider threw (logged once per piece; the provider is
     * asked again next time, never stopped). Called by Guide's part-data wire on the server thread; the size cap
     * is applied there, on the way out.
     */
    public static CompoundTag evaluatePartData(ResourceLocation id, PartDataContext context) {
        PartDataProvider provider = id == null ? null : PART_DATA.get(key(id));
        if (provider == null) {
            return new CompoundTag();
        }
        try {
            CompoundTag data = provider.data(context);
            return data == null ? new CompoundTag() : data;
        } catch (RuntimeException | LinkageError ex) {
            if (PART_DATA_LOGGED.add(key(id))) {
                Constants.LOG.warn("Part data provider for '{}' failed; it answers empty and is asked again next time: {}",
                        id, ex.toString());
            }
            return new CompoundTag();
        }
    }

    // ------------------------------------------------------------------ outward read and progress moments

    /**
     * One player's standing in the loaded book, as another mod reads it. The handle is live, not a snapshot.
     *
     * @throws IllegalStateException when called off the server thread
     */
    public static GuideProgress progress(ServerPlayer player) {
        requireServerThread(player, "progress");
        return new GuideProgress(player);
    }

    /**
     * Listens to progression moments (a stage advanced, a stage was claimed, a named event was counted). Listeners
     * run on the server thread once per moment; a throwing listener is logged and skipped. Close the returned
     * handle to stop listening, or use {@link #removeProgressListener}.
     */
    public static AutoCloseable onProgress(Consumer<ProgressEvent> listener) {
        return ProgressNotifier.onProgress(listener);
    }

    /** Removes a progress listener registered with {@link #onProgress}. Returns whether one was registered. */
    public static boolean removeProgressListener(Consumer<ProgressEvent> listener) {
        return ProgressNotifier.removeProgress(listener);
    }

    /**
     * Declares the fields the in-game editor shows for a task type (2026-11-01). Call it beside
     * {@link #registerTaskType}; a type registered without a description is still offered, with the task's own
     * members as one compact JSON row. An empty list removes an earlier description. Returns false when the id is not
     * a resource location.
     * <pre>{@code
     * GuideApi.describeTaskType(id, List.of(GuideField.integer("count", "example.field.count")));
     * }</pre>
     */
    public static boolean describeTaskType(ResourceLocation id, List<GuideField> fields) {
        if (id == null) {
            return false;
        }
        GuideTypeFields.describeTask(id.toString(), fields);
        return true;
    }

    public static boolean describeRewardType(ResourceLocation id, List<GuideField> fields) {
        if (id == null) {
            return false;
        }
        GuideTypeFields.describeReward(id.toString(), fields);
        return true;
    }

    /** The string form of {@link #describeTaskType}, for a script bridge. */
    public static boolean describeTaskTypeById(String id, List<GuideField> fields) {
        String key = key(id);
        if (key == null) {
            Constants.LOG.warn("Not a task type id: '{}'", id);
            return false;
        }
        GuideTypeFields.describeTask(key, fields);
        return true;
    }

    public static boolean describeRewardTypeById(String id, List<GuideField> fields) {
        String key = key(id);
        if (key == null) {
            Constants.LOG.warn("Not a reward type id: '{}'", id);
            return false;
        }
        GuideTypeFields.describeReward(key, fields);
        return true;
    }

    /** The task type ids registered in this JVM, sorted; a server sends them to its editors beside their own. */
    public static List<String> taskTypeIds() {
        return GuideTypeFields.localTaskTypes();
    }

    public static List<String> rewardTypeIds() {
        return GuideTypeFields.localRewardTypes();
    }

    /** The editor fields declared in this JVM for a task type, or an empty list when it declared none. */
    public static List<GuideField> taskTypeFields(String id) {
        String key = key(id);
        return key == null ? List.of() : GuideTypeFields.localTaskFields(key);
    }

    public static List<GuideField> rewardTypeFields(String id) {
        String key = key(id);
        return key == null ? List.of() : GuideTypeFields.localRewardFields(key);
    }

    /**
     * A number that changes whenever a task, reward, condition, reader or event type is registered or removed, or a
     * type's editor fields change. The server compares it with the value its cached client bundle was built at, and
     * resends the bundle when they differ (a script reload registers types after the book loaded).
     */
    public static long registryVersion() {
        return GuideTypeFields.version() + CONDITION_CHANGES.get();
    }

    public static boolean taskTypeRegistered(String id) {
        String key = key(id);
        return key != null && TASKS.containsKey(key);
    }

    public static boolean rewardTypeRegistered(String id) {
        String key = key(id);
        return key != null && REWARDS.containsKey(key);
    }

    /** The registered task type, or null for a built-in type or one whose addon is absent. */
    public static GuideTaskType taskType(String id) {
        String key = key(id);
        return key == null ? null : TASKS.get(key);
    }

    public static GuideRewardType rewardType(String id) {
        String key = key(id);
        return key == null ? null : REWARDS.get(key);
    }

    /**
     * Opens the book for one player on a quest or chapter (2026-10-22, G3). The target is a quest key
     * ({@code <namespace>:<chapter>/<node>}) or a chapter id ({@code <namespace>:<path>}); the player's client applies
     * its own hidden and locked rules, so a locked chapter opens at the chapter list with its hint and a hidden quest
     * stays hidden. Returns false when the id is not in the loaded book.
     * <pre>{@code
     * GuideApi.open(player, "example:basics/start");
     * GuideApi.open(player, "example:basics");
     * }</pre>
     */
    public static boolean open(ServerPlayer player, String target) {
        return player != null && com.kuronami.guide.server.GiverService.open(player, target);
    }

    /** The server-thread promise of {@link #event} and {@link #progress}: reading server state off-thread would
     *  race the tick that writes it, so it fails loudly instead. */
    private static void requireServerThread(ServerPlayer player, String what) {
        if (player == null || player.server == null) {
            throw new IllegalStateException("GuideApi." + what + " needs a player on a running server");
        }
        if (!player.server.isSameThread()) {
            throw new IllegalStateException("GuideApi." + what + " must be called on the server thread");
        }
    }

    private static String key(ResourceLocation id) {
        return id == null ? "" : id.toString();
    }

    /**
     * The registry key for a script's id, or null when it is not a resource location. Mirrors
     * {@link ResourceLocation#tryParse(String)} so the common tests stay free of game classes.
     */
    private static String key(String id) {
        if (id == null) {
            return null;
        }
        int colon = id.indexOf(':');
        if (colon >= 0) {
            String path = id.substring(colon + 1);
            if (!validPath(path)) {
                return null;
            }
            if (colon == 0) {
                return "minecraft:" + path;
            }
            String namespace = id.substring(0, colon);
            return validNamespace(namespace) ? namespace + ":" + path : null;
        }
        return validPath(id) ? "minecraft:" + id : null;
    }

    private static boolean validNamespace(String namespace) {
        for (int i = 0; i < namespace.length(); i++) {
            char c = namespace.charAt(i);
            if (c != '_' && c != '-' && c != '.' && (c < 'a' || c > 'z') && (c < '0' || c > '9')) {
                return false;
            }
        }
        return true;
    }

    private static boolean validPath(String path) {
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c != '_' && c != '-' && c != '/' && c != '.' && (c < 'a' || c > 'z') && (c < '0' || c > '9')) {
                return false;
            }
        }
        return true;
    }
}
