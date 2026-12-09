package com.kuronami.guide.neoforge;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A reload of one script type leaves the other types' registrations alone. */
class GuideScriptTypesTest {

    @Test
    void serverReloadDoesNotForgetStartupTypes() {
        GuideScriptTypes types = new GuideScriptTypes();
        types.task("STARTUP", "example:startup");
        types.task("SERVER", "example:server");
        types.condition("STARTUP", "example:condition");

        GuideScriptTypes.Cleared server = types.clear("SERVER");
        assertEquals(Set.of("example:server"), server.tasks());
        assertTrue(server.rewards().isEmpty());
        assertTrue(server.conditions().isEmpty());

        assertTrue(types.clear("SERVER").tasks().isEmpty(), "a second server reload has nothing left to forget");
        GuideScriptTypes.Cleared startup = types.clear("STARTUP");
        assertEquals(Set.of("example:startup"), startup.tasks());
        assertEquals(Set.of("example:condition"), startup.conditions());
    }
}
