package com.kuronami.guide.server;

import net.minecraft.server.permissions.Permissions;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.Constants;
import com.kuronami.guide.importer.FtbQuestsImporter;
import com.kuronami.guide.importer.GuideMeImporter;
import com.kuronami.guide.importer.ImportOutput;
import com.kuronami.guide.importer.ModonomiconImporter;
import com.kuronami.guide.importer.PatchouliImporter;
import com.kuronami.guide.importer.PuffishImporter;
import com.kuronami.guide.platform.Services;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * {@code /kguide import ftbquests|puffish [namespace]}: converts the installed guide book / skill trees into a
 * data pack inside the world ({@code datapacks/kguide_import}) and reloads, so a pack author can switch over in
 * one step. The original files are only read, never changed.
 */
public final class ProgressCommands {

    private static final String PACK_DIR = "kguide_import";
    private static final java.util.function.Predicate<CommandSourceStack> ADMIN = s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);

    private ProgressCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(Constants.COMMAND)
                // party commands are for every player; the book/admin commands below keep the old permission gate
                .then(PartyCommands.node())
                .then(MigrationCommands.node())
                .then(GiverCommands.node())
                .then(Commands.literal("import").requires(ADMIN)
                        .then(Commands.literal("ftbquests")
                                .executes(c -> importFtb(c, "ftbquests"))
                                .then(Commands.argument("namespace", StringArgumentType.word())
                                        .executes(c -> importFtb(c, StringArgumentType.getString(c, "namespace")))))
                        .then(Commands.literal("puffish")
                                .executes(c -> importPuffish(c, "skills"))
                                .then(Commands.argument("namespace", StringArgumentType.word())
                                        .executes(c -> importPuffish(c, StringArgumentType.getString(c, "namespace")))))
                        .then(Commands.literal("patchouli")
                                .executes(c -> importPatchouli(c, "patchouli"))
                                .then(Commands.argument("namespace", StringArgumentType.word())
                                        .executes(c -> importPatchouli(c, StringArgumentType.getString(c, "namespace")))))
                        .then(Commands.literal("modonomicon")
                                .executes(c -> importModonomicon(c, "modonomicon"))
                                .then(Commands.argument("namespace", StringArgumentType.word())
                                        .executes(c -> importModonomicon(c, StringArgumentType.getString(c, "namespace")))))
                        .then(Commands.literal("guideme")
                                .executes(c -> importGuideme(c, "guideme"))
                                .then(Commands.argument("namespace", StringArgumentType.word())
                                        .executes(c -> importGuideme(c, StringArgumentType.getString(c, "namespace"))))))
                .then(Commands.literal("status").requires(ADMIN).executes(c -> {
                    c.getSource().sendSuccess(() -> Component.literal(ProgressData.chapterCount() + " chapters loaded"), false);
                    return ProgressData.chapterCount();
                }))
                .then(Commands.literal("validate").requires(ADMIN).executes(ProgressCommands::validate))
                .then(Commands.literal("edit").requires(ADMIN)
                        .executes(c -> edit(c, null))
                        .then(Commands.literal("on").executes(c -> edit(c, true)))
                        .then(Commands.literal("off").executes(c -> edit(c, false))))
                .then(Commands.literal("export").requires(ADMIN)
                        .then(Commands.argument("namespace", StringArgumentType.word())
                                .executes(c -> export(c, StringArgumentType.getString(c, "namespace"), false))
                                .then(Commands.literal("force")
                                        .executes(c -> export(c, StringArgumentType.getString(c, "namespace"), true))))));
        PlayerCommands.register(dispatcher);
        AdminCommands.register(dispatcher);
    }

    /** How many of a chapter's problems {@code /kguide validate} prints before pointing at the report. */
    private static final int VALIDATE_LINES_PER_GROUP = 5;

    /**
     * Reports what the pack validation found wrong (ERRORs drop the node; see DATA_MODEL.md "Validation"). Runs the
     * post-start pass first, so tags and the loaded world's registries are answered, then prints counts and the first
     * few problems of each chapter. The full grouped list is in the log and in the world report.
     */
    private static int validate(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        // the command is the on-demand way to see the deeper findings without waiting for the next tick
        ProgressData.refreshAchievability(src.getServer());
        List<ProgressValidator.Problem> problems = new ArrayList<>(ProgressData.problems());
        int errors = ProgressData.errorCount();
        int warnings = ProgressData.warningCount();
        if (problems.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("commands.kuronami_guide.validate.none"), false);
            return 1;
        }
        src.sendSuccess(() -> Component.translatable("commands.kuronami_guide.validate.summary", errors, warnings), false);
        for (Map.Entry<String, List<ProgressValidator.Problem>> e : ProgressData.groups(problems).entrySet()) {
            List<ProgressValidator.Problem> ps = e.getValue();
            int groupErrors = 0;
            for (ProgressValidator.Problem p : ps) {
                if (p.severity() == ProgressValidator.Severity.ERROR) {
                    groupErrors++;
                }
            }
            int groupErrorsFinal = groupErrors;
            int groupWarnings = ps.size() - groupErrors;
            src.sendSuccess(() -> Component.translatable("commands.kuronami_guide.validate.group",
                    e.getKey(), groupErrorsFinal, groupWarnings), false);
            int shown = Math.min(VALIDATE_LINES_PER_GROUP, ps.size());
            for (int i = 0; i < shown; i++) {
                String line = ps.get(i).format();
                src.sendSuccess(() -> Component.translatable("commands.kuronami_guide.validate.problem", line), false);
            }
            if (ps.size() > shown) {
                src.sendSuccess(() -> Component.translatable("commands.kuronami_guide.validate.more", ps.size() - shown), false);
            }
        }
        var report = ProgressData.lastReport();
        if (report != null) {
            src.sendSuccess(() -> Component.translatable("commands.kuronami_guide.validate.report",
                    report.getFileName().toString()), false);
        }
        return Math.max(0, errors);
    }

    /** Turns editing mode on/off for this player; without an argument it toggles. */
    private static int edit(CommandContext<CommandSourceStack> c, Boolean on) {
        CommandSourceStack src = c.getSource();
        net.minecraft.server.level.ServerPlayer player = src.getPlayer();
        if (player == null) {
            src.sendFailure(Component.translatableWithFallback("commands.kuronami_guide.edit.player_only",
                    "Only a player can turn editing mode on or off"));
            return 0;
        }
        boolean state = on == null ? !EditorService.isEditing(player) : on;
        EditorService.setEditing(player, state);
        src.sendSuccess(() -> Component.translatableWithFallback(
                state ? "commands.kuronami_guide.edit.on" : "commands.kuronami_guide.edit.off",
                state ? "Quest editing is on" : "Quest editing is off"), false);
        return state ? 1 : 0;
    }

    /**
     * Writes the validated book as a data pack for one namespace, without enabling it or reloading. This is the way
     * out of the world overlay: what the editor accepted becomes ordinary files an author can keep in a mod or pack.
     * An existing folder is only replaced when the caller adds {@code force}, because {@link ImportOutput#writeTo}
     * deletes the namespace's previous progression files first.
     */
    private static int export(CommandContext<CommandSourceStack> c, String requested, boolean force) {
        CommandSourceStack src = c.getSource();
        String ns = ProgressExport.validNamespace(requested);
        if (ns == null) {
            src.sendFailure(Component.translatableWithFallback("commands.kuronami_guide.export.namespace",
                    "%s is not a valid resource namespace", requested));
            return 0;
        }
        // markdown bodies never travel in the bundle clients receive; the export copy carries them so the
        // written pack keeps its pages (ProgressExport filters them to this namespace)
        com.google.gson.JsonObject exportBundle = ProgressData.mergedBundle();
        com.google.gson.JsonObject exportPages = new com.google.gson.JsonObject();
        ProgressData.pages().forEach(exportPages::addProperty);
        exportBundle.add("pages", exportPages);
        ImportOutput out = ProgressExport.collect(ns, exportBundle, ProgressData.langs(),
                ProgressData.droppedNodes());
        int nodeCount = out.counts.getOrDefault("nodes", 0);
        int dropped = out.counts.getOrDefault("dropped_nodes", 0);
        Path root = src.getServer().getWorldPath(LevelResource.DATAPACK_DIR).resolve(ProgressExport.packFolder(ns));
        try {
            ProgressExport.write(out, root, force);
        } catch (java.nio.file.FileAlreadyExistsException ex) {
            src.sendFailure(Component.translatableWithFallback("commands.kuronami_guide.export.exists",
                    "%s already exists; add force to replace it", root.getFileName()));
            return 0;
        } catch (IOException ex) {
            Constants.LOG.error("Exporting progression data failed", ex);
            src.sendFailure(Component.translatableWithFallback("commands.kuronami_guide.export.failed",
                    "Export failed: %s", ex.getMessage()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatableWithFallback("commands.kuronami_guide.export.done",
                "Exported %s chapters with %s nodes and %s translations to %s (not enabled; review it before turning it on)",
                out.chapters.size(), nodeCount, out.counts.getOrDefault("lang", 0), root.getFileName()), true);
        if (dropped > 0) {
            int count = dropped;
            src.sendSuccess(() -> Component.translatableWithFallback("commands.kuronami_guide.export.dropped",
                    "%s nodes were left out because the validator marked them as ERROR", count)
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        return Math.max(1, nodeCount);
    }

    private static int importFtb(CommandContext<CommandSourceStack> c, String ns) {
        Path quests = ftbQuestsDir();
        if (quests == null) {
            c.getSource().sendFailure(Component.translatableWithFallback("commands.kuronami_guide.import.ftbquests.missing", "No FTB Quests data found in config/ftbquests/quests"));
            return 0;
        }
        String namespace = validNamespace(c.getSource(), ns);
        if (namespace == null) {
            return 0;
        }
        ImportOutput out = new ImportOutput(namespace);
        try {
            FtbQuestsImporter.convert(quests, out);
        } catch (Exception ex) {
            Constants.LOG.error("FTB Quests import failed", ex);
            c.getSource().sendFailure(Component.translatableWithFallback("commands.kuronami_guide.import.failed", "Import failed: %s", ex.getMessage()));
            return 0;
        }
        warnOverlap(c.getSource(), out);
        return finish(c, out, "ftbquests");
    }

    /**
     * Warns when the book just converted is already loaded from another namespace (a kubejs pack, an older import).
     * The import still goes ahead: the author may be replacing that copy on purpose.
     */
    private static void warnOverlap(CommandSourceStack src, ImportOutput out) {
        Map<String, JsonObject> all = new TreeMap<>();
        // what is loaded now, except this namespace's own previous import, which this import replaces
        ChapterOverlap.chaptersOf(ProgressData.mergedBundle()).forEach((k, v) -> {
            if (!k.startsWith(out.namespace + ":")) {
                all.put(k, v);
            }
        });
        out.chapters.forEach((k, v) -> all.put(out.namespace + ":" + k, v));
        for (ChapterOverlap.Overlap o : ChapterOverlap.find(all, out.namespace)) {
            if (!o.namespace().equals(out.namespace)) {
                continue;
            }
            src.sendSuccess(() -> Component.translatableWithFallback("commands.kuronami_guide.import.overlap",
                    "Warning: %s chapters (%s quests) are already loaded from namespace %s, so they will show twice. Remove one copy.",
                    o.chapters(), o.quests(), o.other()).withStyle(ChatFormatting.YELLOW), false);
        }
    }

    /** The FTB Quests quest folder the import reads, also used to find the ids a progress migration needs. */
    static Path ftbQuestsDir() {
        Path game = Services.PLATFORM.getGameDir();
        return Stream.of("config/ftbquests/quests", "defaultconfigs/ftbquests/quests")
                .map(game::resolve).filter(Files::isDirectory).findFirst().orElse(null);
    }

    private static int importPuffish(CommandContext<CommandSourceStack> c, String ns) {
        MinecraftServer server = c.getSource().getServer();
        // categories from data packs (and mods that ship trees) ...
        Map<String, Map<String, JsonElement>> cats = new TreeMap<>();
        for (Map.Entry<Identifier, Resource> e : server.getResourceManager()
                .listResources("puffish_skills/categories", id -> id.getPath().endsWith(".json")).entrySet()) {
            String path = e.getKey().getPath().substring("puffish_skills/categories/".length());
            int slash = path.indexOf('/');
            if (slash < 0) {
                continue;
            }
            String key = e.getKey().getNamespace() + "/" + path.substring(0, slash);
            try (Reader r = e.getValue().openAsReader()) {
                cats.computeIfAbsent(key, k -> new LinkedHashMap<>()).put(path.substring(slash + 1), JsonParser.parseReader(r));
            } catch (Exception ex) {
                Constants.LOG.warn("Skipping unreadable {}: {}", e.getKey(), ex.getMessage());
            }
        }
        // ... and from the config folder (older packs such as Prominence II keep trees there)
        Path cfg = Services.PLATFORM.getGameDir().resolve("config/puffish_skills/categories");
        if (Files.isDirectory(cfg)) {
            try (Stream<Path> dirs = Files.list(cfg)) {
                for (Path d : dirs.filter(Files::isDirectory).toList()) {
                    Map<String, JsonElement> files = cats.computeIfAbsent("config/" + d.getFileName(), k -> new LinkedHashMap<>());
                    try (Stream<Path> fs = Files.list(d)) {
                        for (Path f : fs.filter(p -> p.toString().endsWith(".json")).toList()) {
                            files.put(f.getFileName().toString(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)));
                        }
                    }
                }
            } catch (IOException ex) {
                Constants.LOG.warn("Could not read {}: {}", cfg, ex.getMessage());
            }
        }
        if (cats.isEmpty()) {
            c.getSource().sendFailure(Component.translatableWithFallback("commands.kuronami_guide.import.puffish.missing", "No Pufferfish's Skills categories found"));
            return 0;
        }
        String namespace = validNamespace(c.getSource(), ns);
        if (namespace == null) {
            return 0;
        }
        ImportOutput out = new ImportOutput(namespace);
        PuffishImporter.convertAll(cats, out);
        return finish(c, out, "puffish");
    }

    /** {@code import patchouli}: the book JSON Patchouli ships in a mod's assets, plus any copy in the instance. */
    private static int importPatchouli(CommandContext<CommandSourceStack> c, String ns) {
        Map<String, String> files = new TreeMap<>();
        files.putAll(Services.PLATFORM.readClientAssets("patchouli_books", ".json"));
        readServerFiles(c.getSource().getServer(), "patchouli_books", ".json", files);
        Path game = Services.PLATFORM.getGameDir();
        readDiskFiles(game.resolve("patchouli_books"), "patchouli_books/", ".json", files);
        readDiskFiles(game.resolve("config/patchouli_books"), "patchouli_books/", ".json", files);
        return importBooks(c, ns, files, "patchouli");
    }

    /** {@code import modonomicon}: the book JSON Modonomicon ships as data, plus any copy in the instance. */
    private static int importModonomicon(CommandContext<CommandSourceStack> c, String ns) {
        Map<String, String> files = new TreeMap<>();
        readServerFiles(c.getSource().getServer(), "modonomicon/books", ".json", files);
        Path game = Services.PLATFORM.getGameDir();
        readDiskFiles(game.resolve("modonomicon/books"), "modonomicon/books/", ".json", files);
        readDiskFiles(game.resolve("config/modonomicon/books"), "modonomicon/books/", ".json", files);
        return importBooks(c, ns, files, "modonomicon");
    }

    /** {@code import guideme}: the Markdown guides GuideME ships in assets, plus any copy in the instance. */
    private static int importGuideme(CommandContext<CommandSourceStack> c, String ns) {
        Map<String, String> files = new TreeMap<>();
        files.putAll(Services.PLATFORM.readClientAssets("guides", ".md"));
        readServerFiles(c.getSource().getServer(), "guides", ".md", files);
        Path game = Services.PLATFORM.getGameDir();
        readDiskFiles(game.resolve("guides"), "guides/", ".md", files);
        // a guide book folder given as-is keeps its own relative layout
        readDiskFiles(game.resolve("config/guideme"), "", ".md", files);
        // packs that ship guide pages beside other assets only contribute their guides folder
        Map<String, String> kubejs = new TreeMap<>();
        readDiskFiles(game.resolve("kubejs/assets"), "assets/", ".md", kubejs);
        kubejs.forEach((key, text) -> {
            if (key.contains("/guides/")) {
                files.put(key, text);
            }
        });
        return importBooks(c, ns, files, "guideme");
    }

    /** Converts the collected book files and refuses to touch the data pack when the source had nothing to import. */
    private static int importBooks(CommandContext<CommandSourceStack> c, String ns, Map<String, String> files, String format) {
        if (files.isEmpty()) {
            return missingImport(c, format);
        }
        String namespace = validNamespace(c.getSource(), ns);
        if (namespace == null) {
            return 0;
        }
        ImportOutput out = new ImportOutput(namespace);
        switch (format) {
            case "patchouli" -> PatchouliImporter.convert(files, out);
            case "modonomicon" -> ModonomiconImporter.convert(files, out);
            default -> GuideMeImporter.convert(files, out);
        }
        warnOverlap(c.getSource(), out);
        return finish(c, out, format);
    }

    private static int missingImport(CommandContext<CommandSourceStack> c, String format) {
        String fallback = switch (format) {
            case "ftbquests" -> "No FTB Quests data found in config/ftbquests/quests";
            case "puffish" -> "No Pufferfish's Skills categories found";
            case "patchouli" -> "No Patchouli books found";
            case "modonomicon" -> "No Modonomicon books found";
            default -> "No GuideME guides found";
        };
        c.getSource().sendFailure(Component.translatableWithFallback(
                "commands.kuronami_guide.import." + format + ".missing", fallback));
        return 0;
    }

    /** Data-pack files of a resource folder, keyed {@code data/<namespace>/<path>} so the importers see a pack layout. */
    static void readServerFiles(MinecraftServer server, String folder, String suffix, Map<String, String> files) {
        for (Map.Entry<Identifier, Resource> e : server.getResourceManager()
                .listResources(folder, id -> id.getPath().endsWith(suffix)).entrySet()) {
            Identifier id = e.getKey();
            try (Reader reader = e.getValue().openAsReader()) {
                files.put("data/" + id.getNamespace() + "/" + id.getPath(), readAll(reader));
            } catch (Exception ex) {
                Constants.LOG.warn("Skipping unreadable {}: {}", id, ex.getMessage());
            }
        }
    }

    /**
     * Adds every file under {@code dir} to {@code files} as {@code prefix + relative path}. An absent folder is not an
     * error: most instances ship only some of the importable book formats.
     */
    static void readDiskFiles(Path dir, String prefix, String suffix, Map<String, String> files) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                if (!file.getFileName().toString().endsWith(suffix)) {
                    continue;
                }
                String relative = dir.relativize(file).toString().replace('\\', '/');
                try {
                    files.put(prefix + relative, Files.readString(file, StandardCharsets.UTF_8));
                } catch (IOException ex) {
                    Constants.LOG.warn("Skipping unreadable {}: {}", file, ex.getMessage());
                }
            }
        } catch (IOException ex) {
            Constants.LOG.warn("Could not read {}: {}", dir, ex.getMessage());
        }
    }

    private static String readAll(Reader reader) throws IOException {
        StringBuilder text = new StringBuilder();
        char[] buffer = new char[8192];
        int read;
        while ((read = reader.read(buffer)) >= 0) {
            text.append(buffer, 0, read);
        }
        return text.toString();
    }

    /**
     * Writes a converted source and reloads. A source that produced no chapter and no page is refused, because
     * writing would replace the previous import with an empty one.
     */
    private static int finish(CommandContext<CommandSourceStack> c, ImportOutput out, String format) {
        if (out.chapters.isEmpty() && out.pages.isEmpty()) {
            return missingImport(c, format);
        }
        CommandSourceStack src = c.getSource();
        Path root = src.getServer().getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK_DIR);
        try {
            out.writeV2To(root);
        } catch (IOException ex) {
            Constants.LOG.error("Writing imported data failed", ex);
            src.sendFailure(Component.translatableWithFallback("commands.kuronami_guide.import.failed", "Import failed: %s", ex.getMessage()));
            return 0;
        }
        int nodes = out.counts.getOrDefault("nodes", 0) + out.counts.getOrDefault("skills", 0);
        int chapters = out.counts.getOrDefault("chapters", 0) + out.counts.getOrDefault("skill_categories", 0);
        src.sendSuccess(() -> Component.translatableWithFallback("commands.kuronami_guide.import.done", "Imported %s chapters with %s nodes into the data pack \"kguide_import\" (namespace %s). Reloading.", chapters, nodes, out.namespace), true);
        if (!out.unmapped.isEmpty()) {
            src.sendSuccess(() -> Component.translatableWithFallback("commands.kuronami_guide.import.unmapped", "%s settings could not be carried over:", out.unmapped.size())
                    .withStyle(ChatFormatting.YELLOW), false);
            // the full list is in import_report_<ns>.json; chat shows the most frequent few
            out.unmapped.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(8)
                    .forEach(e -> src.sendSuccess(() -> Component.literal("  " + e.getKey() + " x" + e.getValue()).withStyle(ChatFormatting.GRAY), false));
        }
        // tell the client the reload is coming, so the finished sound lands after the new chapters are drawn
        if (src.getEntity() instanceof ServerPlayer player) {
            Cues.importStart(player);
        }
        // newly written data packs are picked up and enabled by /reload
        src.getServer().getCommands().performPrefixedCommand(src, "reload");
        return Math.max(1, nodes);
    }

    /** The import commands' namespace; an invalid one is reported instead of being silently rewritten. */
    static String validNamespace(CommandSourceStack src, String requested) {
        String ns = ProgressExport.validNamespace(requested);
        if (ns == null) {
            src.sendFailure(Component.translatableWithFallback("commands.kuronami_guide.import.namespace",
                    "%s is not a valid resource namespace", requested));
        }
        return ns;
    }
}
