package com.kuronami.guide.client.compat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Minecraft text-sequence converter shared by {@link GuideEmiPlugin} so EMI tooltip lines restore styled
 * {@link Component} text cleanly without requiring EMI classes on the unit-test runtime classpath.
 */
final class EmiTooltipText {

    private EmiTooltipText() {
    }

    /** Reconstructs a styled {@link Component} from a {@link FormattedCharSequence}, preserving style spans. */
    static Component sequenceToComponent(@Nullable FormattedCharSequence seq) {
        if (seq == null) {
            return Component.empty();
        }
        MutableComponent out = Component.empty();
        StringBuilder run = new StringBuilder();
        Style[] runStyle = {Style.EMPTY};
        seq.accept((index, style, codePoint) -> {
            Style resolved = style == null ? Style.EMPTY : style;
            if (!resolved.equals(runStyle[0])) {
                if (!run.isEmpty()) {
                    out.append(Component.literal(run.toString()).withStyle(runStyle[0]));
                    run.setLength(0);
                }
                runStyle[0] = resolved;
            }
            run.appendCodePoint(codePoint);
            return true;
        });
        if (!run.isEmpty()) {
            out.append(Component.literal(run.toString()).withStyle(runStyle[0]));
        }
        return out;
    }
}
