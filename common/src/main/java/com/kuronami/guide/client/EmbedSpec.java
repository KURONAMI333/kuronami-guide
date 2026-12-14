package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * What one {@code {embed:...}} token asks for, parsed without the game so JUnit and the client share it.
 * A single legacy id ({@code {embed:minecraft:iron_pickaxe}}) is one {@link Kind#RECIPE} entry with the
 * default limit; commas add more entries, a leading {@code #} names an item tag, {@code type:} (or its
 * alias {@code category:}) names a recipe category, and {@code limit=<1..16>} caps how many recipes show.
 */
final class EmbedSpec {

    enum Kind {
        RECIPE, TAG, CATEGORY
    }

    record Entry(Kind kind, String id) {
    }

    static final int DEFAULT_LIMIT = 8;
    static final int MAX_LIMIT = 16;

    private static final Pattern ID = Pattern.compile("(?:[a-z0-9_.-]+:)?[a-z0-9_.-][a-z0-9/._-]*");

    final List<Entry> entries;
    final int limit;

    private EmbedSpec(List<Entry> entries, int limit) {
        this.entries = List.copyOf(entries);
        this.limit = limit;
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    static EmbedSpec parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new EmbedSpec(List.of(), DEFAULT_LIMIT);
        }
        int limit = DEFAULT_LIMIT;
        List<String> tokens = new ArrayList<>();
        for (String token : raw.strip().split("\\s+")) {
            if (token.isEmpty()) {
                continue;
            }
            if (token.startsWith("limit=")) {
                try {
                    limit = Math.max(1, Math.min(MAX_LIMIT, Integer.parseInt(token.substring(6))));
                } catch (NumberFormatException ignored) {
                    // an unparseable limit keeps the current one
                }
                continue;
            }
            tokens.add(token);
        }
        // Spaces are only the separators around a comma or before a limit= option: anywhere else they split one id
        // into two, which is a typo, not a second entry. Refuse the whole token rather than gluing it back together.
        String joined = String.join(" ", tokens);
        for (int i = 0; i < joined.length(); i++) {
            if (joined.charAt(i) != ' ') {
                continue;
            }
            boolean byComma = (i > 0 && joined.charAt(i - 1) == ',')
                    || (i + 1 < joined.length() && joined.charAt(i + 1) == ',');
            if (!byComma) {
                return new EmbedSpec(List.of(), limit);
            }
        }
        List<Entry> entries = new ArrayList<>();
        for (String piece : joined.split(",")) {
            String part = piece.strip();
            if (part.isEmpty()) {
                continue;
            }
            Entry entry = entryOf(part);
            if (entry != null && !entries.contains(entry)) {
                entries.add(entry);
            }
        }
        return new EmbedSpec(entries, limit);
    }

    private static Entry entryOf(String part) {
        if (part.startsWith("#")) {
            String id = part.substring(1);
            return validId(id) ? new Entry(Kind.TAG, id) : null;
        }
        if (part.startsWith("type:")) {
            String id = part.substring(5);
            return validId(id) ? new Entry(Kind.CATEGORY, id) : null;
        }
        if (part.startsWith("category:")) {
            String id = part.substring(9);
            return validId(id) ? new Entry(Kind.CATEGORY, id) : null;
        }
        return validId(part) ? new Entry(Kind.RECIPE, part) : null;
    }

    /** The token text for this spec: the bare id for the legacy single-recipe form, else the written forms. */
    String canonical() {
        if (entries.size() == 1 && entries.get(0).kind() == Kind.RECIPE && limit == DEFAULT_LIMIT) {
            return entries.get(0).id();
        }
        StringBuilder text = new StringBuilder();
        for (Entry entry : entries) {
            if (text.length() > 0) {
                text.append(',');
            }
            switch (entry.kind()) {
                case TAG -> text.append('#').append(entry.id());
                case CATEGORY -> text.append("type:").append(entry.id());
                case RECIPE -> text.append(entry.id());
            }
        }
        if (limit != DEFAULT_LIMIT) {
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append("limit=").append(limit);
        }
        return text.toString();
    }
}
