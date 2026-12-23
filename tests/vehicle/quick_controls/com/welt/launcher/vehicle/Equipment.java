package com.welt.launcher.vehicle;

import android.content.Context;

public final class Equipment {
    public boolean hasAutoHold = true, hasHdc = true, hasCreep = true, hasPowerHandles = true;
    public boolean hasSteeringMode, hasEspMode;
    public boolean hasRearDefog, hasMirrorHeating, hasSeatHeating, hasReverseSound;
    public final boolean hasDieselHeaterSwitch;
    private final int heatConfig, batteryHeatConfig;
    static Equipment live;
    Equipment() { this(1, 6); }
    Equipment(int heat, int battery) {
        heatConfig = heat;
        batteryHeatConfig = battery;
        hasDieselHeaterSwitch = heat == 1 && (battery == 6 || battery == 7);
    }
    public static Equipment projectProfile() { return new Equipment(); }
    static Equipment read(Context context, Equipment fallback) {
        return live == null ? fallback : live;
    }
    public int get(String key, int fallback) {
        if ("car_heating_function".equals(key)) return heatConfig;
        if ("car_battery_heat".equals(key)) return batteryHeatConfig;
        if ("car_eps".equals(key)) return hasSteeringMode ? 1 : 0;
        if ("car_esc".equals(key)) return hasEspMode ? 1 : 0;
        if ("car_avas".equals(key)) return hasReverseSound ? 1 : 0;
        if ("car_seatch".equals(key)) return hasSeatHeating ? 1 : 0;
        return "car_psunfoof".equals(key) || "car_rwhd".equals(key) ? 1 : fallback;
    }
}
