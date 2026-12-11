package com.kuronami.guide.data;

import com.google.gson.JsonObject;

import java.util.List;

public record Item(String id, String key, String chapterId, String namespace, JsonObject raw,
                   Condition visible, List<Stage> stages, Features features, boolean shared) {
}
