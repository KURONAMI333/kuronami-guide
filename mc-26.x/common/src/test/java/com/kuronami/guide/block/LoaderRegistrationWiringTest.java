package com.kuronami.guide.block;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ensures every loader entrypoint wires all common holder setters ({@code ModBlocks.set*}, {@code ModItems.set*},
 * {@code ModBlockEntities.set*}), preventing regressions such as omitting {@code ModBlocks.setTaskScreenAux}.
 */
class LoaderRegistrationWiringTest {

    private static final Pattern SETTER_DECL = Pattern.compile("public\\s+static\\s+void\\s+(set[A-Z]\\w*)\\s*\\(");
    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\n]*");

    @Test
    void allLoadersWireEveryCommonHolderSetter() throws IOException {
        Path root = bandRoot();
        Set<String> requiredSetters = collectSetters(root);
        assertTrue(requiredSetters.contains("ModBlocks.setTaskScreenAux"),
                "Expected ModBlocks.setTaskScreenAux in common holder setters");

        List<Path> entrypoints = List.of(
                root.resolve("neoforge/src/main/java/com/kuronami/guide/GuideNeoForge.java"),
                root.resolve("fabric/src/main/java/com/kuronami/guide/GuideFabric.java")
        );

        for (Path entry : entrypoints) {
            assertTrue(Files.isRegularFile(entry), "Missing loader entrypoint: " + entry);
            String code = stripComments(Files.readString(entry));
            List<String> missing = new ArrayList<>();
            for (String setter : requiredSetters) {
                if (!code.contains(setter + "(")) {
                    missing.add(setter);
                }
            }
            assertTrue(missing.isEmpty(), entry + " is missing holder wiring calls: " + missing);
        }
    }

    private static Path bandRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            if (Files.isDirectory(dir.resolve("common")) && Files.isDirectory(dir.resolve("neoforge"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("Could not locate band root from " + Path.of("").toAbsolutePath());
    }

    private static Set<String> collectSetters(Path root) throws IOException {
        Set<String> setters = new LinkedHashSet<>();
        addSetters(setters, "ModBlocks", root.resolve("common/src/main/java/com/kuronami/guide/block/ModBlocks.java"));
        addSetters(setters, "ModItems", root.resolve("common/src/main/java/com/kuronami/guide/item/ModItems.java"));
        addSetters(setters, "ModBlockEntities", root.resolve("common/src/main/java/com/kuronami/guide/block/ModBlockEntities.java"));
        return setters;
    }

    private static void addSetters(Set<String> out, String owner, Path source) throws IOException {
        String code = stripComments(Files.readString(source));
        Matcher m = SETTER_DECL.matcher(code);
        while (m.find()) {
            out.add(owner + "." + m.group(1));
        }
    }

    private static String stripComments(String source) {
        return LINE_COMMENT.matcher(BLOCK_COMMENT.matcher(source).replaceAll("")).replaceAll("");
    }
}
