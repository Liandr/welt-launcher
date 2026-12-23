package com.welt.launcher.media;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.util.Log;
import android.view.KeyEvent;
import java.util.List;

/**
 * Brings up the player service of the Weltmeister Audio program (com.welt.music) without opening its screen.
 *
 * That service draws the media card of the instrument cluster, in the program's own design, while it sees the
 * phone playing over Bluetooth. It is not exported and starts only with the program's screen or through the
 * program's exported media-button receiver, which starts it for any released key. KEYCODE_UNKNOWN is not a media
 * key, so the service starts and does nothing else: no playback command, no change of source, no screen.
 */
final class AudioProgramWake {
    private static final String PACKAGE = "com.welt.music";
    private static final ComponentName RECEIVER = new ComponentName(PACKAGE, PACKAGE + ".MediaButtonReceiver");
    private static final String SERVICE = PACKAGE + ".PlaybackService";

    private final Context context;

    AudioProgramWake(Context context) { this.context = context.getApplicationContext(); }

    /** Whether the player service exists in a live process. */
    boolean running() {
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningServiceInfo> services = manager == null ? null : manager.getRunningServices(500);
            if (services == null) return false;
            for (ActivityManager.RunningServiceInfo info : services) {
                if (info.pid != 0 && info.service != null && PACKAGE.equals(info.service.getPackageName())
                        && SERVICE.equals(info.service.getClassName())) return true;
            }
        } catch (RuntimeException refused) {
            Log.w("WeltMedia", "The list of running services is unavailable: " + refused.getClass().getSimpleName());
        }
        return false;
    }

    /** Asks the program to start its player service; false when the program or its receiver is not there. */
    boolean wake() {
        try {
            ActivityInfo info = context.getPackageManager().getReceiverInfo(RECEIVER, 0);
            if (!info.exported || !info.enabled || !info.applicationInfo.enabled) return false;
            context.sendBroadcast(new Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(RECEIVER)
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_UNKNOWN)));
            return true;
        } catch (PackageManager.NameNotFoundException absent) {
            return false;
        } catch (RuntimeException refused) {
            Log.w("WeltMedia", "Weltmeister Audio refused the wake-up: " + refused.getClass().getSimpleName());
            return false;
        }
    }
}
