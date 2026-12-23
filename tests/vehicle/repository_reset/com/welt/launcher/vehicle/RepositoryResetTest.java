package com.welt.launcher.vehicle;

import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Tests the production repository; Android scheduling/storage/native reads are fakes. */
public final class RepositoryResetTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static void equal(double wanted, Number actual, String message) {
        check(actual != null && Math.abs(wanted - actual.doubleValue()) < 0.0000001,
                message + ": wanted " + wanted + ", actual " + actual);
    }
    private static final class Fixture implements VehicleRepository.Listener {
        final Context context;
        final VehicleRepository repository;
        final List<VehicleState> delivered = new ArrayList<VehicleState>();
        Looper worker;
        Fixture() { this(new Context()); }
        Fixture(Context context) { this(context, false); }
        Fixture(Context context, boolean includeCabinClimate) {
            this.context = context;
            repository = new VehicleRepository(context, this, includeCabinClimate);
        }
        public void onVehicleState(VehicleState state) { delivered.add(state); }
        VehicleState latest() { return delivered.get(delivered.size() - 1); }
        void start() {
            repository.start(); worker = Looper.lastWorker();
            worker.drainReady(); Looper.getMainLooper().drainReady();
        }
        void tick() { SystemClock.advance(1000); worker.drainReady(); Looper.getMainLooper().drainReady(); }
        void queueUndeliveredPoll() { SystemClock.advance(1000); worker.drainReady(); }
        void stop() { repository.stop(); worker.drainReady(); Looper.getMainLooper().drainReady(); }
    }
    private static void clean() {
        Looper.resetQueues(); SystemClock.reset(); ReadOnlyVehicleBinder.reset(); Equipment.reset();
    }

    private static void displayAndPhysicalPersistence() {
        clean();
        Fixture f = new Fixture();
        equal(90.0 / 87.0, f.repository.getSpeedDisplayFactor(), "Owner's corrected default display calibration");
        // Native speed is quantized: this raw value displays 87 before correction.
        ReadOnlyVehicleBinder.speedRaw = 1547;
        double physicalSpeed = 1547 * 0.05625;
        double physicalDistance = physicalSpeed * 2 / 3600;
        f.repository.setSpeedDisplayFactor(1.1);
        f.start(); f.tick(); f.tick();
        equal(physicalSpeed, f.latest().physicalSpeedKmh, "Physical speed is not display calibrated");
        equal(physicalSpeed * 1.1, f.latest().speedKmh, "Current speed applies custom display factor once");
        equal(physicalSpeed, f.latest().trip.physicalMaxSpeedKmh, "Snapshot retains physical maximum");
        equal(physicalSpeed * 1.1, f.latest().trip.maxSpeedKmh, "Maximum speed applies custom display factor once");
        equal(physicalDistance, f.latest().trip.integratedKm, "Two seconds integrate original physical speed near 87");
        equal(physicalDistance * 0.2, f.latest().trip.estimatedConsumptionKwh, "Energy uses original physical distance");
        f.stop();
        equal(physicalSpeed, Double.valueOf(f.context.preferences.getString("max_speed", "NaN")), "Persist physical maximum");
        ReadOnlyVehicleBinder.speedRaw = 0;
        Fixture restored = new Fixture(f.context); restored.start();
        equal(1.1, restored.repository.getSpeedDisplayFactor(), "Display factor restored");
        equal(physicalSpeed, restored.latest().trip.physicalMaxSpeedKmh, "Restored maximum remains physical");
        equal(physicalSpeed * 1.1, restored.latest().trip.maxSpeedKmh, "Restart preserves custom factor without double correction");
        equal(physicalDistance, restored.latest().trip.integratedKm, "Restart cannot bridge missing sample interval");
        restored.stop();
    }

    private static void editionDefaultAndSpeedReset() {
        clean();
        ReadOnlyVehicleBinder.speedRaw = 1600; // 90 km/h before the display correction.
        Fixture v2 = new Fixture(new Context(), true);
        equal(1.058, v2.repository.getDefaultSpeedDisplayFactor(), "V2 factory setting");
        equal(1.058, v2.repository.getSpeedDisplayFactor(), "V2 starts with +5.8% without an override");
        v2.start();
        v2.tick();
        equal(95.22, v2.latest().speedKmh, "V2 default applies to current speed");
        equal(95.22, v2.latest().trip.maxSpeedKmh, "V2 default applies to the maximum");
        v2.repository.setSpeedDisplayFactor(1.06);
        v2.stop();

        Fixture restored = new Fixture(v2.context, true);
        restored.start();
        equal(1.06, restored.repository.getSpeedDisplayFactor(), "V2 preserves an explicitly saved +6% calibration");
        equal(95.4, restored.latest().speedKmh, "V2 restores the saved speed display");
        double distance = restored.latest().trip.integratedKm;
        double energy = restored.latest().trip.estimatedConsumptionKwh;
        restored.repository.resetSpeedDisplayFactor();
        equal(1.058, restored.repository.getSpeedDisplayFactor(), "Reset restores the V2 default");
        equal(95.22, restored.latest().speedKmh, "Reset immediately recalculates current speed");
        equal(95.22, restored.latest().trip.maxSpeedKmh, "Reset immediately recalculates displayed maximum");
        equal(90, restored.latest().physicalSpeedKmh, "Reset leaves physical speed intact");
        equal(distance, restored.latest().trip.integratedKm, "Reset leaves distance intact");
        equal(energy, restored.latest().trip.estimatedConsumptionKwh, "Reset leaves energy intact");
        check(!v2.context.preferences.contains("speed_display_factor"), "Reset removes the saved override");
        restored.stop();
        equal(1.058, new Fixture(v2.context, true).repository.getSpeedDisplayFactor(), "V2 default survives restart");

        Fixture v1 = new Fixture();
        v1.repository.setSpeedDisplayFactor(1.12);
        v1.repository.resetSpeedDisplayFactor();
        equal(90.0 / 87.0, v1.repository.getSpeedDisplayFactor(), "V1 reset keeps its original default");
    }

    private static void speedByDistance() {
        clean();
        ReadOnlyVehicleBinder.speedRaw = 1600; // 90 km/h, 25 m a second.
        Fixture f = new Fixture(new Context(), true);
        f.start();
        check(f.latest().speeds != null && f.latest().speeds.window(10).averageKmh == null, "Nothing driven yet");
        for (int i = 0; i < 39; i++) f.tick();
        check(!f.context.preferences.contains("stretches"), "Less than a kilometre is not written");
        VehicleState shown = f.latest();
        Double average = shown.speeds.window(10).averageKmh;
        equal(95.22, average, "The average is in the units of the speed shown");
        equal(95.22, shown.speeds.window(10).maximumKmh, "So is the maximum");
        for (int i = 0; i < 3; i++) f.tick();
        check(f.context.preferences.contains("stretches"), "A kilometre is written");
        f.repository.setSpeedDisplayFactor(1.0);
        equal(90, f.latest().speeds.window(10).averageKmh, "Another display factor recalculates the average at once");
        equal(90, f.latest().speeds.window(100).maximumKmh, "And the maximum");
        equal(95.22, average, "The state shown before is unchanged");
        f.repository.resetTrip();
        equal(90, f.latest().speeds.window(10).averageKmh, "A trip reset keeps the history, like that of the consumption");
        f.stop();
        double physical = 90;
        ReadOnlyVehicleBinder.speedRaw = 0;
        Fixture restored = new Fixture(f.context, true);
        restored.start();
        check(Math.abs(restored.latest().speeds.window(10).averageKmh - physical) < .1, "The history survives a restart");
        equal(90, restored.latest().speeds.window(50).maximumKmh, "With its maximum");
        restored.stop();
        Fixture first = new Fixture();
        first.start();
        check(first.latest().speeds == null, "The first edition keeps no such history");
        first.stop();
    }

    private static void resetCopiesAndDiscardsQueuedPublication() {
        clean();
        Fixture f = new Fixture();
        f.repository.setSpeedDisplayFactor(1.0);
        f.repository.setBatteryTemperatureOffset(-40.0);
        f.start(); f.tick();
        VehicleState alreadyShown = f.latest();
        Double shownDistance = alreadyShown.trip.integratedKm;
        int temperaturePoints = alreadyShown.temperatureHistoryC.length;
        f.queueUndeliveredPoll();
        int beforeReset = f.delivered.size();
        check(f.repository.resetTrip(), "Reset reports successful synchronous commit");
        check(f.delivered.size() == beforeReset + 1, "Main-thread reset immediately publishes one zero copy");
        VehicleState zero = f.latest();
        check(zero != alreadyShown, "Reset publishes a new VehicleState instance");
        equal(0, zero.trip.integratedKm, "Immediate reset distance");
        equal(0, zero.trip.estimatedConsumptionKwh, "Known manual zero energy");
        equal(0, zero.trip.maxSpeedKmh, "Immediate reset maximum");
        equal(shownDistance, alreadyShown.trip.integratedKm, "Previously shown immutable trip is unchanged");
        check(zero.doorsOpen != alreadyShown.doorsOpen, "Copied door array is independent");
        check(zero.history10 != alreadyShown.history10, "Copied consumption history is independent");
        check(zero.temperatureHistoryC != alreadyShown.temperatureHistoryC, "Copied temperature history is independent");
        check(zero.temperatureHistoryC.length >= temperaturePoints, "Trip reset retains temperature history");
        check(zero.trip.lastPowerMode == 2, "Reset preserves ignition baseline");
        Looper.getMainLooper().drainReady();
        check(f.delivered.size() == beforeReset + 1, "Queued pre-reset publication is discarded");
        ReadOnlyVehicleBinder.speedRaw = 3200;
        f.worker.drainReady(); Looper.getMainLooper().drainReady();
        equal(0, f.latest().trip.integratedKm, "First post-reset sample establishes a new baseline");
        f.tick();
        equal(0.05, f.latest().trip.integratedKm, "Only post-reset physical interval is integrated");
        equal(0.01, f.latest().trip.estimatedConsumptionKwh, "Only post-reset energy interval is integrated");
        equal(180, f.latest().trip.physicalMaxSpeedKmh, "Post-reset maximum begins with new samples");
        f.stop();
    }

    private static void failedCommitRetainsInMemoryReset() {
        clean(); Fixture f = new Fixture(); f.start(); f.tick();
        check(f.latest().trip.integratedKm > 0, "Commit failure case starts with nonzero trip");
        f.context.preferences.commitResult = false;
        int commits = f.context.preferences.commitCount;
        check(!f.repository.resetTrip(), "Storage failure is returned to the caller");
        check(f.context.preferences.commitCount == commits + 1, "Reset attempts one commit");
        equal(0, f.latest().trip.integratedKm, "Commit failure does not restore old in-memory distance");
        equal(0, f.latest().trip.estimatedConsumptionKwh, "Commit failure does not restore old in-memory energy");
        equal(0, f.latest().trip.physicalMaxSpeedKmh, "Commit failure does not restore old maximum");
        f.context.preferences.commitResult = true; f.stop();
    }

    private static void blockedNativePollCannotBlockOrUndoReset() throws Exception {
        clean(); final Fixture f = new Fixture(); f.start(); f.tick();
        ReadOnlyVehicleBinder.blockNextSpeed(); SystemClock.advance(1000);
        final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        Thread nativePoll = new Thread(new Runnable() {
            public void run() {
                try { check(f.worker.runOneReady(), "A periodic poll is ready"); }
                catch (Throwable error) { failure.set(error); }
            }
        }, "test-blocked-native-poll");
        nativePoll.start();
        check(ReadOnlyVehicleBinder.entered.await(1, TimeUnit.SECONDS), "Fake native getter is blocked");
        int oldDeliveries = f.delivered.size();
        long before = System.nanoTime();
        check(f.repository.resetTrip(), "Reset commits while native poll is blocked");
        long elapsedMs = (System.nanoTime() - before) / 1000000L;
        check(elapsedMs < 500, "Reset must not wait for blocked Binder read: " + elapsedMs + " ms");
        equal(0, f.latest().trip.integratedKm, "Zero is visible before native read is released");
        ReadOnlyVehicleBinder.speedRaw = 3200; ReadOnlyVehicleBinder.release.countDown();
        nativePoll.join(2000);
        check(!nativePoll.isAlive(), "Blocked test poll finishes");
        if (failure.get() != null) throw new AssertionError(failure.get());
        Looper.getMainLooper().drainReady();
        check(f.delivered.size() == oldDeliveries + 1, "Pre-reset in-flight result cannot publish after zero");
        f.worker.drainReady(); Looper.getMainLooper().drainReady();
        equal(0, f.latest().trip.integratedKm, "Discarded in-flight poll cannot seed trip integration");
        f.tick(); equal(0.05, f.latest().trip.integratedKm, "New baseline integrates exactly one interval");
        f.stop();
    }

    private static void refreshDuringPollDoesNotMultiplyPeriodicChains() {
        clean(); final Fixture f = new Fixture(); f.start();
        ReadOnlyVehicleBinder.duringSpeed = new Runnable() {
            public void run() { f.repository.pollNow(); }
        };
        f.tick();
        check(f.worker.queued() == 1, "Refresh during poll leaves one scheduled periodic task");
        for (int i = 0; i < 5; i++) {
            int polls = ReadOnlyVehicleBinder.polls;
            f.tick();
            check(ReadOnlyVehicleBinder.polls - polls == 1, "One periodic native poll per tick after refresh");
            check(f.worker.queued() == 1, "Periodic queue does not grow after refresh");
        }
        f.stop();
    }

    private static void factorRevisionDiscardsOldDisplayAndPreservesSnapshot() {
        clean(); Fixture f = new Fixture(); f.repository.setSpeedDisplayFactor(1.0); f.start();
        VehicleState old = f.latest();
        f.queueUndeliveredPoll(); int delivered = f.delivered.size();
        f.repository.setSpeedDisplayFactor(1.1);
        equal(99, f.latest().speedKmh, "Factor change immediately publishes corrected copy");
        equal(99, f.latest().trip.maxSpeedKmh, "Maximum is recalculated once from physical maximum");
        equal(90, old.speedKmh, "Old UI state's current speed is unchanged");
        equal(90, old.trip.maxSpeedKmh, "Old UI state's maximum is unchanged");
        Looper.getMainLooper().drainReady();
        check(f.delivered.size() == delivered + 1, "Old queued display factor publication is discarded");
        for (double invalid : new double[] {0.79, 1.21, Double.NaN, Double.POSITIVE_INFINITY}) {
            boolean threw = false;
            try { f.repository.setSpeedDisplayFactor(invalid); } catch (IllegalArgumentException expected) { threw = true; }
            check(threw, "Invalid factor is rejected: " + invalid);
        }
        f.stop();
    }

    private static Boolean climatePtcSignal(VehicleState state) {
        return state.batteryPtcClimateSignal;
    }

    private static void batteryPtcSignalsRemainSeparateAndUnknownOff() throws Exception {
        clean(); Equipment.configurePtc(1);
        Fixture f = new Fixture(); f.start();
        check(f.latest().batteryPtcHeating == null,
                "Two zero battery signals cannot prove physical PTC switched off");
        check(Boolean.FALSE.equals(climatePtcSignal(f.latest())), "Climate zero is retained separately");
        check(f.latest().ptcLabel().contains("АКБ"), "PTC label identifies battery, not cabin");
        check(!f.latest().ptcLabel().toLowerCase(java.util.Locale.ROOT).contains("выключ"),
                "Zero battery signal must not become generic physical OFF");

        ReadOnlyVehicleBinder.ptcWorkRaw = 1; ReadOnlyVehicleBinder.airPtcFlag = 0; f.tick();
        check(Boolean.TRUE.equals(f.latest().batteryPtcHeating), "BMS positive heating signal wins over climate zero");
        check(Boolean.FALSE.equals(climatePtcSignal(f.latest())), "Conflicting climate zero is not overwritten");

        ReadOnlyVehicleBinder.ptcWorkRaw = 0; ReadOnlyVehicleBinder.airPtcFlag = 1; f.tick();
        check(f.latest().batteryPtcHeating == null, "Climate one alone is not measured heater operation");
        check(Boolean.TRUE.equals(climatePtcSignal(f.latest())), "Climate one remains a separate signal");
        VehicleState copy = new VehicleState(f.latest());
        check(Boolean.TRUE.equals(climatePtcSignal(copy)), "State copy retains the new climate signal");
        check(copy.batteryPtcHeating == null, "State copy preserves unknown actual heating");

        for (Integer unknown : new Integer[] {2, 254, 255, -1, null}) {
            ReadOnlyVehicleBinder.ptcWorkRaw = unknown; f.tick();
            check(f.latest().batteryPtcHeating == null, "Unknown BMS code cannot prove ON/OFF: " + unknown);
            check(Boolean.TRUE.equals(climatePtcSignal(f.latest())), "BMS diagnostic code does not erase separate climate signal");
        }
        ReadOnlyVehicleBinder.airPtcFlag = null; f.tick();
        check(climatePtcSignal(f.latest()) == null, "Missing climate reply is unknown");
        ReadOnlyVehicleBinder.airPtcFlag = 2; f.tick();
        check(climatePtcSignal(f.latest()) == null, "Invalid climate flag is unknown, not false");
        f.stop();

        clean(); Equipment.configurePtc(0); ReadOnlyVehicleBinder.ptcWorkRaw = 1;
        Fixture legacy = new Fixture(); legacy.start();
        check(Boolean.TRUE.equals(legacy.latest().batteryPtcHeating), "Legacy BMS positive signal still works");
        check(climatePtcSignal(legacy.latest()) == null, "Modern climate carrier is gated by equipment mode");
        ReadOnlyVehicleBinder.ptcWorkRaw = 0; legacy.tick();
        check(legacy.latest().batteryPtcHeating == null, "Legacy zero also cannot become physical OFF");
        legacy.stop();

        clean(); ReadOnlyVehicleBinder.ptcWorkRaw = 1; ReadOnlyVehicleBinder.airPtcFlag = 1;
        Fixture unsupported = new Fixture(); unsupported.start();
        check(unsupported.latest().ptcWorkRaw == null && unsupported.latest().batteryPtcHeating == null,
                "Unsupported equipment must not display a PTC feature");
        check(climatePtcSignal(unsupported.latest()) == null, "Unsupported equipment suppresses climate PTC carrier");
        unsupported.stop();
    }

    private static int[] rangeHistory(int value) {
        int[] bins = new int[51]; java.util.Arrays.fill(bins, value); return bins;
    }

    private static void rangeSettingsAndImmediatePublication() {
        clean(); Fixture f = new Fixture();
        check(f.repository.getRangeMode() == RangeEstimator.Mode.SYSTEM, "Range defaults to SYSTEM");
        equal(1, f.repository.getManualRangeFactor(), "Manual factor defaults to one");
        check(f.repository.getAutoRangeWindowKm() == 50, "AUTO window defaults to 50 km");
        equal(52.71, f.repository.getNominalBatteryCapacityKwh(), "Owner supplied nominal battery capacity default");
        f.start();
        equal(200, f.latest().systemRangeKm, "Original vehicle range is retained");
        equal(200, f.latest().rangeKm, "SYSTEM displayed range is unchanged");
        check(f.latest().rangeMode == RangeEstimator.Mode.SYSTEM && !f.latest().rangeEstimated,
                "SYSTEM mode and estimate flag agree");
        check(!f.latest().rangeFallback, "SYSTEM is a selected mode, not a hidden fallback");

        f.repository.setManualRangeFactor(0.5);
        equal(200, f.latest().rangeKm, "Changing inactive manual coefficient cannot alter SYSTEM range");
        f.repository.setRangeMode(RangeEstimator.Mode.MANUAL);
        VehicleState shown = f.latest();
        equal(100, shown.rangeKm, "MANUAL mode applies coefficient immediately");
        equal(200, shown.systemRangeKm, "Manual coefficient must not overwrite original stock range");
        equal(0.5, shown.rangeManualFactor, "Publication includes selected coefficient");
        check(shown.rangeMode == RangeEstimator.Mode.MANUAL && !shown.rangeEstimated && !shown.rangeFallback,
                "Manual arithmetic has explicit mode without AUTO/fallback flags");

        f.queueUndeliveredPoll(); int beforeChange = f.delivered.size();
        f.repository.setManualRangeFactor(0.25);
        check(f.latest() != shown, "Range setting change publishes a new state");
        equal(50, f.latest().rangeKm, "Coefficient update is immediate before another native poll");
        equal(100, shown.rangeKm, "Already published range is immutable");
        Looper.getMainLooper().drainReady();
        check(f.delivered.size() == beforeChange + 1, "Queued old range result cannot overwrite new coefficient");
        f.repository.setManualRangeFactor(0);
        equal(0, f.latest().rangeKm, "Manual zero is a valid selected range");
        check(f.repository.resetTrip(), "Trip reset with range settings commits");
        check(f.repository.getRangeMode() == RangeEstimator.Mode.MANUAL, "Trip reset preserves range mode");
        equal(0, f.repository.getManualRangeFactor(), "Trip reset preserves manual zero");
        f.stop();

        Fixture restored = new Fixture(f.context); restored.start();
        check(restored.repository.getRangeMode() == RangeEstimator.Mode.MANUAL, "Manual mode persists across restart");
        equal(0, restored.repository.getManualRangeFactor(), "Stored zero cannot be replaced by default one");
        equal(0, restored.latest().rangeKm, "Restored zero coefficient is applied");
        restored.stop();
    }

    private static void autoRangeUsesSelectedHistoryAndPersistsSettings() {
        clean();
        ReadOnlyVehicleBinder.history10 = rangeHistory(10);
        ReadOnlyVehicleBinder.history50 = rangeHistory(20);
        ReadOnlyVehicleBinder.history100 = rangeHistory(40);
        Fixture f = new Fixture();
        f.repository.setSpeedDisplayFactor(1.1);
        f.repository.setBatteryTemperatureOffset(-40.0);
        f.start();
        f.repository.setManualRangeFactor(0.65);
        f.repository.setNominalBatteryCapacityKwh(60.0);
        f.repository.setRangeMode(RangeEstimator.Mode.AUTO);
        equal(40.74, f.latest().rangeAvailableEnergyKwh, "AUTO applies SOC and SOH once");
        equal(20, f.latest().rangeConsumptionKwhPer100Km, "AUTO default uses the 50 km history");
        equal(203, f.latest().rangeKm, "AUTO default-window formula");
        check(f.latest().rangeEstimated && !f.latest().rangeFallback, "Valid AUTO is explicitly estimated without fallback");
        f.repository.setAutoRangeWindowKm(10);
        equal(10, f.latest().rangeConsumptionKwhPer100Km, "Window update immediately selects 10 km cached history");
        equal(407, f.latest().rangeKm, "AUTO 10 km window formula");
        check(f.latest().rangeAutoWindowKm == 10, "Publication includes selected AUTO window");
        f.repository.setAutoRangeWindowKm(100);
        equal(40, f.latest().rangeConsumptionKwhPer100Km, "Window update immediately selects 100 km cached history");
        equal(101, f.latest().rangeKm, "AUTO 100 km window formula");
        VehicleState copy = new VehicleState(f.latest());
        check(copy.rangeMode == RangeEstimator.Mode.AUTO && copy.rangeEstimated && !copy.rangeFallback,
                "State copy retains range mode and flags");
        equal(200, copy.systemRangeKm, "State copy retains original vehicle range");
        equal(40.74, copy.rangeAvailableEnergyKwh, "State copy retains available energy estimate");
        equal(40, copy.rangeConsumptionKwhPer100Km, "State copy retains consumption estimate");
        equal(0.65, copy.rangeManualFactor, "State copy retains inactive manual preference");
        check(copy.rangeAutoWindowKm == 100 && copy.rangeStatus.equals(f.latest().rangeStatus),
                "State copy retains selected history and status");
        f.stop();

        Fixture restored = new Fixture(f.context); restored.start();
        check(restored.repository.getRangeMode() == RangeEstimator.Mode.AUTO, "AUTO mode persists");
        equal(0.65, restored.repository.getManualRangeFactor(), "Inactive manual preference is preserved in AUTO");
        check(restored.repository.getAutoRangeWindowKm() == 100, "AUTO window persists");
        equal(60, restored.repository.getNominalBatteryCapacityKwh(), "Nominal capacity override persists");
        equal(1.1, restored.repository.getSpeedDisplayFactor(), "Range settings preserve unrelated speed calibration");
        equal(21, restored.latest().batteryTempC, "Range settings preserve explicit temperature calibration");
        equal(101, restored.latest().rangeKm, "Restored AUTO calculation is applied once");
        restored.repository.setNominalBatteryCapacityKwh(null);
        equal(52.71, restored.repository.getNominalBatteryCapacityKwh(), "Null capacity resets to owner's default");
        equal(89, restored.latest().rangeKm, "Reset capacity updates displayed estimate immediately");
        restored.stop();

        Fixture defaultRestored = new Fixture(f.context); defaultRestored.start();
        equal(52.71, defaultRestored.repository.getNominalBatteryCapacityKwh(), "Reset default capacity survives restart");
        defaultRestored.stop();
    }

    private static void autoRangeMissingDataNeverFallsBackToSystem() {
        clean(); ReadOnlyVehicleBinder.history50 = null;
        Fixture missingHistory = new Fixture(); missingHistory.start();
        missingHistory.repository.setRangeMode(RangeEstimator.Mode.AUTO);
        equal(200, missingHistory.latest().systemRangeKm, "Stock range is available for comparison");
        check(missingHistory.latest().rangeKm == null, "AUTO missing history remains unavailable despite stock range");
        check(!missingHistory.latest().rangeFallback, "AUTO cannot silently fall back to SYSTEM");
        check(missingHistory.latest().rangeStatus != null && missingHistory.latest().rangeStatus.length() > 0,
                "Missing AUTO history has an explicit status");
        ReadOnlyVehicleBinder.socRaw = 0; missingHistory.tick();
        equal(0, missingHistory.latest().rangeKm, "Known zero energy yields zero range even without history");
        missingHistory.stop();

        clean(); ReadOnlyVehicleBinder.socRaw = null;
        Fixture missingSoc = new Fixture(); missingSoc.start(); missingSoc.repository.setRangeMode(RangeEstimator.Mode.AUTO);
        check(missingSoc.latest().rangeKm == null && !missingSoc.latest().rangeFallback,
                "AUTO missing SOC does not reuse the stock range");
        missingSoc.stop();

        clean(); ReadOnlyVehicleBinder.sohRaw = null;
        Fixture missingHealth = new Fixture(); missingHealth.start(); missingHealth.repository.setRangeMode(RangeEstimator.Mode.AUTO);
        equal(36.897, missingHealth.latest().rangeAvailableEnergyKwh, "Unknown SOH omits health adjustment only");
        equal(184, missingHealth.latest().rangeKm, "Unknown SOH permits qualified range estimate");
        check(missingHealth.latest().rangeStatus.toUpperCase(java.util.Locale.ROOT).contains("SOH"),
                "Unknown SOH limitation is present in published status");
        missingHealth.stop();
    }

    private static void groupedRangeSettingsPublishTogether() {
        clean();
        ReadOnlyVehicleBinder.history10 = rangeHistory(10);
        ReadOnlyVehicleBinder.history50 = rangeHistory(20);
        Fixture f = new Fixture();
        f.start();
        equal(10, f.repository.getRangeConsumptionForWindow(10), "Dialog can preview another window in SYSTEM mode");
        equal(20, f.repository.getRangeConsumptionForWindow(50), "Dialog's 50 km consumption uses its own history");
        f.queueUndeliveredPoll();
        int before = f.delivered.size();
        f.repository.setRangeConfiguration(RangeEstimator.Mode.AUTO, 0.65, 10, 60);
        check(f.delivered.size() == before + 1, "Save publishes mode, window, and capacity in one state");
        equal(407, f.latest().rangeKm, "First publication applies new AUTO settings together");
        equal(0.65, f.latest().rangeManualFactor, "Inactive manual factor is persisted with the other settings");
        Looper.getMainLooper().drainReady();
        check(f.delivered.size() == before + 1, "A queued sample cannot replace the grouped settings update");
        try {
            f.repository.setRangeConfiguration(RangeEstimator.Mode.SYSTEM, 0.5, 50, 201);
            throw new AssertionError("Invalid grouped settings accepted");
        } catch (IllegalArgumentException expected) {
            check(f.repository.getRangeMode() == RangeEstimator.Mode.AUTO, "Invalid grouped save leaves mode intact");
            check(f.repository.getAutoRangeWindowKm() == 10, "Invalid grouped save leaves window intact");
        }
        SystemClock.advance(31000);
        check(f.repository.getRangeConsumptionForWindow(10) == null, "Dialog preview uses the estimator's freshness rule");
        f.stop();

        Fixture restored = new Fixture(f.context);
        restored.start();
        equal(407, restored.latest().rangeKm, "All grouped choices restore from persisted settings");
        restored.stop();
    }

    private static void invalidRangeSettingsAreRejected() {
        clean(); Fixture f = new Fixture(); f.start();
        for (double invalid : new double[] {-0.01, 1.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            boolean threw = false;
            try { f.repository.setManualRangeFactor(invalid); } catch (IllegalArgumentException expected) { threw = true; }
            check(threw, "Invalid manual factor rejected: " + invalid);
        }
        for (int invalid : new int[] {0, 25, 51, 101}) {
            boolean threw = false;
            try { f.repository.setAutoRangeWindowKm(invalid); } catch (IllegalArgumentException expected) { threw = true; }
            check(threw, "Invalid history window rejected: " + invalid);
        }
        for (Double invalid : new Double[] {0.99, 200.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            boolean threw = false;
            try { f.repository.setNominalBatteryCapacityKwh(invalid); } catch (IllegalArgumentException expected) { threw = true; }
            check(threw, "Invalid nominal capacity rejected: " + invalid);
        }
        boolean threw = false;
        try { f.repository.setRangeMode(null); } catch (IllegalArgumentException expected) { threw = true; }
        check(threw, "Null range mode rejected");
        check(f.repository.getRangeMode() == RangeEstimator.Mode.SYSTEM, "Rejected settings cannot change mode");
        equal(1, f.repository.getManualRangeFactor(), "Rejected factor preserves current preference");
        equal(52.71, f.repository.getNominalBatteryCapacityKwh(), "Rejected capacity preserves current preference");
        f.stop();
    }

    private static void extraClimateTelemetryIsIndependent() {
        clean();
        ReadOnlyVehicleBinder.driverSetpoint = 17;
        ReadOnlyVehicleBinder.passengerSetpoint = 31;
        ReadOnlyVehicleBinder.climateSync = 0;
        ReadOnlyVehicleBinder.climateOn = 1;
        ReadOnlyVehicleBinder.fanLevel = 4;
        Fixture original = new Fixture();
        original.start();
        check(original.latest().driverSetpointRaw == null && ReadOnlyVehicleBinder.polls == 1,
                "Original edition performs only its usual poll");
        original.stop();

        Fixture v2 = new Fixture(new Context(), true);
        v2.start();
        equal(17, v2.latest().driverSetpointRaw, "Driver climate setpoint is retained");
        equal(31, v2.latest().passengerSetpointRaw, "Passenger climate setpoint is retained");
        check(Boolean.FALSE.equals(v2.latest().climateSyncEnabled), "Known false is not absent");
        check(Boolean.TRUE.equals(v2.latest().climateEnabled), "Known enabled climate");
        equal(4, v2.latest().climateFanLevel, "Verified fan level");
        check(v2.repository.resetTrip(), "Trip reset republishes V2 snapshot");
        equal(31, v2.latest().passengerSetpointRaw, "Climate snapshot survives trip reset");
        ReadOnlyVehicleBinder.passengerSetpoint = 33;
        ReadOnlyVehicleBinder.climateOn = 2;
        ReadOnlyVehicleBinder.fanLevel = 0;
        v2.tick();
        check(v2.latest().passengerSetpointRaw == null && v2.latest().climateEnabled == null
                && v2.latest().climateFanLevel == null, "Invalid climate values replace old readings with unknown");
        check(v2.latest().connected && v2.latest().physicalSpeedKmh != null, "Other telemetry survives bad climate data");
        v2.stop();
    }

    private static void rearHeatingIsReadOnlyAndTracksAvailability() {
        clean();
        Equipment.configureRearHeating(true, true);
        ReadOnlyVehicleBinder.rearDefogState = 1;
        ReadOnlyVehicleBinder.climateOn = 0;
        ReadOnlyVehicleBinder.fanLevel = 4;
        Fixture v2 = new Fixture(new Context(), true);
        v2.start();
        check(v2.latest().equipment.hasRearDefog && v2.latest().equipment.hasMirrorHeating,
                "Rear heating and mirror equipment are declared separately");
        check(Boolean.TRUE.equals(v2.latest().rearDefogEnabled) && ReadOnlyVehicleBinder.rearDefogReads == 1,
                "V2 reads the shared heater once even with the HVAC master off");
        VehicleState active = v2.latest();
        check(Boolean.TRUE.equals(new VehicleState(active).rearDefogEnabled), "Snapshot copy keeps the rear heat flag");
        ReadOnlyVehicleBinder.rearDefogState = 0;
        v2.tick();
        check(Boolean.FALSE.equals(v2.latest().rearDefogEnabled), "Valid zero means heater off");
        ReadOnlyVehicleBinder.rearDefogState = 2;
        v2.tick();
        check(v2.latest().rearDefogEnabled == null, "Out-of-range rear readback gives an unknown state");
        ReadOnlyVehicleBinder.rearDefogState = null;
        v2.tick();
        check(v2.latest().rearDefogEnabled == null, "Unavailable rear getter gives an unknown state");
        check(v2.latest().climateFanLevel == 4, "Unavailable rear getter leaves HVAC telemetry available");
        check(Boolean.TRUE.equals(active.rearDefogEnabled), "New polls don't change older snapshots");
        ReadOnlyVehicleBinder.rearDefogState = 1;
        ReadOnlyVehicleBinder.powerMode = 0;
        int reads = ReadOnlyVehicleBinder.rearDefogReads;
        v2.tick();
        check(v2.latest().rearDefogEnabled == null && ReadOnlyVehicleBinder.rearDefogReads == reads,
                "No cached rear status is shown with power off");
        ReadOnlyVehicleBinder.powerMode = -1;
        v2.tick();
        check(v2.latest().rearDefogEnabled == null && ReadOnlyVehicleBinder.rearDefogReads == reads,
                "Unknown power clears the old rear status");
        ReadOnlyVehicleBinder.powerMode = 2;
        v2.tick();
        check(Boolean.TRUE.equals(v2.latest().rearDefogEnabled) && ReadOnlyVehicleBinder.rearDefogReads == reads + 1,
                "Rear polling resumes after power returns");
        v2.stop();

        clean();
        Equipment.configureRearHeating(false, true);
        ReadOnlyVehicleBinder.rearDefogState = 1;
        Fixture mirrorsOnly = new Fixture(new Context(), true);
        mirrorsOnly.start();
        check(mirrorsOnly.latest().rearDefogEnabled == null && ReadOnlyVehicleBinder.rearDefogReads == 0,
                "Mirror equipment alone cannot establish the rear circuit's state");
        mirrorsOnly.stop();

        clean();
        Equipment.configureRearHeating(true, false);
        ReadOnlyVehicleBinder.rearDefogState = 1;
        Fixture rearOnly = new Fixture(new Context(), true);
        rearOnly.start();
        check(Boolean.TRUE.equals(rearOnly.latest().rearDefogEnabled) && !rearOnly.latest().equipment.hasMirrorHeating,
                "A rear window heater can be present without heated mirrors");
        rearOnly.stop();

        clean();
        Equipment.configureRearHeating(true, true);
        Fixture v1 = new Fixture();
        v1.start();
        check(v1.latest().rearDefogEnabled == null && ReadOnlyVehicleBinder.rearDefogReads == 0,
                "V1 does not acquire the extra telemetry");
        v1.stop();
    }

    private static void frontSeatHeatingHonorsEquipmentPowerAndUnknown() {
        clean();
        Equipment.configureSeatHeating();
        ReadOnlyVehicleBinder.driverSeatHeat = 3;
        ReadOnlyVehicleBinder.passengerSeatHeat = 0;
        ReadOnlyVehicleBinder.climateOn = 0;
        Fixture v2 = new Fixture(new Context(), true);
        v2.start();
        VehicleState initial = v2.latest();
        check(Boolean.TRUE.equals(initial.driverSeatHeating) && Boolean.FALSE.equals(initial.passengerSeatHeating),
                "V2 reads both front seats independently with the HVAC master off");
        equal(2, ReadOnlyVehicleBinder.seatHeatingReads, "One getter call per front seat");
        VehicleState copy = new VehicleState(initial);
        check(Boolean.TRUE.equals(copy.driverSeatHeating) && Boolean.FALSE.equals(copy.passengerSeatHeating),
                "Both seat states survive snapshot copying");
        ReadOnlyVehicleBinder.driverSeatHeat = 1;
        ReadOnlyVehicleBinder.passengerSeatHeat = null;
        v2.tick();
        check(v2.latest().driverSeatHeating == null && v2.latest().passengerSeatHeating == null,
                "A missing reply or unverified code replaces the previous state with unknown");
        check(Boolean.TRUE.equals(initial.driverSeatHeating) && Boolean.FALSE.equals(initial.passengerSeatHeating),
                "New polls don't mutate the previous snapshot");

        ReadOnlyVehicleBinder.driverSeatHeat = 3;
        ReadOnlyVehicleBinder.passengerSeatHeat = 3;
        ReadOnlyVehicleBinder.powerMode = 0;
        int reads = ReadOnlyVehicleBinder.seatHeatingReads;
        v2.tick();
        check(v2.latest().driverSeatHeating == null && v2.latest().passengerSeatHeating == null
                && ReadOnlyVehicleBinder.seatHeatingReads == reads, "Power off masks the heater cache");
        ReadOnlyVehicleBinder.powerMode = -1;
        v2.tick();
        check(v2.latest().driverSeatHeating == null && v2.latest().passengerSeatHeating == null
                && ReadOnlyVehicleBinder.seatHeatingReads == reads, "Unknown power cannot establish seat status");
        ReadOnlyVehicleBinder.powerMode = 2;
        v2.tick();
        check(Boolean.TRUE.equals(v2.latest().driverSeatHeating) && Boolean.TRUE.equals(v2.latest().passengerSeatHeating)
                && ReadOnlyVehicleBinder.seatHeatingReads == reads + 2, "Seat polling resumes with vehicle power");
        v2.stop();

        Fixture v1 = new Fixture();
        reads = ReadOnlyVehicleBinder.seatHeatingReads;
        v1.start();
        check(v1.latest().driverSeatHeating == null && ReadOnlyVehicleBinder.seatHeatingReads == reads,
                "V1 acquires no seat telemetry even when the option is present");
        v1.stop();

        clean();
        ReadOnlyVehicleBinder.driverSeatHeat = 3;
        Fixture absent = new Fixture(new Context(), true);
        absent.start();
        check(absent.latest().driverSeatHeating == null && ReadOnlyVehicleBinder.seatHeatingReads == 0,
                "A reply cannot substitute for the seat heating equipment flag");
        absent.stop();
    }

    private static void fuelReadsFollowPowertrainReady() {
        clean();
        Equipment.configureFuelHeater();
        ReadOnlyVehicleBinder.powerMode = 2;
        Fixture v2 = new Fixture(new Context(), true);
        v2.start();
        equal(0, v2.latest().fuelLevel, "First READY sample reads the actual fuel status");
        equal(1, ReadOnlyVehicleBinder.fuelReads, "Exactly one initial fuel read");
        for (Integer mode : new Integer[]{1, 0, 3, 9, null}) {
            ReadOnlyVehicleBinder.powertrainMode = mode;
            v2.tick();
            check(!v2.latest().isReady() && v2.latest().fuelLevel == null,
                    "Unconfirmed READY clears the previously published fuel status");
            equal(1, ReadOnlyVehicleBinder.fuelReads, "No native fuel read outside READY");
            check(Boolean.TRUE.equals(v2.latest().heaterEnabled), "Diesel permission is still available");
        }
        ReadOnlyVehicleBinder.fuelLevel = 1;
        ReadOnlyVehicleBinder.powertrainMode = 2;
        v2.tick();
        equal(1, v2.latest().fuelLevel, "Returning to READY publishes the fresh fuel status");
        equal(2, ReadOnlyVehicleBinder.fuelReads, "Fuel polling resumed");
        v2.stop();

        clean();
        Fixture noHeater = new Fixture(new Context(), true);
        noHeater.start();
        check(noHeater.latest().isReady() && noHeater.latest().fuelLevel == null
                && ReadOnlyVehicleBinder.fuelReads == 0, "READY needs a configured fuel heater to read fuel");
        noHeater.stop();
    }

    /** The distances by day come from the odometer, not from the trip, and outlive a restart of the launcher. */
    private static void mileageFollowsTheOdometerAndIsKept() {
        clean();
        Fixture f = new Fixture();
        f.start();
        equal(0, f.latest().mileageWeekKm, "Nothing is driven at the first reading of the odometer");
        ReadOnlyVehicleBinder.odometerRaw = 461580; f.tick();
        ReadOnlyVehicleBinder.odometerRaw = 461583; f.tick();
        equal(1.2, f.latest().mileageWeekKm, "The odometer gives the distance of the last seven days");
        equal(1.2, f.latest().mileageMonthKm, "And of the last thirty");
        // The day is the real one of this computer; only a run across midnight makes today less than the week.
        Double today = f.latest().mileageTodayKm;
        check(today != null && today >= 0 && today <= 1.2 + 1e-9, "Today is a part of them: " + today);
        check(f.repository.resetTrip(), "The trip is reset");
        f.tick();
        equal(1.2, f.latest().mileageWeekKm, "A reset of the trip leaves the distances by day");
        VehicleState copy = new VehicleState(f.latest());
        equal(1.2, copy.mileageMonthKm, "A copy of the state carries them");
        check(today.equals(copy.mileageTodayKm) && Double.valueOf(1.2).equals(copy.mileageWeekKm), "All three of them");
        ReadOnlyVehicleBinder.odometerRaw = null; f.tick();
        check(f.latest().odometerKm == null, "The odometer is not read");
        equal(1.2, f.latest().mileageWeekKm, "The distances stay as of the last reading");
        f.stop();
        String saved = f.context.preferences.getString("mileage_days", null);
        check(saved != null && saved.contains(":461571 ") && saved.endsWith(":461583"), "The journal is saved: " + saved);

        ReadOnlyVehicleBinder.odometerRaw = 461588;
        Fixture restored = new Fixture(f.context); restored.start();
        equal(1.7, restored.latest().mileageWeekKm, "After a restart the journal goes on from what was saved");
        restored.stop();

        f.context.preferences.edit().putString("mileage_days", "not a journal").commit();
        Fixture anew = new Fixture(f.context); anew.start();
        equal(0, anew.latest().mileageWeekKm, "A saved text that is not a journal starts the count anew");
        anew.stop();
    }

    /**
     * The distance of the trip is the odometer's, as the distance of the day: the owner saw "68" for the day
     * next to "≈67" for its only trip while the trip was the integral of the speed.
     */
    private static void tripFollowsTheOdometerAsTheDayDoes() {
        clean();
        // Parked with the car switched off: the launcher reads the odometer, and nothing is driven.
        ReadOnlyVehicleBinder.powerMode = 0; ReadOnlyVehicleBinder.speedRaw = 0;
        Fixture f = new Fixture();
        f.start(); f.tick();
        // The car is switched on and driven: 36 km/h by the speed, 0.1 km every nine seconds by the odometer,
        // so the integral falls behind the odometer as it did on the car.
        ReadOnlyVehicleBinder.powerMode = 2; ReadOnlyVehicleBinder.speedRaw = 640;
        f.tick();
        check(f.latest().trip.byOdometer, "The trip begins at the reading taken while the car stood");
        equal(0, f.latest().trip.distanceKm, "A trip begins at zero");
        for (int second = 1; second <= 900; second++) {
            if (second % 9 == 0) ReadOnlyVehicleBinder.odometerRaw += 1;
            f.tick();
        }
        equal(10.0, f.latest().trip.distanceKm, "The trip is the difference of the odometer readings");
        equal(9.0, f.latest().trip.integratedKm, "The integral of the speed is kept beside it");
        equal(1.8, f.latest().trip.estimatedConsumptionKwh, "The energy is still measured against the integral");
        equal(10.0, f.latest().mileageWeekKm, "The day and its only trip show the same distance");
        check(!f.latest().trip.incomplete && !f.latest().trip.energyIncomplete, "Nothing was missed");

        // The launcher restarts on the way, and 1.2 km are driven meanwhile.
        f.stop();
        check(f.context.preferences.getLong("odometer_start", -1) == 461571
                && f.context.preferences.getLong("odometer_last", -1) == 461671, "The readings of the trip are saved");
        equal(9.0, Double.valueOf(f.context.preferences.getString("distance", "NaN")), "And the integral, as before");
        ReadOnlyVehicleBinder.odometerRaw += 12;
        Fixture restored = new Fixture(f.context); restored.start();
        equal(11.2, restored.latest().trip.distanceKm, "The kilometres driven during a restart are in the trip");
        equal(11.2, restored.latest().mileageWeekKm, "As they are in the day");
        equal(9.0, restored.latest().trip.integratedKm, "The integral cannot have them");
        check(restored.latest().trip.incomplete, "And says so");

        // The owner resets the trip by hand: it counts from the reading at that moment; the day goes on.
        check(restored.repository.resetTrip(), "The trip is reset");
        equal(0, restored.latest().trip.distanceKm, "A reset trip is at zero at once");
        check(restored.latest().trip.byOdometer, "And still the odometer's");
        ReadOnlyVehicleBinder.odometerRaw += 3; restored.tick();
        equal(0.3, restored.latest().trip.distanceKm, "It counts from the reset");
        equal(11.5, restored.latest().mileageWeekKm, "The day is not reset with it");

        // The MCU stops answering about the odometer: the trip stays as of the last reading.
        ReadOnlyVehicleBinder.odometerRaw = null; restored.tick();
        equal(0.3, restored.latest().trip.distanceKm, "No reading: the last one stands");
        ReadOnlyVehicleBinder.odometerRaw = 461571 + 115;

        // Parked: the distance stays on the screen. The next start begins a new trip at zero.
        ReadOnlyVehicleBinder.powerMode = 0; ReadOnlyVehicleBinder.speedRaw = 0; restored.tick();
        equal(0.3, restored.latest().trip.distanceKm, "A finished trip stays shown");
        restored.stop();
        // The head unit starts late: 0.4 km are driven before the launcher sees the car switched on.
        ReadOnlyVehicleBinder.powerMode = 2; ReadOnlyVehicleBinder.speedRaw = 640; ReadOnlyVehicleBinder.odometerRaw += 4;
        Fixture next = new Fixture(f.context); next.start();
        equal(0.4, next.latest().trip.distanceKm, "What was driven while the head unit started is in the new trip");
        equal(11.9, next.latest().mileageWeekKm, "As it is in the day");
        next.stop();

        // A trip saved by a launcher that kept no readings goes on by the integral until the next one begins.
        f.context.preferences.edit().remove("odometer_start").remove("odometer_last").commit();
        Fixture old = new Fixture(f.context); old.start(); old.tick();
        check(!old.latest().trip.byOdometer, "No reading was kept at the beginning of this trip");
        ReadOnlyVehicleBinder.powerMode = 0; ReadOnlyVehicleBinder.speedRaw = 0; old.tick();
        ReadOnlyVehicleBinder.powerMode = 2; old.tick();
        check(old.latest().trip.byOdometer, "The next trip is the odometer's");
        equal(0, old.latest().trip.distanceKm, "And begins at zero");
        old.stop();
    }

    public static void main(String[] args) throws Exception {
        displayAndPhysicalPersistence();
        mileageFollowsTheOdometerAndIsKept();
        tripFollowsTheOdometerAsTheDayDoes();
        editionDefaultAndSpeedReset();
        resetCopiesAndDiscardsQueuedPublication();
        speedByDistance();
        failedCommitRetainsInMemoryReset();
        blockedNativePollCannotBlockOrUndoReset();
        refreshDuringPollDoesNotMultiplyPeriodicChains();
        factorRevisionDiscardsOldDisplayAndPreservesSnapshot();
        batteryPtcSignalsRemainSeparateAndUnknownOff();
        rangeSettingsAndImmediatePublication();
        autoRangeUsesSelectedHistoryAndPersistsSettings();
        autoRangeMissingDataNeverFallsBackToSystem();
        groupedRangeSettingsPublishTogether();
        invalidRangeSettingsAreRejected();
        extraClimateTelemetryIsIndependent();
        rearHeatingIsReadOnlyAndTracksAvailability();
        fuelReadsFollowPowertrainReady();
        frontSeatHeatingHonorsEquipmentPowerAndUnknown();
        System.out.println("Repository reset: " + checks + " assertions passed; actual production repository, no device calls");
    }
}
