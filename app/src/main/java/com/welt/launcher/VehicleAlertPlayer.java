package com.welt.launcher;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import com.welt.launcher.vehicle.AlertConfig;
import com.welt.launcher.vehicle.VehicleAlertPolicy;
import com.welt.launcher.vehicle.VehicleAlertPolicy.Cue;
import com.welt.launcher.vehicle.VehicleState;

import java.io.IOException;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.Map;

/** One local voice or chime at a time. All callbacks run on the service's main looper. */
final class VehicleAlertPlayer {
    // CQ1301 mixes TTS/PROMPT0 over Bluetooth. Music focus switches the active source
    // even with MAY_DUCK, so both playback and focus must use the prompt stream.
    // The head unit keeps one loudness for this stream, 0 to 30, apart from music and calls,
    // and serves it through the ordinary stream-volume calls, as its own settings use them.
    static final int PROMPT_STREAM = 9;
    /**
     * The wait between the request for the prompt channel and the sound. The head unit starts to make the
     * music quieter when it is asked for the channel and lowers it step by step over 0.3 s (mixReduceAudio
     * and changeMixValumeReleay of its MainService). A sound begun at once plays under music at full
     * loudness: a single tone 0.3 s long, which the launcher had up to 3.6.6, was over before the music gave
     * way, and of the double tone of the speed alert only the second beep was heard.
     */
    static final long LEAD_IN_MS = 400;
    private static final long MAX_QUEUE_AGE_MS = 15000;

    /** Takes a line about each alert that sounded and about each that was dropped, with the reason. */
    interface Notes { void note(String line); }

    private final Context context;
    private final Notes notes;
    private final AudioManager audio;
    private final Handler handler = new Handler();
    private final EnumMap<Cue, Long> pending = new EnumMap<Cue, Long>(Cue.class);
    private final Runnable drain = new Runnable() {
        @Override public void run() { playNext(); }
    };
    private VehicleState state;
    private AlertConfig config;
    private boolean speeding;
    private Playback current;
    private boolean closed;

    VehicleAlertPlayer(Context context) {
        this(context, null);
    }

    VehicleAlertPlayer(Context context, Notes notes) {
        this.context = context;
        this.notes = notes;
        audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    }

    void update(VehicleState state, AlertConfig config, VehicleAlertPolicy.Result result, long now) {
        if (closed) return;
        this.state = state;
        this.config = config;
        speeding = result.speeding;
        discardObsolete(now);
        if (current != null && !current.preview) {
            String obsolete = !VehicleAlertPolicy.enabled(current.cue, config) ? "switched off in the settings"
                    : (current.cue == Cue.SPEED || current.cue == Cue.FUEL_LOW || current.cue == Cue.FUEL_EMPTY)
                        && !relevant(current.cue) ? "no longer applies"
                    : current.cue == Cue.BATTERY_20 && result.cues.contains(Cue.BATTERY_10) ? "replaced by BATTERY_10"
                    : null;
            if (obsolete != null) finish(current, obsolete);
        }
        for (Cue cue : result.cues) {
            if (current == null || current.cue != cue) pending.put(cue, now + MAX_QUEUE_AGE_MS);
        }
        schedule();
    }

    /**
     * Plays one cue for the settings page, whatever the car's state and the chosen alerts.
     * False when nothing can sound now, as during a call.
     */
    boolean preview(Cue cue) {
        if (closed || audio == null || audio.getMode() != AudioManager.MODE_NORMAL) return false;
        if (current != null) {
            // An alert cut short by the sample is played after it, while it still applies.
            if (!current.preview) pending.put(current.cue, current.expires);
            finish(current, "interrupted by a sample, queued again");
        }
        if (start(cue, Long.MAX_VALUE, true)) return true;
        if (!pending.isEmpty()) schedule();
        return false;
    }

    /** Steps of loudness of the channel the alerts play through; 0 when it cannot be set here. */
    static int maxVolume(AudioManager audio) {
        try {
            return audio == null ? 0 : Math.max(0, audio.getStreamMaxVolume(PROMPT_STREAM));
        } catch (RuntimeException unsupported) {
            return 0;
        }
    }

    static int volume(AudioManager audio) {
        try {
            return audio == null ? 0 : Math.max(0, Math.min(maxVolume(audio), audio.getStreamVolume(PROMPT_STREAM)));
        } catch (RuntimeException unsupported) {
            return 0;
        }
    }

    static void setVolume(AudioManager audio, int index) {
        try {
            if (audio != null) audio.setStreamVolume(PROMPT_STREAM, Math.max(0, Math.min(maxVolume(audio), index)), 0);
        } catch (RuntimeException refused) {
            Log.w("WeltAlerts", "Cannot set the loudness of the alerts", refused);
        }
    }

    private boolean relevant(Cue cue) {
        return VehicleAlertPolicy.relevant(cue, state, config, speeding);
    }

    private static String asset(Cue cue) {
        switch (cue) {
            case SPEED: return "alerts/speed_alert.wav";
            case BATTERY_10: return "alerts/low_battery_hello_1.wav";
            case BATTERY_20: return "alerts/low_battery_hello_2.wav";
            case TIRES: return "alerts/davlenie_v_shinah.mp3";
            case FUEL_LOW: return "alerts/malo_topliva.mp3";
            case FUEL_EMPTY: return "alerts/topliva_net.mp3";
            default: throw new AssertionError(cue);
        }
    }

    /**
     * The recording of a spoken alert in a language of the interface other than Russian: alerts/en/tires.wav.
     * The chime of the speed alert says nothing and is the same in every language.
     */
    static String spoken(Cue cue, int language) {
        if (language == Lang.RUSSIAN || cue == Cue.SPEED) return null;
        String name;
        switch (cue) {
            case BATTERY_10: name = "battery_10"; break;
            case BATTERY_20: name = "battery_20"; break;
            case TIRES: name = "tires"; break;
            case FUEL_LOW: name = "fuel_low"; break;
            case FUEL_EMPTY: name = "fuel_empty"; break;
            default: throw new AssertionError(cue);
        }
        return "alerts/" + Lang.code(language) + "/" + name + ".wav";
    }

    /**
     * A spoken alert sounds in the language of the interface. A language that has no recording of it gets
     * the Russian one: a warning in another language is better than no warning.
     */
    private AssetFileDescriptor open(Cue cue) throws IOException {
        String own = spoken(cue, Lang.current());
        if (own != null) {
            try {
                return context.getAssets().openFd(own);
            } catch (IOException absent) {
                // Falls through to the Russian recording.
            }
        }
        return context.getAssets().openFd(asset(cue));
    }

    private void schedule() {
        if (closed) return;
        handler.removeCallbacks(drain);
        handler.post(drain);
    }

    private void discardObsolete(long now) {
        for (Iterator<Map.Entry<Cue, Long>> it = pending.entrySet().iterator(); it.hasNext();) {
            Map.Entry<Cue, Long> entry = it.next();
            if (entry.getValue() <= now || !relevant(entry.getKey())) it.remove();
        }
    }

    private void playNext() {
        discardObsolete(SystemClock.elapsedRealtime());
        if (closed || current != null || pending.isEmpty() || audio == null) return;
        if (audio.getMode() != AudioManager.MODE_NORMAL) return;

        // A current speed reminder comes first.
        Cue cue = pending.containsKey(Cue.SPEED) ? Cue.SPEED : pending.keySet().iterator().next();
        long expires = pending.remove(cue);
        if (!start(cue, expires, false) && !pending.isEmpty()) schedule();
    }

    private boolean start(Cue cue, long expires, boolean preview) {
        Playback play = null;
        try (AssetFileDescriptor fd = open(cue)) {
            play = new Playback(cue, expires, preview);
            current = play;
            play.player.setAudioStreamType(PROMPT_STREAM);
            play.player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            play.player.setOnPreparedListener(play);
            play.player.setOnCompletionListener(play);
            play.player.setOnErrorListener(play);
            play.player.prepareAsync();
            handler.postDelayed(play, 4000);
            return true;
        } catch (IOException | RuntimeException error) {
            Log.w("WeltAlerts", "Cannot load " + cue, error);
            if (play != null) finish(play, "cannot load");
            return false;
        }
    }

    private final class Playback implements MediaPlayer.OnPreparedListener, MediaPlayer.OnCompletionListener,
            MediaPlayer.OnErrorListener, AudioManager.OnAudioFocusChangeListener, Runnable {
        final Cue cue;
        final long expires;
        /** A sample asked for in the settings: it sounds whatever the car's state. */
        final boolean preview;
        final MediaPlayer player = new MediaPlayer();
        boolean focused;
        /** When the sound began, 0 while it has not. */
        long soundingSince;
        /** Starts the sound once the head unit has had the time to make the music quieter. */
        final Runnable sound = new Runnable() {
            @Override public void run() {
                if (current != Playback.this) return;
                try {
                    player.start();
                    soundingSince = Math.max(1, SystemClock.elapsedRealtime());
                } catch (RuntimeException error) {
                    Log.w("WeltAlerts", "Cannot play " + cue, error);
                    end("cannot play");
                }
            }
        };

        Playback(Cue cue, long expires, boolean preview) {
            this.cue = cue;
            this.expires = expires;
            this.preview = preview;
        }

        @Override public void onPrepared(MediaPlayer ignored) {
            if (current != this) return;
            if (!preview && (SystemClock.elapsedRealtime() >= expires || !relevant(cue))) {
                finish(this, relevant(cue) ? "waited too long" : "no longer applies");
                schedule();
                return;
            }
            try {
                if (audio.getMode() != AudioManager.MODE_NORMAL ||
                        audio.requestAudioFocus(this, PROMPT_STREAM,
                                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    // Try on the next telemetry publication; keep the original expiry.
                    if (!preview) pending.put(cue, expires);
                    finish(this, "no audio focus, queued again");
                    return;
                }
                focused = true;
                // An alert that stops applying meanwhile is ended by update(), as one that already sounds.
                handler.removeCallbacks(this);
                handler.postDelayed(this, LEAD_IN_MS + 8000);
                handler.postDelayed(sound, LEAD_IN_MS);
            } catch (RuntimeException error) {
                Log.w("WeltAlerts", "Cannot play " + cue, error);
                end("cannot play");
            }
        }

        @Override public void onCompletion(MediaPlayer ignored) { end("played to the end"); }

        @Override public boolean onError(MediaPlayer ignored, int what, int extra) {
            Log.w("WeltAlerts", "Decoder error for " + cue + ": " + what + "/" + extra);
            end("decoder error " + what + "/" + extra);
            return true;
        }

        @Override public void onAudioFocusChange(int change) {
            if (current == this && change < 0) finish(this, "audio focus taken away (" + change + ")");
        }

        /** The decoder neither got ready nor finished in the time given to it. */
        @Override public void run() { end("no answer from the decoder"); }

        private void end(String why) {
            if (current != this) return;
            finish(this, why);
            schedule();
        }
    }

    private void finish(Playback play, String why) {
        if (current != play) return;
        current = null;
        handler.removeCallbacks(play);
        handler.removeCallbacks(play.sound);
        // Samples asked for in the settings are the owner's own taps, and a speed chime repeats every
        // few seconds: neither is kept, so the rare voice alerts are not pushed out of the journal.
        if (notes != null && !play.preview && play.cue != Cue.SPEED) {
            notes.note(play.soundingSince == 0 ? play.cue + " did not sound: " + why
                    : play.cue + " sounded " + (SystemClock.elapsedRealtime() - play.soundingSince) + " ms: " + why);
        }
        try {
            play.player.release();
        } finally {
            if (play.focused) audio.abandonAudioFocus(play);
        }
    }

    void close() {
        closed = true;
        pending.clear();
        handler.removeCallbacks(drain);
        if (current != null) finish(current, "the service is closing");
    }
}
