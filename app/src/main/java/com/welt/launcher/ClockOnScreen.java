package com.welt.launcher;

/**
 * Whether the launcher's own clock is on the screen now. The top bar of WELT SystemUI hides its clock then,
 * and shows it over a map or a video whose instruments are folded into one line. {@link LanguageProvider}
 * tells the value to other processes, so it is read on a binder thread; it changes on the main thread only.
 */
final class ClockOnScreen {
    private static volatile boolean shown;
    private static boolean reported;
    /** The dashboard that shows the clock, or null. */
    private static Object owner;

    private ClockOnScreen() { }

    static boolean shown() { return shown; }

    /**
     * A second home screen can start before the first one stops. So a dashboard takes back only the clock it
     * showed itself, not the clock of the one that has just come.
     *
     * @return true when those who follow the value must be told: it has changed, or this is the first word of a
     *         launcher that has just started. The one before it may have ended without a chance to say 0.
     */
    static boolean report(Object dashboard, boolean visible) {
        if (visible) owner = dashboard;
        else if (owner == dashboard) owner = null;
        boolean now = owner != null;
        if (reported && shown == now) return false;
        reported = true;
        shown = now;
        return true;
    }
}
