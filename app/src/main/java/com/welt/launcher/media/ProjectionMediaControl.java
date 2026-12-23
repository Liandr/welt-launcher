package com.welt.launcher.media;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Log;

/**
 * Media commands for the Android Auto receiver (Open HeadUnit). Its exported RemoteControlReceiver turns
 * "next", "previous", "play", "pause" and "togglepause" into Android Auto key events for the phone, and
 * ignores them while no phone is projected.
 */
final class ProjectionMediaControl {
    private static final String[] PACKAGES = {"com.welt.openheadunit", "com.andrerinas.headunitrevived"};
    private static final String RECEIVER = "com.andrerinas.openheadunit.app.RemoteControlReceiver";
    private static final String ACTION = "com.android.music.musicservicecommand";
    private static final long RECHECK_MS = 30000L;

    private final Context context;
    private String target = "";
    private long checkedAt = -RECHECK_MS;

    ProjectionMediaControl(Context context) { this.context = context.getApplicationContext(); }

    /** Package of the installed receiver that accepts media commands, or an empty string. */
    synchronized String target() {
        long now = SystemClock.elapsedRealtime();
        if (now - checkedAt < RECHECK_MS) return target;
        checkedAt = now;
        target = "";
        PackageManager packages = context.getPackageManager();
        for (String name : PACKAGES) {
            try {
                ActivityInfo info = packages.getReceiverInfo(new ComponentName(name, RECEIVER), 0);
                if (info.exported && info.enabled && info.applicationInfo.enabled && info.permission == null) {
                    target = name;
                    break;
                }
            } catch (PackageManager.NameNotFoundException absent) {
                // Try the other known distribution.
            }
        }
        return target;
    }

    /** Sends one command to the receiver; false when no receiver is installed. */
    boolean send(String command) {
        String name = target();
        if (name.length() == 0 || command == null) return false;
        try {
            context.sendBroadcast(new Intent(ACTION).setComponent(new ComponentName(name, RECEIVER))
                    .putExtra("command", command));
            return true;
        } catch (RuntimeException refused) {
            Log.w("WeltMedia", "Projection refused a media command: " + refused.getClass().getSimpleName());
            return false;
        }
    }
}
