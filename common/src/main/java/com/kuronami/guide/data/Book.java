package com.kuronami.guide.data;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;

public record Book(String id, String namespace, String name, JsonObject icon, String order,
                   Map<String, ValueDecl> values, Features features, JsonObject settings,
                   List<String> chapters, boolean implicit, JsonObject raw) {
}
