package com.kuronami.guide;

import com.kuronami.guide.block.LootCrateOpenerBlock;
import com.kuronami.guide.block.LootCrateOpenerBlockEntity;
import com.kuronami.guide.block.ModBlockEntities;
import com.kuronami.guide.block.ModBlocks;
import com.kuronami.guide.block.QuestBarrierBlock;
import com.kuronami.guide.block.QuestBarrierBlockEntity;
import com.kuronami.guide.block.QuestDetectorBlock;
import com.kuronami.guide.block.QuestDetectorBlockEntity;
import com.kuronami.guide.block.QuestTaskBlock;
import com.kuronami.guide.block.QuestTaskBlockEntity;
import com.kuronami.guide.block.TaskScreenAuxBlockEntity;
import com.kuronami.guide.block.TaskScreenBlock;
import com.kuronami.guide.block.TaskScreenBlockEntity;
import com.kuronami.guide.datapack.ItemStageTrigger;
import com.kuronami.guide.datapack.ProgressLootCondition;
import com.kuronami.guide.item.GuideBookItem;
import com.kuronami.guide.item.LootCrateItem;
import com.kuronami.guide.item.ModItems;
import com.kuronami.guide.item.QuestBlockItem;
import com.kuronami.guide.item.TaskScreenConfiguratorItem;
import com.kuronami.guide.network.ActionPayload;
import com.kuronami.guide.network.CrateLootPayload;
import com.kuronami.guide.network.CuePayload;
import com.kuronami.guide.network.EditorChangePayload;
import com.kuronami.guide.network.EditorOpPayload;
import com.kuronami.guide.network.EditorReplyPayload;
import com.kuronami.guide.network.EditorStatePayload;
import com.kuronami.guide.network.GuidePayload;
import com.kuronami.guide.network.OpenPayload;
import com.kuronami.guide.network.PartDataPayload;
import com.kuronami.guide.network.PartDataRequestPayload;
import com.kuronami.guide.network.PartEventPayload;
import com.kuronami.guide.network.ProgressPayload;
import com.kuronami.guide.network.ScreenBindOpenPayload;
import com.kuronami.guide.network.ScreenBindPayload;
import com.kuronami.guide.network.SyncPayload;
import com.kuronami.guide.network.TeamPayload;
import com.kuronami.guide.server.LootCrates;
import com.kuronami.guide.server.Restrictions;
import com.kuronami.guide.server.TaskScreenService;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.storage.loot.predicates.LootItemConditionType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Optional;
import java.util.function.Function;

@net.minecraftforge.fml.common.Mod(Constants.MOD_ID)
public class GuideForge {

    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, Constants.MOD_ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Constants.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, Constants.MOD_ID);
    private static final DeferredRegister<LootItemConditionType> LOOT_CONDITIONS =
            DeferredRegister.create(net.minecraft.core.registries.Registries.LOOT_CONDITION_TYPE, Constants.MOD_ID);

    // the data-pack口: the progress loot condition, defined in common (the item_stage trigger registers
    // through CriteriaTriggers in the constructor, which is how 1.20.1 looks triggers up)
    public static final RegistryObject<LootItemConditionType> PROGRESS_CONDITION_TYPE =
            LOOT_CONDITIONS.register("progress", () -> ProgressLootCondition.TYPE);

    public static final RegistryObject<QuestTaskBlock> QUEST_TASK_BLOCK = BLOCKS.register("quest_task_block",
            () -> new QuestTaskBlock(BlockBehaviour.Properties.of().strength(1.5F)));
    public static final RegistryObject<QuestBarrierBlock> QUEST_BARRIER_BLOCK = BLOCKS.register("quest_barrier",
            () -> new QuestBarrierBlock(BlockBehaviour.Properties.of().strength(-1.0F, 3600000.0F).noOcclusion()));
    public static final RegistryObject<QuestDetectorBlock> QUEST_DETECTOR_BLOCK = BLOCKS.register("quest_detector",
            () -> new QuestDetectorBlock(BlockBehaviour.Properties.of().strength(0.3F)));
    public static final RegistryObject<TaskScreenBlock> TASK_SCREEN_1 = BLOCKS.register("task_screen_1",
            () -> new TaskScreenBlock(screenProps(), 1));
    public static final RegistryObject<TaskScreenBlock> TASK_SCREEN_3 = BLOCKS.register("task_screen_3",
            () -> new TaskScreenBlock(screenProps(), 3));
    public static final RegistryObject<TaskScreenBlock> TASK_SCREEN_5 = BLOCKS.register("task_screen_5",
            () -> new TaskScreenBlock(screenProps(), 5));
    public static final RegistryObject<TaskScreenBlock> TASK_SCREEN_7 = BLOCKS.register("task_screen_7",
            () -> new TaskScreenBlock(screenProps(), 7));
    public static final RegistryObject<TaskScreenBlock.Aux> TASK_SCREEN_AUX = BLOCKS.register("task_screen_aux",
            () -> new TaskScreenBlock.Aux(screenProps()));

    private static BlockBehaviour.Properties screenProps() {
        return BlockBehaviour.Properties.of().noOcclusion().strength(0.3F);
    }

    public static final RegistryObject<LootCrateOpenerBlock> LOOT_CRATE_OPENER = BLOCKS.register("loot_crate_opener",
            () -> new LootCrateOpenerBlock(BlockBehaviour.Properties.of().strength(1.8F)));

    public static final RegistryObject<BlockEntityType<QuestTaskBlockEntity>> QUEST_TASK_BE =
            BLOCK_ENTITIES.register("quest_task_block", () -> {
                BlockEntityType<QuestTaskBlockEntity> type = BlockEntityType.Builder
                        .of(QuestTaskBlockEntity::new, QUEST_TASK_BLOCK.get()).build(null);
                ModBlockEntities.setTask(type);
                return type;
            });
    public static final RegistryObject<BlockEntityType<QuestBarrierBlockEntity>> QUEST_BARRIER_BE =
            BLOCK_ENTITIES.register("quest_barrier", () -> {
                BlockEntityType<QuestBarrierBlockEntity> type = BlockEntityType.Builder
                        .of(QuestBarrierBlockEntity::new, QUEST_BARRIER_BLOCK.get()).build(null);
                ModBlockEntities.setBarrier(type);
                return type;
            });
    public static final RegistryObject<BlockEntityType<QuestDetectorBlockEntity>> QUEST_DETECTOR_BE =
            BLOCK_ENTITIES.register("quest_detector", () -> {
                BlockEntityType<QuestDetectorBlockEntity> type = BlockEntityType.Builder
                        .of(QuestDetectorBlockEntity::new, QUEST_DETECTOR_BLOCK.get()).build(null);
                ModBlockEntities.setDetector(type);
                return type;
            });
    public static final RegistryObject<BlockEntityType<TaskScreenBlockEntity>> TASK_SCREEN_BE =
            BLOCK_ENTITIES.register("task_screen", () -> {
                BlockEntityType<TaskScreenBlockEntity> type = BlockEntityType.Builder
                        .of(TaskScreenBlockEntity::new, TASK_SCREEN_1.get(), TASK_SCREEN_3.get(),
                                TASK_SCREEN_5.get(), TASK_SCREEN_7.get()).build(null);
                ModBlockEntities.setTaskScreen(type);
                return type;
            });
    public static final RegistryObject<BlockEntityType<TaskScreenAuxBlockEntity>> TASK_SCREEN_AUX_BE =
            BLOCK_ENTITIES.register("task_screen_aux", () -> {
                BlockEntityType<TaskScreenAuxBlockEntity> type = BlockEntityType.Builder
                        .of(TaskScreenAuxBlockEntity::new, TASK_SCREEN_AUX.get()).build(null);
                ModBlockEntities.setTaskScreenAux(type);
                return type;
            });
    public static final RegistryObject<BlockEntityType<LootCrateOpenerBlockEntity>> LOOT_CRATE_OPENER_BE =
            BLOCK_ENTITIES.register("loot_crate_opener", () -> {
                BlockEntityType<LootCrateOpenerBlockEntity> type = BlockEntityType.Builder
                        .of(LootCrateOpenerBlockEntity::new, LOOT_CRATE_OPENER.get()).build(null);
                ModBlockEntities.setLootCrateOpener(type);
                return type;
            });

    public static final RegistryObject<BlockItem> QUEST_TASK_ITEM = ITEMS.register("quest_task_block", () -> {
        BlockItem item = new QuestBlockItem(QUEST_TASK_BLOCK.get(), new Item.Properties(),
                "block.kuronami_guide.quest_task_block.desc");
        ModBlocks.setTask(QUEST_TASK_BLOCK.get(), item);
        return item;
    });
    public static final RegistryObject<BlockItem> QUEST_BARRIER_ITEM = ITEMS.register("quest_barrier", () -> {
        BlockItem item = new QuestBlockItem(QUEST_BARRIER_BLOCK.get(), new Item.Properties(),
                "block.kuronami_guide.quest_barrier.desc");
        ModBlocks.setBarrier(QUEST_BARRIER_BLOCK.get(), item);
        return item;
    });
    public static final RegistryObject<BlockItem> QUEST_DETECTOR_ITEM = ITEMS.register("quest_detector", () -> {
        BlockItem item = new QuestBlockItem(QUEST_DETECTOR_BLOCK.get(), new Item.Properties(),
                "block.kuronami_guide.quest_detector.desc");
        ModBlocks.setDetector(QUEST_DETECTOR_BLOCK.get(), item);
        return item;
    });
    public static final RegistryObject<BlockItem> TASK_SCREEN_1_ITEM = screenItem(1, TASK_SCREEN_1);
    public static final RegistryObject<BlockItem> TASK_SCREEN_3_ITEM = screenItem(3, TASK_SCREEN_3);
    public static final RegistryObject<BlockItem> TASK_SCREEN_5_ITEM = screenItem(5, TASK_SCREEN_5);
    public static final RegistryObject<BlockItem> TASK_SCREEN_7_ITEM = screenItem(7, TASK_SCREEN_7);

    private static RegistryObject<BlockItem> screenItem(int size, RegistryObject<TaskScreenBlock> block) {
        return ITEMS.register("task_screen_" + size, () -> {
            BlockItem item = new QuestBlockItem(block.get(), new Item.Properties(),
                    "block.kuronami_guide.task_screen.desc");
            ModBlocks.setTaskScreen(size, block.get(), item);
            return item;
        });
    }

    public static final RegistryObject<TaskScreenConfiguratorItem> TASK_SCREEN_CONFIGURATOR =
            ITEMS.register("task_screen_configurator", () -> {
                TaskScreenConfiguratorItem item = new TaskScreenConfiguratorItem(new Item.Properties().stacksTo(1));
                ModItems.setTaskScreenConfigurator(item);
                return item;
            });
    public static final RegistryObject<BlockItem> LOOT_CRATE_OPENER_ITEM = ITEMS.register("loot_crate_opener", () -> {
        BlockItem item = new BlockItem(LOOT_CRATE_OPENER.get(), new Item.Properties());
        ModBlocks.setLootCrateOpener(LOOT_CRATE_OPENER.get(), item);
        return item;
    });

    /** The loot crate item. Its table id rides the item's NBT tag in this version (no data components yet). */
    public static final RegistryObject<LootCrateItem> LOOT_CRATE = ITEMS.register("loot_crate", () -> {
        LootCrateItem item = new LootCrateItem(new Item.Properties());
        ModItems.setLootCrate(item);
        return item;
    });

    /** The guide book. The supplier also fills the common holder, so common code needs no loader reference. */
    public static final RegistryObject<GuideBookItem> GUIDE_BOOK = ITEMS.register("guide_book", () -> {
        GuideBookItem item = new GuideBookItem(new Item.Properties().stacksTo(1));
        ModItems.setGuideBook(item);
        return item;
    });

    // One channel for every payload, same shape as the canonical "9" registrar: the version bumps when a
    // payload changes shape, so an older client fails the handshake instead of silently missing a feature.
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new net.minecraft.resources.ResourceLocation(Constants.MOD_ID, "channel"),
            () -> "9",
            v -> "9".equals(v),
            v -> "9".equals(v));

    private static int nextId = 0;

    private static <T extends GuidePayload> void registerS2C(Class<T> type, Function<FriendlyByteBuf, T> decode) {
        CHANNEL.registerMessage(nextId++, type,
                (msg, buf) -> msg.encode(buf),
                decode::apply,
                (msg, ctx) -> {
                    // the client receivers live in GuideForgeClient, which only loads on the client dist
                    ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> GuideForgeClient.dispatch(msg)));
                    ctx.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    private static <T extends GuidePayload> void registerC2S(Class<T> type, Function<FriendlyByteBuf, T> decode) {
        CHANNEL.registerMessage(nextId++, type,
                (msg, buf) -> msg.encode(buf),
                decode::apply,
                (msg, ctx) -> {
                    ServerPlayer sender = ctx.get().getSender();
                    ctx.get().enqueueWork(() -> {
                        if (sender != null) {
                            dispatch(sender, msg);
                        }
                    });
                    ctx.get().setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    private static void dispatch(ServerPlayer player, GuidePayload payload) {
        if (payload instanceof ActionPayload p) {
            CommonClass.onAction(player, p);
        } else if (payload instanceof EditorOpPayload p) {
            CommonClass.onEditorOp(player, p);
        } else if (payload instanceof ScreenBindPayload p) {
            TaskScreenService.bind(player, p.pos(), p.node(), p.index());
        } else if (payload instanceof PartDataRequestPayload p) {
            CommonClass.onPartDataRequest(player, p);
        } else if (payload instanceof PartEventPayload p) {
            CommonClass.onPartEvent(player, p);
        }
    }

    public GuideForge() {
        CommonClass.init();
        CriteriaTriggers.register(ItemStageTrigger.INSTANCE);
        var modBus = FMLJavaModLoadingContext.get().getModEventBus();
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ITEMS.register(modBus);
        LOOT_CONDITIONS.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                e.accept(GUIDE_BOOK);
                e.accept(QUEST_TASK_ITEM);
                e.accept(QUEST_BARRIER_ITEM);
                e.accept(QUEST_DETECTOR_ITEM);
                e.accept(TASK_SCREEN_1_ITEM);
                e.accept(TASK_SCREEN_3_ITEM);
                e.accept(TASK_SCREEN_5_ITEM);
                e.accept(TASK_SCREEN_7_ITEM);
                e.accept(TASK_SCREEN_CONFIGURATOR);
                e.accept(LOOT_CRATE_OPENER_ITEM);
                e.accept(LOOT_CRATE);
                for (net.minecraft.world.item.ItemStack crate : LootCrates.creativeStacks()) {
                    e.accept(crate);
                }
            }
        });
        registerS2C(SyncPayload.class, SyncPayload::decode);
        registerS2C(CrateLootPayload.class, CrateLootPayload::decode);
        registerS2C(ProgressPayload.class, ProgressPayload::decode);
        registerS2C(OpenPayload.class, OpenPayload::decode);
        registerS2C(TeamPayload.class, TeamPayload::decode);
        registerS2C(CuePayload.class, CuePayload::decode);
        registerS2C(EditorReplyPayload.class, EditorReplyPayload::decode);
        registerS2C(EditorStatePayload.class, EditorStatePayload::decode);
        registerS2C(EditorChangePayload.class, EditorChangePayload::decode);
        registerC2S(ActionPayload.class, ActionPayload::decode);
        registerC2S(EditorOpPayload.class, EditorOpPayload::decode);
        registerS2C(ScreenBindOpenPayload.class, ScreenBindOpenPayload::decode);
        registerC2S(ScreenBindPayload.class, ScreenBindPayload::decode);
        registerS2C(PartDataPayload.class, PartDataPayload::decode);
        registerC2S(PartDataRequestPayload.class, PartDataRequestPayload::decode);
        registerC2S(PartEventPayload.class, PartEventPayload::decode);
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist == net.minecraftforge.api.distmarker.Dist.CLIENT) {
            GuideForgeClient.register(modBus);
        }
        MinecraftForge.EVENT_BUS.addGenericListener(
                net.minecraft.world.level.block.entity.BlockEntity.class, GuideForge::attachCapabilities);
        MinecraftForge.EVENT_BUS.addListener(GuideForge::addReloadListener);
        MinecraftForge.EVENT_BUS.addListener((OnDatapackSyncEvent e) -> {
            if (e.getPlayer() != null) {
                CommonClass.onSyncToPlayer(e.getPlayer());
            } else {
                e.getPlayers().forEach(CommonClass::onSyncToPlayer);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> CommonClass.registerCommands(e.getDispatcher()));
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent e) -> CommonClass.onServerStarted(e.getServer()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> CommonClass.onServerStopped());
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) {
                CommonClass.onServerTick(e.getServer());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((TickEvent.PlayerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && e.player instanceof ServerPlayer sp) {
                CommonClass.onPlayerTick(sp);
            }
        });
        // the book drop runs last, after every mod that may cancel the death: a cancelled death drops nothing
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, (LivingDeathEvent e) -> {
            if (e.getEntity().level().isClientSide() || e.isCanceled()) {
                return;
            }
            if (e.getEntity() instanceof ServerPlayer dead) {
                CommonClass.onDeath(dead);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((LivingDeathEvent e) -> {
            if (e.getEntity().level().isClientSide() || e.isCanceled()) {
                return;
            }
            if (e.getSource().getEntity() instanceof ServerPlayer sp && e.getEntity() != sp) {
                // a player's own death is not a kill: do not count suicide as a kill task (2026-10-22 review)
                CommonClass.onKill(sp, e.getEntity());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((LivingDropsEvent e) -> {
            if (!e.getEntity().level().isClientSide()
                    && e.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level) {
                LootCrates.onLivingDrops(level, e.getEntity(), e.getDrops());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((BlockEvent.BreakEvent e) -> {
            if (e.getPlayer() instanceof ServerPlayer sp && Restrictions.blockedBreak(sp, e.getState())) {
                e.setCanceled(true);
            }
        });
        // lowest priority and not canceled: only breaks that really happen give experience
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, (BlockEvent.BreakEvent e) -> {
            if (!e.isCanceled() && e.getPlayer() instanceof ServerPlayer sp) {
                CommonClass.onBlockBroken(sp, e.getState());
            }
        });
        // damage experience counts the damage after armour, the same numbers the Fabric mixins measure directly
        MinecraftForge.EVENT_BUS.addListener((LivingDamageEvent e) -> {
            if (e.getEntity().level().isClientSide() || e.getAmount() <= 0) {
                return;
            }
            if (e.getEntity() instanceof ServerPlayer sp) {
                CommonClass.onTakeDamage(sp, e.getSource(), e.getAmount());
            }
            if (e.getSource().getEntity() instanceof ServerPlayer sp && e.getEntity() != sp) {
                CommonClass.onDealDamage(sp, e.getEntity(), e.getSource(), e.getAmount());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer sp) {
                CommonClass.onRespawn(sp, !e.isEndConquered());
            }
        });
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer sp) {
                CommonClass.onLogout(sp);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> CommonClass.onServerStopping());
    }

    // Forge 1.20.1 attaches block-entity capabilities through AttachCapabilitiesEvent instead of a
    // typed registration; both task screens answer item, fluid and energy from one provider.
    private static void attachCapabilities(net.minecraftforge.event.AttachCapabilitiesEvent<net.minecraft.world.level.block.entity.BlockEntity> event) {
        if (!(event.getObject() instanceof com.kuronami.guide.block.TaskScreenAccess screen)) {
            return;
        }
        event.addCapability(new net.minecraft.resources.ResourceLocation(Constants.MOD_ID, "task_screen"),
                new net.minecraftforge.common.capabilities.ICapabilityProvider() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public <T> net.minecraftforge.common.util.LazyOptional<T> getCapability(
                            net.minecraftforge.common.capabilities.Capability<T> cap,
                            net.minecraft.core.Direction side) {
                        if (cap == ForgeCapabilities.ITEM_HANDLER) {
                            return (net.minecraftforge.common.util.LazyOptional<T>) net.minecraftforge.common.util.LazyOptional
                                    .of(() -> ForgeTaskScreenCapabilities.item(screen));
                        }
                        if (cap == ForgeCapabilities.FLUID_HANDLER) {
                            return (net.minecraftforge.common.util.LazyOptional<T>) net.minecraftforge.common.util.LazyOptional
                                    .of(() -> ForgeTaskScreenCapabilities.fluid(screen));
                        }
                        if (cap == ForgeCapabilities.ENERGY) {
                            return (net.minecraftforge.common.util.LazyOptional<T>) net.minecraftforge.common.util.LazyOptional
                                    .of(() -> ForgeTaskScreenCapabilities.energy(screen));
                        }
                        return net.minecraftforge.common.util.LazyOptional.empty();
                    }
                });
    }

    private static void addReloadListener(AddReloadListenerEvent event) {
        event.addListener(new SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(ResourceManager rm, ProfilerFiller profiler) {
                return null;
            }

            @Override
            protected void apply(Void nothing, ResourceManager rm, ProfilerFiller profiler) {
                CommonClass.onDataReload(rm);
            }
        });
    }
}
