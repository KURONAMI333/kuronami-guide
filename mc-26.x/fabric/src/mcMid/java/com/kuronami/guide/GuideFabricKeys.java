package com.kuronami.guide;

import com.kuronami.guide.client.ClientProgress;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;

/**
 * The screen-key probe for 26.3 and 26.4, whose {@code KeyEvent} names the scan-code component
 * {@code shortcutKey}. The 26.1.2/26.2 shape lives in the mcEarly copy.
 */
final class GuideFabricKeys {

    private GuideFabricKeys() {
    }

    static boolean handle(Screen screen, KeyEvent keyEvent) {
        return ClientProgress.onScreenKey(screen, keyEvent.input(), keyEvent.shortcutKey());
    }
}
