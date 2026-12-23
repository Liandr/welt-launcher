package com.welt.launcher.media;

/**
 * Decides who answers a media command while Android Auto is projected.
 *
 * Stock firmware: the Bluetooth service acts on the steering-wheel keys only while Bluetooth is the head unit's
 * source (BtService.onGlobalKeyHandle), the stock players only while they hold the audio focus. During a
 * projection neither does, so the keys were lost. Every AVRCP command also claims the Bluetooth source
 * (BtService.reqBtAction), which would take the audio away from the projection.
 */
public final class MediaKeyRoute {
    /** ISourceManager names the Bluetooth sink by its source id instead of a package. */
    public static final String BLUETOOTH_SOURCE = "BTAUDIO";

    private MediaKeyRoute() {}

    /** Command of the projection's remote-control receiver for an Android media key, or null. */
    public static String command(int keyCode) {
        switch (keyCode) {
            case 85: return "togglepause";
            case 86: case 127: return "pause";
            case 87: return "next";
            case 88: return "previous";
            case 126: return "play";
            default: return null;
        }
    }

    /**
     * Command of the receiver for a button of the launcher's player, by the vendor's Bluetooth action
     * (133 pause, 134 play, 136 next, anything else previous).
     *
     * With the Bluetooth link the launcher knows whether the phone plays, and says "pause" or "play". Without it
     * the state is only what the receiver's media session tells, and that can be stale: a "play" sent to a phone
     * that plays does nothing, which is how the pause button was dead. A toggle acts either way.
     */
    public static String playerCommand(int action, boolean bluetoothLinked) {
        if (action == 133 || action == 134) return !bluetoothLinked ? "togglepause" : action == 133 ? "pause" : "play";
        return action == 136 ? "next" : "previous";
    }

    /** The projection holds the head unit's media source; the launcher's player buttons must go to it. */
    public static boolean projectionOwnsAudio(String sourcePackage, String projectionPackage) {
        return projectionPackage != null && projectionPackage.length() > 0
                && projectionPackage.equals(sourcePackage);
    }

    /**
     * A steering-wheel media key that no stock program will act on belongs to the projection. With Bluetooth,
     * the stock player, the radio or a video as the source their own handlers answer, and a second command
     * would skip two tracks or start the phone under them.
     */
    public static boolean keyBelongsToProjection(String source, String sourcePackage, String projectionPackage) {
        if (projectionPackage == null || projectionPackage.length() == 0) return false;
        if (BLUETOOTH_SOURCE.equals(source) || BLUETOOTH_SOURCE.equals(sourcePackage)) return false;
        return sourcePackage == null || sourcePackage.length() == 0 || sourcePackage.equals(projectionPackage);
    }
}
