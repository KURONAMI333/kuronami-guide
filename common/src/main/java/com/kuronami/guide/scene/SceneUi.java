// renderSpeechBox and the colour constants are copied and adapted from Ponder (https://github.com/Creators-of-Create/Ponder)
// 1.21.1 branch, commit 43a97d7, common/src/main/java/net/createmod/ponder/foundation/ui/PonderUI.java and PonderButton.java.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
package com.kuronami.guide.scene;

import com.kuronami.guide.scene.catnip.animation.AnimationTickHolder;
import com.kuronami.guide.scene.catnip.data.Couple;
import com.kuronami.guide.scene.catnip.gui.element.BoxElement;
import com.kuronami.guide.scene.catnip.math.Pointing;
import com.kuronami.guide.scene.catnip.theme.Color;
import com.kuronami.guide.scene.ponder.enums.PonderGuiTextures;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;

/** Scene clock and the shared drawing helpers that Ponder kept as statics on PonderUI. */
public final class SceneUi {
	/** Paints the box behind a scene's label; {@code x, y, w, h} is the text's area. */
	@FunctionalInterface
	public interface LabelBox {
		void draw(GuiGraphics graphics, int x, int y, int w, int h);
	}

	/**
	 * The box behind labels, set by the screen that shows scenes so labels wear that screen's look; null keeps
	 * Ponder's own box.
	 */
	public static LabelBox labelBox;

	public static final Color BACKGROUND_FLAT = new Color(0xff_000000, true);
	public static final Couple<Color> COLOR_IDLE = Couple.create(
		new Color(0x40_ffeedd, true),
		new Color(0x20_ffeedd, true)
	).map(Color::setImmutable);
	public static final Couple<Color> COLOR_HOVER = Couple.create(
		new Color(0xf0_c0c0ff, true),
		new Color(0xa0_c0c0ff, true)
	).map(Color::setImmutable);

	/** Ticks of the scene being shown, advanced by the screen that plays it. */
	public static int sceneTicks;
	/** Partial tick of the scene, set by the screen that plays it; negative means "use the UI partial tick". */
	public static float scenePartialTicks = -1;

	private SceneUi() {
	}

	/** Text shared between scenes (key presses and the like), looked up as {@code <namespace>.scene.shared.<path>}. */
	public static String sharedText(ResourceLocation key, Object... params) {
		return I18n.get(key.getNamespace() + ".scene.shared." + key.getPath(), params);
	}

	public static float getPartialTicks() {
		return scenePartialTicks >= 0 ? scenePartialTicks : AnimationTickHolder.getPartialTicksUI();
	}

	public static void renderSpeechBox(GuiGraphics graphics, int x, int y, int w, int h, boolean highlighted, Pointing pointing,
									   boolean returnWithLocalTransform) {
		PoseStack poseStack = graphics.pose();
		if (!returnWithLocalTransform) {
			poseStack.pushPose();
		}

		int boxX = x;
		int boxY = y;
		int divotX = x;
		int divotY = y;
		int divotRotation = 0;
		int divotSize = 8;
		int distance = 1;
		int divotRadius = divotSize / 2;
		Couple<Color> borderColors = highlighted ? COLOR_HOVER : COLOR_IDLE;
		Color c;

		switch (pointing) {
			default:
			case DOWN:
				divotRotation = 0;
				boxX -= w / 2;
				boxY -= h + divotSize + 1 + distance;
				divotX -= divotRadius;
				divotY -= divotSize + distance;
				c = borderColors.getSecond();
				break;
			case LEFT:
				divotRotation = 90;
				boxX += divotSize + 1 + distance;
				boxY -= h / 2;
				divotX += distance;
				divotY -= divotRadius;
				c = Color.mixColors(borderColors, 0.5f);
				break;
			case RIGHT:
				divotRotation = 270;
				boxX -= w + divotSize + 1 + distance;
				boxY -= h / 2;
				divotX -= divotSize + distance;
				divotY -= divotRadius;
				c = Color.mixColors(borderColors, 0.5f);
				break;
			case UP:
				divotRotation = 180;
				boxX -= w / 2;
				boxY += divotSize + 1 + distance;
				divotX -= divotRadius;
				divotY += distance;
				c = borderColors.getFirst();
				break;
		}

		new BoxElement().withBackground(BACKGROUND_FLAT)
			.gradientBorder(borderColors)
			.at(boxX, boxY, 100)
			.withBounds(w, h)
			.render(graphics);

		poseStack.pushPose();
		poseStack.translate(divotX + divotRadius, divotY + divotRadius, 110);
		poseStack.mulPose(Axis.ZP.rotationDegrees(divotRotation));
		poseStack.translate(-divotRadius, -divotRadius, 0);
		PonderGuiTextures.SPEECH_TOOLTIP_BACKGROUND.render(graphics, 0, 0);
		PonderGuiTextures.SPEECH_TOOLTIP_COLOR.render(graphics, 0, 0, c);
		poseStack.popPose();

		if (returnWithLocalTransform) {
			poseStack.translate(boxX, boxY, 0);
			return;
		}

		poseStack.popPose();
	}
}
