package com.welt.launcher;

import android.Manifest;
import android.app.AlarmManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.TimeZone;

/** Applies a fresh sample from the connected, bonded phone to the Android system clock. */
final class PhoneClockSync {
    private static final String STORE = "bluetooth_time_reference";
    private static final long EARLIEST = 1577836800000L; // 2020-01-01 UTC
    private static final long LATEST = 2147483647999L; // 32-bit time_t on the CQ1301
    private static final int MAX_SAMPLE_AGE_MS = 5000;
    interface WallClock {
        long read();
        boolean set(long utc);
    }
    private static final WallClock ANDROID_CLOCK = new WallClock() {
        @Override public long read() { return System.currentTimeMillis(); }
        @Override public boolean set(long utc) { return SystemClock.setCurrentTimeMillis(utc); }
    };
    private final Context context;
    private final SharedPreferences cache;
    private final WallClock clock;
    private volatile DisplayClock.Reference reference;

    PhoneClockSync(Context context) {
        this(context, ANDROID_CLOCK);
    }

    PhoneClockSync(Context context, WallClock clock) {
        this.context = context.getApplicationContext();
        this.clock = clock;
        cache = this.context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        reference = BootClockReference.read(cache);
    }

    static DisplayClock.Reference atStartup(Context context) {
        return BootClockReference.read(context.getSharedPreferences(STORE, Context.MODE_PRIVATE));
    }

    boolean confirmed(long wallMillis, long elapsedMillis) {
        DisplayClock.Reference current = reference;
        return current != null && current.matches(wallMillis, elapsedMillis);
    }

    boolean apply(long phoneUtcMillis, long receivedElapsedMillis, String zoneId) {
        long elapsed = SystemClock.elapsedRealtime();
        long age = elapsed - receivedElapsedMillis;
        if (receivedElapsedMillis < 0 || age < 0 || age > MAX_SAMPLE_AGE_MS
                || phoneUtcMillis < EARLIEST || phoneUtcMillis > LATEST - age
                || zoneId == null || !Arrays.asList(TimeZone.getAvailableIDs()).contains(zoneId)) return false;
        long target = phoneUtcMillis + age;
        long wall = clock.read();
        DisplayClock.Reference ntp = NetworkClockMonitor.atStartup(context);
        if (ntp != null && ntp.matches(wall, elapsed) && !ntp.matches(target, elapsed)) return false;

        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        boolean changeZone = !zoneId.equals(TimeZone.getDefault().getID());
        if (context.checkSelfPermission(Manifest.permission.SET_TIME) != PackageManager.PERMISSION_GRANTED
                || (changeZone && (alarms == null || context.checkSelfPermission(Manifest.permission.SET_TIME_ZONE)
                != PackageManager.PERMISSION_GRANTED))) return false;
        try {
            if (Math.abs(wall - target) > 250 && !clock.set(target)) return false;
            if (changeZone) {
                alarms.setTimeZone(zoneId);
                TimeZone.setDefault(null); // Re-read the system zone before acknowledging the phone.
            }
            elapsed = SystemClock.elapsedRealtime();
            long expected = phoneUtcMillis + (elapsed - receivedElapsedMillis);
            if (!zoneId.equals(TimeZone.getDefault().getID())
                    || Math.abs(clock.read() - expected) > 1500) return false;
            DisplayClock.Reference sample = new DisplayClock.Reference(phoneUtcMillis, receivedElapsedMillis, true);
            BootClockReference.save(cache, sample);
            reference = sample;
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
