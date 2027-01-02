package com.kuronami.guide.scene;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A guide scene as written in {@code assets/<ns>/kuronami_guide/scenes/<scene>.json}: the blocks of the stage and the
 * steps that play on it. Parsing only checks the shape; block states, sounds and colours are resolved when the scene
 * is built on the client, where the registries exist.
 *
 * <pre>{@code
 * {
 *   "title": "...", "size": 5, "scale": 1.0, "height": 170,
 *   "structure": "mymod:machines/press",
 *   "blocks": [ {"pos": [2,1,2], "state": "minecraft:piston[facing=up]"},
 *               {"from": [0,0,0], "to": [4,0,4], "state": "minecraft:smooth_stone"} ],
 *   "steps": [ {"type": "show_base"}, {"type": "wait", "ticks": 10},
 *              {"type": "show", "from": [2,1,2], "to": [2,1,2], "side": "down"},
 *              {"type": "text", "text": "...", "at": [2,1,2], "ticks": 60, "keyframe": true},
 *              {"type": "sound", "sound": "minecraft:block.piston.extend"} ]
 * }
 * }</pre>
 *
 * <p>{@code structure} is optional: {@code ns:path} names {@code assets/<ns>/kuronami_guide/structures/<path>.nbt}.
 * A scene may consist of the structure alone; {@code blocks} (and {@code set_block} steps) are laid over it.
 */
public record SceneSpec(String title, int size, float scale, int height, List<Fill> blocks, List<Step> steps,
                        boolean staticView, float yaw, float pitch, String structure, String projection,
                        List<Annotation> annotations, Boolean controls, Boolean materials, Boolean layers,
                        Boolean reset, Boolean tooltip, Boolean rotate, Boolean expand,
                        String annotationStyle) {

    public SceneSpec {
        projection = projection == null || projection.isBlank() ? "default" : projection;
        annotations = annotations == null ? List.of() : List.copyOf(annotations);
        annotationStyle = AnnotationPinLayout.normalizeStyle(annotationStyle);
    }

    /** A scene without an explicit {@code annotation_style} key, as every scene before v4.0.0. */
    public SceneSpec(String title, int size, float scale, int height, List<Fill> blocks, List<Step> steps,
                     boolean staticView, float yaw, float pitch, String structure, String projection,
                     List<Annotation> annotations, Boolean controls, Boolean materials, Boolean layers,
                     Boolean reset, Boolean tooltip, Boolean rotate, Boolean expand) {
        this(title, size, scale, height, blocks, steps, staticView, yaw, pitch, structure, projection,
                annotations, controls, materials, layers, reset, tooltip, rotate, expand, "pins");
    }

    /** A scene without a {@code structure} key, as every scene written before that key existed. */
    public SceneSpec(String title, int size, float scale, int height, List<Fill> blocks, List<Step> steps,
                     boolean staticView, float yaw, float pitch) {
        this(title, size, scale, height, blocks, steps, staticView, yaw, pitch, "", "default", List.of(),
                null, null, null, null, null, null, null);
    }

    /** A scene without a {@code projection} or {@code annotations} key, as every scene before they existed. */
    public SceneSpec(String title, int size, float scale, int height, List<Fill> blocks, List<Step> steps,
                     boolean staticView, float yaw, float pitch, String structure) {
        this(title, size, scale, height, blocks, steps, staticView, yaw, pitch, structure, "default", List.of(),
                null, null, null, null, null, null, null);
    }

    /** A scene without the per-scene switch keys, as every scene before they existed. */
    public SceneSpec(String title, int size, float scale, int height, List<Fill> blocks, List<Step> steps,
                     boolean staticView, float yaw, float pitch, String structure, String projection,
                     List<Annotation> annotations) {
        this(title, size, scale, height, blocks, steps, staticView, yaw, pitch, structure, projection,
                annotations, null, null, null, null, null, null, null);
    }

    /** Whether this scene asks for the isometric opening view (yaw -45, pitch -35.264 before the written offsets). */
    public boolean isIsometric() {
        return "isometric".equals(projection);
    }

    /** The opening yaw: the projection's base angle plus the scene's written {@code yaw} offset. */
    public float initialYaw() {
        return isIsometric() ? -45f + yaw : -35f + yaw;
    }

    /** The opening pitch: the projection's base angle plus the scene's written {@code pitch} offset. */
    public float initialPitch() {
        return isIsometric() ? -35.264f + pitch : -30f + pitch;
    }

    /** Whether a {@code structure} names the {@code .nbt} this scene starts from. */
    public boolean hasStructure() {
        return structure != null && !structure.isEmpty();
    }

    /** A diagram with no steps (or {@code "static": true}) stands finished from the first frame instead of playing. */
    public boolean isStatic() {
        return staticView || steps.isEmpty();
    }
    /** Blocks are placed on the render thread when the page first draws, so a careless fill must not freeze the game. */
    public static final int MAX_BLOCKS = 8192;
    /** Cap on parsed steps, so a careless scene file cannot make the page walk an unbounded list. */
    public static final int MAX_STEPS = 512;
    /** Cap on parsed annotations, so a careless scene file cannot make the page draw an unbounded list. */
    public static final int MAX_ANNOTATIONS = 64;
    /** The colour a box annotation takes when the scene names none. */
    public static final String DEFAULT_ANNOTATION_COLOR = "#5ec4ff";

    /** Frame height on the page when the scene does not give one. */
    public static final int DEFAULT_HEIGHT = 170;
    public static final int MIN_HEIGHT = 80;
    public static final int MAX_HEIGHT = 320;

    /** A block coordinate in the scene, the base plate's corner at 0,0,0. */
    public record Pos(int x, int y, int z) {
    }

    /** A box of blocks, {@code from} and {@code to} inclusive in any order. One block is a box of one. */
    public record Area(Pos from, Pos to) {
        public Pos min() {
            return new Pos(Math.min(from.x, to.x), Math.min(from.y, to.y), Math.min(from.z, to.z));
        }

        public Pos max() {
            return new Pos(Math.max(from.x, to.x), Math.max(from.y, to.y), Math.max(from.z, to.z));
        }
    }

    /** The stage's blocks before the scene plays: {@code state} is a block state string. */
    public record Fill(Area area, String state) {
    }

    /** One step of the scene, played in order. */
    public sealed interface Step permits ShowBase, Show, Hide, Wait, Text, Keyframe, RotateCamera, SetBlock, Sound,
            Outline, Redstone {
    }

    /** The base plate rises into view (layer y=0 across the plate). */
    public record ShowBase() implements Step {
    }

    /** Blocks of {@code area} fade in, sliding from {@code side}. */
    public record Show(Area area, String side) implements Step {
    }

    /** Blocks of {@code area} fade out toward {@code side}. */
    public record Hide(Area area, String side) implements Step {
    }

    /** Nothing new happens for {@code ticks}; the steps after it wait. */
    public record Wait(int ticks) implements Step {
    }

    /**
     * A caption for {@code ticks}. With {@code at} it points at that block, otherwise it floats at the top. The text is
     * a translation key when one exists, otherwise shown as written. Starting a caption does not hold the steps after it.
     */
    public record Text(String text, int ticks, Pos at, String color, boolean keyframe) implements Step {
    }

    /** A point the back and next buttons jump to. */
    public record Keyframe() implements Step {
    }

    /** The camera turns around the stage by {@code degrees}. */
    public record RotateCamera(float degrees) implements Step {
    }

    /** Blocks of {@code area} change to {@code state} in place. */
    public record SetBlock(Area area, String state) implements Step {
    }

    /** A sound plays to the reader (not placed in the scene). */
    public record Sound(String sound, float volume, float pitch) implements Step {
    }

    /** A coloured outline around {@code area} for {@code ticks}. */
    public record Outline(Area area, String color, int ticks) implements Step {
    }

    /** Redstone power of the blocks in {@code area} flips (levers, lamps, pistons' sources and the like). */
    public record Redstone(Area area) implements Step {
    }

    /** One annotation drawn over the finished scene, in scene coordinates (doubles, block units). */
    public sealed interface Annotation permits BoxAnnotation, LineAnnotation, DiamondAnnotation {
    }

    /** A point in scene coordinates, in block units. */
    public record Pt(double x, double y, double z) {
    }

    /**
     * A coloured frame around the box from {@code from} to {@code to}. {@code color} is {@code #RRGGBB} (default
     * {@link #DEFAULT_ANNOTATION_COLOR}; when {@code useThemeColor} is true the renderer uses the active theme accent);
     * {@code label} shows as bold heading above {@code tooltip}/{@code text} on hover.
     */
    public record BoxAnnotation(Pt from, Pt to, String color, String tooltip, String text, String label,
                                boolean useThemeColor) implements Annotation {
        public BoxAnnotation {
            color = color == null || color.isBlank() ? DEFAULT_ANNOTATION_COLOR : color;
            tooltip = tooltip == null ? "" : tooltip;
            text = text == null ? "" : text;
            label = label == null ? "" : label;
        }

        public BoxAnnotation(Pt from, Pt to, String color, String tooltip, String text) {
            this(from, to, color, tooltip, text, "", false);
        }

        /** The hover words: combines {@code label} and {@code tooltip}/{@code text} with a newline when both exist. */
        public String hoverText() {
            String body = !tooltip.isEmpty() ? tooltip : text;
            if (!label.isEmpty() && !body.isEmpty()) {
                return label + "\n" + body;
            }
            return !label.isEmpty() ? label : body;
        }
    }

    /** A coloured line between {@code from} and {@code to}, with an optional hover tip. */
    public record LineAnnotation(Pt from, Pt to, String color, String tooltip, String text) implements Annotation {
        public LineAnnotation {
            color = color == null || color.isBlank() ? DEFAULT_ANNOTATION_COLOR : color;
            tooltip = tooltip == null ? "" : tooltip;
            text = text == null ? "" : text;
        }

        /** The hover words: the tooltip when written, else the text, else nothing. */
        public String hoverText() {
            return !tooltip.isEmpty() ? tooltip : text;
        }
    }

    /** A diamond marker at {@code pos}, with an optional hover tip. */
    public record DiamondAnnotation(Pt pos, String color, String tooltip, String text) implements Annotation {
        public DiamondAnnotation {
            color = color == null || color.isBlank() ? DEFAULT_ANNOTATION_COLOR : color;
            tooltip = tooltip == null ? "" : tooltip;
            text = text == null ? "" : text;
        }

        /** The hover words: the tooltip when written, else the text, else nothing. */
        public String hoverText() {
            return !tooltip.isEmpty() ? tooltip : text;
        }
    }

    static final Set<String> SIDES = Set.of("down", "up", "north", "south", "west", "east");

    /** What a parse found: the scene, or why it could not be read. */
    public record Result(SceneSpec spec, List<String> errors) {
        public boolean ok() {
            return spec != null;
        }
    }

    public static Result parse(String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return new Result(null, List.of("the scene must be a JSON object"));
            }
            return parse(root.getAsJsonObject());
        } catch (JsonParseException | IllegalStateException e) {
            return new Result(null, List.of("not valid JSON: " + e.getMessage()));
        }
    }

    /**
     * Reads a scene. A broken block or step is reported and left out so the rest still plays; the scene itself is
     * refused only when nothing would be drawn.
     */
    public static Result parse(JsonObject o) {
        List<String> errors = new ArrayList<>();
        String title = string(o, "title", "");
        List<Fill> blocks = new ArrayList<>();
        JsonArray arr = array(o, "blocks");
        long placed = 0;
        for (int i = 0; i < arr.size(); i++) {
            String where = "blocks[" + i + "]";
            if (!arr.get(i).isJsonObject()) {
                errors.add(where + ": not an object");
                continue;
            }
            JsonObject b = arr.get(i).getAsJsonObject();
            Area area = area(b, where, errors);
            String state = string(b, "state", "");
            if (state.isEmpty()) {
                errors.add(where + ": missing state");
                continue;
            }
            if (area != null) {
                long cells = cells(area);
                if (placed + cells > MAX_BLOCKS) {
                    errors.add(where + ": the scene would place more than " + MAX_BLOCKS + " blocks");
                    continue;
                }
                placed += cells;
                blocks.add(new Fill(area, state));
            }
        }
        String structure = "";
        if (o.has("structure")) {
            String raw = string(o, "structure", "");
            if (!validStructureId(raw)) {
                errors.add("structure: invalid structure id '" + raw + "'");
            } else {
                structure = raw;
            }
        }
        if (blocks.isEmpty() && structure.isEmpty()) {
            errors.add("the scene has no blocks");
            return new Result(null, errors);
        }
        int maxX = 0;
        int maxZ = 0;
        for (Fill f : blocks) {
            maxX = Math.max(maxX, f.area().max().x());
            maxZ = Math.max(maxZ, f.area().max().z());
        }
        int size = clampInt(o, "size", Math.max(maxX, maxZ) + 1, 1, 64);
        float scale = (float) Math.max(0.1, Math.min(4.0, number(o, "scale", 1.0)));
        int height = clampInt(o, "height", DEFAULT_HEIGHT, MIN_HEIGHT, MAX_HEIGHT);

        List<Step> steps = new ArrayList<>();
        JsonArray st = array(o, "steps");
        // set_block steps place blocks on the render thread like the fills do, so they share the same budget
        // (2026-12-09 review C1); the structure's own cells are unknown here and are budgeted again at build time
        for (int i = 0; i < st.size(); i++) {
            String where = "steps[" + i + "]";
            if (steps.size() >= MAX_STEPS) {
                errors.add(where + ": the scene has more than " + MAX_STEPS + " steps; the rest are left out");
                break;
            }
            if (!st.get(i).isJsonObject()) {
                errors.add(where + ": not an object");
                continue;
            }
            Step step = step(st.get(i).getAsJsonObject(), where, errors);
            if (step instanceof SetBlock set) {
                long cells = cells(set.area());
                if (placed + cells > MAX_BLOCKS) {
                    errors.add(where + ": the scene would place more than " + MAX_BLOCKS + " blocks");
                    continue;
                }
                placed += cells;
            }
            if (step != null) {
                steps.add(step);
            }
        }
        boolean staticView = o.has("static") && o.get("static").isJsonPrimitive() && o.get("static").getAsBoolean();
        float yaw = (float) Math.max(-360, Math.min(360, number(o, "yaw", 0)));
        float pitch = (float) Math.max(-89, Math.min(89, number(o, "pitch", 0)));
        String projection = string(o, "projection", "default").strip().toLowerCase(Locale.ROOT);
        if (!projection.equals("default") && !projection.equals("isometric") && !projection.equals("perspective")) {
            errors.add("projection: unknown projection '" + projection + "' (default, isometric or perspective)");
            projection = "default";
        }
        List<Annotation> annotations = new ArrayList<>();
        JsonArray ann = array(o, "annotations");
        for (int i = 0; i < ann.size(); i++) {
            String where = "annotations[" + i + "]";
            if (annotations.size() >= MAX_ANNOTATIONS) {
                errors.add(where + ": the scene has more than " + MAX_ANNOTATIONS + " annotations; the rest are left out");
                break;
            }
            if (!ann.get(i).isJsonObject()) {
                errors.add(where + ": not an object");
                continue;
            }
            Annotation parsed = annotation(ann.get(i).getAsJsonObject(), where, errors);
            if (parsed != null) {
                annotations.add(parsed);
            }
        }
        String annotationStyle = string(o, "annotation_style", "pins").strip().toLowerCase(Locale.ROOT);
        if (!annotationStyle.equals("pins") && !annotationStyle.equals("wireframe") && !annotationStyle.equals("hidden")) {
            errors.add("annotation_style: unknown style '" + annotationStyle + "' (pins, wireframe or hidden)");
            annotationStyle = "pins";
        }
        return new Result(new SceneSpec(title, size, scale, height, List.copyOf(blocks), List.copyOf(steps),
                staticView, yaw, pitch, structure, projection, annotations,
                boolOrNull(o, "controls"), boolOrNull(o, "materials"), boolOrNull(o, "layers"),
                boolOrNull(o, "reset"), boolOrNull(o, "tooltip"), boolOrNull(o, "rotate"),
                boolOrNull(o, "expand"), annotationStyle), errors);
    }

    /**
     * Whether {@code raw} is an {@code ns:path} id under the same character rules a resource location uses
     * (lowercase letters, digits and {@code ._-} in the namespace; the path also allows {@code /}), naming a
     * template file without its {@code .nbt} suffix. Checked by hand so parsing stays free of registry types.
     */
    private static boolean validStructureId(String raw) {
        int colon = raw.indexOf(':');
        if (colon <= 0 || colon != raw.lastIndexOf(':')) {
            return false;
        }
        String path = raw.substring(colon + 1);
        if (path.isEmpty() || path.endsWith("/") || path.endsWith(".nbt") || path.contains("..")) {
            return false;
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-'
                    || c == ':' || (c == '/' && i > colon);
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static Step step(JsonObject s, String where, List<String> errors) {
        String type = string(s, "type", "").toLowerCase(Locale.ROOT);
        switch (type) {
            case "show_base":
                return new ShowBase();
            case "show": {
                Area a = area(s, where, errors);
                return a == null ? null : new Show(a, side(s, "down", where, errors));
            }
            case "hide": {
                Area a = area(s, where, errors);
                return a == null ? null : new Hide(a, side(s, "up", where, errors));
            }
            case "wait":
                return new Wait(clampInt(s, "ticks", 20, 0, 20 * 60));
            case "text": {
                String text = string(s, "text", "");
                if (text.isEmpty()) {
                    errors.add(where + ": text without text");
                    return null;
                }
                Pos at = s.has("at") ? pos(s.get("at"), where + ".at", errors) : null;
                return new Text(text, clampInt(s, "ticks", 60, 1, 20 * 60), at, string(s, "color", "white"),
                        s.has("keyframe") && s.get("keyframe").isJsonPrimitive() && s.get("keyframe").getAsBoolean());
            }
            case "keyframe":
                return new Keyframe();
            case "rotate_camera":
                return new RotateCamera((float) number(s, "degrees", 90));
            case "set_block": {
                Area a = area(s, where, errors);
                String state = string(s, "state", "");
                if (state.isEmpty()) {
                    errors.add(where + ": missing state");
                    return null;
                }
                return a == null ? null : new SetBlock(a, state);
            }
            case "sound": {
                String sound = string(s, "sound", "");
                if (sound.isEmpty()) {
                    errors.add(where + ": missing sound");
                    return null;
                }
                return new Sound(sound, (float) Math.max(0, Math.min(4, number(s, "volume", 1))),
                        (float) Math.max(0.5, Math.min(2, number(s, "pitch", 1))));
            }
            case "outline": {
                Area a = area(s, where, errors);
                return a == null ? null : new Outline(a, string(s, "color", "green"), clampInt(s, "ticks", 60, 1, 20 * 60));
            }
            case "redstone": {
                Area a = area(s, where, errors);
                return a == null ? null : new Redstone(a);
            }
            default:
                errors.add(where + ": unknown type '" + type + "'");
                return null;
        }
    }

    private static Annotation annotation(JsonObject a, String where, List<String> errors) {
        String rawType = string(a, "type", "").strip().toLowerCase(Locale.ROOT);
        String type = rawType.isEmpty() && (a.has("pos") || (a.has("from") && a.has("to"))) ? "box" : rawType;
        boolean hasExplicitColor = a.has("color") && !string(a, "color", "").isBlank();
        String color = hasExplicitColor ? string(a, "color", DEFAULT_ANNOTATION_COLOR) : DEFAULT_ANNOTATION_COLOR;
        if (hasExplicitColor && !validColor(color)) {
            errors.add(where + ": color must be #RRGGBB or #AARRGGBB");
            return null;
        }
        String label = string(a, "label", "");
        String tooltip = string(a, "tooltip", "");
        String text = string(a, "text", "");
        switch (type) {
            case "box": {
                if (a.has("pos") && !a.has("from") && !a.has("to")) {
                    Pt p = pt(a.get("pos"), where + ".pos", errors);
                    if (p == null) {
                        return null;
                    }
                    Pt to = new Pt(p.x() + 1.0, p.y() + 1.0, p.z() + 1.0);
                    return new BoxAnnotation(p, to, color, tooltip, text, label, !hasExplicitColor);
                }
                Pt from = pt(a.get("from"), where + ".from", errors);
                Pt to = pt(a.get("to"), where + ".to", errors);
                return from == null || to == null ? null
                        : new BoxAnnotation(from, to, color, tooltip, text, label, !hasExplicitColor);
            }
            case "line": {
                Pt from = pt(a.get("from"), where + ".from", errors);
                Pt to = pt(a.get("to"), where + ".to", errors);
                return from == null || to == null ? null : new LineAnnotation(from, to, color, tooltip, text);
            }
            case "diamond": {
                Pt at = pt(a.has("pos") ? a.get("pos") : a.get("at"), where + ".pos", errors);
                return at == null ? null : new DiamondAnnotation(at, color, tooltip, text);
            }
            default:
                errors.add(where + ": unknown annotation type '" + type + "'");
                return null;
        }
    }

    private static boolean validColor(String color) {
        if (color == null || !color.startsWith("#")) {
            return false;
        }
        String hex = color.substring(1);
        if (hex.length() != 6 && hex.length() != 8) {
            return false;
        }
        for (int i = 0; i < hex.length(); i++) {
            char c = hex.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static Pt pt(JsonElement e, String where, List<String> errors) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 3) {
            errors.add(where + ": must be [x, y, z]");
            return null;
        }
        JsonArray a = e.getAsJsonArray();
        try {
            double x = a.get(0).getAsDouble();
            double y = a.get(1).getAsDouble();
            double z = a.get(2).getAsDouble();
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || Math.abs(x) > 512 || Math.abs(z) > 512 || y < -64 || y > 512) {
                errors.add(where + ": outside the stage");
                return null;
            }
            return new Pt(x, y, z);
        } catch (NumberFormatException | UnsupportedOperationException | IllegalStateException notNumber) {
            errors.add(where + ": must be numbers");
            return null;
        }
    }

    /** How many cells a box covers. */
    static long cells(Area area) {
        return (long) (area.max().x() - area.min().x() + 1)
                * (area.max().y() - area.min().y() + 1) * (area.max().z() - area.min().z() + 1);
    }

    /** {@code pos} for one block, or {@code from} and {@code to} for a box. */
    private static Area area(JsonObject o, String where, List<String> errors) {
        if (o.has("pos")) {
            Pos p = pos(o.get("pos"), where + ".pos", errors);
            return p == null ? null : new Area(p, p);
        }
        if (o.has("from") && o.has("to")) {
            Pos a = pos(o.get("from"), where + ".from", errors);
            Pos b = pos(o.get("to"), where + ".to", errors);
            return a == null || b == null ? null : new Area(a, b);
        }
        errors.add(where + ": needs pos, or from and to");
        return null;
    }

    private static Pos pos(JsonElement e, String where, List<String> errors) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 3) {
            errors.add(where + ": must be [x, y, z]");
            return null;
        }
        JsonArray a = e.getAsJsonArray();
        try {
            int x = a.get(0).getAsInt();
            int y = a.get(1).getAsInt();
            int z = a.get(2).getAsInt();
            if (Math.abs(x) > 64 || Math.abs(z) > 64 || y < 0 || y > 64) {
                errors.add(where + ": outside the stage (x and z within 64, y 0 to 64)");
                return null;
            }
            return new Pos(x, y, z);
        } catch (NumberFormatException | UnsupportedOperationException | IllegalStateException notInt) {
            errors.add(where + ": must be whole numbers");
            return null;
        }
    }

    private static String side(JsonObject o, String fallback, String where, List<String> errors) {
        String side = string(o, "side", fallback).toLowerCase(Locale.ROOT);
        if (!SIDES.contains(side)) {
            errors.add(where + ": side must be one of " + SIDES);
            return fallback;
        }
        return side;
    }

    private static JsonArray array(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject o, String key, String fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    private static double number(JsonObject o, String key, double fallback) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        return e.getAsDouble();
    }

    private static int clampInt(JsonObject o, String key, int fallback, int min, int max) {
        return (int) Math.max(min, Math.min(max, Math.round(number(o, key, fallback))));
    }

    private static Boolean boolOrNull(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
            return null;
        }
        return e.getAsBoolean();
    }
}
