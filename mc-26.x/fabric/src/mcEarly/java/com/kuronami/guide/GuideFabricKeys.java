package com.kuronami.guide;

import com.kuronami.guide.client.ClientProgress;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;

/**
 * The screen-key probe for 26.1.2/26.2, whose {@code KeyEvent} still names the scan-code component
 * {@code scancode}. The 26.3+ shape lives in the mcMid copy.
 */
final class GuideFabricKeys {

    private GuideFabricKeys() {
    }

    static boolean handle(Screen screen, KeyEvent keyEvent) {
        return ClientProgress.onScreenKey(screen, keyEvent.input(), keyEvent.scancode());
    }
}
