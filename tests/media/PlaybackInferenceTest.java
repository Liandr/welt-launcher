package com.welt.launcher.media;

/** Run with plain javac/java. The cases follow what the vendor Bluetooth sink reports in the car. */
public final class PlaybackInferenceTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        // Ordinary Bluetooth listening: the sink reports the state itself.
        PlaybackInference p = new PlaybackInference();
        check(!p.playing(true, 2, 1000L), "A paused phone is paused");
        check(p.playing(true, 1, 1000L) && p.moving(true, 1, 1000L), "The sink's own 'playing' is enough");
        check(!p.playing(false, 1, 1000L) && !p.moving(false, 1, 1000L), "No phone, no playback");

        // Android Auto: A2DP is idle, the sink says "paused" (2), the position still advances.
        p = new PlaybackInference();
        long t = 10000L, position = 60000L;
        p.sample("Song\nBand", position, t);
        check(!p.playing(true, 2, t), "One reading proves nothing");
        t += 3600L; position += 3600L;
        p.sample("Song\nBand", position, t);
        check(p.playing(true, 2, t) && p.moving(true, 2, t), "A position advancing with the clock is playback");
        check(p.playing(true, 2, t + PlaybackInference.HOLD_MS - 1), "Playback holds between two readings");
        check(!p.playing(true, 2, t + PlaybackInference.HOLD_MS), "Playback is not assumed for ever");
        for (int i = 0; i < 20; i++) {
            t += 3600L; position += 3600L;
            p.sample("Song\nBand", position, t);
            check(p.playing(true, 2, t + 3599L), "Steady playback never flickers");
        }
        // One reading without progress (the phone answered late) does not show a pause.
        t += 3600L;
        p.sample("Song\nBand", position, t);
        check(p.playing(true, 2, t), "A single late answer is not a pause");
        // The phone was paused: the position stays, the hold runs out.
        long paused = t;
        for (int i = 0; i < 5; i++) { t += 3600L; p.sample("Song\nBand", position, t); }
        check(!p.playing(true, 2, t) && t - paused > PlaybackInference.HOLD_MS, "A position that stays is a pause");

        // Resumed after a long pause: the first step forward shows it.
        t += 600000L;
        p.sample("Song\nBand", position, t);
        t += 3600L; position += 3500L;
        p.sample("Song\nBand", position, t);
        check(p.playing(true, 2, t), "Playback resumed on the phone is noticed");

        // A seek and a new track are no evidence by themselves.
        p = new PlaybackInference();
        p.sample("Song\nBand", 10000L, 0L);
        p.sample("Song\nBand", 95000L, 3600L);
        check(!p.playing(true, 2, 3600L), "A jump forward is a seek, not playback");
        p.sample("Song\nBand", 20000L, 7200L);
        check(!p.playing(true, 2, 7200L), "A jump back is not playback");
        p.sample("Other\nBand", 23600L, 10800L);
        check(!p.playing(true, 2, 10800L), "Another track starts its own count");
        p.sample("Other\nBand", 27200L, 14400L);
        check(p.playing(true, 2, 14400L), "The new track is playing");
        // The next track starts from zero while the old evidence still holds: no flicker at a track change.
        p.sample("Third\nBand", 500L, 18000L);
        check(p.playing(true, 2, 18000L), "A track change keeps the player on 'pause'");
        p.sample("Third\nBand", 4100L, 21600L);
        check(p.playing(true, 2, 21600L + 7000L), "And the next track confirms it");
        p.sample(null, 1L, 30000L);
        p.sample(null, 3601L, 33600L);
        check(p.playing(true, 2, 33600L), "A track without a title is followed as well");

        // A phone that reports its position rarely: the hold grows with the pace of the reports.
        p = new PlaybackInference();
        t = 0L; position = 0L;
        p.sample("Slow", position, t);
        for (int i = 0; i < 4; i++) { t += 10000L; position += 10000L; p.sample("Slow", position, t); }
        check(p.playing(true, 2, t + 9999L), "Rare reports do not flicker");
        check(!p.playing(true, 2, t + PlaybackInference.MAX_HOLD_MS), "But even they run out");

        // The user's own command is shown at once and then checked against the phone.
        p = new PlaybackInference();
        t = 100000L; position = 0L;
        p.sample("Song", position, t);
        t += 3600L; position += 3600L;
        p.sample("Song", position, t);
        check(p.playing(true, 2, t), "Playing before the command");
        p.commanded(false, t);
        check(!p.playing(true, 2, t) && !p.playing(true, 1, t + 500L), "Pause is shown at once, even before the sink agrees");
        check(!p.moving(true, 2, t), "A pause command drops the old evidence");
        // Readings while the command travels are ignored, later ones show the paused position.
        p.sample("Song", position + 1500L, t + 1800L);
        p.sample("Song", position + 1600L, t + 5400L);
        p.sample("Song", position + 1600L, t + 9000L);
        check(!p.playing(true, 2, t + 9000L), "The pause is confirmed by the standing position");
        long resume = t + 20000L;
        p.commanded(true, resume);
        check(p.playing(true, 2, resume) && !p.moving(true, 2, resume), "Play is shown at once, yet not proven");
        check(p.playing(true, 2, resume + PlaybackInference.PLAY_HINT_MS - 1), "The command is trusted for a while");
        check(!p.playing(true, 2, resume + PlaybackInference.PLAY_HINT_MS), "A play command the phone ignored is withdrawn");
        p.commanded(true, resume);
        long at = resume + 3600L;
        long from = position + 1600L;
        p.sample("Song", from + 1000L, at);
        p.sample("Song", from + 4600L, at + 3600L);
        p.sample("Song", from + 8200L, at + 7200L);
        check(p.playing(true, 2, resume + PlaybackInference.PLAY_HINT_MS + 1000L), "A play command the phone obeyed stays shown");
        // A pause command that did not reach the phone: the truth comes back.
        p.commanded(false, at + 7200L);
        long later = at + 7200L + PlaybackInference.SETTLE_MS;
        p.sample("Song", from + 11000L, later);
        p.sample("Song", from + 14600L, later + 3600L);
        check(!p.playing(true, 2, at + 7200L + PlaybackInference.PAUSE_HINT_MS - 100L), "The pause command is shown while it is fresh");
        check(p.playing(true, 2, at + 7200L + PlaybackInference.PAUSE_HINT_MS + 100L), "Music that kept playing is shown as playing again");

        // Bluetooth listening, paused on the phone or by the steering wheel: the sink's "playing" ends
        // and the player must not wait for the hold to run out.
        PlaybackInference b = new PlaybackInference();
        long bt = 0L, btPosition = 0L;
        for (int i = 0; i < 4; i++) {
            b.report(1);
            b.sample("Song", btPosition, bt);
            check(b.playing(true, 1, bt), "Bluetooth playback");
            bt += 3600L; btPosition += 3600L;
        }
        b.report(2);
        b.sample("Song", btPosition, bt);
        check(!b.playing(true, 2, bt) && !b.moving(true, 2, bt), "A pause over Bluetooth shows with the next reading");
        b.sample("Song", btPosition, bt + 3600L);
        check(!b.playing(true, 2, bt + 3600L), "And stays");
        // Android Auto takes over while the music goes on: "playing" ends, the position keeps advancing.
        b = new PlaybackInference();
        b.report(1);
        b.sample("Song", 1000L, 0L);
        b.report(1);
        b.sample("Song", 4600L, 3600L);
        b.report(2);
        b.sample("Song", 8200L, 7200L);
        b.report(2);
        b.sample("Song", 11800L, 10800L);
        check(b.playing(true, 2, 10800L), "A hand-over to Android Auto is recognised within two readings");
        b.report(2);
        b.sample("Song", 15400L, 14400L);
        b.report(2);
        check(b.playing(true, 2, 14400L + 3599L), "And then holds without the sink's help");

        // A lost phone forgets everything.
        p.reset();
        check(!p.playing(true, 2, later + 4000L) && !p.moving(true, 2, later + 4000L), "Reset forgets the evidence");
        p.sample("Song", 5000L, later + 5000L);
        check(!p.playing(true, 2, later + 5000L), "And starts from one reading again");

        // The published snapshot: the sink's state is kept, the shown state is the real one.
        MediaState android = new MediaState(true, true, false, 2, true, false, "Song", "Band", "", "Phone", 1000L, 2000L, 5L, "");
        check(android.playing && android.playbackState == 2, "Android Auto music is shown as playing");
        MediaState legacy = new MediaState(true, true, false, 1, false, "Song", "Band", "", "Phone", 1000L, 2000L, 5L, "");
        check(legacy.playing, "The earlier constructor still trusts the sink");
        MediaState absent = new MediaState(true, false, false, 2, true, false, "Song", "Band", "", "Phone", 1000L, 2000L, 5L, "");
        check(!absent.playing && absent.title.length() == 0, "A disconnected phone never plays");

        System.out.println("PlaybackInference: " + assertions + " assertions passed");
    }
}
