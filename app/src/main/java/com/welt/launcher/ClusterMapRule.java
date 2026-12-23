package com.welt.launcher;

/**
 * When to ask the instrument cluster for its map page: once for each Android Auto session.
 *
 * The driver can leave the map with the steering-wheel button, and the page then stays theirs until the phone
 * connects again.
 */
final class ClusterMapRule {
    /** Open HeadUnit's word for a session that carries video. */
    static final String PROJECTING = "projecting";

    private boolean shown;

    /** A session state reported by Open HeadUnit. Returns true when the map page should be requested now. */
    boolean onSession(String state, boolean enabled) {
        if (PROJECTING.equals(state)) return live(enabled);
        // A new attempt ends the old session as well: the receiver may skip "disconnected".
        if ("connecting".equals(state) || "disconnected".equals(state) || "failed".equals(state)) shown = false;
        return false;
    }

    /** A session is running: found at start, or reported. With the option off it stays due for when it is on. */
    boolean live(boolean enabled) {
        if (!enabled || shown) return false;
        shown = true;
        return true;
    }

    /** No session is running. */
    void idle() { shown = false; }
}
