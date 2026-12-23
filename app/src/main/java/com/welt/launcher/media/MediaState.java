package com.welt.launcher.media;

/** An immutable snapshot. A disconnected phone never exposes the vendor's stale ID3 cache. */
public final class MediaState {
    public final boolean serviceAvailable, connected, connecting, playing, callActive;
    /**
     * The track and the playing state come from Android Auto (the receiver's media session), not from the head
     * unit's Bluetooth: {@link ProjectionPlayback}. {@link #connected} still tells about the Bluetooth link alone.
     */
    public final boolean projection;
    public final int playbackState;
    public final String title, artist, album, phoneName, status;
    public final long positionMs, durationMs, updatedElapsedMs;

    public MediaState(boolean available, boolean connected, boolean connecting,
            int playbackState, boolean callActive, String title, String artist,
            String album, String phoneName, long positionMs, long durationMs,
            long updatedElapsedMs, String status) {
        this(available, connected, connecting, playbackState, playbackState == 1, callActive, title, artist,
                album, phoneName, positionMs, durationMs, updatedElapsedMs, status);
    }

    /**
     * @param playbackState what the vendor sink reports; it says "paused" while another channel carries the audio
     * @param playing whether the phone is really playing, see {@link PlaybackInference}
     */
    public MediaState(boolean available, boolean connected, boolean connecting,
            int playbackState, boolean playing, boolean callActive, String title, String artist,
            String album, String phoneName, long positionMs, long durationMs,
            long updatedElapsedMs, String status) {
        this(available, connected, connecting, playbackState, playing, callActive, title, artist, album,
                phoneName, positionMs, durationMs, updatedElapsedMs, status, false);
    }

    /** @param projection the track and {@code playing} were read from the Android Auto receiver */
    public MediaState(boolean available, boolean connected, boolean connecting,
            int playbackState, boolean playing, boolean callActive, String title, String artist,
            String album, String phoneName, long positionMs, long durationMs,
            long updatedElapsedMs, String status, boolean projection) {
        boolean sourced = connected || projection;
        this.serviceAvailable = available;
        this.connected = connected;
        this.connecting = connecting;
        this.projection = projection;
        this.playbackState = playbackState;
        this.playing = sourced && playing;
        this.callActive = callActive;
        this.title = sourced ? safe(title) : "";
        this.artist = sourced ? safe(artist) : "";
        this.album = sourced ? safe(album) : "";
        this.phoneName = safe(phoneName);
        this.positionMs = sourced ? Math.max(0L, positionMs) : 0L;
        this.durationMs = sourced ? Math.max(0L, durationMs) : 0L;
        this.updatedElapsedMs = updatedElapsedMs;
        this.status = safe(status);
    }

    /** The card has a track source: the Bluetooth link or Android Auto. */
    public boolean sourced() { return connected || projection; }

    private static String safe(String value) { return value == null ? "" : value; }
}
