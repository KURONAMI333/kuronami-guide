package com.kuronami.guide.importer;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Patchouli {@code sortnum} drives the writing order: entries come out in sortnum order (ties by id), so the
 *  pages map and the grid coordinates follow the author's order, not the file iteration order. */
class PatchouliImporterSortnumTest {

    private static String entry(String name, String category, int sortnum, String text) {
        return "{\"name\":\"" + name + "\",\"icon\":\"minecraft:book\",\"category\":\"" + category
                + "\",\"sortnum\":" + sortnum + ",\"pages\":[{\"type\":\"text\",\"text\":\"" + text + "\"}]}";
    }

    @Test
    void entriesAreWrittenInSortnumOrderWithIdTieBreak() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/testns/patchouli_books/guide/book.json",
                "{\"name\":\"Guide\",\"icon\":\"minecraft:book\"}");
        // categories and entries are fed in the reverse of their sortnum order on purpose
        files.put("data/testns/patchouli_books/guide/en_us/categories/zeta.json",
                "{\"name\":\"Zeta\",\"icon\":\"minecraft:book\",\"sortnum\":90}");
        files.put("data/testns/patchouli_books/guide/en_us/categories/alpha.json",
                "{\"name\":\"Alpha\",\"icon\":\"minecraft:book\",\"sortnum\":10}");
        files.put("data/testns/patchouli_books/guide/en_us/entries/zeta/late.json",
                entry("Late", "zeta", 95, "late words"));
        files.put("data/testns/patchouli_books/guide/en_us/entries/alpha/mid.json",
                entry("Mid", "alpha", 20, "mid words"));
        files.put("data/testns/patchouli_books/guide/en_us/entries/alpha/beta.json",
                entry("Beta", "alpha", 10, "beta words"));
        files.put("data/testns/patchouli_books/guide/en_us/entries/alpha/alpha.json",
                entry("Alpha", "alpha", 10, "alpha words"));

        ImportOutput out = new ImportOutput("testns");
        PatchouliImporter.convert(files, out);

        // the low-sortnum chapter is written first, and within it the tied 10s fall back to id order
        assertEquals(List.of("alpha/alpha", "alpha/beta", "alpha/mid", "zeta/late"),
                new ArrayList<>(out.pages.keySet()));

        String alpha = out.pages.get("alpha/alpha");
        assertNotNull(alpha, out.pages.keySet().toString());
        assertTrue(alpha.contains("\nx: 0\n"), alpha);
        assertTrue(alpha.contains("\ny: 0\n"), alpha);
        String beta = out.pages.get("alpha/beta");
        assertNotNull(beta, out.pages.keySet().toString());
        assertTrue(beta.contains("\nx: 2\n"), beta);
        String mid = out.pages.get("alpha/mid");
        assertNotNull(mid, out.pages.keySet().toString());
        assertTrue(mid.contains("\nx: 4\n"), mid);
        String late = out.pages.get("zeta/late");
        assertNotNull(late, out.pages.keySet().toString());
        assertTrue(late.contains("\nx: 0\n"), late);
    }
}
