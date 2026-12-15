package com.kuronami.guide.server;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminCommandsLangFileTest {
    @Test
    void v2AndLegacyLangPathsAreBothMatched() {
        assertTrue(LangFilePaths.isLangFile(Path.of("/world/datapacks/x/data/ns/kuronami_guide/lang/ja_jp.json")));
        assertTrue(LangFilePaths.isLangFile(Path.of("/world/datapacks/x/data/ns/progression/lang/ja_jp.json")));
        assertFalse(LangFilePaths.isLangFile(Path.of("/world/datapacks/x/data/ns/kuronami_guide/lang/ja_jp.txt")));
        assertFalse(LangFilePaths.isLangFile(Path.of("/world/datapacks/x/data/ns/kuronami_guide/chapters/ja_jp.json")));
        assertFalse(LangFilePaths.isLangFile(Path.of("/world/datapacks/x/assets/ns/kuronami_guide/lang/en_us.json")));
        assertFalse(LangFilePaths.isLangFile(Path.of("/world/datapacks/x/data/ns/kuronami_guide/lang/sub/en_us.json")));
        assertFalse(LangFilePaths.isLangFile(Path.of("/world/datapacks/x/data/ns/other/lang/en_us.json")));
    }
}
