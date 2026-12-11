package com.kuronami.guide.team;

import com.kuronami.guide.platform.Services;

import java.util.UUID;

/**
 * Chooses where teams come from. FTB Teams wins when it is installed (one party model per pack); otherwise KQT's
 * own party store is used. A solo player is always a team whose id is their own UUID, so callers need no special
 * case. The FTB Teams classes are only touched from {@code FtbTeamsBridge}, which is loaded only when the mod is.
 * <p>
 * Wave 1 (1.20.1) pure half: the selection rule and the owner predicates, verbatim. The server-bound reads
 * (party store and FTB Teams bridge against a live {@code MinecraftServer}) land with the loader port in Wave 2.
 */
public final class TeamResolver {

    public enum Source { FTB_TEAMS, BUILTIN }

    private TeamResolver() {
    }

    /** Pure selection rule, kept separate so it can be tested without a running game. */
    public static Source source(boolean ftbTeamsInstalled) {
        return ftbTeamsInstalled ? Source.FTB_TEAMS : Source.BUILTIN;
    }

    public static Source source() {
        return source(Services.PLATFORM.isModLoaded("ftbteams"));
    }

    public static boolean managedByFtbTeams() {
        return source() == Source.FTB_TEAMS;
    }

    /** Solo (no team record) is the player's own; otherwise only the recorded owner may act. */
    static boolean owns(UUID player, UUID owner) {
        return owner == null || owner.equals(player);
    }

    /**
     * The owner rule when the provider can answer "does this player have a team?". A missing owner is only solo when
     * there is no team; an unreadable FTB Teams team (hasTeam is true on failure) is refused instead of opened to all.
     */
    static boolean ownsTeam(UUID player, UUID owner, boolean hasTeam) {
        return owner != null ? owner.equals(player) : !hasTeam;
    }
}
