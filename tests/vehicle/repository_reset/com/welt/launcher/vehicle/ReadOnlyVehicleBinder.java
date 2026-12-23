package com.welt.launcher.vehicle;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Deterministic fake. It never imports Android Binder or accesses a device. */
public final class ReadOnlyVehicleBinder {
    public int successes;
    public String lastError;
    public static volatile int speedRaw = 1600, powerMode = 2, consumptionRaw = 200;
    public static volatile Integer ptcWorkRaw = 0, airPtcFlag = 0;
    public static volatile Integer socRaw = 700, sohRaw = 970, stockRangeRaw = 200;
    /** The odometer in tenths of a kilometre; null when the MCU does not answer. */
    public static volatile Integer odometerRaw = 461571;
    public static Integer driverSetpoint, passengerSetpoint, climateSync, climateOn, fanLevel;
    public static Integer rearDefogState;
    public static int rearDefogReads;
    public static Integer powertrainMode, fuelLevel;
    public static int fuelReads;
    public static Integer driverSeatHeat, passengerSeatHeat;
    public static int seatHeatingReads;
    public static int[] history10 = history(20), history50 = history(20), history100 = history(20);
    public static volatile int polls;
    private static final AtomicBoolean blockSpeed = new AtomicBoolean();
    public static CountDownLatch entered, release;
    public static Runnable duringSpeed;
    public static void reset() {
        speedRaw = 1600; powerMode = 2; consumptionRaw = 200; polls = 0;
        ptcWorkRaw = 0; airPtcFlag = 0;
        socRaw = 700; sohRaw = 970; stockRangeRaw = 200;
        odometerRaw = 461571;
        driverSetpoint = passengerSetpoint = climateSync = climateOn = fanLevel = null;
        rearDefogState = null;
        rearDefogReads = 0;
        powertrainMode = 2; fuelLevel = 0; fuelReads = 0;
        driverSeatHeat = passengerSeatHeat = null;
        seatHeatingReads = 0;
        history10 = history(20); history50 = history(20); history100 = history(20);
        entered = release = null; blockSpeed.set(false); duringSpeed = null;
    }
    public static void blockNextSpeed() {
        entered = new CountDownLatch(1); release = new CountDownLatch(1); blockSpeed.set(true);
    }
    public void beginPoll() { successes = 0; lastError = null; polls++; }
    public Integer readNative(String service, int transaction, int... args) {
        successes++;
        if ("yfcarinfo".equals(service)) {
            switch (transaction) {
                case 15:
                    if (duringSpeed != null) { Runnable action = duringSpeed; duringSpeed = null; action.run(); }
                    if (blockSpeed.compareAndSet(true, false)) {
                        entered.countDown();
                        try { if (!release.await(3, TimeUnit.SECONDS)) throw new AssertionError("Test failed to release native read"); }
                        catch (InterruptedException e) { throw new AssertionError(e); }
                    }
                    return speedRaw;
                case 22: return powerMode;
                case 9: return consumptionRaw;
                case 16: return 0;
                case 34: return 2;
                case 24: return powertrainMode;
                case 17: return 0;
                case 8: return 1;
                case 7: return args.length > 0 && args[0] == 0 ? odometerRaw : Integer.valueOf(461571);
                case 11: return stockRangeRaw;
                case 5: return 0;
                case 13:
                    switch (args[0]) {
                        case 0: return 163;
                        case 1: return 61;
                        case 2: return 63;
                        case 3: return 60;
                        case 4: return sohRaw;
                        case 5: return 3500;
                        case 6: return 1000;
                        case 7: return 0;
                        case 8: return ptcWorkRaw;
                        default: return null;
                    }
                default: return null;
            }
        }
        if ("yfcarcontrol".equals(service)) {
            if (transaction == 60 && args[0] == 10) return socRaw;
            return 0;
        }
        if ("yfaircondition".equals(service)) {
            switch (transaction) {
                case 4: return climateOn;
                case 12: return args[0] == 0 ? driverSetpoint : passengerSetpoint;
                case 14: return fanLevel;
                case 20:
                    if (args.length != 0) throw new AssertionError("The rear defog getter takes no arguments");
                    ++rearDefogReads;
                    return rearDefogState;
                case 25: return climateSync;
                case 35:
                    if (args.length != 1) throw new AssertionError("The seat heater getter takes one selector");
                    if (args[0] == 0 || args[0] == 1) {
                        ++seatHeatingReads;
                        return args[0] == 0 ? driverSeatHeat : passengerSeatHeat;
                    }
                    if (args[0] >= 0) throw new AssertionError("Only the confirmed front seats may be read");
                    if (args[0] == -236) return 1;
                    if (args[0] == -231) { ++fuelReads; return fuelLevel; }
                    return args[0] == -234 ? airPtcFlag : null;
                default: return null;
            }
        }
        return null;
    }
    public int[] readConsumptionHistory(int argument) {
        int[] result = argument == 2 ? history10 : argument == 10 ? history50 : history100;
        return result == null ? null : result.clone();
    }
    private static int[] history(int value) {
        int[] result = new int[51]; Arrays.fill(result, value); return result;
    }
}
