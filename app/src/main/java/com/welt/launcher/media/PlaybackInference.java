package com.welt.launcher.media;

/**
 * Tells whether the phone is really playing.
 *
 * The vendor Bluetooth sink turns the phone's "playing" into "paused" whenever its A2DP stream is idle
 * (NForeBTManager.retAvrcp13PlayStatus), which is always the case while Android Auto carries the audio.
 * It still passes the track position on, and a position that advances with the clock is playback.
 * Monotonic time only; no Android dependency, so the rules are tested on a plain JVM.
 */
public final class PlaybackInference {
    static final long HOLD_MS = 8000L, MAX_HOLD_MS = 30000L;
    static final long PLAY_HINT_MS = 12000L, PAUSE_HINT_MS = 6000L, SETTLE_MS = 2500L;
    private static final long MIN_STEP_MS = 300L, SLACK_MS = 2500L, STEADY_PACE_MS = 20000L;
    private static final long NEVER = Long.MIN_VALUE;

    private String track = "";
    private long position, changedAt = NEVER, evidenceAt = NEVER, movingUntil = NEVER;
    private long hintUntil = NEVER, settleUntil = NEVER;
    private boolean hint, streamed;

    /** The phone left: nothing known about it applies to the next one. */
    public void reset() {
        track = "";
        streamed = false;
        changedAt = evidenceAt = movingUntil = hintUntil = settleUntil = NEVER;
    }

    /**
     * The state the sink reports, with every reading. When its own "playing" ends, the A2DP stream has stopped:
     * over Bluetooth that is a pause made on the phone or on the steering wheel, and it shows at once.
     * If Android Auto took the audio over instead, the position proves the playback again within two readings.
     */
    public void report(int reportedState) {
        boolean streams = reportedState == 1;
        if (streamed && !streams) changedAt = evidenceAt = movingUntil = NEVER;
        streamed = streams;
    }

    /** One fresh reading of the phone's track and position, taken at the monotonic time {@code at}. */
    public void sample(String trackKey, long positionMs, long at) {
        if (settleUntil != NEVER && at < settleUntil) return;
        String key = trackKey == null ? "" : trackKey;
        boolean sameTrack = changedAt != NEVER && key.equals(track);
        if (sameTrack && positionMs == position) return;
        if (sameTrack) {
            long elapsed = at - changedAt, moved = positionMs - position;
            // Playback cannot outrun the clock; a longer jump is a seek and says nothing.
            if (elapsed > 0 && moved >= MIN_STEP_MS && moved <= elapsed + SLACK_MS) {
                long pace = evidenceAt == NEVER || at - evidenceAt > STEADY_PACE_MS ? 0L : at - evidenceAt;
                // A phone that reports its position rarely must not flicker between two reports.
                movingUntil = at + Math.max(HOLD_MS, Math.min(MAX_HOLD_MS, pace * 22 / 10));
                evidenceAt = at;
            }
        }
        track = key;
        position = positionMs;
        changedAt = at;
    }

    /** Playback proven by the sink itself or by the advancing position. */
    public boolean moving(boolean connected, int reportedState, long now) {
        return connected && (reportedState == 1 || (movingUntil != NEVER && now < movingUntil));
    }

    /** What the player shows: the result of the user's last command until the phone confirms or refutes it. */
    public boolean playing(boolean connected, int reportedState, long now) {
        if (!connected) return false;
        if (hintUntil != NEVER && now < hintUntil) return hint;
        return moving(true, reportedState, now);
    }

    /** A play or pause command of the user was accepted at the monotonic time {@code now}. */
    public void commanded(boolean play, long now) {
        hint = play;
        hintUntil = now + (play ? PLAY_HINT_MS : PAUSE_HINT_MS);
        // Positions read before the command, or while it travels, say nothing about its effect.
        settleUntil = now + SETTLE_MS;
        changedAt = evidenceAt = NEVER;
        if (!play) movingUntil = NEVER;
    }
}
