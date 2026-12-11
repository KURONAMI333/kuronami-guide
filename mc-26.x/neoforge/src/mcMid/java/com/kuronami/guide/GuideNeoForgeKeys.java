package com.kuronami.guide;

import com.kuronami.guide.client.ClientProgress;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * The screen-key probe for 26.3, whose key event exposes the key and scan codes through the
 * {@code KeyEvent} record. The 26.1.2/26.2 shape (direct code getters) lives in the mcEarly copy.
 */
final class GuideNeoForgeKeys {

    private GuideNeoForgeKeys() {
    }

    static boolean handle(ScreenEvent.KeyPressed.Pre event) {
        var keyEvent = event.getKeyEvent();
        return ClientProgress.onScreenKey(event.getScreen(), keyEvent.input(), keyEvent.shortcutKey());
    }
}
