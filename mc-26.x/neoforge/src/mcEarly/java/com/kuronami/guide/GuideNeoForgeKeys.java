package com.kuronami.guide;

import com.kuronami.guide.client.ClientProgress;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * The screen-key probe for 26.1.2/26.2, whose key event still exposes the key and scan codes directly.
 * The 26.3+ shape (reading them off the {@code KeyEvent} record) lives in the mcMid copy.
 */
final class GuideNeoForgeKeys {

    private GuideNeoForgeKeys() {
    }

    static boolean handle(ScreenEvent.KeyPressed.Pre event) {
        return ClientProgress.onScreenKey(event.getScreen(), event.getKeyCode(), event.getScanCode());
    }
}
