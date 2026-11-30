package com.kuronami.guide.data;

import java.util.Map;

public record GuideData(Map<String, Book> books, Map<String, Chapter> chapters, Map<String, Item> items,
                        Map<String, Source> sources) {

    public record Source(String file, String rawText) {
    }

    public Item item(String key) {
        return items.get(key);
    }
}
