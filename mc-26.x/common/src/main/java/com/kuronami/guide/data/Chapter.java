package com.kuronami.guide.data;

import com.google.gson.JsonObject;

import java.util.Map;

public record Chapter(String id, String namespace, String name, String bookId, String layout,
                      JsonObject raw, Features features, Map<String, Item> items) {
}
