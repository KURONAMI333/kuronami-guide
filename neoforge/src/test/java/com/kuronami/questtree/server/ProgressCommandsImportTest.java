package com.kuronami.questtree.server;

import com.kuronami.questtree.importer.GuideMeImporter;
import com.kuronami.questtree.importer.ImportOutput;
import com.kuronami.questtree.importer.ModonomiconImporter;
import com.kuronami.questtree.importer.PatchouliImporter;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /quest_tree import patchouli|modonomicon|guideme} reads the same instance folders the commands read (a client
 * mod's assets, the instance folder and {@code config}) and stops before writing when the source had nothing usable.
 * These tests build those maps the way the commands do, so a broken collection rule shows up without a running game.
 */
class ProgressCommandsImportTest {

    private static CommandSourceStack source() {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, 4, "", Component.empty(),
                null, null);
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ProgressCommands.register(dispatcher);
        return dispatcher;
    }

    private static CommandNode<CommandSourceStack> importNode() {
        CommandNode<CommandSourceStack> root = dispatcher().getRoot();
        return root.getChild("quest_tree").getChild("import");
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------- command surface

    @Test
    void everyImportFormatIsRegisteredWithAnOptionalNamespace() {
        CommandNode<CommandSourceStack> imports = importNode();
        for (String format : Set.of("ftbquests", "puffish", "patchouli", "modonomicon", "guideme")) {
            CommandNode<CommandSourceStack> formatNode = imports.getChild(format);
            assertNotNull(formatNode, "missing import subcommand " + format);
            assertNotNull(formatNode.getChild("namespace"), format + " has no optional namespace");
            assertTrue(formatNode.getCommand() != null, format + " has no default namespace branch");
        }
    }

    @Test
    void importCommandsReadTheNamespaceArgument() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher();
        CommandSourceStack source = source();

        CommandContextBuilder<CommandSourceStack> plain =
                dispatcher.parse("quest_tree import guideme", source).getContext();
        assertEquals("guideme", plain.getNodes().get(plain.getNodes().size() - 1).getNode().getName());

        CommandContextBuilder<CommandSourceStack> named =
                dispatcher.parse("quest_tree import modonomicon my_book", source).getContext();
        assertEquals("my_book", StringArgumentType.getString(
                named.build("quest_tree import modonomicon my_book"), "namespace"));
        // the format has to stay reachable after the namespace, so a missing-argument run is the only extra branch
        assertNotNull(dispatcher.getRoot().getChild("quest_tree").getChild("import").getChild("modonomicon"));
    }

    // ------------------------------------------------------------- disk collection

    @Test
    void readDiskFilesKeepsThePackLayout(@TempDir Path tmp) throws Exception {
        Path dir = tmp.resolve("patchouli_books");
        write(dir.resolve("guide/book.json"), "{\"name\":\"Guide\"}");
        write(dir.resolve("guide/en_us/categories/basics.json"), "{\"name\":\"Basics\"}");
        write(dir.resolve("guide/notes.txt"), "ignored");

        Map<String, String> files = new TreeMap<>();
        ProgressCommands.readDiskFiles(dir, "patchouli_books/", ".json", files);

        assertEquals(Set.of("patchouli_books/guide/book.json",
                "patchouli_books/guide/en_us/categories/basics.json"), files.keySet());
    }

    @Test
    void readDiskFilesIgnoresAnAbsentFolderAndKeepsWorkingOnAnEmptyOne(@TempDir Path tmp) {
        Map<String, String> files = new TreeMap<>();
        ProgressCommands.readDiskFiles(tmp.resolve("missing"), "guides/", ".md", files);
        ProgressCommands.readDiskFiles(tmp.resolve("empty"), "guides/", ".md", files);
        assertTrue(files.isEmpty(), files.keySet().toString());
    }

    @Test
    void readDiskFilesAppliesTheSuffixToFilesOnly(@TempDir Path tmp) throws Exception {
        Path dir = tmp.resolve("guides");
        write(dir.resolve("readme.md"), "text");
        write(dir.resolve("book/index.md"), "text");
        write(dir.resolve("book/picture.png"), "binary");

        Map<String, String> files = new LinkedHashMap<>();
        ProgressCommands.readDiskFiles(dir, "", ".md", files);

        assertEquals(Set.of("readme.md", "book/index.md"), files.keySet());
    }

    // ---------------------------------------------------------------- book formats

    @Test
    void patchouliClientCopyAndInstanceCopyBothImport(@TempDir Path tmp) throws Exception {
        // what readClientAssets("patchouli_books", ".json") returns for a mod that ships its book in assets
        Map<String, String> files = new TreeMap<>();
        files.put("assets/example/patchouli_books/client_guide/book.json",
                "{\"name\":\"Client Guide\",\"icon\":\"minecraft:book\"}");
        files.put("assets/example/patchouli_books/client_guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\"}");
        files.put("assets/example/patchouli_books/client_guide/en_us/entries/basics/welcome.json",
                "{\"name\":\"Welcome\",\"category\":\"basics\",\"pages\":[{\"type\":\"text\",\"text\":\"Hi\"}]}");
        // and a book the player dropped into the instance folder, as the disk helper reads it
        write(tmp.resolve("game/patchouli_books/server_guide/book.json"),
                "{\"name\":\"Instance Guide\",\"icon\":\"minecraft:apple\"}");
        write(tmp.resolve("game/patchouli_books/server_guide/en_us/categories/basics.json"),
                "{\"name\":\"Basics\"}");
        write(tmp.resolve("game/patchouli_books/server_guide/en_us/entries/basics/welcome.json"),
                "{\"name\":\"Welcome\",\"category\":\"basics\",\"pages\":[{\"type\":\"text\",\"text\":\"Hi\"}]}");
        ProgressCommands.readDiskFiles(tmp.resolve("game/patchouli_books"), "patchouli_books/", ".json", files);

        ImportOutput out = new ImportOutput("patchouli");
        PatchouliImporter.convert(files, out);

        assertTrue(out.books.containsKey("client_guide"), out.books.keySet().toString());
        assertTrue(out.books.containsKey("server_guide"), out.books.keySet().toString());
        assertFalse(out.chapters.isEmpty(), "the import command would refuse an empty result");
        assertFalse(out.pages.isEmpty());
    }

    @Test
    void modonomiconDataPackCopyImports(@TempDir Path tmp) throws Exception {
        // the server resource manager hands these out as data/<namespace>/modonomicon/books/...
        Map<String, String> files = new TreeMap<>();
        files.put("data/example/modonomicon/books/test/book.json",
                "{\"name\":\"Test Book\",\"icon\":{\"item\":\"minecraft:book\"}}");
        files.put("data/example/modonomicon/books/test/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":{\"item\":\"minecraft:apple\"}}");
        files.put("data/example/modonomicon/books/test/entries/basics/root.json",
                "{\"name\":\"Root\",\"x\":0,\"y\":0,\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Text\"}]}");
        write(tmp.resolve("game/modonomicon/books/local/book.json"),
                "{\"name\":\"Local Book\",\"icon\":{\"item\":\"minecraft:book\"}}");
        write(tmp.resolve("game/modonomicon/books/local/categories/basics.json"),
                "{\"name\":\"Basics\",\"icon\":{\"item\":\"minecraft:apple\"}}");
        write(tmp.resolve("game/modonomicon/books/local/entries/basics/root.json"),
                "{\"name\":\"Root\",\"x\":0,\"y\":0,\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Text\"}]}");
        ProgressCommands.readDiskFiles(tmp.resolve("game/modonomicon/books"), "modonomicon/books/", ".json", files);

        ImportOutput out = new ImportOutput("modonomicon");
        ModonomiconImporter.convert(files, out);

        assertTrue(out.books.containsKey("test"), out.books.keySet().toString());
        assertTrue(out.books.containsKey("local"), out.books.keySet().toString());
        assertFalse(out.chapters.isEmpty());
    }

    @Test
    void guidemePlainConfigFolderKeepsTheBookTitle(@TempDir Path tmp) throws Exception {
        // config/guideme keeps the guide folder itself, so the pages arrive without an assets/<ns>/guides segment
        Path dir = tmp.resolve("config/guideme");
        write(dir.resolve("myguide/index.md"), """
                ---
                navigation:
                  title: "Plain Guide"
                  icon: "minecraft:compass"
                ---
                Welcome
                """);
        write(dir.resolve("myguide/basics/welcome.md"), """
                ---
                navigation:
                  title: "Welcome"
                  icon: "minecraft:apple"
                ---
                Plain text
                """);

        Map<String, String> files = new TreeMap<>();
        ProgressCommands.readDiskFiles(dir, "", ".md", files);
        assertEquals(Set.of("myguide/index.md", "myguide/basics/welcome.md"), files.keySet());

        ImportOutput out = new ImportOutput("guideme");
        GuideMeImporter.convert(files, out);

        var book = out.books.get("default");
        assertNotNull(book, out.books.keySet().toString());
        assertEquals("Plain Guide", book.get("name").getAsString());
        assertEquals("minecraft:compass", book.getAsJsonObject("icon").get("id").getAsString());
        assertTrue(out.pages.containsKey("basics/welcome"), out.pages.keySet().toString());
    }

    @Test
    void guidemeClientAssetsAndKubejsGuidesArePickedUp(@TempDir Path tmp) throws Exception {
        Map<String, String> files = new TreeMap<>();
        // readClientAssets("guides", ".md") keys
        files.put("assets/example/guides/guide/index.md", """
                ---
                navigation:
                  title: "Asset Guide"
                ---
                Welcome
                """);
        files.put("assets/example/guides/guide/basics/welcome.md", """
                ---
                navigation:
                  title: "Welcome"
                ---
                Text
                """);
        // kubejs/assets contributes only its guides folder
        write(tmp.resolve("game/kubejs/assets/kubejs/guides/extra/index.md"), """
                ---
                navigation:
                  title: "KubeJS Guide"
                ---
                Welcome
                """);
        write(tmp.resolve("game/kubejs/assets/kubejs/guides/extra/basics/welcome.md"), """
                ---
                navigation:
                  title: "Welcome"
                ---
                Text
                """);
        write(tmp.resolve("game/kubejs/assets/kubejs/textures/notes.md"), "not a guide");
        Map<String, String> kubejs = new TreeMap<>();
        ProgressCommands.readDiskFiles(tmp.resolve("game/kubejs/assets"), "assets/", ".md", kubejs);
        kubejs.forEach((key, text) -> {
            if (key.contains("/guides/")) {
                files.put(key, text);
            }
        });

        assertFalse(files.containsKey("assets/kubejs/textures/notes.md"), files.keySet().toString());
        ImportOutput out = new ImportOutput("guideme");
        GuideMeImporter.convert(files, out);

        assertNotNull(out.books.get("guide"), out.books.keySet().toString());
        assertNotNull(out.books.get("extra"), out.books.keySet().toString());
        assertTrue(out.chapters.containsKey("guide_basics"), out.chapters.keySet().toString());
        assertTrue(out.chapters.containsKey("extra_basics"), out.chapters.keySet().toString());
    }

    // ----------------------------------------------------------- empty import guard

    @Test
    void aSourceWithoutBooksLeavesChaptersAndPagesEmpty() {
        // the commands refuse to write in this state, so the previous import in the data pack stays untouched
        for (String format : Set.of("patchouli", "modonomicon", "guideme")) {
            ImportOutput out = new ImportOutput(format);
            switch (format) {
                case "patchouli" -> PatchouliImporter.convert(Map.of(), out);
                case "modonomicon" -> ModonomiconImporter.convert(Map.of(), out);
                default -> GuideMeImporter.convert(Map.of(), out);
            }
            assertTrue(out.chapters.isEmpty(), format + " chapters: " + out.chapters.keySet());
            assertTrue(out.pages.isEmpty(), format + " pages: " + out.pages.keySet());
        }
    }

    @Test
    void filesWithNothingRecognizableLeaveChaptersAndPagesEmpty() {
        // a book file with no book in it and a text file: no chapter and no page can be built from either
        Map<String, String> junk = Map.of("patchouli_books/guide/book.json", "{}",
                "guides/example/index.txt", "plain text without frontmatter");
        for (String format : Set.of("patchouli", "modonomicon", "guideme")) {
            ImportOutput out = new ImportOutput(format);
            switch (format) {
                case "patchouli" -> PatchouliImporter.convert(junk, out);
                case "modonomicon" -> ModonomiconImporter.convert(junk, out);
                default -> GuideMeImporter.convert(junk, out);
            }
            assertTrue(out.chapters.isEmpty(), format + " chapters: " + out.chapters.keySet());
            assertTrue(out.pages.isEmpty(), format + " pages: " + out.pages.keySet());
        }
    }
}
