package com.welt.launcher;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Looper;
import android.os.SystemClock;
import com.welt.launcher.vehicle.AlertConfig;
import com.welt.launcher.vehicle.VehicleAlertPolicy;
import com.welt.launcher.vehicle.VehicleState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class VehicleAlertPlayerTest {
    private static final String CHIME = "alerts/speed_alert.wav";
    private static final String BAT10 = "alerts/low_battery_hello_1.wav", BAT20 = "alerts/low_battery_hello_2.wav";
    private static final String TIRES = "alerts/davlenie_v_shinah.mp3";
    private static final String LOW_FUEL = "alerts/malo_topliva.mp3", EMPTY_FUEL = "alerts/topliva_net.mp3";
    private static final int PROMPT_STREAM = 9;
    private static int assertions;

    private static AlertConfig config(boolean tires, boolean bat20) {
        return new AlertConfig(true, 90, 5, true, bat20, tires, true, true);
    }
    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
    private static void drain() { Looper.getMainLooper().drainReady(); }
    private static void starts(String... expected) {
        check(MediaPlayer.starts.equals(Arrays.asList(expected)), "Starts " + MediaPlayer.starts + ", expected " + Arrays.toString(expected));
    }

    private static final class Fixture implements AutoCloseable {
        final Context context = new Context();
        /** The lines the service would put into the alert journal. */
        final List<String> journal = new ArrayList<String>();
        final VehicleAlertPlayer player = new VehicleAlertPlayer(context, journal::add);
        final VehicleAlertPolicy policy;
        final VehicleState s = new VehicleState();
        AlertConfig settings = config(true, true);
        /** The playback cases hear a fuel level at once; the wait has its own case below. */
        Fixture() { this(0); }
        Fixture(long fuelSettleMs) {
            policy = new VehicleAlertPolicy(fuelSettleMs);
            Looper.resetQueues();
            SystemClock.reset();
            MediaPlayer.instances.clear();
            MediaPlayer.starts.clear();
            s.equipment.hasTpms = true;
            s.equipment.hasFuelHeater = true;
            s.connected = true;
            s.powerModeRaw = 2;
            s.powertrainModeRaw = 2;
            s.speedKmh = 0.0;
            s.socPercent = 50.0;
            s.fuelLevel = 2;
            Arrays.fill(s.tirePressureKpa, 250.0);
            update();
        }
        void publish() {
            VehicleState snapshot = new VehicleState(s);
            long now = SystemClock.elapsedRealtime();
            VehicleAlertPolicy.Result result = policy.update(snapshot, settings, now);
            journal.addAll(result.notes);
            player.update(snapshot, settings, result, now);
        }
        void update() { publish(); drain(); }
        boolean noted(String... parts) {
            for (String line : journal) {
                boolean all = true;
                for (String part : parts) all &= line.contains(part);
                if (all) return true;
            }
            return false;
        }
        MediaPlayer last(String asset) {
            check(!MediaPlayer.instances.isEmpty(), "No player for " + asset);
            MediaPlayer latest = MediaPlayer.instances.get(MediaPlayer.instances.size() - 1);
            check(!latest.released && asset.equals(latest.asset), "Expected active " + asset + ", found " + latest.asset);
            return latest;
        }
        void play(String asset) {
            int before = MediaPlayer.starts.size();
            ready(asset);
            // The head unit lowers the music over 0.3 s after it is asked for the channel: the sound waits.
            SystemClock.advance(VehicleAlertPlayer.LEAD_IN_MS - 1); drain();
            check(MediaPlayer.starts.size() == before, "Sounded while the music was still at full loudness: " + asset);
            SystemClock.advance(1); drain();
            check(MediaPlayer.starts.size() == before + 1 && asset.equals(MediaPlayer.starts.get(before)),
                    "Did not sound once the music had given way: " + asset);
        }
        /** The decoder is ready and the channel is asked for; the sound itself has not begun. */
        void ready(String asset) {
            MediaPlayer latest = last(asset);
            latest.ready();
            check(context.audio.requestedStream == PROMPT_STREAM,
                    "The CQ1301 pauses Bluetooth for music focus. Expected prompt focus for " + asset);
            check(latest.streamType == PROMPT_STREAM, "Expected PROMPT0 output for " + asset);
            check(context.audio.owner != null, "Missing transient focus for " + asset);
        }
        void complete(String asset) { last(asset).complete(); drain(); }
        public void close() {
            player.close();
            check(context.audio.owner == null && AssetFileDescriptor.openCount() == 0, "Leaked focus or APK asset");
            check(Looper.getMainLooper().queued() == 0, "Delayed work left after close");
            for (MediaPlayer mp : MediaPlayer.instances) check(mp.released, "Decoder was not released: " + mp.asset);
        }
    }

    private static void repeatedSpeedPrompts() {
        try (Fixture f = new Fixture()) {
            f.s.speedKmh = 95.0;
            f.update();
            f.play(CHIME);
            f.complete(CHIME);
            check(f.context.audio.owner == null, "The first prompt retained focus");
            SystemClock.advance(5000);
            f.update();
            f.play(CHIME);
            // Going still faster is the same alert: the chime that sounds is neither cut nor doubled.
            f.s.speedKmh = 130.0;
            f.update();
            check(!f.last(CHIME).released && MediaPlayer.instances.size() == 2, "A faster reading restarted the chime");
            f.complete(CHIME);
            SystemClock.advance(5000);
            f.update();
            f.play(CHIME);
            f.complete(CHIME);
            starts(CHIME, CHIME, CHIME);
            check(f.context.audio.owner == null, "The last prompt retained focus");
        }
    }

    /**
     * The wait for the music to give way. A single tone 0.3 s long, which the launcher had up to 3.6.6 for a
     * first speed threshold, was over before the head unit had lowered the music, and the owner did not hear it.
     */
    private static void leadInBeforeTheSound() {
        check(VehicleAlertPlayer.LEAD_IN_MS >= 350 && VehicleAlertPlayer.LEAD_IN_MS <= 600,
                "The head unit lowers the music over 0.3 s; a warning must not be late either");
        try (Fixture f = new Fixture()) {
            // The speed falls back while the music is getting quieter: nothing sounds, the channel is given back.
            f.s.speedKmh = 95.0; f.update();
            f.ready(CHIME);
            MediaPlayer waiting = f.last(CHIME);
            SystemClock.advance(200);
            f.s.speedKmh = 85.0; f.update();
            check(waiting.released && f.context.audio.owner == null, "A warning that no longer applies kept the channel");
            SystemClock.advance(1000); drain();
            starts();

            // The alert is switched off during the wait, as by a tap on the speed: nothing sounds either.
            f.s.speedKmh = 95.0; f.update();
            f.ready(CHIME);
            waiting = f.last(CHIME);
            SystemClock.advance(200);
            f.settings = new AlertConfig(false, 90, 5, true, true, true, true, true); f.update();
            check(waiting.released && f.context.audio.owner == null, "A switched-off alert kept the channel");
            SystemClock.advance(1000); drain();
            starts();
            // Switched on again above its speed, it sounds, after a wait of its own.
            f.settings = config(true, true); f.update();
            f.play(CHIME);
            starts(CHIME);
            f.complete(CHIME);

            // The head unit takes the channel away during the wait, as for a call.
            f.s.speedKmh = 0.0; f.s.socPercent = 20.0; f.update();
            f.ready(BAT20);
            SystemClock.advance(100);
            f.context.audio.owner.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
            SystemClock.advance(1000); drain();
            starts(CHIME);
            check(f.noted("BATTERY_20 did not sound", "audio focus taken away"), "The lost voice is in the journal: " + f.journal);

            // A sample waits the same way, and the launcher closing during the wait leaves nothing behind.
            check(f.player.preview(VehicleAlertPolicy.Cue.SPEED), "Sample accepted");
            f.ready(CHIME);
            SystemClock.advance(VehicleAlertPlayer.LEAD_IN_MS - 1); drain();
            starts(CHIME);
        }
        try (Fixture f = new Fixture()) {
            // A decoder that never reports the end is still stopped by the watchdog, counted from the sound.
            f.s.socPercent = 20.0; f.update();
            f.play(BAT20);
            MediaPlayer silent = f.last(BAT20);
            SystemClock.advance(7999); drain();
            check(!silent.released, "The watchdog cut a voice short");
            SystemClock.advance(1); drain();
            check(silent.released && f.context.audio.owner == null, "A decoder without an end kept the channel");
        }
    }

    /** Back under the speed of the alert: a chime being prepared or sounding is stopped at once. */
    private static void slowingDownStopsTheChime(boolean alreadyPlaying) {
        try (Fixture f = new Fixture()) {
            f.s.speedKmh = 94.0; f.update();
            MediaPlayer old = f.last(CHIME);
            if (alreadyPlaying) f.play(CHIME);
            f.s.speedKmh = 88.0; f.update();
            check(old.released && f.context.audio.owner == null, "Back under the speed, the chime kept its decoder or the channel");
            old.ready(); old.complete(); old.error(); drain();
            // The next crossing is a new alert: it sounds at once, not after the rest of the repeat.
            f.s.speedKmh = 94.0; f.update();
            f.play(CHIME);
            if (alreadyPlaying) starts(CHIME, CHIME); else starts(CHIME);
            f.complete(CHIME);
            SystemClock.advance(5000); f.update();
            f.play(CHIME);
            if (alreadyPlaying) starts(CHIME, CHIME, CHIME); else starts(CHIME, CHIME);
            f.s.speedKmh = 55.0; f.update();
            check(f.context.audio.owner == null, "Returned below threshold, speed sound still owns focus");
        }
    }
    private static void preferSpeedAndDropObsoleteVoices() {
        try (Fixture f = new Fixture()) {
            f.s.speedKmh = 94.0;
            f.s.socPercent = 20.0;
            f.s.fuelLevel = 1;
            f.s.tirePressureKpa[0] = 190.0;
            f.update();
            f.play(CHIME);
            // Three old voice events are waiting behind the speed chime.
            f.settings = config(false, true);
            f.s.socPercent = 10.0;
            f.s.fuelLevel = 0;
            f.update();
            f.complete(CHIME);
            f.play(BAT10); f.complete(BAT10);
            f.play(EMPTY_FUEL); f.complete(EMPTY_FUEL);
            starts(CHIME, BAT10, EMPTY_FUEL);
        }
    }
    private static void voiceTransitionsAndMute() {
        try (Fixture f = new Fixture()) {
            f.s.fuelLevel = 1; f.update(); f.play(LOW_FUEL);
            f.s.fuelLevel = 0; f.update(); f.play(EMPTY_FUEL); f.complete(EMPTY_FUEL);
            f.s.tirePressureKpa[1] = 197.0; f.update(); f.play(TIRES);
            f.s.socPercent = 20.0; f.update();
            f.settings = config(false, true); f.update(); // Muting current voice frees the next valid announcement.
            f.play(BAT20);
            MediaPlayer battery20 = f.last(BAT20);
            f.s.socPercent = 9.0; f.update();
            check(battery20.released, "Obsolete 20% message still active at 10%");
            f.play(BAT10); f.complete(BAT10);
            starts(LOW_FUEL, EMPTY_FUEL, TIRES, BAT20, BAT10);
        }
    }
    private static void fuelVoicesRequireReady() {
        try (Fixture f = new Fixture()) {
            f.context.audio.mode = AudioManager.MODE_IN_CALL;
            f.s.fuelLevel = 1; f.update(); // The warning is queued.
            f.s.powertrainModeRaw = null; f.publish();
            f.context.audio.mode = AudioManager.MODE_NORMAL;
            f.s.powertrainModeRaw = 2; f.update();
            check(MediaPlayer.instances.isEmpty(), "Queued warning crossed READY sessions");
            f.s.fuelLevel = 0; f.update();
            MediaPlayer preparing = f.last(EMPTY_FUEL);
            f.s.powertrainModeRaw = 1; f.publish();
            f.s.powertrainModeRaw = 2; f.update();
            check(preparing.released, "Decoder survived READY loss during preparation");
            preparing.ready(); starts();
            f.s.fuelLevel = 1; f.update(); f.play(LOW_FUEL);
            f.s.powertrainModeRaw = 0; f.update();
            check(f.context.audio.owner == null, "Fuel announcement continued after READY loss");
            starts(LOW_FUEL);
        }
    }
    /**
     * Switching the car off: the heater's fuel level reads "empty" one poll before READY goes.
     * Without the wait the voice began with "Внимание" and was cut on the next poll.
     */
    private static void fuelLevelAtSwitchOff() {
        try (Fixture f = new Fixture()) { // The fault as it was heard, with no wait.
            f.s.fuelLevel = 0; f.update(); f.play(EMPTY_FUEL);
            SystemClock.advance(1000);
            f.s.powertrainModeRaw = 1; f.update();
            check(f.context.audio.owner == null, "The cut voice kept the focus");
            starts(EMPTY_FUEL);
            check(f.noted("FUEL_EMPTY sounded 1000 ms", "no longer applies"), "The cut voice is in the journal: " + f.journal);
        }
        try (Fixture f = new Fixture(VehicleAlertPolicy.FUEL_SETTLE_MS)) {
            f.s.fuelLevel = 0; f.update();
            SystemClock.advance(1000);
            f.s.powertrainModeRaw = 1; f.update();
            SystemClock.advance(1000);
            f.s.powerModeRaw = 0; f.update();
            SystemClock.advance(60000); f.update();
            check(MediaPlayer.instances.isEmpty(), "Switching the car off spoke about the heater's fuel");
            check(f.noted("fuel level 2 -> 0") && f.noted("fuel level 0 not announced", "READY left"),
                    "The jump is in the journal: " + f.journal);

            // The next start. A level that is gone again by the next poll.
            f.s.powerModeRaw = 2; f.s.powertrainModeRaw = 2; f.s.fuelLevel = 2; f.update();
            SystemClock.advance(1000);
            f.s.fuelLevel = 0; f.update();
            SystemClock.advance(VehicleAlertPolicy.FUEL_SETTLE_MS - 1);
            f.s.fuelLevel = 2; f.update();
            SystemClock.advance(60000); f.update();
            check(MediaPlayer.instances.isEmpty(), "A level that came back was announced");
            check(f.noted("fuel level 0 not announced", "back to 2"), "The short dip is in the journal: " + f.journal);

            // A level that stays is announced once and whole.
            f.s.fuelLevel = 1; f.update();
            SystemClock.advance(VehicleAlertPolicy.FUEL_SETTLE_MS - 1); f.update();
            check(MediaPlayer.instances.isEmpty(), "Announced before the level had held");
            SystemClock.advance(1); f.update();
            f.play(LOW_FUEL);
            SystemClock.advance(2500);
            f.complete(LOW_FUEL);
            SystemClock.advance(60000); f.update();
            starts(LOW_FUEL);
            check(f.noted("fuel level 1 held " + VehicleAlertPolicy.FUEL_SETTLE_MS + " ms, accepted")
                    && f.noted("FUEL_LOW sounded 2500 ms", "played to the end"), "The real alert is in the journal: " + f.journal);
        }
    }
    /** The journal keeps the voice alerts and what became of them, and neither chimes nor samples. */
    private static void journalKeepsVoicesOnly() {
        try (Fixture f = new Fixture()) {
            f.s.speedKmh = 95.0; f.update(); f.play(CHIME); f.complete(CHIME);
            check(f.player.preview(VehicleAlertPolicy.Cue.TIRES), "Sample accepted");
            f.play(TIRES); f.complete(TIRES);
            check(f.journal.isEmpty(), "A chime or a sample got into the journal: " + f.journal);
            f.s.speedKmh = 0.0;
            f.s.tirePressureKpa[2] = 180.0; f.update(); f.play(TIRES);
            SystemClock.advance(700);
            f.context.audio.owner.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
            check(f.noted("TIRES sounded 700 ms", "audio focus taken away"), "A voice cut by the head unit: " + f.journal);
            f.context.audio.mode = AudioManager.MODE_IN_CALL;
            f.s.socPercent = 20.0; f.update();
            f.context.audio.mode = AudioManager.MODE_NORMAL;
            f.s.socPercent = 60.0; f.update();
            check(MediaPlayer.instances.size() == 3 && f.journal.size() == 1, "An alert that never got a decoder leaves no line: " + f.journal);
            f.s.fuelLevel = 1; f.update();
            MediaPlayer preparing = f.last(LOW_FUEL);
            f.s.fuelLevel = 2; f.update();
            check(preparing.released && f.noted("FUEL_LOW did not sound", "no longer applies"), "Dropped before it sounded: " + f.journal);
        }
    }
    private static void bufferedSpeedChangesDiscardObsoleteReminder() {
        try (Fixture f = new Fixture()) {
            f.s.socPercent = 20.0; f.update(); f.play(BAT20);
            f.s.speedKmh = 95.0; f.update(); // The chime waits behind the voice.
            f.s.speedKmh = 85.0; f.publish(); // Back under the speed before the voice has ended.
            f.complete(BAT20);
            check(MediaPlayer.instances.size() == 1, "A chime for a speed the car no longer has was played");
            starts(BAT20);
        }
    }
    private static void decoderAndFocusRecovery() {
        try (Fixture f = new Fixture()) {
            f.s.speedKmh = 95.0; f.update();
            f.context.audio.granted = false;
            MediaPlayer denied = f.last(CHIME);
            denied.ready();
            starts(); check(denied.released, "Denied audio player not released");
            f.s.speedKmh = 99.0; f.context.audio.granted = true; f.update();
            denied.ready(); f.play(CHIME); starts(CHIME);
            f.context.audio.owner.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
            check(f.context.audio.owner == null, "Lost focus still owned");
            f.s.speedKmh = 0.0; f.s.socPercent = 20.0; f.update();
            MediaPlayer stuck = f.last(BAT20);
            SystemClock.advance(4100); drain();
            check(stuck.released, "Decoder preparation watchdog leaked a player");
            stuck.ready(); starts(CHIME);
            f.s.fuelLevel = 1; f.update();
            MediaPlayer broken = f.last(LOW_FUEL);
            broken.error(); drain();
            check(broken.released, "Decoder error leaked player");
        }
    }
    private static void expireDuringCallAndClose() {
        try (Fixture f = new Fixture()) {
            f.context.audio.mode = AudioManager.MODE_IN_CALL;
            f.s.socPercent = 20.0; f.update();
            check(MediaPlayer.instances.isEmpty(), "Decoder opened during call");
            SystemClock.advance(16000);
            f.context.audio.mode = AudioManager.MODE_NORMAL; f.update();
            check(MediaPlayer.instances.isEmpty(), "Expired speech replayed after call");
            f.s.fuelLevel = 1; f.update();
            MediaPlayer preparing = f.last(LOW_FUEL);
            f.player.close();
            preparing.ready(); preparing.complete(); f.update();
            starts();
            check(preparing.released, "Closed player accepted late callbacks");
        }
    }
    /** The settings page plays any alert as a sample, whatever the car's state and the chosen alerts. */
    private static void samplesForTheSettings() {
        try (Fixture f = new Fixture()) {
            f.settings = new AlertConfig(false, 90, 5, false, false, false, false, false);
            f.update();
            String[] assets = {CHIME, BAT10, BAT20, TIRES, LOW_FUEL, EMPTY_FUEL};
            VehicleAlertPolicy.Cue[] cues = VehicleAlertPolicy.Cue.values();
            check(cues.length == assets.length, "Every alert has a sample");
            for (int i = 0; i < cues.length; i++) {
                check(f.player.preview(cues[i]), "Sample accepted: " + cues[i]);
                f.play(assets[i]);
                f.update();
                check(!f.last(assets[i]).released, "Telemetry must not stop the sample of a switched-off alert");
                f.complete(assets[i]);
                check(f.context.audio.owner == null, "Focus returned after the sample");
            }
            starts(assets);

            // A second press starts the sample again; the first decoder is released.
            check(f.player.preview(VehicleAlertPolicy.Cue.TIRES), "Sample accepted");
            MediaPlayer first = f.last(TIRES);
            f.play(TIRES);
            check(f.player.preview(VehicleAlertPolicy.Cue.BATTERY_10), "Another sample replaces the one playing");
            check(first.released && f.context.audio.owner == null, "The replaced sample gave up decoder and focus");
            f.play(BAT10);
            f.complete(BAT10);
            check(MediaPlayer.instances.size() == assets.length + 2, "Nothing follows a sample");
        }
        try (Fixture f = new Fixture()) {
            // A real alert cut short by a sample is played after it; one that fires meanwhile waits.
            f.s.socPercent = 20.0; f.update();
            f.play(BAT20);
            check(f.player.preview(VehicleAlertPolicy.Cue.SPEED), "Sample accepted over an alert");
            f.play(CHIME);
            f.s.fuelLevel = 1; f.update();
            check(!f.last(CHIME).released, "A new alert waits for the sample to end");
            f.complete(CHIME);
            f.play(BAT20);
            f.complete(BAT20);
            f.play(LOW_FUEL);
            f.complete(LOW_FUEL);
            starts(BAT20, CHIME, BAT20, LOW_FUEL);
        }
        try (Fixture f = new Fixture()) {
            // During a call nothing sounds, and nothing is left to sound later.
            f.context.audio.mode = AudioManager.MODE_IN_CALL;
            check(!f.player.preview(VehicleAlertPolicy.Cue.TIRES), "No sample during a call");
            check(MediaPlayer.instances.isEmpty(), "No decoder opened during a call");
            f.context.audio.mode = AudioManager.MODE_NORMAL;
            f.update();
            check(MediaPlayer.instances.isEmpty(), "A refused sample is not played later");

            // Focus refused: the sample is dropped, not queued as an alert would be,
            // even while the alert itself applies to the car.
            Arrays.fill(f.s.tirePressureKpa, 150.0); f.update();
            f.play(TIRES);
            f.complete(TIRES);
            f.context.audio.granted = false;
            check(f.player.preview(VehicleAlertPolicy.Cue.TIRES), "Sample accepted before focus is asked");
            MediaPlayer refused = f.last(TIRES);
            refused.ready();
            check(refused.released, "Decoder released when focus is refused");
            f.context.audio.granted = true;
            f.update();
            starts(TIRES);
            check(MediaPlayer.instances.size() == 2, "A sample without focus is not retried");

            // The decoder hangs or fails: the watchdog and the error path serve samples too.
            check(f.player.preview(VehicleAlertPolicy.Cue.SPEED), "Sample accepted");
            MediaPlayer stuck = f.last(CHIME);
            SystemClock.advance(4100); drain();
            check(stuck.released, "Preparation watchdog covers samples");
            check(f.player.preview(VehicleAlertPolicy.Cue.SPEED), "Sample accepted");
            MediaPlayer broken = f.last(CHIME);
            broken.error(); drain();
            check(broken.released, "Decoder error releases the sample");

            f.player.close();
            check(!f.player.preview(VehicleAlertPolicy.Cue.TIRES), "No sample after the player is closed");
        }
    }

    /** The loudness of the channel of the alerts: the prompt stream of the head unit, and no other. */
    private static void promptLoudness() {
        AudioManager audio = new Context().audio;
        check(VehicleAlertPlayer.maxVolume(audio) == 30 && VehicleAlertPlayer.volume(audio) == 12, "Loudness read from the prompt stream");
        VehicleAlertPlayer.setVolume(audio, 21);
        check(audio.volume == 21 && audio.volumeFlags == 0, "Loudness set without the system's own panel");
        VehicleAlertPlayer.setVolume(audio, 99);
        check(audio.volume == 30, "Loudness above the scale is the top of the scale");
        VehicleAlertPlayer.setVolume(audio, -5);
        check(audio.volume == 0, "Loudness below the scale is silence");
        audio.volume = 45;
        check(VehicleAlertPlayer.volume(audio) == 30, "A reading above the scale is shown as the top");
        audio.volume = 7;
        audio.volumeFails = true;
        check(VehicleAlertPlayer.maxVolume(audio) == 0 && VehicleAlertPlayer.volume(audio) == 0, "A refused reading hides the control");
        VehicleAlertPlayer.setVolume(audio, 3);
        check(audio.volume == 7, "A refused change is not a crash");
        check(VehicleAlertPlayer.maxVolume(null) == 0 && VehicleAlertPlayer.volume(null) == 0, "No audio service: no control");
        VehicleAlertPlayer.setVolume(null, 3);
    }

    /**
     * A spoken alert sounds in the language of the interface, and the chimes of the speed thresholds are the
     * same in every language. (A language added later without recordings would get the Russian ones: the player
     * falls back to them when a file is absent.)
     */
    private static void voicesFollowTheLanguage() {
        String[] russian = {CHIME, BAT10, BAT20, TIRES, LOW_FUEL, EMPTY_FUEL};
        VehicleAlertPolicy.Cue[] cues = VehicleAlertPolicy.Cue.values();
        for (String recording : russian) check(AssetManager.has(recording), "The launcher is built with " + recording);
        try {
            for (int language = 0; language < Lang.count(); language++) {
                Lang.set(language);
                try (Fixture f = new Fixture()) {
                    f.settings = new AlertConfig(false, 90, 5, false, false, false, false, false);
                    f.update();
                    for (int i = 0; i < cues.length; i++) {
                        boolean chime = cues[i] == VehicleAlertPolicy.Cue.SPEED;
                        String own = VehicleAlertPlayer.spoken(cues[i], language);
                        check((own == null) == (chime || language == Lang.RUSSIAN),
                                "Speech, and only speech, has a recording of its own in " + Lang.code(language) + ": " + cues[i]);
                        // Both other languages of the interface have every spoken alert recorded.
                        if (own != null) check(AssetManager.has(own), "The launcher is built with " + own);
                        String expected = own != null ? own : russian[i];
                        check(f.player.preview(cues[i]), "Sample accepted: " + cues[i]);
                        f.play(expected);
                        f.complete(expected);
                    }
                }
            }
            // The same on the road, not only as a sample: the heater fuel runs low with the interface in Chinese.
            Lang.set(Lang.CHINESE);
            try (Fixture f = new Fixture()) {
                f.s.fuelLevel = 1;
                f.update();
                f.play("alerts/zh/fuel_low.wav");
                f.complete("alerts/zh/fuel_low.wav");
                check(f.noted("FUEL_LOW"), "The journal names the alert, whatever its language");
            }
        } finally {
            Lang.set(Lang.RUSSIAN);
        }
    }

    public static void main(String[] args) {
        repeatedSpeedPrompts();
        leadInBeforeTheSound();
        slowingDownStopsTheChime(false); slowingDownStopsTheChime(true);
        preferSpeedAndDropObsoleteVoices();
        voiceTransitionsAndMute();
        fuelVoicesRequireReady();
        fuelLevelAtSwitchOff();
        journalKeepsVoicesOnly();
        bufferedSpeedChangesDiscardObsoleteReminder();
        decoderAndFocusRecovery();
        expireDuringCallAndClose();
        samplesForTheSettings();
        voicesFollowTheLanguage();
        promptLoudness();
        System.out.println("VehicleAlertPlayer: " + assertions + " playback assertions passed");
    }
}
