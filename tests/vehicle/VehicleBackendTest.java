package com.welt.launcher.vehicle;

/** Run with plain javac/java; no device, vendor services or dependency downloads. */
public final class VehicleBackendTest {
    private static int assertions;
    private static void equal(double expected, Double actual) {
        assertions++;
        if (actual == null || actual.isNaN() || actual.isInfinite() || Math.abs(expected - actual) > 0.0000001) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
    private static void check(boolean condition, String description) {
        assertions++;
        if (!condition) throw new AssertionError(description);
    }

    public static void main(String[] args) {
        equal(71, TelemetryCodec.soc(710));
        equal(375.4, TelemetryCodec.voltage(3754));
        equal(97, TelemetryCodec.soh(970));
        equal(100, TelemetryCodec.soh(1000));
        check(TelemetryCodec.soh(null) == null, "Missing SOH is unknown");
        check(TelemetryCodec.soh(-1) == null, "Negative SOH is invalid");
        check(TelemetryCodec.soh(1001) == null, "SOH above one hundred percent is invalid");
        check(TelemetryCodec.soh(65535) == null, "Uninitialised SOH must not become 6553.5 percent");
        equal(90, TelemetryCodec.speed(1600));
        equal(90, TelemetryCodec.displaySpeed(87.0, TelemetryCodec.DEFAULT_SPEED_DISPLAY_FACTOR));
        equal(87, TelemetryCodec.displaySpeed(87.0, 1.0));
        equal(0, TelemetryCodec.displaySpeed(0.0, TelemetryCodec.DEFAULT_SPEED_DISPLAY_FACTOR));
        check(TelemetryCodec.displaySpeed(null, 1.0) == null, "Display correction cannot fabricate speed");
        check(TelemetryCodec.displaySpeed(Double.NaN, 1.0) == null, "Invalid physical speed stays unknown");
        check(TelemetryCodec.displaySpeed(301.0, 1.0) == null, "Invalid physical speed rejected before correction");
        check(!TelemetryCodec.validSpeedDisplayFactor(Double.NaN), "NaN factor is invalid");
        check(!TelemetryCodec.validSpeedDisplayFactor(Double.POSITIVE_INFINITY), "Infinite factor is invalid");
        check(!TelemetryCodec.validSpeedDisplayFactor(0.79), "Correction below minus twenty percent rejected");
        check(!TelemetryCodec.validSpeedDisplayFactor(1.21), "Correction above twenty percent rejected");
        check(TelemetryCodec.validSpeedDisplayFactor(0.8) && TelemetryCodec.validSpeedDisplayFactor(1.2), "Correction boundaries accepted");
        boolean factorRejected = false;
        try { TelemetryCodec.displaySpeed(87.0, 0.0); } catch (IllegalArgumentException expected) { factorRejected = true; }
        check(factorRejected, "Invalid factor fails before a display calculation");
        check(Boolean.FALSE.equals(TelemetryCodec.seatHeating(0)), "Seat MCU raw0 means off");
        check(Boolean.TRUE.equals(TelemetryCodec.seatHeating(3)), "Seat MCU raw3 means on");
        check(TelemetryCodec.seatHeating(1) == null && TelemetryCodec.seatHeating(2) == null
                && TelemetryCodec.seatHeating(4) == null && TelemetryCodec.seatHeating(null) == null,
                "Generic SDK seat levels are not proven feedback values in this firmware");
        check("Включён".equals(TelemetryCodec.seatHeatLabel(true))
                && "Выключен".equals(TelemetryCodec.seatHeatLabel(false))
                && "Нет данных".equals(TelemetryCodec.seatHeatLabel(null)), "Seat status uses on, off and unknown");
        check(Boolean.TRUE.equals(TelemetryCodec.batteryPtcWorking(1)), "Stock legacy PTC raw1 means heating");
        check(TelemetryCodec.batteryPtcWorking(0) == null, "Cached BMS raw0 does not prove actual PTC inactivity");
        check(TelemetryCodec.batteryPtcWorking(2) == null, "Unverified PTC state is unknown, not OFF");
        check(TelemetryCodec.batteryPtcWorking(255) == null, "Invalid PTC byte is unknown");
        check(TelemetryCodec.batteryPtcWorking(null) == null, "Missing PTC reading is unknown");
        check("PTC АКБ · нагрев".equals(TelemetryCodec.batteryPtcLabel(true, false)), "Positive BMS heating overrides a zero HVAC flag");
        check("PTC АКБ · нагрев".equals(TelemetryCodec.batteryPtcLabel(true, true)), "Both positive signals retain measured battery heating");
        check("PTC АКБ · нагрев".equals(TelemetryCodec.batteryPtcLabel(true, null)), "BMS heating does not require a climate reply");
        check("PTC АКБ · активен".equals(TelemetryCodec.batteryPtcLabel(null, true)), "HVAC state alone is not labelled measured heating");
        check("PTC АКБ · не активен".equals(TelemetryCodec.batteryPtcLabel(null, false)), "Zero battery thermal flag does not assert cabin state");
        check("PTC АКБ · нет данных".equals(TelemetryCodec.batteryPtcLabel(null, null)), "Missing signals do not fabricate PTC state");
        equal(250.25, TelemetryCodec.tirePressure(91, 0));
        equal(11, TelemetryCodec.tireTemperature(71, 0));
        equal(14.4, TelemetryCodec.consumption(144));
        equal(46157.1, TelemetryCodec.odometer(461571));
        equal(9369.4, TelemetryCodec.odometer(93694));
        equal(0, TelemetryCodec.odometer(0));
        equal(6553.5, TelemetryCodec.odometer(65535));
        check(TelemetryCodec.odometer(null) == null, "Missing odometer is unknown");
        check(TelemetryCodec.odometer(-1) == null, "Negative odometer is invalid");
        check(TelemetryCodec.odometer(0xFFFFFF) == null, "BE24 all-one sentinel is unknown");
        check(TelemetryCodec.odometer(0x1000000) == null, "Odometer outside BE24 is invalid");
        check(Boolean.FALSE.equals(TelemetryCodec.sunroofOpen(3)), "Stock sunroof raw3 is fully closed");
        for (int raw : new int[]{0, 1, 2, 4, 5, 6}) {
            check(Boolean.TRUE.equals(TelemetryCodec.sunroofOpen(raw)), "Tilt/vent/partial/anti-pinch is not closed: " + raw);
        }
        check(TelemetryCodec.sunroofState(7) == null && TelemetryCodec.sunroofOpen(7) == null,
                "Uninitialized roof cannot become closed");
        check(TelemetryCodec.sunroofOpen(null) == null && TelemetryCodec.sunroofOpen(-1) == null
                && TelemetryCodec.sunroofOpen(255) == null, "Invalid or missing roof state is unknown");
        check(TelemetryCodec.trunkAjar(null) == null, "Missing tailgate reply stays unknown");
        check(TelemetryCodec.trunkAjar(0x01020304) == 1, "Ajar is the top byte, not PTG state or close-enable");
        check(TelemetryCodec.trunkAjar(0x02000000) == 2, "Packed ajar codes remain raw until physically verified");
        check(TelemetryCodec.trunkAjar(0x80010203) == 128, "Unsigned extraction handles a negative packed int");
        check(TelemetryCodec.trunkAjar(0xFF010203) == 255, "All-one ajar is preserved as diagnostic raw");
        check(TelemetryCodec.trunkAjar(0) == 0, "Initial packed zero is retained as raw and is not a boolean CLOSED conversion");
        check("Выключена".equals(TelemetryCodec.recuperationLabel(0)), "SDK raw0 means OFF, not a guessed low mode");
        check("Средняя".equals(TelemetryCodec.recuperationLabel(1)), "SDK middle recuperation mode");
        check("Высокая".equals(TelemetryCodec.recuperationLabel(2)), "SDK high recuperation mode");
        check("—".equals(TelemetryCodec.recuperationLabel(null)), "Missing recuperation mode is unknown");
        check("—".equals(TelemetryCodec.recuperationLabel(255)), "Invalid recuperation mode is unknown");
        check(TelemetryCodec.soc(1001) == null, "SOC invalid value is unknown");
        check(TelemetryCodec.bool(255) == null, "Invalid boolean must not become enabled");
        check(TelemetryCodec.tirePressure(91, 1) == null, "Communication fault suppresses pressure");
        check(TelemetryCodec.tireTemperature(71, null) == null, "Missing status cannot imply a healthy sensor");
        check(TelemetryCodec.batteryTemperature(61, null) == null, "Do not invent battery-temperature calibration");
        equal(21, TelemetryCodec.batteryTemperature(61, -40.0));
        check(TelemetryCodec.batteryTemperature(null, -40.0) == null, "Calibration does not fabricate a sensor reading");
        check(TelemetryCodec.batteryTemperature(-1, -40.0) == null, "Negative battery raw byte is invalid");
        check(TelemetryCodec.batteryTemperature(255, -40.0) == null, "All-one raw byte is not Celsius");
        check(TelemetryCodec.batteryTemperature(61, Double.NaN) == null, "NaN calibration cannot enable Celsius");
        check(TelemetryCodec.batteryTemperature(61, Double.POSITIVE_INFINITY) == null, "Infinite calibration cannot enable Celsius");
        check(TelemetryCodec.batteryTemperature(254, 0.0) == null, "An implausible calibrated temperature remains unknown");
        check(TelemetryCodec.remainingMinutes(720, true) == 720, "Observed ETA calibration");
        check(TelemetryCodec.remainingMinutes(720, false) == null, "No ETA while not charging");
        check(TelemetryCodec.remainingMinutes(0, true) == null, "Zero ETA means unknown, not charged");
        check("D".equals(TelemetryCodec.gearLabel(2)), "Stock gear enum");
        check("R".equals(TelemetryCodec.gearLabel(3)), "Reverse gear enum");
        check("—".equals(TelemetryCodec.gearLabel(7)), "Invalid gear");
        equal(15, TelemetryCodec.stockHistoryAverage(new int[]{10, 20}));

        TripStatistics trip = new TripStatistics();
        trip.sample(0, 100000, 0, 0.0, 20.0);
        trip.sample(1000, 101000, 1, 0.0, 20.0);
        trip.sample(2000, 102000, 2, 36.0, 20.0);
        for (int i = 1; i <= 100; i++) trip.sample(2000 + i * 1000, 102000 + i * 1000, 2, 36.0, 20.0);
        TripStatistics.Snapshot snapshot = trip.snapshot();
        equal(1, snapshot.distanceKm);
        equal(0.2, snapshot.estimatedConsumptionKwh);
        equal(36, snapshot.maxSpeedKmh);
        check(!snapshot.incomplete, "OFF then ACC then ON starts a complete observation session");
        check(snapshot.regenerationKwh == null, "Never fabricate regeneration energy");
        check(snapshot.startedWallMs == 102000, "Trip reset follows ignition, not elapsed or wall clock");

        trip.sample(999000, 999999, 2, 36.0, 20.0);
        equal(1, trip.snapshot().distanceKm);
        check(trip.snapshot().incomplete, "Long gap is visible and not integrated");
        trip.sample(1000000, 1000999, null, null, null);
        trip.sample(1001000, 1001999, 2, 72.0, 30.0);
        equal(1, trip.snapshot().distanceKm);
        equal(72, trip.snapshot().maxSpeedKmh);

        TripStatistics resumed = new TripStatistics();
        resumed.restore(snapshot.distanceKm, snapshot.maxSpeedKmh, snapshot.estimatedConsumptionKwh,
                snapshot.energyDistanceKm, snapshot.incomplete, snapshot.startedWallMs, snapshot.lastPowerMode,
                snapshot.offObserved);
        resumed.sample(10, 2000000, 2, 0.0, 20.0);
        equal(1, resumed.snapshot().distanceKm);
        equal(36, resumed.snapshot().maxSpeedKmh);
        check(resumed.snapshot().incomplete, "Process restart preserves trip and reports missing interval");
        resumed.sample(1010, 2001000, 0, 0.0, 20.0);
        resumed.sample(2010, 2002000, 2, 0.0, 20.0);
        equal(0, resumed.snapshot().distanceKm);
        equal(0, resumed.snapshot().maxSpeedKmh);
        check(resumed.snapshot().estimatedConsumptionKwh == null, "No fake energy at start");
        check(!resumed.snapshot().incomplete, "Only observed new ignition clears partial flag");

        TripStatistics initiallyRunning = new TripStatistics();
        initiallyRunning.sample(0, 100, 2, 36.0, null);
        initiallyRunning.sample(1000, 1100, 2, 36.0, null);
        equal(0.01, initiallyRunning.snapshot().distanceKm);
        check(initiallyRunning.snapshot().incomplete, "Initial attach cannot claim full trip");
        check(initiallyRunning.snapshot().energyIncomplete, "Missing consumption causes missing energy coverage");
        check(initiallyRunning.snapshot().estimatedConsumptionKwh == null, "Missing energy is unknown");

        // Physical maximum is the persistence contract; display correction is
        // applied once on publication and does not enter distance or energy.
        double factor = TelemetryCodec.DEFAULT_SPEED_DISPLAY_FACTOR;
        TripStatistics physical = new TripStatistics();
        physical.sample(0, 1000, 0, 0.0, 20.0);
        physical.sample(1000, 2000, 2, 87.0, 20.0);
        physical.sample(2000, 3000, 2, 87.0, 20.0);
        TripStatistics.Snapshot displayed = physical.snapshot(factor);
        equal(87.0 / 3600, displayed.distanceKm);
        equal(87.0 / 3600 * 0.2, displayed.estimatedConsumptionKwh);
        equal(90, displayed.maxSpeedKmh);
        equal(87, displayed.physicalMaxSpeedKmh);
        equal(87, physical.snapshot().maxSpeedKmh);
        TripStatistics restoredPhysical = new TripStatistics();
        restoredPhysical.restore(displayed.distanceKm, displayed.physicalMaxSpeedKmh,
                displayed.estimatedConsumptionKwh, displayed.energyDistanceKm, displayed.incomplete,
                displayed.startedWallMs, displayed.lastPowerMode, displayed.offObserved, displayed.zeroEnergyBaseline);
        equal(90, restoredPhysical.snapshot(factor).maxSpeedKmh);
        equal(displayed.distanceKm, restoredPhysical.snapshot().distanceKm);

        TripStatistics resettable = new TripStatistics();
        resettable.sample(0, 1000, 0, 0.0, 20.0);
        resettable.sample(1000, 2000, 2, 72.0, 20.0);
        resettable.sample(2000, 3000, 2, 72.0, 20.0);
        TripStatistics.Snapshot beforeReset = resettable.snapshot(factor);
        resettable.resetTrip(9000);
        TripStatistics.Snapshot zero = resettable.snapshot(factor);
        equal(0, zero.distanceKm);
        equal(0, zero.maxSpeedKmh);
        equal(0, zero.physicalMaxSpeedKmh);
        equal(0, zero.estimatedConsumptionKwh);
        equal(0, zero.energyDistanceKm);
        check(zero.zeroEnergyBaseline && !zero.incomplete, "Manual reset establishes an explicit empty baseline");
        check(zero.lastPowerMode == 2 && zero.startedWallMs == 9000, "Reset preserves ignition baseline");
        equal(0.02, beforeReset.distanceKm);
        equal(72 * factor, beforeReset.maxSpeedKmh);
        resettable.sample(1000000, 10000, 2, 36.0, 30.0);
        equal(0, resettable.snapshot().distanceKm);
        equal(0, resettable.snapshot().estimatedConsumptionKwh);
        check(!resettable.snapshot().incomplete, "Pre-reset interval is discarded, not integrated as a gap");
        resettable.sample(1001000, 11000, 2, 36.0, 30.0);
        equal(0.01, resettable.snapshot().distanceKm);
        equal(0.003, resettable.snapshot().estimatedConsumptionKwh);
        equal(36 * factor, resettable.snapshot(factor).maxSpeedKmh);
        resettable.resetTrip(12000);
        zero = resettable.snapshot();
        TripStatistics resetRestored = new TripStatistics();
        resetRestored.restore(zero.distanceKm, zero.physicalMaxSpeedKmh, 0, zero.energyDistanceKm,
                zero.incomplete, zero.startedWallMs, zero.lastPowerMode, zero.offObserved, zero.zeroEnergyBaseline);
        equal(0, resetRestored.snapshot().distanceKm);
        equal(0, resetRestored.snapshot().estimatedConsumptionKwh);
        resetRestored.sample(0, 13000, 2, 36.0, null);
        resetRestored.sample(1000, 14000, 2, 36.0, null);
        equal(0.01, resetRestored.snapshot().distanceKm);
        check(resetRestored.snapshot().estimatedConsumptionKwh == null && resetRestored.snapshot().energyIncomplete,
                "Positive distance with missing consumption stays unknown after reset");
        resetRestored.sample(2000, 15000, 0, 0.0, null);
        resetRestored.resetTrip(16000);
        check(resetRestored.snapshot().offObserved, "Manual reset preserves a pending OFF edge");
        resetRestored.sample(3000, 17000, 2, 0.0, null);
        check(resetRestored.snapshot().startedWallMs == 17000 && !resetRestored.snapshot().offObserved,
                "Observed OFF-to-ON still starts the next power session");
        resetRestored.resetTrip(18000);
        resetRestored.sample(4000, 19000, null, null, null);
        check(resetRestored.snapshot().incomplete, "Unknown power after manual baseline is an explicit observation gap");
        equal(0, resetRestored.snapshot().estimatedConsumptionKwh);

        // The distance of a trip is the odometer's; the integral of the speed stands in while no reading is known.
        TripStatistics counted = new TripStatistics();
        counted.odometer(0); counted.odometer(-1);
        counted.odometer(468079);
        check(!counted.snapshot().byOdometer, "Readings before any trip begin nothing");
        counted.sample(0, 1000, 0, 0.0, 20.0);
        counted.sample(1000, 2000, 2, 0.0, 20.0);
        check(counted.snapshot().byOdometer, "A trip begins at the last reading taken");
        equal(0, counted.snapshot().distanceKm);
        counted.odometer(468079);
        for (int i = 1; i <= 100; i++) counted.sample(1000 + i * 1000, 2000 + i * 1000, 2, 36.0, 20.0);
        counted.odometer(468090);
        equal(1.1, counted.snapshot().distanceKm);
        // The first second is the pull away from standstill: half of ten metres.
        equal(0.995, counted.snapshot().integratedKm);
        equal(0.199, counted.snapshot().estimatedConsumptionKwh);
        check(!counted.snapshot().energyIncomplete, "The energy covers the whole of the integral, which it is measured against");
        check(counted.snapshot().odometerStart == 468079 && counted.snapshot().odometerLast == 468090, "The readings are there to be saved");
        // One wrong frame never comes here: the journal turns it away. A step the journal did accept, longer
        // than can be driven between two readings, is kilometres of trips the launcher did not see.
        counted.odometer(468090 + TripStatistics.ODOMETER_GAP);
        equal(6.1, counted.snapshot().distanceKm);
        counted.odometer(468090 + 2 * TripStatistics.ODOMETER_GAP + 1);
        equal(6.1, counted.snapshot().distanceKm);
        counted.odometer(468195);
        equal(6.5, counted.snapshot().distanceKm);
        // Another odometer, reading less: the trip keeps its distance.
        counted.odometer(1000);
        equal(6.5, counted.snapshot().distanceKm);
        counted.odometer(1002);
        equal(6.7, counted.snapshot().distanceKm);
        // The car is switched off and on: the next trip begins where this one ended.
        counted.sample(200000, 300000, 0, 0.0, 20.0);
        equal(6.7, counted.snapshot().distanceKm);
        counted.sample(201000, 301000, 2, 0.0, 20.0);
        equal(0, counted.snapshot().distanceKm);
        counted.odometer(1003);
        equal(0.1, counted.snapshot().distanceKm);
        counted.resetTrip(302000);
        equal(0, counted.snapshot().distanceKm);
        check(counted.snapshot().byOdometer, "A trip reset by hand counts from the reading at the reset");
        // An odometer that reads less than the trip is long cannot hold its beginning.
        for (long reading = 1010; reading <= 1500; reading += 10) counted.odometer(reading);
        equal(49.7, counted.snapshot().distanceKm);
        counted.odometer(100);
        check(!counted.snapshot().byOdometer, "The beginning would be below zero: the integral serves");
        equal(0, counted.snapshot().distanceKm);

        // No reading at the beginning: the first one to come is put back by what the speed has shown.
        TripStatistics late = new TripStatistics();
        late.sample(0, 1000, 0, 0.0, null);
        late.sample(1000, 2000, 2, 72.0, null);
        for (int i = 1; i <= 100; i++) late.sample(1000 + i * 1000, 2000 + i * 1000, 2, 72.0, null);
        check(!late.snapshot().byOdometer, "No reading yet");
        equal(2, late.snapshot().distanceKm);
        late.odometer(5000);
        check(late.snapshot().byOdometer && late.snapshot().odometerStart == 4980, "The trip began two kilometres before the first reading");
        equal(2, late.snapshot().distanceKm);
        late.odometer(5004);
        equal(2.4, late.snapshot().distanceKm);

        // Saved and restored, as over a restart of the launcher; a saved pair that makes no sense is not used.
        TripStatistics.Snapshot kept = late.snapshot();
        TripStatistics again = new TripStatistics();
        again.restore(kept.integratedKm, kept.physicalMaxSpeedKmh, 0, kept.energyDistanceKm, kept.incomplete,
                kept.startedWallMs, kept.lastPowerMode, kept.offObserved, kept.zeroEnergyBaseline);
        check(!again.snapshot().byOdometer, "A trip restored without readings is the integral's");
        equal(2, again.snapshot().distanceKm);
        again.odometer(5010);
        check(!again.snapshot().byOdometer, "And stays so until the next trip begins");
        again.restoreOdometer(kept.odometerStart, kept.odometerLast);
        equal(2.4, again.snapshot().distanceKm);
        again.odometer(5010);
        equal(3, again.snapshot().distanceKm);
        again.restoreOdometer(6000, 5010);
        check(!again.snapshot().byOdometer, "A beginning after the last reading is not a beginning");
        again.restoreOdometer(-1, -1);
        check(!again.snapshot().byOdometer && again.snapshot().odometerLast == -1, "Nothing saved, nothing known");
        System.out.println("Vehicle backend: " + assertions + " assertions passed");
    }
}
