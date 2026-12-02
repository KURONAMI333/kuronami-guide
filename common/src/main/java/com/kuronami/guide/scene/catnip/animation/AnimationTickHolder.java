// Copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/catnip/animation/AnimationTickHolder.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene.catnip.animation;

import com.kuronami.guide.scene.catnip.levelWrappers.WrappedClientLevel;
import com.kuronami.guide.scene.ponder.api.level.PonderLevel;
import com.kuronami.guide.scene.SceneScreen;
import com.kuronami.guide.scene.SceneUi;
import com.kuronami.guide.scene.ponder.mixin.accessor.TimerAccessor;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.LevelAccessor;

public class AnimationTickHolder {

	private static int ticks;
	private static int pausedTicks;

	public static void reset() {
		ticks = 0;
		pausedTicks = 0;
	}

	public static void tick() {
		if (!Minecraft.getInstance()
			.isPaused()) {
			ticks = (ticks + 1) % 1_728_000; // wrap around every 24 hours so we maintain enough floating point precision
		} else {
			pausedTicks = (pausedTicks + 1) % 1_728_000;
		}
	}

	public static int getTicks() {
		return getTicks(false);
	}

	public static int getTicks(boolean includePaused) {
		return includePaused ? ticks + pausedTicks : ticks;
	}

	public static int getTicks(LevelAccessor level) {
		if (level instanceof WrappedClientLevel)
			return getTicks(((WrappedClientLevel) level).getWrappedLevel());
		return level instanceof PonderLevel ? SceneUi.sceneTicks : getTicks();
	}

	public static float getPartialTicks(LevelAccessor level) {
		return level instanceof PonderLevel ? SceneUi.getPartialTicks() : getPartialTicks();
	}

	public static float getRenderTime() {
		return getTicks() + getPartialTicks();
	}

	public static float getRenderTime(LevelAccessor level) {
		return getTicks(level) + getPartialTicks(level);
	}

	/**
	 * @return the fraction between the current tick to the next tick, frozen during game pause [0-1]
	 */
	public static float getPartialTicks() {
		Minecraft mc = Minecraft.getInstance();
		return mc.getTimer().getGameTimeDeltaPartialTick(false);
	}

	/**
	 * @return the fraction between the current tick to the next tick, not frozen during game pause [0-1]
	 */
	// TODO - Check if one of the getGameTimeDeltaPartialTick methods can be used here instead
	public static float getPartialTicksUI() {
		Minecraft mc = Minecraft.getInstance();
		DeltaTracker timer = mc.getTimer();

		if (timer instanceof TimerAccessor timerAccessor) {
			return timerAccessor.catnip$getDeltaTickResidual();
		} else {
			return getPartialTicks();
		}
	}
}
