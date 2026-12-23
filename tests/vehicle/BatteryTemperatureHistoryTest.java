package com.welt.launcher.vehicle;

/** Run with plain javac/java. No synthetic temperature is installed in the app. */
public final class BatteryTemperatureHistoryTest {
    private static int assertions;

    private static void check(boolean result, String description) {
        assertions++;
        if (!result) throw new AssertionError(description);
    }

    private static void value(double expected, Double actual, String description) {
        check(actual != null && Math.abs(expected - actual) < 0.0000001, description);
    }

    public static void main(String[] args) {
        BatteryTemperatureHistory history = new BatteryTemperatureHistory();
        BatteryTemperatureHistory.Snapshot s = history.sample(1000, null, null);
        check(s.elapsedMs.length == 0 && s.celsius.length == 0, "Uncalibrated readings produce no plot");
        s = history.sample(2000, 21.0, null);
        check(s.celsius.length == 0, "A number without calibration cannot enter Celsius history");
        s = history.sample(3000, 21.0, -40.0);
        check(s.celsius.length == 1 && s.elapsedMs[0] == 3000, "First calibrated sample retains real timestamp");
        value(21.0, s.celsius[0], "No synthetic smoothing or rescaling");
        check(s.nowElapsedMs == 3000, "Snapshot carries real monotonic now");
        s = history.sample(12999, 22.0, -40.0);
        check(s.celsius.length == 1, "No sample before ten-second interval");
        s = history.sample(13000, 22.0, -40.0);
        check(s.celsius.length == 2 && s.elapsedMs[1] == 13000, "Sample at exact interval boundary");
        value(22.0, s.celsius[1], "Second value is the real sampled value");

        s = history.sample(14000, null, -40.0);
        check(s.celsius.length == 3 && s.celsius[2] == null && s.elapsedMs[2] == 14000,
                "First missing reading adds explicit discontinuity");
        s = history.sample(15000, Double.NaN, -40.0);
        check(s.celsius.length == 3, "Consecutive unknown readings do not fill buffer");
        s = history.sample(16000, 23.0, -40.0);
        check(s.celsius.length == 3, "Recovery respects downsampling and keeps gap visible");
        s = history.sample(23000, 23.0, -40.0);
        check(s.celsius.length == 4 && s.celsius[2] == null, "Valid recovery does not erase interruption");
        s = history.sample(63000, 24.0, -40.0);
        check(s.elapsedMs[4] - s.elapsedMs[3] > 30000, "Pause is retained as real time gap, never filled");

        long oldTime = s.elapsedMs[0];
        s.elapsedMs[0] = 999999;
        s.celsius[0] = 99.0;
        BatteryTemperatureHistory.Snapshot detached = history.snapshot(63000);
        check(detached.elapsedMs[0] == oldTime, "Snapshots do not expose stored timestamp array");
        value(21.0, detached.celsius[0], "Snapshots do not expose stored values array");
        s = history.sample(64000, 14.0, -50.0);
        check(s.celsius.length == 1 && s.elapsedMs[0] == 64000, "Changed calibration clears old scale immediately");
        value(14.0, s.celsius[0], "Only new calibration is plotted");
        s = history.sample(65000, 14.0, null);
        check(s.celsius.length == 0, "Removing calibration clears existing Celsius history");
        s = history.sample(66000, 14.0, Double.POSITIVE_INFINITY);
        check(s.celsius.length == 0, "Non-finite calibration cannot enable history");
        s = history.sample(67000, Double.POSITIVE_INFINITY, -40.0);
        check(s.celsius.length == 0, "Infinite sensor readings are not plotted");
        s = history.sample(68000, 121.0, -40.0);
        check(s.celsius.length == 0, "Invalid physical range is not plotted");
        s = history.sample(69000, -61.0, -40.0);
        check(s.celsius.length == 0, "Invalid negative range is not plotted");

        history.clear();
        for (long time = 0; time <= BatteryTemperatureHistory.WINDOW_MS; time += 10000) {
            history.sample(time, 21.0, -40.0);
        }
        s = history.snapshot(BatteryTemperatureHistory.WINDOW_MS);
        check(s.celsius.length == 181 && s.elapsedMs[0] == 0, "Thirty-minute inclusive window contains 181 readings");
        s = history.sample(BatteryTemperatureHistory.WINDOW_MS + 10000, 22.0, -40.0);
        check(s.celsius.length == 181 && s.elapsedMs[0] == 10000, "Window expiry discards only readings older than thirty minutes");
        s = history.snapshot(BatteryTemperatureHistory.WINDOW_MS * 2 + 10001);
        check(s.celsius.length == 0, "Idle history ages out without fresh readings");

        history.clear();
        for (long time = 0; time < BatteryTemperatureHistory.WINDOW_MS * 2; time += 10000) {
            history.sample(time, 21.0, -40.0);
            history.sample(time + 1000, null, -40.0);
        }
        s = history.snapshot(BatteryTemperatureHistory.WINDOW_MS * 2 - 9000);
        check(s.celsius.length <= BatteryTemperatureHistory.MAX_POINTS, "Intermittent data remains within fixed capacity");
        check(s.elapsedMs.length == s.celsius.length, "Gap and value arrays stay aligned");
        for (int i = 1; i < s.elapsedMs.length; i++) {
            if (s.elapsedMs[i] <= s.elapsedMs[i - 1]) throw new AssertionError("Times are not strictly monotonic");
        }
        check(true, "All retained timestamps are strictly monotonic");
        s = history.sample(100, 21.0, -40.0);
        check(s.celsius.length == 1 && s.elapsedMs[0] == 100, "Elapsed clock regression clears previous timeline");
        history.clear();
        check(history.snapshot(100).celsius.length == 0, "Clear releases all trend samples");
        boolean rejected = false;
        try { history.sample(-1, 21.0, -40.0); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "Invalid elapsed time rejected");
        System.out.println("Battery temperature history: " + assertions + " assertions passed");
    }
}
