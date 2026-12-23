package com.welt.launcher.media;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.util.List;

/**
 * Reads the track and the playback state that the Android Auto receiver (Open HeadUnit) publishes in its
 * media session. Seeing another program's session needs android.permission.MEDIA_CONTENT_CONTROL
 * (signature|privileged; the firmware gives it to a program in /system/priv-app). Without it every reading
 * is null and the player keeps to Bluetooth.
 *
 * The metadata carries the cover picture, so it is taken when the session reports a change and not with
 * every reading; the playback state is small and is asked for each time.
 */
final class ProjectionNowPlaying {
    private static final long RETRY_DENIED_MS = 60000L;

    private final Context context;
    private MediaSessionManager manager;
    private MediaController controller;
    private Handler boundTo;
    private String title = "", artist = "", album = "";
    private long durationMs;
    private long deniedAt = -RETRY_DENIED_MS;
    private boolean deniedLogged;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { take(metadata); }
        @Override public void onSessionDestroyed() { release(); }
    };

    ProjectionNowPlaying(Context context) { this.context = context.getApplicationContext(); }

    /**
     * One reading of the session of {@code packageName}, or null when that program has no active session or
     * the sessions cannot be seen. The session's callbacks arrive on {@code handler}.
     */
    synchronized ProjectionPlayback.Reading read(String packageName, Handler handler) {
        if (packageName == null || packageName.length() == 0 || handler == null) {
            release();
            return null;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - deniedAt < RETRY_DENIED_MS) return null;
        try {
            if (manager == null)
                manager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (manager == null) return null;
            MediaController found = null;
            List<MediaController> active = manager.getActiveSessions(null);
            if (active != null) {
                for (MediaController candidate : active) {
                    if (packageName.equals(candidate.getPackageName())) { found = candidate; break; }
                }
            }
            if (found == null) {
                release();
                return null;
            }
            if (controller == null || boundTo != handler
                    || !controller.getSessionToken().equals(found.getSessionToken())) {
                release();
                controller = found;
                boundTo = handler;
                found.registerCallback(callback, handler);
                take(found.getMetadata());
            }
            PlaybackState state = controller.getPlaybackState();
            if (state == null) return new ProjectionPlayback.Reading(title, artist, album, durationMs, 0, 0L, 0L, 0f);
            return new ProjectionPlayback.Reading(title, artist, album, durationMs, state.getState(),
                    state.getPosition(), state.getLastPositionUpdateTime(), state.getPlaybackSpeed());
        } catch (SecurityException denied) {
            deniedAt = now;
            release();
            if (!deniedLogged) {
                deniedLogged = true;
                Log.w("WeltMedia", "Media sessions cannot be read: the Android Auto track is not shown");
            }
            return null;
        } catch (RuntimeException gone) {
            // The receiver's process ended between two calls; the next reading finds its new session.
            release();
            return null;
        }
    }

    /** Stops listening to the session. Safe from any thread and when nothing is attached. */
    synchronized void release() {
        MediaController old = controller;
        controller = null;
        boundTo = null;
        title = artist = album = "";
        durationMs = 0L;
        if (old == null) return;
        try {
            old.unregisterCallback(callback);
        } catch (RuntimeException gone) {
            Log.d("WeltMedia", "The projection's media session left before the listener was removed");
        }
    }

    private synchronized void take(MediaMetadata metadata) {
        if (metadata == null) {
            title = artist = album = "";
            durationMs = 0L;
            return;
        }
        title = first(metadata, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        artist = first(metadata, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        album = first(metadata, MediaMetadata.METADATA_KEY_ALBUM, null);
        durationMs = Math.max(0L, metadata.getLong(MediaMetadata.METADATA_KEY_DURATION));
    }

    private static String first(MediaMetadata metadata, String key, String fallback) {
        String value = metadata.getString(key);
        if ((value == null || value.trim().length() == 0) && fallback != null) value = metadata.getString(fallback);
        return value == null ? "" : value.trim();
    }
}
