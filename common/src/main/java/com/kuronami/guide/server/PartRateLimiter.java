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

    private static final class Window {
        long tick = Long.MIN_VALUE;
        int events;
        int requests;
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
        Window window = window(player, tick);
        if (window.requests >= REQUESTS_PER_TICK) {
            return false;
        }
        window.requests++;
        return true;
    }

    private static Window window(UUID player, long tick) {
        Window window = WINDOWS.computeIfAbsent(player, ignored -> new Window());
        if (window.tick != tick) {
            window.tick = tick;
            window.events = 0;
            window.requests = 0;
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
