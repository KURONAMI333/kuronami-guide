package com.kuronami.guide.client;

import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Version adapter (26.1.2-26.3): {@code Component.toFlatList()} still exists there;
 * 26.4 removed it (see the mc264 copy).
 */
final class FlatComponents {

    private FlatComponents() {
    }

    /** The component flattened into one styled literal per styled run, depth-first. */
    static List<Component> flatten(Component component) {
        return component.toFlatList();
    }
}
