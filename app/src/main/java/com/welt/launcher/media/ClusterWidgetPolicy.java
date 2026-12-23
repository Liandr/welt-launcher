package com.welt.launcher.media;

/**
 * When to look after the program that draws the media card of the instrument cluster.
 *
 * The card belongs to the Weltmeister Audio program (com.welt.music): its player service registers the card with
 * the cluster and fills it while it sees the phone playing over Bluetooth. That service runs only once the
 * program has been opened since the start of the head unit, so music started from the launcher had no card until
 * then. While the phone plays through the head unit the launcher therefore checks that the service runs and
 * wakes it if it does not; see {@link AudioProgramWake}.
 *
 * A wake-up sends no playback command. The card is of use only with Bluetooth music, so nothing is done after a
 * pause, during a call, or while another source such as Android Auto has the audio.
 */
public final class ClusterWidgetPolicy {
    static final long SETTLE_MS = 2500L, RETRY_MS = 15000L, CHECK_MS = 60000L;
    static final int MAX_FAILURES = 3;
    private static final long NEVER = Long.MIN_VALUE;

    private long steadySince = NEVER, lastLookAt = NEVER;
    private boolean waking;
    private int failures;

    /**
     * @param streaming the sink itself reports playback, i.e. the phone's audio reaches the head unit
     * @param bluetoothOwnsAudio Bluetooth is the head unit's current media source
     * @param now monotonic time
     * @return whether to look at the player service now; the caller then reports what it saw to {@link #looked}
     */
    public boolean observe(boolean connected, boolean streaming, boolean bluetoothOwnsAudio, boolean callActive, long now) {
        if (!connected || !bluetoothOwnsAudio) {
            // Another source, or another phone: the next stretch of listening may try again.
            failures = 0;
            steadySince = NEVER;
            return false;
        }
        if (!streaming || callActive) {
            steadySince = NEVER;
            return false;
        }
        if (steadySince == NEVER) steadySince = now;
        if (now - steadySince < SETTLE_MS || failures >= MAX_FAILURES) return false;
        // A service that was just woken is looked at again soon; one that runs, only now and then.
        if (lastLookAt != NEVER && now - lastLookAt < (waking ? RETRY_MS : CHECK_MS)) return false;
        lastLookAt = now;
        return true;
    }

    /**
     * The outcome of the look that {@link #observe} asked for.
     *
     * @return whether to wake the service now
     */
    public boolean looked(boolean running) {
        if (running) {
            waking = false;
            failures = 0;
            return false;
        }
        if (waking) failures++; // The previous wake-up had no effect.
        waking = failures < MAX_FAILURES;
        return waking;
    }

    /** There is no program to wake: nothing more to try in this stretch of listening. */
    public void unavailable() {
        waking = false;
        failures = MAX_FAILURES;
    }
}
