package com.welt.launcher.media;

/**
 * Run with plain javac/java. The readings follow what the media session of Open HeadUnit held on the car on
 * 2026-12-15, with music playing through a wireless Android Auto adapter and no Bluetooth link to the head unit.
 */
public final class ProjectionPlaybackTest {
    private static final int STOPPED = 1, PAUSED = 2, PLAYING = ProjectionPlayback.STATE_PLAYING;
    private static final long HINT = ProjectionPlayback.HINT_MS;
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        placeholder();
        track();
        commands();
        snapshot();
        System.out.println("ProjectionPlayback: " + assertions + " assertions passed");
    }

    private static ProjectionPlayback.Reading filler(int state, long position, long at) {
        return new ProjectionPlayback.Reading("Android Auto", "Подключено", null, 0L, state, position, at, state == PLAYING ? 1f : 0f);
    }

    private static ProjectionPlayback.Reading song(int state, long position, long at) {
        return new ProjectionPlayback.Reading("Song", "Band", "Album", 200000L, state, position, at, state == PLAYING ? 1f : 0f);
    }

    /** The receiver's setting is off: its session says "Android Auto / Connected" and nothing about the track. */
    private static void placeholder() {
        ProjectionPlayback p = new ProjectionPlayback();
        // As first seen on the car: music played, the session still said "stopped" at position 0.
        ProjectionPlayback.Shown shown = p.show(filler(STOPPED, 0L, 3258884L), 3700000L);
        check(!shown.hasTrack && shown.title.isEmpty() && shown.artist.isEmpty() && shown.album.isEmpty(),
                "The filler is not a track");
        check(!shown.playing && shown.positionMs == 0L && shown.durationMs == 0L, "And has no position to draw");
        // After a pause and a play the session followed the audio focus; its position stayed where it was.
        shown = p.show(filler(PLAYING, 246000L, 3724366L), 3900000L);
        check(shown.playing && !shown.hasTrack && shown.positionMs == 0L, "A stale position of the filler is never shown");
        check(!p.show(filler(PAUSED, 157000L, 4000000L), 4000100L).playing, "Paused is paused");
        check(!filler(PLAYING, 0L, 0L).hasTrack(), "The filler is recognised by its title");
        check(!new ProjectionPlayback.Reading(null, null, null, -5L, 0, -1L, 0L, 0f).hasTrack(), "An empty session has no track");
        check(!new ProjectionPlayback.Reading("  ", "Connected", "", 0L, PLAYING, 0L, 0L, 1f).hasTrack(),
                "Nor has one with a blank title, whatever the language of the second line");
    }

    /** The setting is on: title, artist, album, length; the state and the position come with every status. */
    private static void track() {
        ProjectionPlayback p = new ProjectionPlayback();
        ProjectionPlayback.Shown shown = p.show(song(PLAYING, 60000L, 10000L), 10000L);
        check(shown.hasTrack && "Song".equals(shown.title) && "Band".equals(shown.artist) && "Album".equals(shown.album),
                "The phone's track is shown as it is");
        check(shown.playing && shown.positionMs == 60000L && shown.durationMs == 200000L, "With its position and length");
        check(p.show(song(PLAYING, 60000L, 10000L), 11800L).positionMs == 61800L, "A playing track moves on between two statuses");
        check(p.show(song(PLAYING, 199000L, 10000L), 15000L).positionMs == 200000L, "But not past its end");
        check(p.show(song(PAUSED, 60000L, 10000L), 90000L).positionMs == 60000L, "A paused track stays where it is");
        check(p.show(song(PLAYING, 60000L, 0L), 90000L).positionMs == 60000L, "No time of the position, no guessing");
        check(p.show(song(PLAYING, 60000L, 95000L), 90000L).positionMs == 60000L, "A position from the future is taken as it is");
        check(p.show(new ProjectionPlayback.Reading("Song", "Band", "", 0L, PLAYING, 5000L, 1000L, 0f), 9000L).positionMs == 5000L,
                "A session that does not advance is not advanced");
        // A stream without a length is still a track.
        shown = p.show(new ProjectionPlayback.Reading("Radio", "", "", 0L, PLAYING, 0L, 0L, 1f), 1000L);
        check(shown.hasTrack && "Radio".equals(shown.title) && shown.durationMs == 0L, "A title alone is a track");
        // The receiver names a track without a title "Android Auto": the artist is real, the title is not.
        shown = p.show(new ProjectionPlayback.Reading("Android Auto", "Band", "Album", 180000L, PLAYING, 0L, 0L, 1f), 1000L);
        check(shown.hasTrack && shown.title.isEmpty() && "Band".equals(shown.artist), "The receiver's filler title is dropped");
        shown = p.show(new ProjectionPlayback.Reading(" Song ", null, null, 0L, PAUSED, 0L, 0L, 0f), 1000L);
        check("Song".equals(shown.title) && shown.artist.isEmpty() && shown.album.isEmpty(), "Texts are trimmed, absent ones are empty");
    }

    /** A press is shown at once; the session confirms it, or wins after HINT_MS. */
    private static void commands() {
        ProjectionPlayback p = new ProjectionPlayback();
        long t = 100000L;
        check(p.show(song(PLAYING, 1000L, t), t).playing, "Playing before the press");
        p.commanded(false, t);
        check(!p.show(song(PLAYING, 1000L, t), t + 100L).playing, "Pause is shown before the session follows");
        check(p.show(song(PLAYING, 1000L, t), t + 100L).positionMs == 1000L, "And the position waits with it");
        check(!p.show(song(PAUSED, 1500L, t + 900L), t + 1800L).playing, "The session confirms the pause");
        check(p.show(song(PLAYING, 1500L, t + 2000L), t + 2500L).playing, "A later change of the session is believed at once");

        // The command did not reach the phone: the session never follows and is believed again.
        p.commanded(false, t + 10000L);
        check(!p.show(song(PLAYING, 1000L, t), t + 10000L + HINT - 1L).playing, "The press is shown for its time");
        check(p.show(song(PLAYING, 1000L, t), t + 10000L + HINT).playing, "Then the session speaks again");

        // Stale session of the filler: it said "stopped" while the phone played; the toggle really paused it.
        p = new ProjectionPlayback();
        check(!p.show(filler(STOPPED, 0L, t), t).playing, "The card showed play");
        p.commanded(true, t);
        check(p.show(filler(STOPPED, 0L, t), t + 1000L).playing, "The press shows playing");
        check(!p.show(filler(PAUSED, 0L, t + 1200L), t + HINT).playing, "And the session's pause is shown once the press had its time");
        p.commanded(true, t + HINT + 1000L);
        check(p.show(filler(PLAYING, 0L, t + HINT + 1500L), t + HINT + 2000L).playing, "The next press starts it, and the session agrees");
        check(p.show(filler(PLAYING, 0L, t + HINT + 1500L), t + 3 * HINT).playing, "From then on the card is right");

        // The projection stopped feeding the card: its press must not colour the next session.
        p.commanded(false, t);
        p.reset();
        check(p.show(song(PLAYING, 1000L, t), t + 100L).playing, "Reset forgets the press");

        // The same button with and without the Bluetooth link.
        check("pause".equals(MediaKeyRoute.playerCommand(133, true)) && "play".equals(MediaKeyRoute.playerCommand(134, true)),
                "With Bluetooth the launcher knows the state and says what it wants");
        check("togglepause".equals(MediaKeyRoute.playerCommand(133, false))
                && "togglepause".equals(MediaKeyRoute.playerCommand(134, false)), "Without it the phone decides");
        check("next".equals(MediaKeyRoute.playerCommand(136, false)) && "previous".equals(MediaKeyRoute.playerCommand(137, false))
                && "next".equals(MediaKeyRoute.playerCommand(136, true)) && "previous".equals(MediaKeyRoute.playerCommand(137, true)),
                "Track buttons do not depend on the link");
    }

    /** The published snapshot keeps the Bluetooth link and the source of the track apart. */
    private static void snapshot() {
        MediaState aa = new MediaState(true, false, false, -1, true, false, "Song", "Band", "Album", "", 5000L, 200000L, 7L,
                "Android Auto", true);
        check(aa.projection && !aa.connected && aa.sourced(), "Android Auto is a source without a Bluetooth link");
        check(aa.playing && "Song".equals(aa.title) && "Band".equals(aa.artist) && "Album".equals(aa.album)
                && aa.positionMs == 5000L && aa.durationMs == 200000L, "Its track and state are kept");
        MediaState none = new MediaState(true, false, false, -1, true, false, "Song", "Band", "Album", "", 5000L, 200000L, 7L,
                "Телефон не подключён", false);
        check(!none.projection && !none.sourced() && !none.playing && none.title.isEmpty() && none.durationMs == 0L,
                "Without a source nothing is shown, as before");
        MediaState bluetooth = new MediaState(true, true, false, 2, true, false, "Song", "Band", "", "Phone", 1000L, 2000L, 5L, "");
        check(!bluetooth.projection && bluetooth.connected && bluetooth.sourced() && bluetooth.playing,
                "The earlier constructors mean Bluetooth");
        MediaState empty = new MediaState(true, false, false, -1, false, false, "", "", "", "", 0L, 0L, 7L,
                "Open HeadUnit не передаёт трек", true);
        check(empty.projection && empty.title.isEmpty() && "Open HeadUnit не передаёт трек".equals(empty.status),
                "A session without a track leaves the explanation to the status line");
    }
}
