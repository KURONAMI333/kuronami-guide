package com.kuronami.guide.server;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.LongArgument;
import net.minecraft.commands.arguments.StringArgument;

/**
 * Version adapter for command arguments: 26.4 requires the serializable
 * {@code net.minecraft.commands.arguments.*Argument} wrappers, because a raw Brigadier type fails
 * {@code SerializableArgument.castOrThrow} when the command tree is registered. The {@code mcPre264}
 * copy delegates to the plain Brigadier types.
 */
public final class CmdArgs {

    private CmdArgs() {
    }

    public static ArgumentType<String> word() {
        return StringArgument.word();
    }

    public static ArgumentType<String> string() {
        return StringArgument.string();
    }

    public static ArgumentType<String> greedyString() {
        return StringArgument.greedyString();
    }

    public static ArgumentType<Integer> integer() {
        return IntegerArgument.integer();
    }

    public static ArgumentType<Integer> integer(int min) {
        return IntegerArgument.integer(min);
    }

    public static ArgumentType<Integer> integer(int min, int max) {
        return IntegerArgument.integer(min, max);
    }

    public static ArgumentType<Long> longArg() {
        return LongArgument.longArg();
    }

    public static ArgumentType<Long> longArg(long min) {
        return LongArgument.longArg(min);
    }

    public static ArgumentType<Long> longArg(long min, long max) {
        return LongArgument.longArg(min, max);
    }

    public static ArgumentType<Float> floatArg() {
        return FloatArgument.floatArg();
    }

    public static ArgumentType<Float> floatArg(float min) {
        return FloatArgument.floatArg(min);
    }

    public static ArgumentType<Float> floatArg(float min, float max) {
        return FloatArgument.floatArg(min, max);
    }

    public static ArgumentType<Double> doubleArg() {
        return DoubleArgument.doubleArg();
    }

    public static ArgumentType<Double> doubleArg(double min) {
        return DoubleArgument.doubleArg(min);
    }

    public static ArgumentType<Double> doubleArg(double min, double max) {
        return DoubleArgument.doubleArg(min, max);
    }

    public static ArgumentType<Boolean> bool() {
        return BooleanArgument.bool();
    }

    public static String getString(CommandContext<?> c, String name) {
        return StringArgument.getString(c, name);
    }

    public static int getInteger(CommandContext<?> c, String name) {
        return IntegerArgument.getInteger(c, name);
    }

    public static long getLong(CommandContext<?> c, String name) {
        return LongArgument.getLong(c, name);
    }

    public static float getFloat(CommandContext<?> c, String name) {
        return FloatArgument.getFloat(c, name);
    }

    public static double getDouble(CommandContext<?> c, String name) {
        return DoubleArgument.getDouble(c, name);
    }

    public static boolean getBool(CommandContext<?> c, String name) {
        return BooleanArgument.getBool(c, name);
    }
}
