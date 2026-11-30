package com.kuronami.guide.data;

import com.google.gson.JsonObject;

import java.util.List;

public record Stage(int index, Condition opens, List<JsonObject> tasks, List<JsonObject> cost,
                    List<JsonObject> rewards, String page, String summary, Lifetime lifetime, JsonObject raw) {
}
