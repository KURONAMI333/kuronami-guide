package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The settings sections follow field names, so inserting a field cannot move a later section's rows. */
class SettingsSectionsTest {

    @Test
    void everyFieldLandsInItsSection() {
        List<String> paths = SettingsEditScreen.fields().stream()
                .map(f -> f.path()).toList();
        long loot = paths.stream().filter(p -> SettingsEditScreen.sectionOf(p) == 0).count();
        long defaults = paths.stream().filter(p -> SettingsEditScreen.sectionOf(p) == 1).count();
        long visuals = paths.stream().filter(p -> SettingsEditScreen.sectionOf(p) == 2).count();
        long behaviour = paths.stream().filter(p -> SettingsEditScreen.sectionOf(p) == 3).count();
        assertEquals(4, loot);
        assertEquals(3, defaults);
        assertEquals(4, visuals);
        assertEquals(paths.size() - 11, behaviour);
        assertTrue(paths.stream().allMatch(p -> SettingsEditScreen.sectionOf(p) >= 0
                && SettingsEditScreen.sectionOf(p) <= 3));
    }

    @Test
    void anUnnamedFieldFallsToBehaviour() {
        assertEquals(3, SettingsEditScreen.sectionOf("some_future_setting"));
    }
}
