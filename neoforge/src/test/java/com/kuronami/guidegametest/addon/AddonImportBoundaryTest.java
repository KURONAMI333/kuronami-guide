package com.kuronami.guidegametest.addon;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The stage-4 acceptance boundary: the trial addon may depend on Guide only through its public API package.
 * Every source file in the addon package is scanned for a Guide import (or a fully qualified use) outside that
 * package, so a new internal dependency fails here instead of compiling by accident.
 */
class AddonImportBoundaryTest {

    private static final Pattern IMPORT = Pattern.compile(
            "^\\s*import\\s+(?:static\\s+)?([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*)\\s*;");
    private static final Pattern QUALIFIED = Pattern.compile(
            "\\bcom\\.kuronami\\.guide\\.([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*)");

    @Test
    void trialAddonImportsOnlyThePublicApi() throws IOException {
        Path sourceDir = addonSourceDir();
        List<String> problems = new ArrayList<>();
        int scanned = 0;
        boolean sawRegistration = false;
        try (Stream<Path> files = Files.walk(sourceDir)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".java"))
                    .sorted(Comparator.comparing(Path::toString)).toList()) {
                scanned++;
                if (file.getFileName().toString().equals("AddonRegistration.java")) {
                    sawRegistration = true;
                }
                int lineNumber = 0;
                for (String line : Files.readAllLines(file)) {
                    lineNumber++;
                    String imported = importOf(line);
                    if (imported != null && forbidden(imported)) {
                        problems.add(file.getFileName() + ":" + lineNumber + " imports " + imported);
                    }
                    Matcher qualified = QUALIFIED.matcher(line);
                    while (qualified.find()) {
                        String name = "com.kuronami.guide." + qualified.group(1);
                        if (forbidden(name)) {
                            problems.add(file.getFileName() + ":" + lineNumber + " uses " + name);
                        }
                    }
                }
            }
        }
        assertTrue(sawRegistration, "positive control: AddonRegistration.java must be scanned");
        assertTrue(scanned >= 5, "expected the whole addon package, scanned " + scanned + " files");
        if (!problems.isEmpty()) {
            fail("trial addon reaches past the public API:\n" + String.join("\n", problems));
        }
    }

    /** The addon sources, found from whichever directory the test runner starts in. */
    private static Path addonSourceDir() {
        Path relative = Path.of("src/gametest/java/com/kuronami/guidegametest/addon");
        Path nested = Path.of("neoforge/src/gametest/java/com/kuronami/guidegametest/addon");
        Path here = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath();
        for (Path dir = here; dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve(relative))) {
                return dir.resolve(relative);
            }
            if (Files.isDirectory(dir.resolve(nested))) {
                return dir.resolve(nested);
            }
        }
        fail("addon source directory not found from " + here);
        return relative;
    }

    private static String importOf(String line) {
        Matcher matcher = IMPORT.matcher(line);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** Guide types are allowed only inside the API package itself (including its client subpackage). */
    private static boolean forbidden(String name) {
        if (!name.startsWith("com.kuronami.guide.")) {
            return false;
        }
        return !name.equals("com.kuronami.guide.api") && !name.startsWith("com.kuronami.guide.api.");
    }
}
