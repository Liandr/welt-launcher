package com.welt.launcher.vehicle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

/** One instance follows the service's telemetry stream, including while the dashboard is hidden. */
public final class VehicleAlertPolicy {
    public enum Cue { SPEED, BATTERY_10, BATTERY_20, TIRES, FUEL_LOW, FUEL_EMPTY }

    /**
     * How long a changed fuel level of the diesel heater must hold before it is announced.
     * The heater's level signal and the READY flag come from different units. When the car is
     * switched off the level can read "low" or "empty" on one poll while READY still stands,
     * and the voice then started with "Внимание" and was cut by the next poll.
     * The car is polled once a second, so this wait is one more reading: a level is announced
     * when the next poll shows it again, still in READY.
     */
    public static final long FUEL_SETTLE_MS = 1000;

    public static final class Result {
        /** The car is faster than the speed of the alert, which is switched on. */
        public final boolean speeding;
        public final EnumSet<Cue> cues;
        /** What happened to a changed fuel level, in words for the alert journal. Usually empty. */
        public final List<String> notes = new ArrayList<String>();

        private Result(boolean speeding) {
            this.speeding = speeding;
            this.cues = EnumSet.noneOf(Cue.class);
        }
    }

    private final long fuelSettleMs;
    private boolean wasSpeeding;
    private long lastSpeedCueMs;
    private boolean haveSoc, battery10Armed, battery20Armed;
    /** The level this READY session started with, or the last one that held long enough. */
    private Integer lastFuel;
    /** A different level that has been read since {@link #fuelChangedMs} and is still waiting. */
    private Integer fuelChange;
    private long fuelChangedMs;
    private final boolean[] lowWheels = new boolean[4];

    public VehicleAlertPolicy() {
        this(FUEL_SETTLE_MS);
    }

    /** The player's own tests pass 0 to hear a fuel level as soon as it changes. */
    public VehicleAlertPolicy(long fuelSettleMs) {
        this.fuelSettleMs = fuelSettleMs;
    }

    public Result update(VehicleState state, AlertConfig config, long nowElapsedMs) {
        Result result = new Result(speeding(state, config));
        updateFuel(state, config, nowElapsedMs, result);
        if (state == null) return result;
        updateSpeed(state, config, nowElapsedMs, result);
        updateTires(state, config, result.cues);
        if (!ignitionOff(state)) {
            updateBattery(state, config, result.cues);
        }
        return result;
    }

    public static boolean speeding(VehicleState state, AlertConfig config) {
        if (state == null || ignitionOff(state) || !validSpeed(state.speedKmh)) return false;
        // Compare the same calibrated whole km/h that is shown on the dashboard.
        return config.speedEnabled && Math.round(state.speedKmh) > config.speedKmh;
    }

    /** Monotonic deadline for the service timer; use only while the current sample is still above the speed. */
    public long nextSpeedCueMs(AlertConfig config) {
        if (!wasSpeeding) return -1;
        return lastSpeedCueMs + repeatMs(config);
    }

    private static long repeatMs(AlertConfig config) {
        return 1000L * config.speedRepeatSeconds;
    }

    private void updateSpeed(VehicleState state, AlertConfig config, long now, Result result) {
        if (!result.speeding) {
            // Missing telemetry suppresses playback. It does not manufacture a new crossing on reconnection.
            if (ignitionOff(state) || validSpeed(state.speedKmh) || !config.speedEnabled) wasSpeeding = false;
            return;
        }
        if (!wasSpeeding || now - lastSpeedCueMs >= repeatMs(config)) {
            result.cues.add(Cue.SPEED);
            lastSpeedCueMs = now;
        }
        wasSpeeding = true;
    }

    private void updateBattery(VehicleState state, AlertConfig config, EnumSet<Cue> cues) {
        Double soc = state.socPercent;
        if (!validSoc(soc)) return;
        if (!haveSoc) {
            battery10Armed = soc > 10;
            battery20Armed = soc > 20;
            haveSoc = true;
            return;
        }
        if (!Boolean.TRUE.equals(state.charging)) {
            if (soc <= 10 && battery10Armed && config.battery10) cues.add(Cue.BATTERY_10);
            else if (soc <= 20 && battery20Armed && config.battery20) cues.add(Cue.BATTERY_20);
        }
        // The BMS reports tenths of a percent. A full percentage point above a previously
        // crossed threshold rearms it, preventing repeated warnings on small SOC oscillations.
        if (soc <= 10) battery10Armed = false;
        else if (soc >= 11) battery10Armed = true;
        if (soc <= 20) battery20Armed = false;
        else if (soc >= 21) battery20Armed = true;
    }

    private void updateFuel(VehicleState state, AlertConfig config, long now, Result result) {
        String outside = state == null ? "no fresh data"
                : ignitionOff(state) ? "ignition off"
                : !state.isReady() ? "READY left (" + state.powertrainModeRaw + ")"
                : !state.equipment.hasFuelHeater ? "no fuel heater" : null;
        if (outside != null) {
            dropFuelChange(now, outside, result);
            lastFuel = null;
            return;
        }
        Integer fuel = state.fuelLevel;
        // A missing reading neither confirms a change nor takes it back.
        if (fuel == null || fuel < 0 || fuel > 2) return;
        if (lastFuel == null) {
            // The first reading of a READY session is where the session starts, not an event.
            lastFuel = fuel;
            return;
        }
        if (fuel.equals(lastFuel)) {
            dropFuelChange(now, "back to " + fuel, result);
            return;
        }
        // The age of a change is counted between readings, so a repeated old sample cannot confirm it.
        long at = state.sampleElapsedMs > 0 ? state.sampleElapsedMs : now;
        if (!fuel.equals(fuelChange)) {
            dropFuelChange(now, "changed to " + fuel, result);
            fuelChange = fuel;
            fuelChangedMs = at;
            if (fuelSettleMs > 0) result.notes.add("fuel level " + lastFuel + " -> " + fuel + ", waiting " + fuelSettleMs + " ms");
        }
        if (at - fuelChangedMs < fuelSettleMs) return;
        if (fuel == 1 && config.fuelLow) result.cues.add(Cue.FUEL_LOW);
        if (fuel == 0 && config.fuelEmpty) result.cues.add(Cue.FUEL_EMPTY);
        if (fuelSettleMs > 0) result.notes.add("fuel level " + fuel + " held " + (at - fuelChangedMs) + " ms, accepted");
        lastFuel = fuel;
        fuelChange = null;
    }

    private void dropFuelChange(long now, String why, Result result) {
        if (fuelChange == null) return;
        result.notes.add("fuel level " + fuelChange + " not announced, held under " + Math.max(0, now - fuelChangedMs)
                + " ms: " + why);
        fuelChange = null;
    }

    private void updateTires(VehicleState state, AlertConfig config, EnumSet<Cue> cues) {
        if (ignitionOff(state) || !state.equipment.hasTpms
                || state.powertrainModeRaw != null && state.powertrainModeRaw != 2) {
            Arrays.fill(lowWheels, false);
            return;
        }
        // A missing READY or pressure sample must not rearm a wheel which is still low.
        if (state.powertrainModeRaw == null) return;
        for (int i = 0; i < lowWheels.length; i++) {
            if (!validPressure(state, i)) continue;
            boolean low = state.tirePressureKpa[i] < 200;
            if (low && !lowWheels[i] && config.tiresLow) cues.add(Cue.TIRES);
            lowWheels[i] = low;
        }
    }

    public static boolean enabled(Cue cue, AlertConfig config) {
        switch (cue) {
            case SPEED: return config.speedEnabled;
            case BATTERY_10: return config.battery10;
            case BATTERY_20: return config.battery20;
            case TIRES: return config.tiresLow;
            case FUEL_LOW: return config.fuelLow;
            case FUEL_EMPTY: return config.fuelEmpty;
            default: throw new AssertionError(cue);
        }
    }

    /** Check again immediately before playing a queued notification. */
    public static boolean relevant(Cue cue, VehicleState state, AlertConfig config, boolean speeding) {
        if (state == null || !enabled(cue, config) || ignitionOff(state)) return false;
        switch (cue) {
            case SPEED: return speeding;
            case BATTERY_10:
            case BATTERY_20:
                if (!validSoc(state.socPercent) || Boolean.TRUE.equals(state.charging)) return false;
                if (cue == Cue.BATTERY_10) return state.socPercent <= 10;
                return state.socPercent <= 20 && (state.socPercent > 10 || !config.battery10);
            case FUEL_LOW:
            case FUEL_EMPTY:
                return state.isReady() && state.equipment.hasFuelHeater && state.fuelLevel != null
                        && state.fuelLevel == (cue == Cue.FUEL_LOW ? 1 : 0);
            case TIRES:
                if (!state.equipment.hasTpms || !Integer.valueOf(2).equals(state.powertrainModeRaw)) return false;
                for (int i = 0; i < state.tirePressureKpa.length; i++)
                    if (validPressure(state, i) && state.tirePressureKpa[i] < 200) return true;
                return false;
            default: throw new AssertionError(cue);
        }
    }

    private static boolean ignitionOff(VehicleState state) {
        return Integer.valueOf(0).equals(state.powerModeRaw);
    }

    private static boolean validSpeed(Double value) {
        return value != null && value >= 0 && value <= 300 * TelemetryCodec.MAX_SPEED_DISPLAY_FACTOR;
    }

    private static boolean validSoc(Double value) {
        return value != null && value >= 0 && value <= 100;
    }

    private static boolean validPressure(VehicleState state, int wheel) {
        Double kpa = state.tirePressureKpa[wheel];
        // The codec leaves pressure null if the MCU raw reading or communication flag is invalid.
        return !Boolean.TRUE.equals(state.tireCommunicationFault[wheel])
                && kpa != null && kpa > 0 && !kpa.isInfinite();
    }
}
