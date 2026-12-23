package com.welt.launcher.media;

/**
 * What the player card shows while Android Auto carries the music and the head unit's own Bluetooth is not
 * connected to the phone (a wireless adapter between the phone and the head unit is such a case).
 *
 * The only source then is the media session of the Android Auto receiver (Open HeadUnit). It carries the
 * phone's track only while the receiver's setting "AA now playing on media session" is on; otherwise it
 * holds a placeholder, and its playback state follows the audio focus and can be stale. So the track is shown
 * when there is one, and a press of the play button is shown at once until the session confirms or refutes it.
 * Monotonic time only; no Android dependency, so the rules are tested on a plain JVM.
 */
public final class ProjectionPlayback {
    /** android.media.session.PlaybackState.STATE_PLAYING. */
    public static final int STATE_PLAYING = 3;
    /** How long a command of the user is shown before the session's own state is believed again. */
    public static final long HINT_MS = 6000L;
    /** Title the receiver puts into a session that has no track (its string "video" in every language). */
    static final String PLACEHOLDER_TITLE = "Android Auto";
    private static final long NEVER = Long.MIN_VALUE;

    /** One reading of the receiver's media session. Times are SystemClock.elapsedRealtime(). */
    public static final class Reading {
        public final String title, artist, album;
        public final long durationMs, positionMs, positionAtMs;
        public final int state;
        public final float speed;

        public Reading(String title, String artist, String album, long durationMs, int state,
                long positionMs, long positionAtMs, float speed) {
            this.title = clean(title);
            this.artist = clean(artist);
            this.album = clean(album);
            this.durationMs = Math.max(0L, durationMs);
            this.state = state;
            this.positionMs = Math.max(0L, positionMs);
            this.positionAtMs = positionAtMs;
            this.speed = speed;
        }

        /** The receiver's "Android Auto / Connected" filler: no title of its own, no album, no length. */
        public boolean hasTrack() {
            boolean named = title.length() > 0 && !PLACEHOLDER_TITLE.equals(title);
            return named || album.length() > 0 || durationMs > 0;
        }

        private static String clean(String value) { return value == null ? "" : value.trim(); }
    }

    /** What the card draws. Without a track the texts are empty and there is no position. */
    public static final class Shown {
        public final String title, artist, album;
        public final long positionMs, durationMs;
        public final boolean playing, hasTrack;

        Shown(String title, String artist, String album, long positionMs, long durationMs,
                boolean playing, boolean hasTrack) {
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
            this.playing = playing;
            this.hasTrack = hasTrack;
        }
    }

    private boolean hint;
    private long hintUntil = NEVER;

    /** The projection no longer feeds the card: a command given to it says nothing about the next source. */
    public void reset() { hintUntil = NEVER; }

    /** A play or pause command of the user was sent to the receiver at the monotonic time {@code now}. */
    public void commanded(boolean play, long now) {
        hint = play;
        hintUntil = now + HINT_MS;
    }

    public Shown show(Reading reading, long now) {
        boolean reported = reading.state == STATE_PLAYING;
        boolean playing = reported;
        if (hintUntil != NEVER) {
            // The session caught up with the command, or the command had its time: the session speaks again.
            if (now >= hintUntil || reported == hint) hintUntil = NEVER;
            else playing = hint;
        }
        if (!reading.hasTrack()) return new Shown("", "", "", 0L, 0L, playing, false);
        // The receiver's own filler for a track without a title is not a title.
        String title = PLACEHOLDER_TITLE.equals(reading.title) ? "" : reading.title;
        long position = reading.positionMs;
        // The session gives a position and the moment it was true; a playing track has moved on since.
        if (reported && playing && reading.speed > 0f && reading.positionAtMs > 0L && now > reading.positionAtMs)
            position += (long) ((now - reading.positionAtMs) * reading.speed);
        if (reading.durationMs > 0L) position = Math.min(position, reading.durationMs);
        return new Shown(title, reading.artist, reading.album, position, reading.durationMs, playing, true);
    }
}
