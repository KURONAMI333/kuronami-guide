package com.kuronami.guide.data;

import com.google.gson.JsonObject;

public record ValueDecl(String name, Owner owner, double start, Double max, JsonObject raw) {

    public enum Owner {
        PLAYER, TEAM, WORLD;

        public static Owner parse(String text) {
            if (text == null) {
                return PLAYER;
            }
            return switch (text.toLowerCase(java.util.Locale.ROOT)) {
                case "team" -> TEAM;
                case "world" -> WORLD;
                default -> PLAYER;
            };
        }
    }

    public static ValueDecl of(String name, JsonObject json) {
        if (json == null) {
            return new ValueDecl(name, Owner.PLAYER, 0, null, new JsonObject());
        }
        Long start = JsonHelp.number(json, "start");
        Long max = JsonHelp.number(json, "max");
        return new ValueDecl(name, Owner.parse(JsonHelp.str(json, "owner")),
                start == null ? 0 : start.doubleValue(), max == null ? null : max.doubleValue(), json);
    }

    public static ValueDecl implicitTeam(String name) {
        return new ValueDecl(name, Owner.TEAM, 0, null, new JsonObject());
    }

    public ValueDecl withOwner(Owner newOwner) {
        return new ValueDecl(name, newOwner, start, max, raw);
    }
}
