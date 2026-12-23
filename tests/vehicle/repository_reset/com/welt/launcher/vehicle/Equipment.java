package com.welt.launcher.vehicle;

import android.content.Context;

/** Test equipment only: avoids content-provider calls and optional vehicle reads. */
public final class Equipment {
    private static boolean configuredPtc;
    private static boolean configuredRearDefog, configuredMirrorHeating;
    private static boolean configuredSeatHeating;
    private static boolean configuredFuelHeater;
    private static int configuredHeat;
    public boolean hasTpms, hasFuelHeater, hasBatteryPtcHeating, hasBatteryFuelHeating, hasSunroof;
    public boolean hasRearDefog, hasMirrorHeating, hasReverseSound;
    public boolean hasSeatHeating;
    public int heatConfig;
    public static void reset() {
        configuredPtc = configuredRearDefog = configuredMirrorHeating = configuredSeatHeating = false;
        configuredHeat = 0;
        configuredFuelHeater = false;
    }
    public static void configurePtc(int heatConfig) { configuredPtc = true; configuredHeat = heatConfig; }
    public static void configureSeatHeating() { configuredSeatHeating = true; }
    public static void configureFuelHeater() { configuredFuelHeater = true; }
    public static void configureRearHeating(boolean rearWindow, boolean mirrors) {
        configuredRearDefog = rearWindow;
        configuredMirrorHeating = mirrors;
    }
    public static Equipment projectProfile() {
        Equipment result = new Equipment();
        result.hasBatteryPtcHeating = configuredPtc; result.heatConfig = configuredHeat;
        result.hasRearDefog = configuredRearDefog;
        result.hasMirrorHeating = configuredMirrorHeating;
        result.hasSeatHeating = configuredSeatHeating;
        result.hasFuelHeater = configuredFuelHeater;
        return result;
    }
    public static Equipment read(Context context, Equipment previous) { return previous; }
}
