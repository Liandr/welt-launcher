package com.welt.launcher.vehicle;

import java.util.ArrayList;

/**
 * Bounded, monotonic temperature trend. Accepts Celsius only after an explicit
 * calibration and never invents data for missing samples or a process restart.
 * This class has no Android dependency so retention and gaps can be verified.
 */
public final class BatteryTemperatureHistory {
    public static final long WINDOW_MS = 30L * 60L * 1000L;
    public static final long SAMPLE_INTERVAL_MS = 10L * 1000L;
    /** Includes missing-reading markers in addition to the usual 181 readings. */
    public static final int MAX_POINTS = 360;

    private final ArrayList<Long> times = new ArrayList<Long>();
    private final ArrayList<Double> values = new ArrayList<Double>();
    private Double calibration;
    private long lastObservedMs = -1;
    private long lastValueSampleMs = -1;

    public static final class Snapshot {
        public final long nowElapsedMs;
        public final long[] elapsedMs;
        /** Null marks an interruption; the chart must not connect across it. */
        public final Double[] celsius;

        private Snapshot(long now, ArrayList<Long> times, ArrayList<Double> values) {
            nowElapsedMs = now;
            elapsedMs = new long[times.size()];
            celsius = new Double[values.size()];
            for (int i = 0; i < elapsedMs.length; i++) {
                elapsedMs[i] = times.get(i);
                celsius[i] = values.get(i);
            }
        }
    }

    /** A calibration change starts a new trend rather than mixing two scales. */
    public synchronized void clear() {
        times.clear();
        values.clear();
        calibration = null;
        lastObservedMs = lastValueSampleMs = -1;
    }

    /**
     * Reads are sampled at most every ten seconds. A missing-reading transition
     * adds one explicit gap marker immediately, without repeatedly filling the
     * buffer with nulls. A later valid reading still observes the sample limit.
     */
    public synchronized Snapshot sample(long nowElapsedMs, Double temperatureC,
                                         Double calibratedOffset) {
        if (nowElapsedMs < 0) throw new IllegalArgumentException("Negative elapsed time");
        if (lastObservedMs >= 0 && nowElapsedMs < lastObservedMs) clear();
        lastObservedMs = nowElapsedMs;

        if (!finite(calibratedOffset)) {
            clear();
            lastObservedMs = nowElapsedMs;
            return new Snapshot(nowElapsedMs, times, values);
        }
        if (calibration == null || calibration.doubleValue() != calibratedOffset.doubleValue()) {
            times.clear();
            values.clear();
            lastValueSampleMs = -1;
            calibration = calibratedOffset;
        }
        expire(nowElapsedMs);

        if (!finite(temperatureC) || temperatureC < -60 || temperatureC > 120) {
            if (!values.isEmpty() && values.get(values.size() - 1) != null) {
                append(nowElapsedMs, null);
            }
        } else if (lastValueSampleMs < 0 || nowElapsedMs - lastValueSampleMs >= SAMPLE_INTERVAL_MS) {
            append(nowElapsedMs, temperatureC);
            lastValueSampleMs = nowElapsedMs;
        }
        return new Snapshot(nowElapsedMs, times, values);
    }

    /** Copies are detached from both the collector and every previous snapshot. */
    public synchronized Snapshot snapshot(long nowElapsedMs) {
        if (nowElapsedMs < 0) throw new IllegalArgumentException("Negative elapsed time");
        if (lastObservedMs >= 0 && nowElapsedMs < lastObservedMs) clear();
        lastObservedMs = nowElapsedMs;
        expire(nowElapsedMs);
        return new Snapshot(nowElapsedMs, times, values);
    }

    private static boolean finite(Double value) {
        return value != null && !value.isNaN() && !value.isInfinite();
    }

    private void append(long time, Double value) {
        int end = times.size() - 1;
        if (end >= 0 && times.get(end) == time) {
            values.set(end, value);
            return;
        }
        times.add(time);
        values.add(value);
        while (times.size() > MAX_POINTS) {
            times.remove(0);
            values.remove(0);
        }
    }

    private void expire(long now) {
        long oldest = now - WINDOW_MS;
        while (!times.isEmpty() && times.get(0) < oldest) {
            times.remove(0);
            values.remove(0);
        }
    }
}
