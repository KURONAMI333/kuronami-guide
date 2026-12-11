package com.kuronami.guide.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads page templates from resources, kept apart from {@link PageTemplates} so the expansion itself stays plain
 * Java (and testable without a game): {@code assets/<ns>/kuronami_guide/templates/<path>.md}, then {@code .txt}.
 * Reads are cached until the next resource reload.
 */
final class TemplateFiles {

    private static final Map<String, String> CACHE = new LinkedHashMap<>();

    private TemplateFiles() {
    }

    /** Drops every cached template; called when client resources reload. */
    static void clear() {
        CACHE.clear();
    }

    /** The template {@code <ns:path>}; a template nobody wrote reads as empty text. */
    static String load(ResourceManager resources, String id) {
        if (resources == null || id == null) {
            return "";
        }
        String cached = CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        String text = "";
        ResourceLocation parsed = ResourceLocation.tryParse(id.strip());
        if (parsed != null) {
            String path = parsed.getPath();
            if (path.endsWith(".md")) {
                path = path.substring(0, path.length() - 3);
            } else if (path.endsWith(".txt")) {
                path = path.substring(0, path.length() - 4);
            }
            for (String ext : List.of(".md", ".txt")) {
                ResourceLocation location = ResourceLocation.fromNamespaceAndPath(parsed.getNamespace(),
                        "kuronami_guide/templates/" + path + ext);
                try {
                    Optional<Resource> resource = resources.getResource(location);
                    if (resource.isPresent()) {
                        try (InputStream in = resource.get().open()) {
                            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                        }
                        break;
                    }
                } catch (Exception unreadable) {
                    // a template that cannot be read is an empty line, like a missing one
                    text = "";
                }
            }
        }
        CACHE.put(id, text);
        return text;
    }
}
