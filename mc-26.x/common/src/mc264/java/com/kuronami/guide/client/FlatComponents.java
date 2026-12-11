package com.kuronami.guide.client;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Version adapter (26.4): {@code Component.toFlatList()} was removed; the same flattening
 * is rebuilt on {@code visitUnbounded} (see the mcPre264 copy).
 */
final class FlatComponents {

    private FlatComponents() {
    }

    /** The component flattened into one styled literal per styled run, depth-first. */
    static List<Component> flatten(Component component) {
        List<Component> result = new ArrayList<>();
        component.visitUnbounded((style, contents) -> {
            if (!contents.isEmpty()) {
                result.add(Component.literal(contents).withStyle(style));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return result;
    }
}
