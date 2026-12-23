package com.kuronami.guide.server;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

/**
 * Version adapter for command arguments: 26.1.2-26.3 accept the plain Brigadier types. The {@code mc264}
 * copy delegates to {@code net.minecraft.commands.arguments.*Argument}, which 26.4 requires because a raw
 * Brigadier type fails {@code SerializableArgument.castOrThrow} when the command tree is registered.
 */
public final class CmdArgs {

    private CmdArgs() {
    }

    public static StringArgumentType word() {
        return StringArgumentType.word();
    }

    public static StringArgumentType string() {
        return StringArgumentType.string();
    }

    public static StringArgumentType greedyString() {
        return StringArgumentType.greedyString();
    }

    public static IntegerArgumentType integer() {
        return IntegerArgumentType.integer();
    }

    public static IntegerArgumentType integer(int min) {
        return IntegerArgumentType.integer(min);
    }

    public static IntegerArgumentType integer(int min, int max) {
        return IntegerArgumentType.integer(min, max);
    }

    public static LongArgumentType longArg() {
        return LongArgumentType.longArg();
    }

    public static LongArgumentType longArg(long min) {
        return LongArgumentType.longArg(min);
    }

    public static LongArgumentType longArg(long min, long max) {
        return LongArgumentType.longArg(min, max);
    }

    public static FloatArgumentType floatArg() {
        return FloatArgumentType.floatArg();
    }

    public static FloatArgumentType floatArg(float min) {
        return FloatArgumentType.floatArg(min);
    }

    public static FloatArgumentType floatArg(float min, float max) {
        return FloatArgumentType.floatArg(min, max);
    }

    public static DoubleArgumentType doubleArg() {
        return DoubleArgumentType.doubleArg();
    }

    public static DoubleArgumentType doubleArg(double min) {
        return DoubleArgumentType.doubleArg(min);
    }

    public static DoubleArgumentType doubleArg(double min, double max) {
        return DoubleArgumentType.doubleArg(min, max);
    }

    public static BoolArgumentType bool() {
        return BoolArgumentType.bool();
    }

    public static String getString(CommandContext<?> c, String name) {
        return StringArgumentType.getString(c, name);
    }

    public static int getInteger(CommandContext<?> c, String name) {
        return IntegerArgumentType.getInteger(c, name);
    }

    public static long getLong(CommandContext<?> c, String name) {
        return LongArgumentType.getLong(c, name);
    }

    public static float getFloat(CommandContext<?> c, String name) {
        return FloatArgumentType.getFloat(c, name);
    }

    public static double getDouble(CommandContext<?> c, String name) {
        return DoubleArgumentType.getDouble(c, name);
    }

    public static boolean getBool(CommandContext<?> c, String name) {
        return BoolArgumentType.getBool(c, name);
    }
}
