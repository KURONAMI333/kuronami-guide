package com.kuronami.guide.team;

import com.kuronami.guide.Constants;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The only class that talks to FTB Teams. It reaches the FTB Teams API by reflection, so this mod carries no
 * compile-time dependency on it and one bridge serves both loaders. It must be called only after
 * {@link TeamResolver} has checked that the mod is installed; without the mod every lookup reads as unavailable.
 */
final class FtbTeamsBridge {

    private static final String API_CLASS = "dev.ftb.mods.ftbteams.api.FTBTeamsAPI";

    private FtbTeamsBridge() {
    }

    static UUID teamId(MinecraftServer server, UUID player) {
        try {
            Object manager = manager();
            if (manager == null) {
                return player;
            }
            return team(manager, "getTeamForPlayerID", player)
                    .map(found -> uuidOf(found, "getTeamId")).orElse(player);
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Could not read the FTB Teams team of {}; using the solo record", player);
            return player;
        }
    }

    static Set<UUID> members(MinecraftServer server, UUID teamId) {
        try {
            Object manager = manager();
            if (manager == null) {
                return Set.of(teamId);
            }
            return team(manager, "getTeamByID", teamId).map(FtbTeamsBridge::membersOf).orElse(Set.of(teamId));
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Could not read the members of team {}; assuming the team id is the player", teamId);
            return Set.of(teamId);
        }
    }

    /**
     * Whether FTB Teams says this player has a team. Unreadable counts as "has a team", so a failure cannot make a
     * team member look solo and pass the owner-only check (2026-10-22 review).
     */
    static boolean hasTeam(MinecraftServer server, UUID player) {
        try {
            Object manager = manager();
            if (manager == null) {
                return true;
            }
            return team(manager, "getTeamForPlayerID", player).isPresent();
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Could not read the FTB Teams team of {}; refusing owner-only actions", player);
            return true;
        }
    }

    static UUID owner(MinecraftServer server, UUID teamId) {
        try {
            Object manager = manager();
            if (manager == null) {
                return null;
            }
            return team(manager, "getTeamByID", teamId).map(found -> uuidOf(found, "getOwner")).orElse(null);
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Could not read the owner of team {}", teamId);
            return null;
        }
    }

    /** The team's friendly name; a plain string so no FTB or Minecraft type reaches the client. */
    static String name(MinecraftServer server, UUID teamId) {
        try {
            Object manager = manager();
            if (manager == null) {
                return "";
            }
            return team(manager, "getTeamByID", teamId).map(found -> stringOf(found, "getShortName")).orElse("");
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Could not read the name of team {}", teamId);
            return "";
        }
    }

    /** The FTB Teams manager, or null when the mod is absent or its manager is not loaded yet. */
    private static Object manager() {
        try {
            Class<?> apiClass = Class.forName(API_CLASS);
            Object api = apiClass.getMethod("api").invoke(null);
            if (api == null) {
                return null;
            }
            if (!Boolean.TRUE.equals(api.getClass().getMethod("isManagerLoaded").invoke(api))) {
                return null;
            }
            return api.getClass().getMethod("getManager").invoke(api);
        } catch (ClassNotFoundException absent) {
            return null;
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("FTB Teams API unreadable", ex);
        }
    }

    @SuppressWarnings("unchecked")
    private static Optional<Object> team(Object manager, String method, UUID id) {
        if (manager == null) {
            return Optional.empty();
        }
        try {
            Object result = manager.getClass().getMethod(method, UUID.class).invoke(manager, id);
            return result instanceof Optional ? (Optional<Object>) result : Optional.empty();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("FTB Teams manager unreadable", ex);
        }
    }

    private static UUID uuidOf(Object team, String method) {
        try {
            Object result = team.getClass().getMethod(method).invoke(team);
            return result instanceof UUID ? (UUID) result : null;
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("FTB Teams team unreadable", ex);
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<UUID> membersOf(Object team) {
        try {
            Object result = team.getClass().getMethod("getMembers").invoke(team);
            return result instanceof Set ? new HashSet<>((Set<UUID>) result) : Set.of();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("FTB Teams members unreadable", ex);
        }
    }

    private static String stringOf(Object team, String method) {
        try {
            Object result = team.getClass().getMethod(method).invoke(team);
            return result instanceof String ? (String) result : "";
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("FTB Teams team unreadable", ex);
        }
    }
}
