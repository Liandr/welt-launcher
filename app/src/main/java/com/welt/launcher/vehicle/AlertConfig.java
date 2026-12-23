package com.welt.launcher.vehicle;

/** A consistent snapshot shared by the speed indicator, alert policy and settings. */
public final class AlertConfig {
    public static final int MIN_SPEED = 1, MAX_SPEED = 300;
    public static final int MIN_REPEAT = 1, MAX_REPEAT = 3600;

    private static final AlertConfig DEFAULTS = new AlertConfig(false, 90, 5, true, true, true, true, true);

    /** The one speed alert: above this speed the reading flashes red and the double tone repeats. */
    public final boolean speedEnabled;
    public final int speedKmh, speedRepeatSeconds;
    public final boolean battery10, battery20, tiresLow, fuelLow, fuelEmpty;

    public AlertConfig(boolean speedEnabled, int speedKmh, int speedRepeatSeconds,
                       boolean battery10, boolean battery20, boolean tiresLow, boolean fuelLow, boolean fuelEmpty) {
        this.speedEnabled = speedEnabled;
        this.speedKmh = speedKmh;
        this.speedRepeatSeconds = speedRepeatSeconds;
        this.battery10 = battery10;
        this.battery20 = battery20;
        this.tiresLow = tiresLow;
        this.fuelLow = fuelLow;
        this.fuelEmpty = fuelEmpty;
    }

    public static AlertConfig defaults() { return DEFAULTS; }

    public static boolean validSpeed(int kmh) { return MIN_SPEED <= kmh && kmh <= MAX_SPEED; }

    public static boolean validRepeat(int seconds) { return MIN_REPEAT <= seconds && seconds <= MAX_REPEAT; }
}
