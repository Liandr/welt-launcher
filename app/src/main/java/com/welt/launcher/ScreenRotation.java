package com.welt.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.util.Log;

import com.welt.launcher.vehicle.VehicleState;

import java.io.File;

/**
 * The motorised screen of the head unit.
 *
 * The firmware turns it on its rotation key: the input service checks the car and sends a broadcast,
 * and the orientation manager in system_server starts the drive. Every such broadcast turns the screen
 * to its other position. The launcher sends the same broadcast after the same checks.
 *
 * In landscape SystemUI looks at the application in front once a second and turns the screen back
 * unless its code names that application. So before the first turn the launcher reads whether its
 * own name is there.
 */
final class ScreenRotation {
    private static final String TAG = "WeltRotation";
    private static final String TURN = "android.intent.action.YFTECH_GPIO_KEY";
    /** Reports of the drive; extra RMStatus: 0 finished, 1 turning, 2 failed. */
    private static final String STATUS = "android.intent.action.YFTECH_RMSTATUS_KEY";
    /** "3" in portrait and "0" in landscape; absent on a device without the drive. */
    private static final String POSITION = "persist.sys.hwrotation";
    private static final String ENABLED = "sys.rotation.enable";
    private static final String SYSTEM_UI = "com.android.systemui";

    private final Context context;
    private final BroadcastReceiver reports = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            turning = intent.getIntExtra("RMStatus", 0) == 1;
        }
    };
    private volatile Boolean stays;
    private boolean turning, listening;
    private long requestedAt = -1, warnedAt = -1;

    ScreenRotation(Context context) {
        this.context = context.getApplicationContext();
        if (!isSupported()) return;
        Thread reader = new Thread("welt-rotation") {
            @Override public void run() { stays = staysInLandscape(ScreenRotation.this.context); }
        };
        reader.setPriority(Thread.MIN_PRIORITY);
        reader.start();
    }

    /** True on a head unit that reports the position of its screen, that is, has the drive. */
    static boolean isSupported() { return !property(POSITION).isEmpty(); }

    void start() {
        if (listening || !isSupported()) return;
        context.registerReceiver(reports, new IntentFilter(STATUS));
        listening = true;
    }

    void stop() {
        if (!listening) return;
        context.unregisterReceiver(reports);
        listening = false;
        turning = false;
    }

    /**
     * Turns the screen to its other position.
     * @return what to tell the driver when the screen is not turned, or null once the request is sent
     */
    String toggle(VehicleState car) {
        long now = SystemClock.elapsedRealtime();
        boolean toLandscape = !"0".equals(property(POSITION));
        String refusal = ScreenRotationRule.refusal(car == null ? null : car.powerModeRaw, car == null ? null : car.gearRaw,
                property(ENABLED), turning, requestedAt < 0 ? -1 : now - requestedAt, toLandscape, stays,
                warnedAt < 0 ? -1 : now - warnedAt);
        if (refusal != null) {
            warnedAt = ScreenRotationRule.RETURNS.equals(refusal) ? now : -1;
            Log.i(TAG, "not turned: " + refusal);
            return refusal;
        }
        warnedAt = -1;
        requestedAt = now;
        Log.i(TAG, "turn to " + (toLandscape ? "landscape" : "portrait"));
        try {
            context.sendBroadcast(new Intent(TURN));
        } catch (RuntimeException refused) {
            Log.w(TAG, "request not sent: " + refused);
            requestedAt = -1;
            return Lang.key("Головное устройство не приняло запрос на поворот экрана");
        }
        return null;
    }

    /**
     * Whether SystemUI's code names this launcher among the applications it leaves in landscape.
     * @return null when its code could not be read
     */
    static Boolean staysInLandscape(Context context) {
        try {
            File apk = new File(context.getPackageManager().getApplicationInfo(SYSTEM_UI, 0).sourceDir);
            return ScreenRotationRule.names(apk, context.getPackageName());
        } catch (Exception | LinkageError unreadable) {
            Log.w(TAG, "SystemUI not read: " + unreadable);
            return null;
        }
    }

    private static String property(String name) {
        try {
            Object value = Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, name);
            return value == null ? "" : (String) value;
        } catch (Exception | LinkageError unavailable) {
            return "";
        }
    }
}
