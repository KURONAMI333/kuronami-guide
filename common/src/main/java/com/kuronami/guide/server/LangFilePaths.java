package com.kuronami.guide.server;

import java.nio.file.Path;

/** Which files are language files of a guide datapack, under either the v2 or the legacy layout. Pure Java. */
final class LangFilePaths {

    private LangFilePaths() {
    }

    static boolean isLangFile(Path file) {
        Path normalized = file.normalize();
        int count = normalized.getNameCount();
        if (count < 5) {
            return false;
        }
        String name = normalized.getName(count - 1).toString();
        if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".json")) {
            return false;
        }
        // exactly .../data/<ns>/kuronami_guide/lang/<file>.json or .../data/<ns>/progression/lang/<file>.json:
        // assets/ and nested folders under lang/ are not lang files of the pack
        return "data".equals(normalized.getName(count - 5).toString())
                && ("kuronami_guide".equals(normalized.getName(count - 3).toString())
                        || "progression".equals(normalized.getName(count - 3).toString()))
                && "lang".equals(normalized.getName(count - 2).toString());
    }
}
