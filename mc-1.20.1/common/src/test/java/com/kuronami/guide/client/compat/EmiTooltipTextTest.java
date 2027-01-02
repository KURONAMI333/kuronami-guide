package com.kuronami.guide.client.compat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmiTooltipTextTest {

    @Test
    void restoresAsciiJapaneseAndMultiStyleRunsWithoutGarbling() {
        Style boldGold = Style.EMPTY.withColor(ChatFormatting.GOLD).withBold(true);
        Style italicGray = Style.EMPTY.withColor(ChatFormatting.GRAY).withItalic(true);
        FormattedCharSequence seq = FormattedCharSequence.composite(
                FormattedCharSequence.forward("Iron Ingot", boldGold),
                FormattedCharSequence.forward(" — 鉄インゴット", italicGray));

        Component restored = EmiTooltipText.sequenceToComponent(seq);
        assertEquals("Iron Ingot — 鉄インゴット", restored.getString());
        assertFalse(restored.getString().chars().anyMatch(cp -> cp < 0x20),
                "Restored tooltip must never contain NUL/control bytes");
        assertEquals(2, restored.getSiblings().size());
        assertEquals(boldGold, restored.getSiblings().get(0).getStyle());
        assertEquals("Iron Ingot", restored.getSiblings().get(0).getString());
        assertEquals(italicGray, restored.getSiblings().get(1).getStyle());
        assertEquals(" — 鉄インゴット", restored.getSiblings().get(1).getString());
    }

    @Test
    void handlesEmptyAndNullSequencesSafely() {
        assertTrue(EmiTooltipText.sequenceToComponent(null).getString().isEmpty());
        assertTrue(EmiTooltipText.sequenceToComponent(FormattedCharSequence.EMPTY).getString().isEmpty());
    }
}
