package com.kuronami.guidegametest.addon;

import com.kuronami.guide.api.GuideApi;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** A small op-only command for feeding the trial state by hand while a person looks at the trial book. */
public final class AddonCommand {

    private AddonCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("kgaddon")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("reset").executes(context -> {
                    TrialState.reset();
                    say(context.getSource(), "trial state reset");
                    return 1;
                }))
                .then(Commands.literal("machine")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("running", BoolArgumentType.bool())
                                        .executes(context -> {
                                            String name = StringArgumentType.getString(context, "name");
                                            boolean running = BoolArgumentType.getBool(context, "running");
                                            TrialState.setMachine(name, running);
                                            say(context.getSource(), name + " running=" + running);
                                            return 1;
                                        }))))
                .then(Commands.literal("tank")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("amount", IntegerArgumentType.integer(0))
                                        .executes(context -> {
                                            String name = StringArgumentType.getString(context, "name");
                                            int amount = IntegerArgumentType.getInteger(context, "amount");
                                            TrialState.setTank(name, amount);
                                            say(context.getSource(), name + " tank=" + amount);
                                            return 1;
                                        }))))
                .then(Commands.literal("container")
                        .then(Commands.argument("slot", StringArgumentType.word())
                                .then(Commands.argument("amount", IntegerArgumentType.integer(0))
                                        .executes(context -> {
                                            String slot = StringArgumentType.getString(context, "slot");
                                            int amount = IntegerArgumentType.getInteger(context, "amount");
                                            var player = context.getSource().getPlayerOrException();
                                            TrialState.setContainer(player.getUUID(), slot, amount);
                                            say(context.getSource(), slot + " container=" + amount);
                                            return 1;
                                        }))))
                .then(Commands.literal("face")
                        .then(Commands.argument("face", StringArgumentType.word())
                                .then(Commands.argument("extracting", BoolArgumentType.bool())
                                        .executes(context -> {
                                            String face = StringArgumentType.getString(context, "face");
                                            boolean extracting = BoolArgumentType.getBool(context, "extracting");
                                            TrialState.setFace(face, extracting);
                                            say(context.getSource(), face + " extracting=" + extracting);
                                            return 1;
                                        }))))
                .then(Commands.literal("warehouse")
                        .then(Commands.argument("item", ResourceLocationArgument.id())
                                .then(Commands.argument("count", IntegerArgumentType.integer(0))
                                        .executes(context -> {
                                            String item = ResourceLocationArgument.getId(context, "item").toString();
                                            int count = IntegerArgumentType.getInteger(context, "count");
                                            TrialState.setWarehouse(item, count);
                                            say(context.getSource(), item + " warehouse=" + count);
                                            return 1;
                                        }))))
                .then(Commands.literal("event")
                        .then(Commands.argument("event", ResourceLocationArgument.id())
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                        .executes(context -> {
                                            String event = ResourceLocationArgument.getId(context, "event").toString();
                                            int amount = IntegerArgumentType.getInteger(context, "amount");
                                            ResourceLocation id = ResourceLocation.tryParse(event);
                                            if (id == null) {
                                                say(context.getSource(), "bad event id: " + event);
                                                return 0;
                                            }
                                            var player = context.getSource().getPlayerOrException();
                                            boolean recorded = GuideApi.event(player, id, amount);
                                            say(context.getSource(), event + " recorded=" + recorded);
                                            return recorded ? 1 : 0;
                                        })))));
    }

    private static void say(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message), false);
    }
}
