package com.welt.launcher.vehicle;

/**
 * The trip since the car was last switched on, deliberately independent of Android for verification.
 *
 * Its distance is the odometer now less the odometer when the trip began: the same readings the mileage by day
 * is counted from, so the two cannot drift apart. The speed is integrated over time as well: the energy estimate
 * is measured against that integral, and it stands in for the distance while no odometer reading is known.
 * (The integral ran behind the odometer by a kilometre in sixty-eight: the owner saw 67 next to 68 after one
 * trip in a day.)
 */
public final class TripStatistics {
    /**
     * The furthest the odometer moves between two readings, in tenths of a kilometre, with the kilometres still
     * counted into this trip: what is driven before the head unit has started, or while the launcher restarts.
     * A longer step, or a step back, is another odometer or kilometres of trips the launcher did not see.
     */
    static final int ODOMETER_GAP = 50;

    private double distanceKm, maxSpeedKmh, energyKwh, energyDistanceKm;
    /** The odometer when the trip began and as last read, in tenths of a kilometre; -1 while unknown. */
    private long odometerStart = -1, odometerLast = -1;
    /** The trip began before any reading was known: the first one to come is its beginning. */
    private boolean odometerPending;
    private long startedWallMs;
    private boolean incomplete, offObserved;
    private boolean zeroEnergyBaseline;
    private Integer lastPowerMode;
    private long previousElapsedMs = -1;
    private Double previousSpeed, previousConsumption;

    public static final class Snapshot {
        /** By the odometer when byOdometer, otherwise the integral of the speed. */
        public final Double distanceKm, maxSpeedKmh, estimatedConsumptionKwh;
        /** The distance is the difference of two odometer readings, exact to their tenth of a kilometre. */
        public final boolean byOdometer;
        /** The integral of the speed: an estimate, and what the energy is measured against. */
        public final double integratedKm;
        /** For persistence: the odometer when the trip began and as last read, tenths of a kilometre, -1 unknown. */
        public final long odometerStart, odometerLast;
        /** Physical maximum is persisted; maxSpeedKmh may be display calibrated. */
        public final Double physicalMaxSpeedKmh;
        /** No physical regeneration counter is supported by the examined firmware. */
        public final Double regenerationKwh = null;
        public final boolean incomplete, energyIncomplete, offObserved;
        public final long startedWallMs;
        public final Integer lastPowerMode;
        public final double energyDistanceKm;
        public final boolean zeroEnergyBaseline;

        Snapshot(TripStatistics t, double displayFactor) {
            byOdometer = t.odometerStart >= 0 && t.odometerLast >= t.odometerStart;
            distanceKm = byOdometer ? (t.odometerLast - t.odometerStart) / 10.0 : t.distanceKm;
            integratedKm = t.distanceKm;
            odometerStart = t.odometerStart;
            odometerLast = t.odometerLast;
            physicalMaxSpeedKmh = t.maxSpeedKmh;
            maxSpeedKmh = t.maxSpeedKmh * displayFactor;
            estimatedConsumptionKwh = t.energyDistanceKm > 0 ? Double.valueOf(t.energyKwh)
                    : t.zeroEnergyBaseline && t.distanceKm == 0 ? Double.valueOf(0) : null;
            incomplete = t.incomplete;
            energyIncomplete = t.incomplete || t.energyDistanceKm + 0.000001 < t.distanceKm;
            startedWallMs = t.startedWallMs;
            lastPowerMode = t.lastPowerMode;
            offObserved = t.offObserved;
            energyDistanceKm = t.energyDistanceKm;
            zeroEnergyBaseline = t.zeroEnergyBaseline;
        }
    }

    public void restore(double distance, double maximum, double energy, double energyDistance,
                        boolean partial, long start, Integer power, boolean sawOff) {
        restore(distance, maximum, energy, energyDistance, partial, start, power, sawOff, false);
    }

    public void restore(double distance, double maximum, double energy, double energyDistance,
                        boolean partial, long start, Integer power, boolean sawOff, boolean zeroBaseline) {
        distanceKm = sane(distance);
        maxSpeedKmh = sane(maximum);
        energyKwh = sane(energy);
        energyDistanceKm = Math.min(distanceKm, sane(energyDistance));
        startedWallMs = Math.max(0, start);
        incomplete = partial;
        lastPowerMode = power;
        offObserved = sawOff;
        zeroEnergyBaseline = zeroBaseline && distanceKm == 0 && energyDistanceKm == 0;
        // A process restart cannot supply samples for the missing time interval.
        if (start > 0 && power != null && power == 2) incomplete = true;
        odometerStart = odometerLast = -1;
        odometerPending = false;
        breakContinuity();
    }

    /**
     * The odometer readings saved with the trip, in tenths of a kilometre; -1 for one that was not known.
     * A trip saved without them, as by a launcher before 3.6.5, keeps its integral until the next trip begins.
     */
    public void restoreOdometer(long start, long last) {
        odometerLast = last > 0 ? last : -1;
        odometerStart = start >= 0 && start <= odometerLast ? start : -1;
        odometerPending = false;
    }

    /**
     * Takes the odometer, in tenths of a kilometre, as the mileage journal accepted it: the journal has already
     * turned away single wrong frames. Zero or less is no reading.
     */
    public void odometer(long reading) {
        if (reading <= 0) return;
        if (odometerStart >= 0) {
            long step = reading - odometerLast;
            // Not driven in this trip: the beginning moves along, and the distance stays.
            if (step < 0 || step > ODOMETER_GAP) odometerStart += step;
            // Another odometer that reads less than the trip is long: the integral serves until the next trip.
            if (odometerStart < 0) odometerStart = -1;
        } else if (odometerPending) {
            // What the speed has shown so far was driven before this reading.
            odometerStart = Math.max(0, reading - Math.round(distanceKm * 10));
            odometerPending = false;
        }
        odometerLast = reading;
    }

    /** A trip begins at the last reading taken: the car has stood since. */
    private void beginAtOdometer() {
        odometerStart = odometerLast;
        odometerPending = odometerLast < 0;
    }

    private static double sane(double value) {
        return Double.isNaN(value) || Double.isInfinite(value) || value < 0 ? 0 : value;
    }

    private void reset(long wallMs) {
        distanceKm = maxSpeedKmh = energyKwh = energyDistanceKm = 0;
        startedWallMs = wallMs;
        incomplete = false;
        offObserved = false;
        zeroEnergyBaseline = false;
        beginAtOdometer();
        breakContinuity();
    }

    /** User reset is local; it preserves the last ignition state and pending OFF edge. */
    public void resetTrip(long wallMs) {
        boolean pendingOff = offObserved;
        reset(Math.max(0, wallMs));
        offObserved = pendingOff;
        zeroEnergyBaseline = true;
    }

    public void sample(long elapsedMs, long wallMs, Integer powerMode, Double speed,
                       Double consumptionKwhPer100Km) {
        if (powerMode == null && startedWallMs > 0) incomplete = true;
        if (powerMode != null && powerMode == 0) offObserved = true;
        boolean active = powerMode != null && powerMode == 2;
        if (active && offObserved) reset(wallMs);
        if (active && startedWallMs == 0) {
            startedWallMs = wallMs;
            // The car may have started before the launcher process.
            incomplete = true;
            beginAtOdometer();
        }
        if (powerMode != null) lastPowerMode = powerMode;

        if (!active || speed == null || speed < 0 || speed > 300 ||
                speed.isNaN() || speed.isInfinite()) {
            if (active && startedWallMs > 0) incomplete = true;
            breakContinuity();
            return;
        }
        maxSpeedKmh = Math.max(maxSpeedKmh, speed);
        if (previousElapsedMs >= 0 && previousSpeed != null) {
            long dtMs = elapsedMs - previousElapsedMs;
            // Do not extrapolate stale speed through sleep, Binder failure or process gaps.
            if (dtMs > 0 && dtMs <= 4000) {
                double distance = (previousSpeed + speed) * 0.5 * dtMs / 3600000.0;
                distanceKm += distance;
                if (validConsumption(consumptionKwhPer100Km) && validConsumption(previousConsumption)) {
                    energyKwh += distance * (previousConsumption + consumptionKwhPer100Km) / 200.0;
                    energyDistanceKm += distance;
                }
            } else if (dtMs > 4000 || dtMs < 0) {
                incomplete = true;
            }
        }
        previousElapsedMs = elapsedMs;
        previousSpeed = speed;
        previousConsumption = consumptionKwhPer100Km;
    }

    private boolean validConsumption(Double value) {
        return value != null && !value.isNaN() && !value.isInfinite() && value >= 0;
    }

    public void markGap() {
        if (startedWallMs > 0 && lastPowerMode != null && lastPowerMode == 2) incomplete = true;
        breakContinuity();
    }

    private void breakContinuity() {
        previousElapsedMs = -1;
        previousSpeed = previousConsumption = null;
    }

    /** Physical snapshot for persistence and distance/energy verification. */
    public Snapshot snapshot() { return new Snapshot(this, 1); }

    public Snapshot snapshot(double displayFactor) {
        if (!TelemetryCodec.validSpeedDisplayFactor(displayFactor))
            throw new IllegalArgumentException("Speed display factor");
        return new Snapshot(this, displayFactor);
    }
}
