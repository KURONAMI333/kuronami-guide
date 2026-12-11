package com.kuronami.guide.server;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player caps for the two client-to-server part wires, counted per 50 ms window ({@link #wallTick()}; the window
 * is handed in, so the cap is testable without a running server). A page piece asks its data once when its page opens and fires an
 * event per press; both are cheap when they behave and a flood when they do not — a client that keeps sending is
 * dropped without the server spending provider or event work on it, exactly as screen actions are capped.
 */
public final class PartRateLimiter {

    /** Client-fired page events accepted per player per tick. */
    public static final int EVENTS_PER_TICK = 5;

    /** Piece-data requests accepted per player per tick (one page opening is one request). */
    public static final int REQUESTS_PER_TICK = 2;

    /** Pieces evaluated per player per tick, across all of that tick's requests: the request cap alone would
     *  still allow two full pages of 16 pieces (32 provider evaluations) per tick. */
    public static final int PARTS_PER_TICK = 16;

    private static final class Window {
        long tick = Long.MIN_VALUE;
        int events;
        int requests;
        int parts;
    }

    private static final Map<UUID, Window> WINDOWS = new HashMap<>();

    private PartRateLimiter() {
    }

    /**
     * The window the caps count in: 50 ms of wall time, one tick's length. Not the server tick, because a
     * single-player game pauses while the book is open and its tick stops: every page opened after the first two
     * would then fall in one frozen tick and lose its data.
     */
    public static long wallTick() {
        return System.nanoTime() / 50_000_000L;
    }

    /** Consumes one of this tick's event slots for the player; false means the event is dropped. */
    public static synchronized boolean allowEvent(UUID player, long tick) {
        Window window = window(player, tick);
        if (window.events >= EVENTS_PER_TICK) {
            return false;
        }
        window.events++;
        return true;
    }

    /** Consumes one of this tick's data-request slots for the player; false means the request is dropped. */
    public static synchronized boolean allowRequest(UUID player, long tick) {
        return allowRequest(player, tick, 0);
    }

    /**
     * Consumes one data-request slot and {@code parts} of this tick's piece budget atomically: the request is
     * allowed only when both fit, and a dropped request spends neither. False means the request is dropped
     * whole (never partly evaluated).
     */
    public static synchronized boolean allowRequest(UUID player, long tick, int parts) {
        Window window = window(player, tick);
        if (window.requests >= REQUESTS_PER_TICK || parts < 0 || window.parts + parts > PARTS_PER_TICK) {
            return false;
        }
        window.requests++;
        window.parts += parts;
        return true;
    }

    /** Consumes {@code parts} of this tick's piece budget for the player; false when they would not fit. */
    public static synchronized boolean allowParts(UUID player, long tick, int parts) {
        if (parts <= 0) {
            return true;
        }
        Window window = window(player, tick);
        if (window.parts + parts > PARTS_PER_TICK) {
            return false;
        }
        window.parts += parts;
        return true;
    }

    private static Window window(UUID player, long tick) {
        Window window = WINDOWS.computeIfAbsent(player, ignored -> new Window());
        if (window.tick != tick) {
            window.tick = tick;
            window.events = 0;
            window.requests = 0;
            window.parts = 0;
        }
        return window;
    }

    /** The player logged out: do not keep a window for them. */
    public static synchronized void forget(UUID player) {
        WINDOWS.remove(player);
    }

    /** Tests only: start from empty windows. */
    static synchronized void clear() {
        WINDOWS.clear();
    }
}
