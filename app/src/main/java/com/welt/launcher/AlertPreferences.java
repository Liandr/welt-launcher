package com.welt.launcher;

import android.content.SharedPreferences;

import com.welt.launcher.vehicle.AlertConfig;

public final class AlertPreferences {
    private static final String PREFIX = "sound_alert_";
    /**
     * The one speed alert keeps the keys of the former second threshold, whose sound, colour and repeat
     * it has: a threshold the owner had set up is found as it was left.
     */
    static final String SPEED_ENABLED = PREFIX + "second_enabled", SPEED_KMH = PREFIX + "second_kmh",
            SPEED_REPEAT = PREFIX + "second_repeat_s";
    /** The former first threshold; {@link #upgrade} reads it once and removes it. */
    private static final String OLD_ENABLED = PREFIX + "first_enabled", OLD_KMH = PREFIX + "first_kmh",
            OLD_REPEAT = PREFIX + "first_repeat_s";
    private static final int OLD_DEFAULT_KMH = 60, OLD_DEFAULT_REPEAT = 15;
    static final String BATTERY_10 = PREFIX + "battery_10", BATTERY_20 = PREFIX + "battery_20";
    static final String TIRES_LOW = PREFIX + "tires_low", FUEL_LOW = PREFIX + "fuel_low", FUEL_EMPTY = PREFIX + "fuel_empty";

    private AlertPreferences() { }

    static boolean isAlertKey(String key) { return key != null && key.startsWith(PREFIX); }

    public static AlertConfig read(SharedPreferences prefs) {
        upgrade(prefs);
        AlertConfig defaults = AlertConfig.defaults();
        int speed = prefs.getInt(SPEED_KMH, defaults.speedKmh);
        return new AlertConfig(prefs.getBoolean(SPEED_ENABLED, defaults.speedEnabled),
                AlertConfig.validSpeed(speed) ? speed : defaults.speedKmh,
                repeat(prefs, SPEED_REPEAT, defaults.speedRepeatSeconds),
                prefs.getBoolean(BATTERY_10, defaults.battery10), prefs.getBoolean(BATTERY_20, defaults.battery20),
                prefs.getBoolean(TIRES_LOW, defaults.tiresLow), prefs.getBoolean(FUEL_LOW, defaults.fuelLow),
                prefs.getBoolean(FUEL_EMPTY, defaults.fuelEmpty));
    }

    /** Switches the speed alert on or off, as its switch in the settings does. */
    public static void setSpeedEnabled(SharedPreferences prefs, boolean enabled) {
        upgrade(prefs);
        prefs.edit().putBoolean(SPEED_ENABLED, enabled).apply();
    }

    /** Sets the speed of the alert and switches the alert on. False when the speed is out of range. */
    public static boolean setSpeedLimit(SharedPreferences prefs, int kmh) {
        if (!AlertConfig.validSpeed(kmh)) return false;
        upgrade(prefs);
        prefs.edit().putInt(SPEED_KMH, kmh).putBoolean(SPEED_ENABLED, true).apply();
        return true;
    }

    /**
     * Up to 3.6.6 there were two speed thresholds. An owner who used only the first keeps the warning:
     * its speed and repeat become those of the one alert. Where the second was on, it stays as it was.
     * Every reader comes through here, so nobody sees the settings before they are carried over.
     */
    private static void upgrade(SharedPreferences prefs) {
        if (!prefs.contains(OLD_ENABLED) && !prefs.contains(OLD_KMH) && !prefs.contains(OLD_REPEAT)) return;
        SharedPreferences.Editor edit = prefs.edit();
        if (prefs.getBoolean(OLD_ENABLED, false) && !prefs.getBoolean(SPEED_ENABLED, false)) {
            int kmh = prefs.getInt(OLD_KMH, OLD_DEFAULT_KMH);
            int repeat = prefs.getInt(OLD_REPEAT, OLD_DEFAULT_REPEAT);
            edit.putBoolean(SPEED_ENABLED, true)
                    .putInt(SPEED_KMH, AlertConfig.validSpeed(kmh) ? kmh : OLD_DEFAULT_KMH)
                    .putInt(SPEED_REPEAT, AlertConfig.validRepeat(repeat) ? repeat : OLD_DEFAULT_REPEAT);
        }
        edit.remove(OLD_ENABLED).remove(OLD_KMH).remove(OLD_REPEAT).apply();
    }

    private static int repeat(SharedPreferences prefs, String key, int fallback) {
        int value = prefs.getInt(key, fallback);
        return AlertConfig.validRepeat(value) ? value : fallback;
    }
}
