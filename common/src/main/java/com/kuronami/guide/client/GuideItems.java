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
                if (token.kind() == FtbText.Token.Kind.ITEM) {
                    if (!token.target().isEmpty()) {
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
}
