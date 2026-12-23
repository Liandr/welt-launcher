package com.welt.launcher.vehicle;

import java.util.Arrays;

/** Engineering calculations only. No Android runtime or vehicle is involved. */
public final class RangeEstimatorTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static void equal(double expected, Number actual, String message) {
        check(actual != null && Math.abs(expected - actual.doubleValue()) < 0.0000001,
                message + ": expected " + expected + ", actual " + actual);
    }
    private static int[] history(int value) {
        int[] values = new int[51]; Arrays.fill(values, value); return values;
    }
    private static RangeEstimator.Result auto(Double capacity, Double soc, Double soh, int[] values) {
        // A conspicuous stock value makes an accidental SYSTEM fallback visible.
        return RangeEstimator.evaluate(RangeEstimator.Mode.AUTO, 987, 1.0, capacity, soc, soh, 50, values);
    }
    private static void unavailable(RangeEstimator.Result result, String message) {
        check(result.rangeKm == null, message + " must not fabricate/fallback range");
        check(result.status != null && result.status.trim().length() > 0, message + " explains missing estimate");
    }

    public static void main(String[] args) {
        for (double valid : new double[] {0, 0.5, 1})
            check(RangeEstimator.validManualFactor(valid), "Manual coefficient includes boundary " + valid);
        for (double invalid : new double[] {-0.001, 1.001, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY})
            check(!RangeEstimator.validManualFactor(invalid), "Reject invalid manual coefficient " + invalid);
        for (int valid : new int[] {10, 50, 100}) check(RangeEstimator.validWindow(valid), "Supported window " + valid);
        for (int invalid : new int[] {0, -10, 25, 51, 101}) check(!RangeEstimator.validWindow(invalid), "Unsupported window " + invalid);
        for (Double valid : new Double[] {1.0, 52.71, 200.0})
            check(RangeEstimator.validNominalCapacity(valid), "Supported nominal capacity " + valid);
        for (Double invalid : new Double[] {null, 0.99, 200.01, Double.NaN, Double.POSITIVE_INFINITY})
            check(!RangeEstimator.validNominalCapacity(invalid), "Invalid nominal capacity " + invalid);

        RangeEstimator.Result system = RangeEstimator.evaluate(RangeEstimator.Mode.SYSTEM, 222,
                0.2, 52.71, 80.0, 90.0, 50, history(20));
        equal(222, system.rangeKm, "SYSTEM preserves the original vehicle range");
        check(!system.estimated, "SYSTEM is not labelled as a launcher estimate");
        unavailable(RangeEstimator.evaluate(RangeEstimator.Mode.SYSTEM, null, 1,
                52.71, 80.0, 90.0, 50, history(20)), "Missing SYSTEM range");
        unavailable(RangeEstimator.evaluate(RangeEstimator.Mode.SYSTEM, -1, 1,
                52.71, 80.0, 90.0, 50, history(20)), "Negative SYSTEM range");
        unavailable(RangeEstimator.evaluate(RangeEstimator.Mode.SYSTEM, 10001, 1,
                52.71, 80.0, 90.0, 50, history(20)), "Out-of-range SYSTEM value");

        RangeEstimator.Result manual = RangeEstimator.evaluate(RangeEstimator.Mode.MANUAL, 199,
                0.5, null, null, null, 50, null);
        equal(99, manual.rangeKm, "MANUAL floors the stock range times coefficient");
        check(!manual.estimated, "MANUAL is an explicit OEM correction, not the AUTO energy model");
        equal(0, RangeEstimator.evaluate(RangeEstimator.Mode.MANUAL, 199,
                0, null, null, null, 50, null).rangeKm, "MANUAL zero is an explicit valid coefficient");
        equal(199, RangeEstimator.evaluate(RangeEstimator.Mode.MANUAL, 199,
                1, null, null, null, 50, null).rangeKm, "MANUAL coefficient one is unchanged");
        unavailable(RangeEstimator.evaluate(RangeEstimator.Mode.MANUAL, null,
                0.5, 52.71, 80.0, 90.0, 50, history(20)), "MANUAL requires original vehicle range");

        RangeEstimator.Result known = auto(52.71, 80.0, 90.0, history(20));
        equal(37.9512, known.availableEnergyKwh, "Capacity times SOC times SOH, each exactly once");
        equal(20, known.consumptionKwhPer100Km, "OEM integer bins already represent kWh/100 km");
        equal(189, known.rangeKm, "AUTO applies energy/consumption then floors kilometres");
        check(known.estimated && known.healthAdjusted, "AUTO records known battery health adjustment");
        equal(51, known.positiveBins, "Full positive history coverage");
        equal(0, known.ignoredZeroBins, "No zeros ignored in full history");
        RangeEstimator.Result missingHealth = auto(52.71, 80.0, null, history(20));
        equal(42.168, missingHealth.availableEnergyKwh, "Unknown SOH uses no hidden degradation assumption");
        equal(210, missingHealth.rangeKm, "Unknown SOH still permits a qualified estimate");
        check(!missingHealth.healthAdjusted, "Unknown SOH is not labelled as a measured 100 percent");
        check(missingHealth.status != null && !missingHealth.status.equals(known.status),
                "Status distinguishes missing SOH from a health-adjusted estimate");
        for (Double invalidHealth : new Double[] {-1.0, 100.1, Double.NaN, Double.POSITIVE_INFINITY}) {
            RangeEstimator.Result unknown = auto(52.71, 80.0, invalidHealth, history(20));
            equal(42.168, unknown.availableEnergyKwh, "Invalid SOH is treated as unknown: " + invalidHealth);
            check(!unknown.healthAdjusted, "Invalid SOH cannot be applied: " + invalidHealth);
        }

        int[] sparse = new int[51]; sparse[0] = 10; sparse[23] = 20; sparse[50] = 30;
        int[] original = sparse.clone();
        RangeEstimator.Result sparseResult = auto(52.71, 80.0, 90.0, sparse);
        equal(20, RangeEstimator.positiveHistoryAverage(sparse), "Zero padding must not reduce mean consumption");
        equal(20, sparseResult.consumptionKwhPer100Km, "AUTO uses only positive consumption bins");
        equal(3, sparseResult.positiveBins, "Positive history count is explicit");
        equal(48, sparseResult.ignoredZeroBins, "Unknown/zero history coverage is explicit");
        equal(189, sparseResult.rangeKm, "Sparse valid bins do not create an inflated range");
        check(Arrays.equals(original, sparse), "Evaluation does not mutate OEM history");
        sparse[50] = 0;
        check(RangeEstimator.positiveHistoryAverage(sparse) == null, "Two positive bins are insufficient");
        unavailable(auto(52.71, 80.0, 90.0, sparse), "Insufficient positive history");
        unavailable(auto(52.71, 80.0, 90.0, new int[51]), "All-zero history");
        unavailable(auto(52.71, 80.0, 90.0, null), "Missing history");
        unavailable(auto(52.71, 80.0, 90.0, new int[50]), "History of wrong length 50");
        unavailable(auto(52.71, 80.0, 90.0, new int[52]), "History of wrong length 52");
        for (int bad : new int[] {-1, 65535, 65536}) {
            int[] invalid = history(20); invalid[37] = bad;
            check(RangeEstimator.positiveHistoryAverage(invalid) == null, "Invalid bin rejects entire history: " + bad);
            unavailable(auto(52.71, 80.0, 90.0, invalid), "Invalid history bin " + bad);
        }

        equal(0, auto(52.71, 0.0, 90.0, null).rangeKm, "Known zero energy permits zero range without history");
        equal(0, auto(52.71, 80.0, 0.0, null).rangeKm, "Known zero health yields zero available energy");
        for (Double missingSoc : new Double[] {null, -1.0, 100.1, Double.NaN, Double.POSITIVE_INFINITY})
            unavailable(auto(52.71, missingSoc, 90.0, history(20)), "Missing/invalid SOC " + missingSoc);
        for (Double missingCapacity : new Double[] {null, 0.0, 200.1, Double.NaN, Double.POSITIVE_INFINITY})
            unavailable(auto(missingCapacity, 80.0, 90.0, history(20)), "Missing/invalid capacity " + missingCapacity);
        equal(52, auto(52.71, 1.0, 100.0, history(1)).rangeKm, "Minimum supported positive consumption stays in physical units");
        unavailable(auto(200.0, 100.0, 100.0, history(1)), "AUTO above 10000 km is unknown rather than clamped");
        boolean nullModeRejected = false;
        try { RangeEstimator.evaluate(null, 222, 1, 52.71, 80.0, 90.0, 50, history(20)); }
        catch (IllegalArgumentException expected) { nullModeRejected = true; }
        check(nullModeRejected, "Missing mode is a caller error");
        System.out.println("Range estimator: " + checks + " assertions passed; no Android/device calls");
    }
}
