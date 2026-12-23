package com.welt.launcher;

import android.content.SharedPreferences;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.UUID;

/** Reuse an elapsedRealtime clock reference across process restarts within the same boot. */
final class BootClockReference {
    private static final String BOOT_ID = readBootId();

    static String bootId() { return BOOT_ID; }

    static DisplayClock.Reference read(SharedPreferences prefs) {
        return DisplayClock.Reference.restore(BOOT_ID, prefs.getString("boot", null),
                prefs.getLong("utc", 0), prefs.getLong("elapsed", -1),
                prefs.getBoolean("confirmed", false), SystemClock.elapsedRealtime());
    }

    static void save(SharedPreferences prefs, DisplayClock.Reference reference) {
        if (BOOT_ID != null) prefs.edit().putString("boot", BOOT_ID)
                .putLong("utc", reference.unixMillis).putLong("elapsed", reference.elapsedMillis)
                .putBoolean("confirmed", reference.previouslyConfirmed).apply();
    }

    private static String readBootId() {
        try (BufferedReader input = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
            String id = input.readLine();
            if (id != null && id.length() == 36) return UUID.fromString(id).toString();
        } catch (IOException | IllegalArgumentException | SecurityException unavailable) {
            // An unidentifiable boot can use a reference only in memory.
        }
        return null;
    }
}
