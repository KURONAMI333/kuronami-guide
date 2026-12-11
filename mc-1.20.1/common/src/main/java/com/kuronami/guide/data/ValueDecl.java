package com.kuronami.guide.data;

import com.google.gson.JsonObject;

public record ValueDecl(String name, Owner owner, double start, Double max, PointsDecl points, JsonObject raw) {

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
            return new ValueDecl(name, Owner.PLAYER, 0, null, null, new JsonObject());
        }
        Long start = JsonHelp.number(json, "start");
        Long max = JsonHelp.number(json, "max");
        return new ValueDecl(name, Owner.parse(JsonHelp.str(json, "owner")),
                start == null ? 0 : start.doubleValue(), max == null ? null : max.doubleValue(),
                PointsDecl.of(json), json);
    }

    /** A chapter's v1 {@code points} block declares a team point value, including when it only writes {@code start}. */
    public static ValueDecl ofPoints(String name, JsonObject json) {
        JsonObject raw = json == null ? new JsonObject() : json;
        Long start = JsonHelp.number(raw, "start");
        Long max = JsonHelp.number(raw, "max");
        return new ValueDecl(name, Owner.TEAM, start == null ? 0 : start.doubleValue(),
                max == null ? null : max.doubleValue(), PointsDecl.ofPoints(raw), raw);
    }

    public static ValueDecl implicitTeam(String name) {
        return new ValueDecl(name, Owner.TEAM, 0, null, null, new JsonObject());
    }

    public ValueDecl withOwner(Owner newOwner) {
        return new ValueDecl(name, newOwner, start, max, points, raw);
    }

    /** A point value is held as experience, level and spent points; conditions read its available points. */
    public boolean isPoints() {
        return points != null;
    }
}
