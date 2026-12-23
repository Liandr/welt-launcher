package com.welt.launcher.vehicle;

import com.welt.launcher.Lang;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import java.util.TimeZone;

/** Read-only Android 6 telemetry worker. Keep in the launcher's service, not an Activity. */
public final class VehicleRepository {
    public interface Listener { void onVehicleState(VehicleState state); }

    private static final String SPEED_FACTOR_PREF = "speed_display_factor";
    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences preferences;
    private final ReadOnlyVehicleBinder vehicle = new ReadOnlyVehicleBinder();
    private final ReadOnlyVehicleBinder climateSetpoints;
    private final ReadOnlyVehicleBinder climateControls;
    private final ReadOnlyVehicleBinder rearDefog;
    private final ReadOnlyVehicleBinder seatHeaters;
    private final ReadOnlyVehicleBinder reverseSound;
    private final TripStatistics trip = new TripStatistics();
    /** Distance by calendar day. Touched under stateLock only. */
    private final MileageJournal mileage = new MileageJournal();
    /** Second edition only: the speed by distance, in a file of its own. Touched under stateLock only. */
    private final SpeedHistory speeds;
    private final SharedPreferences speedStore;
    private final Object pollLock = new Object();
    /** Local reset/settings never wait for vendor Binder calls under pollLock. */
    private final Object stateLock = new Object();
    private final Object temperatureLock = new Object();
    private final BatteryTemperatureHistory temperatureHistory = new BatteryTemperatureHistory();
    private Equipment equipment = Equipment.projectProfile();
    /** Second edition only: the row read while the head unit starts is checked against the remembered one. */
    private final EquipmentSource equipmentSource;
    private HandlerThread thread;
    private Handler worker;
    private volatile boolean running;
    private volatile int generation;
    private Runnable poller;
    private volatile Double temperatureOffset;
    private final double defaultSpeedDisplayFactor;
    private volatile double speedDisplayFactor;
    private volatile RangeEstimator.Mode rangeMode = RangeEstimator.Mode.SYSTEM;
    private volatile double manualRangeFactor = 1;
    private volatile int autoRangeWindowKm = RangeEstimator.DEFAULT_WINDOW_KM;
    private volatile Double nominalBatteryCapacityKwh = RangeEstimator.DEFAULT_NOMINAL_CAPACITY_KWH;
    private long stateRevision;
    private VehicleState lastState;
    private long nextEquipmentMs, nextHistoryMs, nextSaveMs;
    private int[] history10, history50, history100;
    private volatile long historyUpdatedMs = -1;

    public VehicleRepository(Context context, Listener listener) {
        this(context, listener, false);
    }

    public VehicleRepository(Context context, Listener listener, boolean secondEdition) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        climateSetpoints = secondEdition ? new ReadOnlyVehicleBinder() : null;
        climateControls = secondEdition ? new ReadOnlyVehicleBinder() : null;
        rearDefog = secondEdition ? new ReadOnlyVehicleBinder() : null;
        seatHeaters = secondEdition ? new ReadOnlyVehicleBinder() : null;
        reverseSound = secondEdition ? new ReadOnlyVehicleBinder() : null;
        preferences = this.context.getSharedPreferences("vehicle_repository", Context.MODE_PRIVATE);
        speeds = secondEdition ? new SpeedHistory() : null;
        speedStore = secondEdition ? this.context.getSharedPreferences("speed_history", Context.MODE_PRIVATE) : null;
        equipmentSource = secondEdition ? new EquipmentSource(this.context, preferences) : null;
        if (equipmentSource != null) equipment = equipmentSource.restored();
        temperatureOffset = readOptionalDouble("battery_temperature_offset");
        defaultSpeedDisplayFactor = secondEdition ? TelemetryCodec.V2_DEFAULT_SPEED_DISPLAY_FACTOR
                : TelemetryCodec.DEFAULT_SPEED_DISPLAY_FACTOR;
        Double savedFactor = readOptionalDouble(SPEED_FACTOR_PREF);
        speedDisplayFactor = savedFactor != null && TelemetryCodec.validSpeedDisplayFactor(savedFactor)
                ? savedFactor : defaultSpeedDisplayFactor;
        try { rangeMode = RangeEstimator.modeOrSystem(preferences.getString("range_mode", "SYSTEM")); }
        catch (RuntimeException invalid) { rangeMode = RangeEstimator.Mode.SYSTEM; }
        Double rangeFactor = readOptionalDouble("range_manual_factor");
        if (rangeFactor != null && RangeEstimator.validManualFactor(rangeFactor)) manualRangeFactor = rangeFactor;
        try {
            int window = preferences.getInt("range_auto_window_km", RangeEstimator.DEFAULT_WINDOW_KM);
            if (RangeEstimator.validWindow(window)) autoRangeWindowKm = window;
        } catch (RuntimeException invalid) { }
        Double capacity = readOptionalDouble("range_nominal_capacity_kwh");
        if (RangeEstimator.validNominalCapacity(capacity)) nominalBatteryCapacityKwh = capacity;
        Integer power = preferences.contains("power") ? preferences.getInt("power", -1) : null;
        trip.restore(readDouble("distance"), readDouble("max_speed"), readDouble("energy"),
                readDouble("energy_distance"), preferences.getBoolean("incomplete", true),
                preferences.getLong("started", 0), power, preferences.getBoolean("saw_off", false),
                preferences.getBoolean("zero_energy_baseline", false));
        try { trip.restoreOdometer(preferences.getLong("odometer_start", -1), preferences.getLong("odometer_last", -1)); }
        catch (RuntimeException invalid) { trip.restoreOdometer(-1, -1); }
        try { mileage.restore(preferences.getString("mileage_days", null)); }
        catch (RuntimeException invalid) { mileage.restore(null); }
        if (speeds != null) {
            try { speeds.restore(speedStore.getString("stretches", null)); }
            catch (RuntimeException invalid) { speeds.restore(null); }
        }
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        final int startedGeneration = ++generation;
        thread = new HandlerThread("WeltVehicleReadOnly");
        thread.start();
        worker = new Handler(thread.getLooper());
        final Handler startedWorker = worker;
        nextEquipmentMs = nextHistoryMs = nextSaveMs = 0;
        poller = new Runnable() {
            @Override public void run() {
                if (!running || generation != startedGeneration) return;
                final long sampledRevision;
                synchronized (stateLock) { sampledRevision = stateRevision; }
                final VehicleState state;
                synchronized (pollLock) {
                    if (!running || generation != startedGeneration) return;
                    state = poll(sampledRevision);
                }
                if (!running || generation != startedGeneration) return;
                synchronized (stateLock) {
                    if (stateRevision == sampledRevision) lastState = state;
                }
                dispatch(state, sampledRevision, startedGeneration, false);
                if (running && generation == startedGeneration) startedWorker.postDelayed(this, 1000);
            }
        };
        worker.post(poller);
    }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        generation++;
        final HandlerThread endingThread = thread;
        worker.removeCallbacks(poller);
        worker.post(new Runnable() {
            @Override public void run() {
                synchronized (pollLock) {
                    synchronized (stateLock) {
                        trip.markGap();
                        persist(false);
                        if (speeds != null) speeds.breakContinuity();
                        saveSpeeds(true);
                    }
                }
                endingThread.quitSafely();
            }
        });
    }

    public synchronized void pollNow() {
        if (running && worker != null) {
            final Handler requestedWorker = worker;
            final Runnable requestedPoller = poller;
            final int requestedGeneration = generation;
            // Execute queue surgery on the same worker after any in-flight poll
            // has posted its next delay; otherwise two repeating chains can form.
            requestedWorker.post(new Runnable() {
                @Override public void run() {
                    if (!running || generation != requestedGeneration || worker != requestedWorker) return;
                    requestedWorker.removeCallbacks(requestedPoller);
                    requestedWorker.post(requestedPoller);
                }
            });
        }
    }

    public double getSpeedDisplayFactor() { return speedDisplayFactor; }
    public double getDefaultSpeedDisplayFactor() { return defaultSpeedDisplayFactor; }

    public RangeEstimator.Mode getRangeMode() { return rangeMode; }
    public double getManualRangeFactor() { return manualRangeFactor; }
    public int getAutoRangeWindowKm() { return autoRangeWindowKm; }
    public Double getNominalBatteryCapacityKwh() { return nominalBatteryCapacityKwh; }

    public Double getRangeConsumptionForWindow(int km) {
        if (!RangeEstimator.validWindow(km)) throw new IllegalArgumentException("Auto range window");
        synchronized (stateLock) {
            return RangeEstimator.positiveHistoryAverage(rangeHistory(lastState, km));
        }
    }

    /** Apply the settings shown together in the range editor as one update. */
    public void setRangeConfiguration(RangeEstimator.Mode mode, double factor, int windowKm, double capacity) {
        if (mode == null || !RangeEstimator.validManualFactor(factor) || !RangeEstimator.validWindow(windowKm)
                || !RangeEstimator.validNominalCapacity(capacity)) {
            throw new IllegalArgumentException("Range configuration");
        }
        synchronized (stateLock) {
            rangeMode = mode;
            manualRangeFactor = factor;
            autoRangeWindowKm = windowKm;
            nominalBatteryCapacityKwh = capacity;
            preferences.edit().putString("range_mode", mode.name())
                    .putString("range_manual_factor", Double.toString(factor)).putInt("range_auto_window_km", windowKm)
                    .putString("range_nominal_capacity_kwh", Double.toString(capacity)).apply();
        }
        refreshRangeState();
    }

    public void setRangeMode(RangeEstimator.Mode mode) {
        if (mode == null) throw new IllegalArgumentException("Range mode");
        synchronized (stateLock) {
            rangeMode = mode;
            preferences.edit().putString("range_mode", mode.name()).apply();
        }
        refreshRangeState();
    }

    public void setManualRangeFactor(double factor) {
        if (!RangeEstimator.validManualFactor(factor)) throw new IllegalArgumentException("Manual range factor");
        synchronized (stateLock) {
            manualRangeFactor = factor;
            preferences.edit().putString("range_manual_factor", Double.toString(factor)).apply();
        }
        refreshRangeState();
    }

    public void setAutoRangeWindowKm(int km) {
        if (!RangeEstimator.validWindow(km)) throw new IllegalArgumentException("Auto range window");
        synchronized (stateLock) {
            autoRangeWindowKm = km;
            preferences.edit().putInt("range_auto_window_km", km).apply();
        }
        refreshRangeState();
    }

    /** Null removes only this override and restores the owner's project nominal capacity. */
    public void setNominalBatteryCapacityKwh(Double kwh) {
        if (kwh != null && !RangeEstimator.validNominalCapacity(kwh))
            throw new IllegalArgumentException("Nominal battery capacity");
        synchronized (stateLock) {
            nominalBatteryCapacityKwh = kwh == null ? RangeEstimator.DEFAULT_NOMINAL_CAPACITY_KWH : kwh;
            SharedPreferences.Editor edit = preferences.edit();
            if (kwh == null) edit.remove("range_nominal_capacity_kwh");
            else edit.putString("range_nominal_capacity_kwh", kwh.toString());
            edit.apply();
        }
        refreshRangeState();
    }

    private void refreshRangeState() {
        final VehicleState updated;
        final long revision;
        final int currentGeneration = generation;
        synchronized (stateLock) {
            revision = ++stateRevision;
            updated = lastState == null ? new VehicleState() : new VehicleState(lastState);
            applyRangeEstimate(updated);
            lastState = updated;
        }
        dispatch(updated, revision, currentGeneration, true);
        pollNow();
    }

    private void applyRangeEstimate(VehicleState state) {
        state.rangeMode = rangeMode;
        state.rangeAutoWindowKm = autoRangeWindowKm;
        state.rangeManualFactor = manualRangeFactor;
        RangeEstimator.Result estimate = RangeEstimator.evaluate(rangeMode, state.systemRangeKm,
                manualRangeFactor, nominalBatteryCapacityKwh, state.socPercent, state.batterySohPercent,
                autoRangeWindowKm, rangeHistory(state, autoRangeWindowKm));
        state.rangeKm = estimate.rangeKm;
        state.rangeEstimated = estimate.estimated;
        state.rangeFallback = false; // AUTO never silently uses the system estimate.
        state.rangeStatus = estimate.status;
        state.rangeAvailableEnergyKwh = estimate.availableEnergyKwh;
        state.rangeConsumptionKwhPer100Km = estimate.consumptionKwhPer100Km;
    }

    private int[] rangeHistory(VehicleState state, int km) {
        long updated = historyUpdatedMs;
        long age = SystemClock.elapsedRealtime() - updated;
        if (state == null || updated < 0 || age < 0 || age > 30000) return null;
        if (km == 10) return state.history10;
        return km == 50 ? state.history50 : state.history100;
    }

    public void setSpeedDisplayFactor(double factor) {
        if (!TelemetryCodec.validSpeedDisplayFactor(factor)) throw new IllegalArgumentException("Speed display factor");
        applySpeedDisplayFactor(factor, true);
    }

    public void resetSpeedDisplayFactor() {
        applySpeedDisplayFactor(defaultSpeedDisplayFactor, false);
    }

    private void applySpeedDisplayFactor(double factor, boolean custom) {
        final VehicleState updated;
        final long revision;
        final int currentGeneration = generation;
        synchronized (stateLock) {
            speedDisplayFactor = factor;
            SharedPreferences.Editor edit = preferences.edit();
            if (custom) edit.putString(SPEED_FACTOR_PREF, Double.toString(factor));
            else edit.remove(SPEED_FACTOR_PREF);
            edit.apply();
            revision = ++stateRevision;
            updated = lastState == null ? new VehicleState() : new VehicleState(lastState);
            updated.speedKmh = TelemetryCodec.displaySpeed(updated.physicalSpeedKmh, factor);
            updated.trip = trip.snapshot(factor);
            if (speeds != null) updated.speeds = speeds.snapshot(factor);
            lastState = updated;
        }
        dispatch(updated, revision, currentGeneration, true);
        pollNow();
    }

    /** Local current-trip reset. Return false if durable preference commit failed. */
    public boolean resetTrip() {
        final VehicleState updated;
        final long revision;
        final int currentGeneration = generation;
        final boolean persisted;
        synchronized (stateLock) {
            trip.resetTrip(System.currentTimeMillis());
            revision = ++stateRevision;
            updated = lastState == null ? new VehicleState() : new VehicleState(lastState);
            updated.trip = trip.snapshot(speedDisplayFactor);
            lastState = updated;
            persisted = persist(true);
        }
        dispatch(updated, revision, currentGeneration, true);
        pollNow();
        return persisted;
    }

    private void dispatch(final VehicleState state, final long revision, final int expectedGeneration,
                          boolean immediate) {
        Runnable deliver = new Runnable() {
            @Override public void run() {
                synchronized (stateLock) {
                    if (running && generation == expectedGeneration && stateRevision == revision && listener != null)
                        listener.onVehicleState(state);
                }
            }
        };
        if (immediate && Looper.myLooper() == Looper.getMainLooper()) deliver.run();
        else main.post(deliver);
    }

    /** Explicit calibrated offset only; no Celsius scale is guessed from a raw byte. */
    public void setBatteryTemperatureOffset(Double offset) {
        if (offset != null && (offset.isNaN() || offset.isInfinite() || offset < -200 || offset > 100)) {
            throw new IllegalArgumentException("Temperature calibration offset");
        }
        synchronized (temperatureLock) {
            if (temperatureOffset == null ? offset != null : !temperatureOffset.equals(offset)) {
                temperatureHistory.clear();
            }
            temperatureOffset = offset;
        }
        SharedPreferences.Editor edit = preferences.edit();
        if (offset == null) edit.remove("battery_temperature_offset");
        else edit.putString("battery_temperature_offset", offset.toString());
        edit.apply();
        pollNow();
    }

    private VehicleState poll(long sampledRevision) {
        vehicle.beginPoll();
        long now = SystemClock.elapsedRealtime();
        if (now >= nextEquipmentMs) {
            if (equipmentSource == null) {
                equipment = Equipment.read(context, equipment);
                nextEquipmentMs = now + 60000;
            } else {
                equipment = equipmentSource.read(equipment, now);
                nextEquipmentMs = now + equipmentSource.nextReadIn(now);
            }
        }

        VehicleState state = new VehicleState();
        state.equipment = equipment;
        state.sampleElapsedMs = SystemClock.elapsedRealtime();
        Integer speedRaw = info(15);
        state.powerModeRaw = bounded(info(22), 0, 3);
        state.physicalSpeedKmh = TelemetryCodec.speed(speedRaw);
        state.speedKmh = TelemetryCodec.displaySpeed(state.physicalSpeedKmh, speedDisplayFactor);
        state.actualConsumption = TelemetryCodec.consumption(info(9));
        synchronized (stateLock) {
            // A reset may have happened after these reads began. Its old sample
            // must not re-establish a pre-reset integration baseline.
            if (stateRevision == sampledRevision) {
                if (state.powerModeRaw == null || state.physicalSpeedKmh == null) trip.markGap();
                trip.sample(state.sampleElapsedMs, System.currentTimeMillis(), state.powerModeRaw,
                        state.physicalSpeedKmh, state.actualConsumption);
            }
            state.trip = trip.snapshot(speedDisplayFactor);
        }
        state.connected = speedRaw != null && state.powerModeRaw != null;
        state.gearRaw = bounded(info(16), 0, 7);
        state.driveModeRaw = bounded(info(34), 0, 3);
        state.powertrainModeRaw = bounded(info(24), 0, 3);
        state.brakePressed = TelemetryCodec.bool(info(17));
        state.recuperationLevel = bounded(info(8), 0, 2);
        state.odometerKm = TelemetryCodec.odometer(info(7, 0));
        state.tripAKm = TelemetryCodec.odometer(info(7, 1));
        state.tripBKm = TelemetryCodec.odometer(info(7, 2));
        synchronized (stateLock) {
            // The calendar day of the head unit's own clock and time zone, as in the date on the dashboard.
            int day = MileageJournal.day(System.currentTimeMillis(), TimeZone.getDefault());
            mileage.sample(day, state.odometerKm);
            // The trip is counted from the readings the journal accepted, so the trip and the day agree.
            // A reset that came after these reads began loses nothing by it: the reading is as good after it.
            trip.odometer(mileage.reading());
            state.trip = trip.snapshot(speedDisplayFactor);
            MileageJournal.Snapshot driven = mileage.snapshot(day);
            state.mileageTodayKm = driven.todayKm;
            state.mileageWeekKm = driven.weekKm;
            state.mileageMonthKm = driven.monthKm;
            if (speeds != null) {
                boolean on = state.powerModeRaw != null && state.powerModeRaw == 2;
                speeds.sample(state.sampleElapsedMs, on, state.physicalSpeedKmh, state.gearRaw == null || state.gearRaw == 0);
                state.speeds = speeds.snapshot(speedDisplayFactor);
                saveSpeeds(!on);
            }
        }
        state.systemRangeKm = bounded(info(11), 0, 10000);
        state.socPercent = TelemetryCodec.soc(control(60, 10));
        state.batteryVoltage = TelemetryCodec.voltage(info(13, 5));
        state.batterySohPercent = TelemetryCodec.soh(info(13, 4));
        state.isolationResistanceRaw = bounded(info(13, 6), 0, 65534);
        // The BE16 raw insulation getter is proven; no engineering scale is.
        state.isolationResistanceKOhm = null;
        state.batteryCapacityRaw = bounded(info(13, 0), 0, 65534);
        state.batteryTemperatureRaw = bounded(info(13, 1), 0, 254);
        state.batteryTemperatureMaxRaw = bounded(info(13, 2), 0, 254);
        state.batteryTemperatureMinRaw = bounded(info(13, 3), 0, 254);
        synchronized (temperatureLock) {
            state.batteryTempC = TelemetryCodec.batteryTemperature(state.batteryTemperatureRaw, temperatureOffset);
            BatteryTemperatureHistory.Snapshot temperatures = temperatureHistory.sample(
                    SystemClock.elapsedRealtime(), state.batteryTempC, temperatureOffset);
            state.temperatureHistoryElapsedMs = temperatures.elapsedMs;
            state.temperatureHistoryC = temperatures.celsius;
            state.temperatureHistoryNowElapsedMs = temperatures.nowElapsedMs;
        }
        state.chargingFast = TelemetryCodec.bool(control(60, 3));
        state.chargingSlow = TelemetryCodec.bool(control(60, 7));
        state.charging = orKnown(state.chargingFast, state.chargingSlow);
        state.chargeMinutesRemaining = TelemetryCodec.remainingMinutes(control(60, 11), state.charging);
        state.chargePortsOpen[0] = TelemetryCodec.bool(control(43, 0));
        state.chargePortsOpen[1] = TelemetryCodec.bool(control(43, 1));
        state.connectorsPresent[0] = TelemetryCodec.bool(control(60, 2));
        state.connectorsPresent[1] = TelemetryCodec.bool(control(60, 6));
        for (int i = 0; i < 4; i++) state.doorsOpen[i] = TelemetryCodec.bool(info(5, i));
        if (equipment.hasSunroof) {
            state.sunroofRaw = TelemetryCodec.sunroofState(control(46));
            state.sunroofOpen = TelemetryCodec.sunroofOpen(state.sunroofRaw);
        }
        // Trunk UI was removed. Do not keep polling an unverified ajar cache;
        // nullable model fields remain only for compatibility with old previews.

        if (equipment.hasTpms) {
            for (int i = 0; i < 4; i++) {
                Integer communication = info(3, i, 4);
                state.tireCommunicationFault[i] = TelemetryCodec.bool(communication);
                state.tirePressureKpa[i] = TelemetryCodec.tirePressure(info(3, i, 1), communication);
                state.tireTempC[i] = TelemetryCodec.tireTemperature(info(3, i, 0), communication);
                state.tirePressureWarning[i] = bounded(info(4, i, 1), 0, 7);
            }
        }
        if (equipment.hasFuelHeater) {
            state.heaterEnabled = TelemetryCodec.bool(air(-236));
            state.heaterError = TelemetryCodec.bool(air(-235));
            if (state.isReady()) state.fuelLevel = bounded(air(-231), 0, 2);
            state.heaterWorkRaw = bounded(info(13, 7), 0, 254);
        }
        if (equipment.hasBatteryPtcHeating) {
            state.ptcWorkRaw = bounded(info(13, 8), 0, 254);
            // BMS raw1 is the stock measured heating indication. Zero may be
            // an unchanged cache, so do not turn it into a generic PTC-OFF claim.
            state.batteryPtcHeating = TelemetryCodec.batteryPtcWorking(state.ptcWorkRaw);
        }
        if (equipment.heatConfig == 1) {
            if (equipment.hasBatteryFuelHeating) state.batteryFuelHeating = TelemetryCodec.bool(air(-233));
            if (equipment.hasBatteryPtcHeating) state.batteryPtcClimateSignal = TelemetryCodec.bool(air(-234));
            // This getter is stock thermal-management state, not a climate setpoint.
            state.batteryCooling = TelemetryCodec.bool(air(-232));
        } else if (equipment.heatConfig == 0) {
            if (state.heaterWorkRaw != null && equipment.hasBatteryFuelHeating) {
                state.batteryFuelHeating = state.heaterWorkRaw == 4 || state.heaterWorkRaw == 6;
            }
        }
        if (climateSetpoints != null) readCabinClimate(state);
        boolean cabinPowered = state.powerModeRaw != null && state.powerModeRaw != 0;
        if (rearDefog != null && equipment.hasRearDefog && cabinPowered) {
            // SystemUI masks the HVAC cache while the vehicle power mode is OFF.
            // Isolate this optional getter's transport retry from other HVAC readings.
            rearDefog.beginPoll();
            state.rearDefogEnabled = TelemetryCodec.bool(rearDefog.readNative("yfaircondition", 20));
        }
        if (seatHeaters != null && equipment.hasSeatHeating && cabinPowered) {
            // As in SystemUI, accept the front-seat readback only with power on.
            seatHeaters.beginPoll();
            state.driverSeatHeating = TelemetryCodec.seatHeating(seatHeaters.readNative("yfaircondition", 35, 0));
            state.passengerSeatHeating = TelemetryCodec.seatHeating(seatHeaters.readNative("yfaircondition", 35, 1));
        }
        if (reverseSound != null && equipment.hasReverseSound && cabinPowered) {
            // VehicleCenter's ReversingSound switch reads outside-speaker setting 5.
            reverseSound.beginPoll();
            state.reverseSoundEnabled = TelemetryCodec.bool(reverseSound.readNative("yfcarcontrol", 26, 5));
        }

        if (now >= nextHistoryMs) {
            int[] a = vehicle.readConsumptionHistory(2);
            int[] b = vehicle.readConsumptionHistory(10);
            int[] c = vehicle.readConsumptionHistory(20);
            // Replace together: do not mix a recent window with indefinitely old data.
            history10 = a; history50 = b; history100 = c;
            historyUpdatedMs = now;
            nextHistoryMs = now + 15000;
        }
        if (historyUpdatedMs >= 0 && now - historyUpdatedMs <= 30000) {
            state.history10 = history10 == null ? null : history10.clone();
            state.history50 = history50 == null ? null : history50.clone();
            state.history100 = history100 == null ? null : history100.clone();
            state.consumption10 = TelemetryCodec.stockHistoryAverage(history10);
            state.consumption50 = TelemetryCodec.stockHistoryAverage(history50);
            state.consumption100 = TelemetryCodec.stockHistoryAverage(history100);
        }
        synchronized (stateLock) { applyRangeEstimate(state); }
        state.statusMessage = state.connected ? Lang.t("Автомобиль подключён") :
                Lang.t("Нет телеметрии · проверьте доступ к службам автомобиля");
        if (vehicle.successes == 0 && vehicle.lastError != null) {
            state.statusMessage = Lang.t("Нет доступа к телеметрии · ") + vehicle.lastError;
        }
        if (now >= nextSaveMs) { persist(false); nextSaveMs = now + 10000; }
        return state;
    }

    private void readCabinClimate(VehicleState state) {
        // Same validated getter calls as VoiceClimateReadService. A failure in
        // optional climate controls stays isolated from the main telemetry cache.
        climateSetpoints.beginPoll();
        state.driverSetpointRaw = bounded(climateSetpoints.readNative("yfaircondition", 12, 0), 0, 32);
        state.passengerSetpointRaw = bounded(climateSetpoints.readNative("yfaircondition", 12, 1), 0, 32);
        state.climateSyncEnabled = TelemetryCodec.bool(climateSetpoints.readNative("yfaircondition", 25));
        climateControls.beginPoll();
        state.climateEnabled = TelemetryCodec.bool(climateControls.readNative("yfaircondition", 4));
        state.climateFanLevel = bounded(climateControls.readNative("yfaircondition", 14), 1, 8);
    }

    private Integer info(int transaction, int... args) {
        return vehicle.readNative("yfcarinfo", transaction, args);
    }
    private Integer control(int transaction, int... args) {
        return vehicle.readNative("yfcarcontrol", transaction, args);
    }
    private Integer air(int extension) {
        return vehicle.readNative("yfaircondition", 35, extension);
    }
    private static Integer bounded(Integer value, int min, int max) {
        return value == null || value < min || value > max ? null : value;
    }
    private static Boolean orKnown(Boolean a, Boolean b) {
        if (Boolean.TRUE.equals(a) || Boolean.TRUE.equals(b)) return true;
        return Boolean.FALSE.equals(a) && Boolean.FALSE.equals(b) ? Boolean.FALSE : null;
    }

    private Double readOptionalDouble(String key) {
        try {
            if (!preferences.contains(key)) return null;
            Double value = Double.valueOf(preferences.getString(key, ""));
            return value.isNaN() || value.isInfinite() ? null : value;
        } catch (RuntimeException invalid) { return null; }
    }
    private double readDouble(String key) {
        Double value = readOptionalDouble(key);
        return value == null ? 0 : value;
    }
    /** Under stateLock. The text is a few kilobytes, so it is written once a kilometre and not with every save. */
    private void saveSpeeds(boolean ending) {
        String text = speeds == null ? null : speeds.saveIfDue(ending);
        if (text == null) return;
        try { speedStore.edit().putString("stretches", text).apply(); }
        catch (RuntimeException failure) { /* The history goes on in memory. */ }
    }
    private boolean persist(boolean synchronous) {
        synchronized (stateLock) {
            try {
                TripStatistics.Snapshot snapshot = trip.snapshot();
                SharedPreferences.Editor edit = preferences.edit()
                        .putString("distance", Double.toString(snapshot.integratedKm))
                        .putLong("odometer_start", snapshot.odometerStart)
                        .putLong("odometer_last", snapshot.odometerLast)
                        .putString("max_speed", snapshot.physicalMaxSpeedKmh.toString())
                        .putString("energy", snapshot.estimatedConsumptionKwh == null ? "0" : snapshot.estimatedConsumptionKwh.toString())
                        .putString("energy_distance", Double.toString(snapshot.energyDistanceKm))
                        .putBoolean("incomplete", snapshot.incomplete)
                        .putLong("started", snapshot.startedWallMs)
                        .putBoolean("saw_off", snapshot.offObserved)
                        .putBoolean("zero_energy_baseline", snapshot.zeroEnergyBaseline)
                        .putString("mileage_days", mileage.save());
                if (snapshot.lastPowerMode == null) edit.remove("power");
                else edit.putInt("power", snapshot.lastPowerMode);
                if (synchronous) return edit.commit();
                edit.apply();
                return true;
            } catch (RuntimeException failure) {
                return false;
            }
        }
    }
}
