package com.kuronami.questtree.importer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes a page in the frontmatter format {@link com.kuronami.guide.data.FrontmatterParser} reads.
 * <p>
 * The format has no escaping of its own: a line whose text is exactly {@code ---} closes the block, a colon followed by
 * whitespace separates a key from its value, and an unquoted value keeps its text verbatim. String scalars are therefore
 * written as JSON strings (which escape quotes, backslashes, newlines and any {@code ---}), arrays and objects as compact
 * JSON. That makes every page this writes parse back without a problem, including translated text that contains
 * punctuation the source format uses as syntax.
 * <p>
 * Keys stay unquoted: the parser does not strip quotes from a top-level key, so a key must already be safe to write.
 * Importers build their own keys from item ids, so a key that cannot be written is a programming error and is refused
 * instead of producing a page the reader would reject later.
 */
public final class FrontmatterWriter {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private FrontmatterWriter() {
    }

    /** The complete page (fence, fields, fence, body) as it is stored under {@code pages/<chapter>/<id>.md}. */
    public static String render(JsonObject meta, String body) {
        StringBuilder out = new StringBuilder();
        out.append("---\n");
        if (meta != null) {
            for (var field : meta.entrySet()) {
                String key = field.getKey();
                if (!safeKey(key)) {
                    throw new IllegalArgumentException("frontmatter key cannot be written unquoted: '" + key + "'");
                }
                out.append(key).append(": ").append(value(field.getValue())).append('\n');
            }
        }
        out.append("---\n");
        String text = body == null ? "" : body.strip();
        if (!text.isEmpty()) {
            out.append('\n').append(text).append('\n');
        }
        return out.toString();
    }

    public static void write(Path file, JsonObject meta, String body) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, render(meta, body), StandardCharsets.UTF_8);
    }

    private static boolean safeKey(String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '.' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static String value(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "null";
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isString()) {
                return GSON.toJson(primitive);
            }
        }
        return GSON.toJson(element);
    }
}
