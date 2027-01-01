package com.kuronami.guide.client;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Function;

/**
 * Item ids a guide page mentions, so pressing G over one of them can open that page. The recipe resolver is injected:
 * parsing the description needs no Minecraft classes, so the token side is testable without a game.
 */
final class GuideItems {

    private GuideItems() {
    }

    /** Item specs in description order: literal {@code {item:}} ids and the items of each {@code {embed:}} recipe. */
    static List<String> items(String description, Function<String, Collection<String>> recipeItems) {
        if (description == null || description.isEmpty()) {
            return List.of();
        }
        return itemsFromLines(FtbText.descriptionLines(description), recipeItems);
    }

    /** The same list from the lines a model built, so a sync never parses the description again. */
    static List<String> itemsFromLines(List<FtbText.Line> lines, Function<String, Collection<String>> recipeItems) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (FtbText.Line line : lines) {
            for (FtbText.Token token : line.tokens()) {
                if (token.kind() == FtbText.Token.Kind.ITEM || token.kind() == FtbText.Token.Kind.ITEM_NAME) {
                    // a #tag item names no single item for the G key; the screen resolves it when drawn
                    if (!token.target().isEmpty() && !token.target().startsWith("#")) {
                        out.add(token.target());
                    }
                } else if (token.kind() == FtbText.Token.Kind.RECIPE_EMBED && recipeItems != null) {
                    for (String id : recipeItems.apply(token.target())) {
                        if (id != null && !id.isEmpty()) {
                            out.add(id);
                        }
                    }
                }
            }
        }
        return List.copyOf(out);
    }

    /** One description's item ids split by the role they play on the page. */
    record Categorized(List<String> primary, List<String> featured, List<String> mentioned) {
    }

    /**
     * Splits a description's item tokens by how strong the page's claim on the item is: a {@code {spotlight:}}
     * names the page's own subject (primary); an {@code {item_grid:}} or the items of an {@code {embed:}} recipe
     * show it on the page (featured); a plain {@code {item:}} or {@code {item_name:}} is a passing mention
     * (mentioned). Tags name no single item and are dropped, and a grid's {@code *count} suffix is not part of
     * the id.
     */
    static Categorized categorize(List<FtbText.Line> lines, Function<String, Collection<String>> recipeItems) {
        LinkedHashSet<String> primary = new LinkedHashSet<>();
        LinkedHashSet<String> featured = new LinkedHashSet<>();
        LinkedHashSet<String> mentioned = new LinkedHashSet<>();
        for (FtbText.Line line : lines) {
            for (FtbText.Token token : line.tokens()) {
                switch (token.kind()) {
                    case SPOTLIGHT -> addSpecs(primary, token.target(), false);
                    case ITEM_GRID -> addSpecs(featured, token.target(), true);
                    case RECIPE_EMBED -> {
                        if (recipeItems != null) {
                            for (String id : recipeItems.apply(token.target())) {
                                if (id != null && !id.isEmpty()) {
                                    featured.add(id);
                                }
                            }
                        }
                    }
                    case ITEM, ITEM_NAME -> {
                        if (!token.target().isEmpty() && !token.target().startsWith("#")) {
                            mentioned.add(token.target());
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        return new Categorized(List.copyOf(primary), List.copyOf(featured), List.copyOf(mentioned));
    }

    /** Adds one token's comma-joined specs, dropping tags and blanks; grids carry an {@code id*count} suffix. */
    private static void addSpecs(LinkedHashSet<String> out, String target, boolean stripCount) {
        if (target == null || target.isEmpty()) {
            return;
        }
        for (String piece : target.split(",")) {
            String spec = piece.strip();
            if (stripCount) {
                int star = spec.lastIndexOf('*');
                if (star > 0) {
                    spec = spec.substring(0, star).strip();
                }
            }
            if (!spec.isEmpty() && !spec.startsWith("#")) {
                out.add(spec);
            }
        }
    }

    /** Which member of a {@code size}-member tag shows at {@code millis}: one step a second, wrapping. */
    static int tagIndex(long millis, int size) {
        return size <= 0 ? 0 : (int) ((millis / 1000L) % size);
    }

    /** Whether {@code target} references an item tag ({@code #ns:path}). */
    static boolean isTagRef(String target) {
        return target != null && target.length() > 1 && target.charAt(0) == '#';
    }
}
