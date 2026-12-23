package com.welt.launcher.vehicle;

/** Switches stored in the launcher's UI preferences, all off by default. */
public final class ComfortPreferences {
    public static final String AUTO_REAR_DEFOG = "comfort_auto_rear_defog";
    public static final String AUTO_DRIVER_SEAT_HEAT = "comfort_auto_driver_seat_heat";
    public static final String AUTO_PASSENGER_SEAT_HEAT = "comfort_auto_passenger_seat_heat";
    public static final String KEEP_REAR_DEFOG = "comfort_keep_rear_defog";
    public static final String KEEP_REVERSE_SOUND = "comfort_keep_reverse_sound";

    private ComfortPreferences() { }

    public static boolean isKey(String key) {
        return AUTO_REAR_DEFOG.equals(key) || AUTO_DRIVER_SEAT_HEAT.equals(key)
                || AUTO_PASSENGER_SEAT_HEAT.equals(key) || KEEP_REAR_DEFOG.equals(key)
                || KEEP_REVERSE_SOUND.equals(key);
    }
}
