package com.welt.launcher.vehicle;

import com.welt.launcher.Lang;

/** One sequential poll result. Null means unknown, never zero/off by default. */
public final class VehicleState {
    public long sampleElapsedMs;
    /** Binder transport availability; not a claim about age of the MCU cache. */
    public boolean connected;
    public String statusMessage = Lang.t("Ожидание автомобиля");
    public Equipment equipment = Equipment.projectProfile();
    public Double socPercent, batteryVoltage, batteryTempC, batterySohPercent, speedKmh;
    /** V2 speed warning calculated for this sample: 0 normal, 1 yellow, 2 red. */
    /** The car is faster than the speed alert allows; the launcher's service fills both in. */
    public boolean speedAlert;
    /** The speed of the alert while it is switched on, otherwise null. */
    public Integer speedLimitKmh;
    /** Physical speed remains separate from the cluster-calibrated display value. */
    public Double physicalSpeedKmh;
    /** Null until the raw insulation signal's engineering unit has source proof. */
    public Double isolationResistanceKOhm;
    public Integer isolationResistanceRaw;
    /** Original cluster estimate and the currently selected display policy. */
    public Integer systemRangeKm;
    public RangeEstimator.Mode rangeMode = RangeEstimator.Mode.SYSTEM;
    public int rangeAutoWindowKm = RangeEstimator.DEFAULT_WINDOW_KM;
    public double rangeManualFactor = 1;
    public boolean rangeEstimated, rangeFallback;
    public String rangeStatus = Lang.t("Ожидание штатного запаса хода");
    public Double rangeAvailableEnergyKwh, rangeConsumptionKwhPer100Km;
    public Integer sunroofRaw;
    public Boolean sunroofOpen, positionLightsOn, lowBeamOn, highBeamOn;
    /** MCU odometer / persistent Trip A / persistent Trip B, raw / 10 km. */
    public Double odometerKm, tripAKm, tripBKm;
    /**
     * Kilometres by the odometer today, in the last 7 days and in the last 30, today included; null before the
     * odometer has been read once. Counted by the launcher from the day it began to keep {@link MileageJournal}.
     */
    public Double mileageTodayKm, mileageWeekKm, mileageMonthKm;
    /** No calibrated remaining-capacity/energy conversion exists in this firmware. */
    public Double batteryChargeKwh;
    public Integer batteryCapacityRaw, batteryTemperatureRaw, batteryTemperatureMinRaw,
            batteryTemperatureMaxRaw, rangeKm, gearRaw, driveModeRaw, powerModeRaw,
            powertrainModeRaw, chargeMinutesRemaining, heaterWorkRaw, ptcWorkRaw, fuelLevel;
    public Boolean charging, chargingFast, chargingSlow, heaterEnabled, heaterError,
            batteryFuelHeating, batteryPtcHeating, batteryCooling, brakePressed;
    /** Separate HVAC battery-PTC flag; it does not establish actual cabin-PTC operation. */
    public Boolean batteryPtcClimateSignal;
    /** Stored cabin setpoints, separate from measured temperatures. */
    public Integer driverSetpointRaw, passengerSetpointRaw, climateFanLevel;
    public Boolean climateSyncEnabled, climateEnabled;
    /** Stock rear defog readback for the shared circuit, without a mirror temperature sensor. */
    public Boolean rearDefogEnabled;
    /** Front left/right heater readbacks, exposed by this firmware as off/on. */
    public Boolean driverSeatHeating, passengerSeatHeating, reverseSoundEnabled;
    /** FL, FR, RL, RR. */
    public final Boolean[] doorsOpen = new Boolean[4];
    /** Unknown until a physical open/closed mapping and valid cache are confirmed. */
    public Boolean trunkOpen;
    /** SDK getAjarStaTrunk carrier and its high byte; raw0 does not prove closed. */
    public Integer trunkPackedRaw, trunkAjarRaw;
    /** Fast, slow. Separate flags: opened/enabled lid, inserted connector and active charging. */
    public final Boolean[] chargePortsOpen = new Boolean[2];
    public final Boolean[] connectorsPresent = new Boolean[2];
    public final Double[] tirePressureKpa = new Double[4];
    public final Double[] tireTempC = new Double[4];
    public final Integer[] tirePressureWarning = new Integer[4];
    public final Boolean[] tireCommunicationFault = new Boolean[4];
    public Double consumption10, consumption50, consumption100, actualConsumption;
    public int[] history10, history50, history100;
    /** The speed over the last kilometres, kept by the launcher itself; null in the first edition. */
    public SpeedHistory.Snapshot speeds;
    /** Last 30 minutes of explicitly calibrated battery temperature, monotonic time. */
    public long[] temperatureHistoryElapsedMs = new long[0];
    /** Null points and time gaps over 30 seconds must interrupt a chart segment. */
    public Double[] temperatureHistoryC = new Double[0];
    public long temperatureHistoryNowElapsedMs;
    public Integer recuperationLevel;
    public TripStatistics.Snapshot trip;

    public VehicleState() { }

    public Double averageConsumption(int windowKm) {
        return windowKm == 50 ? consumption50 : windowKm == 100 ? consumption100 : consumption10;
    }

    /** Same one-decimal reading as the trip card, with a bound on stalled samples. */
    Integer averageConsumptionTenths(int windowKm, long nowElapsedMs) {
        long age = nowElapsedMs - sampleElapsedMs;
        if (sampleElapsedMs <= 0 || age < 0 || age > 30000) return null;
        Double average = averageConsumption(windowKm);
        if (average == null || average.isNaN() || average.isInfinite() || average < 0 || average >= 65535) return null;
        return (int) Math.round(average * 10);
    }

    /** New publication when local settings/reset change; never mutate an old UI snapshot. */
    public VehicleState(VehicleState o) {
        sampleElapsedMs = o.sampleElapsedMs; connected = o.connected; speedAlert = o.speedAlert; speedLimitKmh = o.speedLimitKmh;
        statusMessage = o.statusMessage; equipment = o.equipment;
        socPercent = o.socPercent; batteryVoltage = o.batteryVoltage; batteryTempC = o.batteryTempC;
        batterySohPercent = o.batterySohPercent; speedKmh = o.speedKmh; physicalSpeedKmh = o.physicalSpeedKmh;
        isolationResistanceKOhm = o.isolationResistanceKOhm; isolationResistanceRaw = o.isolationResistanceRaw;
        systemRangeKm = o.systemRangeKm; rangeMode = o.rangeMode; rangeAutoWindowKm = o.rangeAutoWindowKm;
        rangeManualFactor = o.rangeManualFactor; rangeEstimated = o.rangeEstimated; rangeFallback = o.rangeFallback;
        rangeStatus = o.rangeStatus; rangeAvailableEnergyKwh = o.rangeAvailableEnergyKwh;
        rangeConsumptionKwhPer100Km = o.rangeConsumptionKwhPer100Km;
        sunroofRaw = o.sunroofRaw; sunroofOpen = o.sunroofOpen;
        positionLightsOn = o.positionLightsOn; lowBeamOn = o.lowBeamOn; highBeamOn = o.highBeamOn;
        odometerKm = o.odometerKm; tripAKm = o.tripAKm; tripBKm = o.tripBKm; batteryChargeKwh = o.batteryChargeKwh;
        mileageTodayKm = o.mileageTodayKm; mileageWeekKm = o.mileageWeekKm; mileageMonthKm = o.mileageMonthKm;
        batteryCapacityRaw = o.batteryCapacityRaw; batteryTemperatureRaw = o.batteryTemperatureRaw;
        batteryTemperatureMinRaw = o.batteryTemperatureMinRaw; batteryTemperatureMaxRaw = o.batteryTemperatureMaxRaw;
        rangeKm = o.rangeKm; gearRaw = o.gearRaw; driveModeRaw = o.driveModeRaw; powerModeRaw = o.powerModeRaw;
        powertrainModeRaw = o.powertrainModeRaw; chargeMinutesRemaining = o.chargeMinutesRemaining;
        heaterWorkRaw = o.heaterWorkRaw; ptcWorkRaw = o.ptcWorkRaw; fuelLevel = o.fuelLevel;
        charging = o.charging; chargingFast = o.chargingFast; chargingSlow = o.chargingSlow;
        heaterEnabled = o.heaterEnabled; heaterError = o.heaterError; batteryFuelHeating = o.batteryFuelHeating;
        batteryPtcHeating = o.batteryPtcHeating; batteryPtcClimateSignal = o.batteryPtcClimateSignal;
        driverSetpointRaw = o.driverSetpointRaw; passengerSetpointRaw = o.passengerSetpointRaw;
        climateFanLevel = o.climateFanLevel; climateSyncEnabled = o.climateSyncEnabled; climateEnabled = o.climateEnabled;
        rearDefogEnabled = o.rearDefogEnabled;
        driverSeatHeating = o.driverSeatHeating; passengerSeatHeating = o.passengerSeatHeating;
        reverseSoundEnabled = o.reverseSoundEnabled;
        batteryCooling = o.batteryCooling; brakePressed = o.brakePressed;
        trunkOpen = o.trunkOpen; trunkPackedRaw = o.trunkPackedRaw; trunkAjarRaw = o.trunkAjarRaw;
        System.arraycopy(o.doorsOpen, 0, doorsOpen, 0, doorsOpen.length);
        System.arraycopy(o.chargePortsOpen, 0, chargePortsOpen, 0, chargePortsOpen.length);
        System.arraycopy(o.connectorsPresent, 0, connectorsPresent, 0, connectorsPresent.length);
        System.arraycopy(o.tirePressureKpa, 0, tirePressureKpa, 0, tirePressureKpa.length);
        System.arraycopy(o.tireTempC, 0, tireTempC, 0, tireTempC.length);
        System.arraycopy(o.tirePressureWarning, 0, tirePressureWarning, 0, tirePressureWarning.length);
        System.arraycopy(o.tireCommunicationFault, 0, tireCommunicationFault, 0, tireCommunicationFault.length);
        consumption10 = o.consumption10; consumption50 = o.consumption50; consumption100 = o.consumption100;
        actualConsumption = o.actualConsumption; speeds = o.speeds;
        history10 = o.history10 == null ? null : o.history10.clone();
        history50 = o.history50 == null ? null : o.history50.clone();
        history100 = o.history100 == null ? null : o.history100.clone();
        temperatureHistoryElapsedMs = o.temperatureHistoryElapsedMs == null ? null : o.temperatureHistoryElapsedMs.clone();
        temperatureHistoryC = o.temperatureHistoryC == null ? null : o.temperatureHistoryC.clone();
        temperatureHistoryNowElapsedMs = o.temperatureHistoryNowElapsedMs;
        recuperationLevel = o.recuperationLevel; trip = o.trip;
    }

    public String gearLabel() { return TelemetryCodec.gearLabel(gearRaw); }
    public String driveModeLabel() { return TelemetryCodec.driveModeLabel(driveModeRaw); }
    /** The powertrain reports READY as 2, independently of accessory power. */
    public boolean isReady() { return Integer.valueOf(2).equals(powertrainModeRaw); }

    public String recuperationLabel() { return TelemetryCodec.recuperationLabel(recuperationLevel); }

    public String ptcLabel() {
        return TelemetryCodec.batteryPtcLabel(batteryPtcHeating, batteryPtcClimateSignal);
    }

    public String rearDefogLabel() {
        return equipment.hasMirrorHeating ? Lang.t("Обогрев заднего стекла и зеркал") : Lang.t("Обогрев заднего стекла");
    }

    public String fuelLabel() {
        if (fuelLevel == null) return Lang.t("Топливо: нет данных");
        switch (fuelLevel) {
            case 0: return Lang.t("Топлива недостаточно");
            case 1: return Lang.t("Мало топлива");
            case 2: return Lang.t("Топливо в норме");
            default: return Lang.t("Топливо: нет данных");
        }
    }

    public String heaterLabel() {
        if (Boolean.TRUE.equals(heaterError)) return Lang.t("Ошибка подогревателя");
        if (Boolean.TRUE.equals(batteryFuelHeating)) return Lang.t("Дизель · нагрев батареи");
        if (Boolean.TRUE.equals(heaterEnabled)) {
            // No verified flame-state signal: ON is heating permission, not combustion.
            return Boolean.FALSE.equals(batteryFuelHeating) ? Lang.t("Догрев салона разрешён") : Lang.t("Дизель · догрев разрешён");
        }
        if (Boolean.FALSE.equals(heaterEnabled)) return Lang.t("Дизель · догрев выключен");
        return Lang.t("Дизель · нет данных");
    }
}
