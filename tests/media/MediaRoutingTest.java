package com.welt.launcher.media;

/** Run with plain javac/java. Steering-wheel key routing and the care of the cluster card. */
public final class MediaRoutingTest {
    private static final String OHU = "com.welt.openheadunit";
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        keys();
        cluster();
        System.out.println("MediaRouting: " + assertions + " assertions passed");
    }

    private static void keys() {
        check("next".equals(MediaKeyRoute.command(87)) && "previous".equals(MediaKeyRoute.command(88)), "Track keys");
        check("togglepause".equals(MediaKeyRoute.command(85)), "The wheel's OK key toggles");
        check("play".equals(MediaKeyRoute.command(126)) && "pause".equals(MediaKeyRoute.command(127))
                && "pause".equals(MediaKeyRoute.command(86)), "Explicit play, pause and stop");
        check(MediaKeyRoute.command(24) == null && MediaKeyRoute.command(66) == null, "Volume and OK are not media commands");

        // Android Auto plays: the arbiter names the receiver's package as the THIRD_MUSIC client.
        check(MediaKeyRoute.keyBelongsToProjection("THIRD_MUSIC", OHU, OHU), "Android Auto has the audio: the key is forwarded");
        check(MediaKeyRoute.projectionOwnsAudio(OHU, OHU), "And the player buttons go the same way");
        // Bluetooth is the source: BtService sends AVRCP itself; a second command would skip two tracks.
        check(!MediaKeyRoute.keyBelongsToProjection("BTAUDIO", "BTAUDIO", OHU), "Bluetooth answers its own keys");
        check(!MediaKeyRoute.keyBelongsToProjection("BTAUDIO", null, OHU), "Bluetooth source without a playing entry");
        check(!MediaKeyRoute.keyBelongsToProjection("THIRD_MUSIC", "BTAUDIO", OHU), "Bluetooth still in the playing list");
        check(!MediaKeyRoute.projectionOwnsAudio("BTAUDIO", OHU), "Player buttons stay on AVRCP with Bluetooth");
        // Stock player, radio, video: their own listeners answer.
        check(!MediaKeyRoute.keyBelongsToProjection("THIRD_MUSIC", "com.ivi.musicplayer", OHU), "Stock player answers its keys");
        check(!MediaKeyRoute.keyBelongsToProjection("RADIO", "com.ivi.radio", OHU), "Radio answers its keys");
        check(!MediaKeyRoute.keyBelongsToProjection("MULTIMEDIA_VIDEO", "MULTIMEDIA_VIDEO", OHU), "Video answers its keys");
        check(!MediaKeyRoute.projectionOwnsAudio("com.ivi.musicplayer", OHU), "Player buttons never go to a projection that is silent");
        // Nothing plays: nobody else would act; the receiver ignores the command unless a phone is projected.
        check(MediaKeyRoute.keyBelongsToProjection("NULL", null, OHU), "No source: left to the projection");
        check(MediaKeyRoute.keyBelongsToProjection(null, "", OHU), "Arbiter unavailable: left to the projection");
        check(!MediaKeyRoute.projectionOwnsAudio(null, OHU) && !MediaKeyRoute.projectionOwnsAudio("", OHU),
                "Player buttons need proof that the projection has the audio");
        // No receiver installed.
        check(!MediaKeyRoute.keyBelongsToProjection("THIRD_MUSIC", OHU, ""), "No receiver, nothing to forward to");
        check(!MediaKeyRoute.keyBelongsToProjection("THIRD_MUSIC", OHU, null), "No receiver (null)");
        check(!MediaKeyRoute.projectionOwnsAudio(OHU, "") && !MediaKeyRoute.projectionOwnsAudio(null, null), "No receiver for the buttons");
        check(!MediaKeyRoute.projectionOwnsAudio("com.andrerinas.headunitrevived", OHU), "Another receiver is not this one");
    }

    private static void cluster() {
        ClusterWidgetPolicy p = new ClusterWidgetPolicy();
        long settle = ClusterWidgetPolicy.SETTLE_MS, retry = ClusterWidgetPolicy.RETRY_MS, rare = ClusterWidgetPolicy.CHECK_MS;
        long t = 100000L;
        check(!p.observe(false, false, true, false, t), "No phone");
        check(!p.observe(true, false, true, false, t), "Paused music needs no card");
        check(!p.observe(true, true, true, false, t), "Playback must settle first");
        check(!p.observe(true, true, true, false, t + settle - 1), "Still settling");
        check(!p.observe(true, true, true, true, t + settle), "Not during a call");
        check(!p.observe(true, true, true, false, t + settle + 1), "The call restarted the settling");
        long first = t + 2 * settle + 1;
        check(p.observe(true, true, true, false, first), "Steady Bluetooth playback: look at the player service");
        check(p.looked(false), "It does not run: wake it");
        check(!p.observe(true, true, true, false, first + 1800L), "One look at a time");
        check(!p.observe(true, true, true, false, first + retry - 1), "It gets time to start");
        check(p.observe(true, true, true, false, first + retry), "Then it is looked at again");
        check(!p.looked(true), "It runs: nothing to send");
        check(!p.observe(true, true, true, false, first + retry + rare - 1), "A running service is looked at rarely");
        check(p.observe(true, true, true, false, first + retry + rare), "But it is looked at");
        check(!p.looked(true), "Still running");

        // The program was updated or stopped while the music went on: the next look wakes it again.
        long gone = first + retry + 2 * rare;
        check(p.observe(true, true, true, false, gone) && p.looked(false), "Gone: woken again");
        check(p.observe(true, true, true, false, gone + retry) && !p.looked(true), "And back");

        // A pause only postpones the look that is due.
        long paused = gone + retry + rare;
        check(!p.observe(true, false, true, false, paused), "Pause: no look");
        check(!p.observe(true, true, true, false, paused + 1), "The resumed music settles first");
        check(p.observe(true, true, true, false, paused + 1 + settle) && !p.looked(true), "Then the look that was due");

        // Android Auto (or the radio) has the audio: the card is not for it.
        long other = paused + 10 * rare;
        check(!p.observe(true, true, false, false, other), "Never while another source has the audio");
        check(!p.observe(true, true, false, false, other + 10 * rare), "However long it plays");
        long back = other + 11 * rare;
        check(!p.observe(true, true, true, false, back), "Back on Bluetooth: settle again");
        check(p.observe(true, true, true, false, back + settle), "And look");
        check(!p.looked(true), "The service outlived the other source");

        // The service never starts: three spaced wake-ups, then silence until the next stretch.
        p = new ClusterWidgetPolicy();
        t = 5000L;
        p.observe(true, true, true, false, t);
        long look = t + settle;
        check(p.observe(true, true, true, false, look) && p.looked(false), "First wake-up");
        check(!p.observe(true, true, true, false, look + retry - 1), "Wake-ups are spaced");
        check(p.observe(true, true, true, false, look + retry) && p.looked(false), "Second wake-up");
        check(p.observe(true, true, true, false, look + 2 * retry) && p.looked(false), "Third wake-up");
        check(p.observe(true, true, true, false, look + 3 * retry) && !p.looked(false), "The third had no effect either: no fourth");
        check(ClusterWidgetPolicy.MAX_FAILURES == 3 && !p.observe(true, true, true, false, look + 100 * retry), "Then it gives up");
        p.observe(true, true, false, false, look + 101 * retry);
        p.observe(true, true, true, false, look + 102 * retry);
        check(p.observe(true, true, true, false, look + 102 * retry + settle) && p.looked(false), "A new stretch tries again");

        // The program is not installed.
        p = new ClusterWidgetPolicy();
        p.observe(true, true, true, false, t);
        check(p.observe(true, true, true, false, look) && p.looked(false), "A wake-up is wanted");
        p.unavailable();
        check(!p.observe(true, true, true, false, look + 100 * rare), "Nothing to wake: no more looks");
        p.observe(false, false, true, false, look + 101 * rare);
        p.observe(true, true, true, false, look + 102 * rare);
        check(p.observe(true, true, true, false, look + 102 * rare + settle), "After a reconnection it is looked for again");

        // A service that starts late is still noticed, and the earlier failures are forgotten.
        p = new ClusterWidgetPolicy();
        p.observe(true, true, true, false, t);
        check(p.observe(true, true, true, false, look) && p.looked(false), "Woken");
        check(p.observe(true, true, true, false, look + retry) && p.looked(false), "Not yet there");
        check(p.observe(true, true, true, false, look + 2 * retry) && !p.looked(true), "There now");
        check(p.observe(true, true, true, false, look + 2 * retry + rare) && p.looked(false), "Gone later: woken");
        check(p.observe(true, true, true, false, look + 3 * retry + rare) && p.looked(false), "Full count of attempts again: second");
        check(p.observe(true, true, true, false, look + 4 * retry + rare) && p.looked(false), "Third");
        check(p.observe(true, true, true, false, look + 5 * retry + rare) && !p.looked(false), "And only then it gives up");
    }
}
