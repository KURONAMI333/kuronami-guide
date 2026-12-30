package com.kuronami.guide.data;

import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public record Item(String id, String key, String chapterId, String namespace, JsonObject raw,
                   Condition visible, List<Stage> stages, Features features, boolean shared,
                   @Nullable Condition reachedWhen) {

    /** The form before {@code reached_when} existed: no soft-progress marker. */
    public Item(String id, String key, String chapterId, String namespace, JsonObject raw,
                Condition visible, List<Stage> stages, Features features, boolean shared) {
        this(id, key, chapterId, namespace, raw, visible, stages, features, shared, null);
    }
}
