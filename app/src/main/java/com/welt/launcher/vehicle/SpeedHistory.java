package com.welt.launcher.vehicle;

import java.util.Arrays;

/**
 * The speed over the last 10, 50 and 100 kilometres driven. The car keeps such a history of the consumption only,
 * so the launcher keeps this one itself. Deliberately independent of Android for verification.
 *
 * The road is cut into stretches of 200 metres; of each the history holds how long it took and the fastest speed
 * in it. Standing in traffic or at a light is part of the stretch it happens in, standing in P is not, and nothing
 * is counted while the car is off. All speeds inside are physical; the display factor is applied to a snapshot.
 */
public final class SpeedHistory {
    static final int STRETCH_METRES = 200;
    /** The windows of the chart, the same as those of the consumption, and how many stretches one point joins. */
    static final int[] WINDOWS_KM = {10, 50, 100}, JOINED = {1, 2, 5};
    /** The stretches of the longest window and those that complete its oldest point. */
    static final int LIMIT = 100 * 1000 / STRETCH_METRES + 5;
    /** The history is written after so many new stretches: a kilometre is the most a power cut costs. */
    static final int SAVE_EVERY = 5;
    /** A longer pause between two samples is not filled in. */
    static final int GAP_MS = 4000;

    /** One window as it is shown. */
    public static final class Window {
        /** The average speed of each part of the road, the oldest first; NaN where nothing has been recorded yet. */
        public final float[] points;
        /** Over the whole window: distance by time, and the fastest speed. Null before the first metres. */
        public final Double averageKmh, maximumKmh;

        Window(float[] points, Double averageKmh, Double maximumKmh) {
            this.points = points;
            this.averageKmh = averageKmh;
            this.maximumKmh = maximumKmh;
        }
    }

    public static final class Snapshot {
        private final Window[] windows;

        Snapshot(Window[] windows) { this.windows = windows; }

        /** The window of 10, 50 or 100 km; any other number means 10, as for the consumption. */
        public Window window(int km) {
            return windows[km == WINDOWS_KM[1] ? 1 : km == WINDOWS_KM[2] ? 2 : 0];
        }
    }

    /** Whole stretches, the oldest first: their time and the fastest speed in them. */
    private final int[] times = new int[LIMIT];
    private final double[] fastest = new double[LIMIT];
    private int count;
    /** Whole stretches since the history began: the points of the chart keep their borders by this number. */
    private long total, savedTotal;
    /** The stretch being driven now. */
    private double metres, millis, maximum;
    private boolean changed;
    private long previousMs = -1;
    private double previousSpeed;

    /**
     * Takes a sample of the speed.
     * @param active the car is switched on
     * @param parked the selector is in P or unknown: the time spent standing is no part of the drive
     */
    public void sample(long elapsedMs, boolean active, Double speed, boolean parked) {
        if (!active || speed == null || speed.isNaN() || speed < 0 || speed > 300) {
            breakContinuity();
            return;
        }
        long passed = elapsedMs - previousMs;
        if (previousMs >= 0 && passed > 0 && passed <= GAP_MS) add(passed, (previousSpeed + speed) / 2, parked);
        if (speed > maximum) {
            maximum = speed;
            changed = true;
        }
        previousMs = elapsedMs;
        previousSpeed = speed;
    }

    /** The next sample begins anew: nothing is known about the time before it. */
    public void breakContinuity() { previousMs = -1; }

    private void add(double passed, double speed, boolean parked) {
        if (speed <= 0) {
            if (parked) return;
            millis += passed;
            changed = true;
            return;
        }
        double driven = speed * passed / 3600;
        while (metres + driven >= STRETCH_METRES) {
            double part = STRETCH_METRES - metres, time = passed * part / driven;
            finish(millis + time);
            driven -= part;
            passed -= time;
            // The next stretch begins at this speed. The first one keeps the faster speeds seen before.
            metres = millis = 0;
            maximum = speed;
            if (driven <= 0) break;
        }
        metres += Math.max(0, driven);
        millis += Math.max(0, passed);
        changed = true;
    }

    private void finish(double time) {
        if (count == LIMIT) {
            System.arraycopy(times, 1, times, 0, LIMIT - 1);
            System.arraycopy(fastest, 1, fastest, 0, LIMIT - 1);
            count--;
        }
        times[count] = (int) Math.max(1, Math.min(Integer.MAX_VALUE, Math.round(time)));
        fastest[count++] = maximum;
        total++;
    }

    /** The three windows as of now, in the units of the speed on the display. */
    public Snapshot snapshot(double displayFactor) {
        Window[] windows = new Window[WINDOWS_KM.length];
        for (int i = 0; i < windows.length; i++) windows[i] = window(WINDOWS_KM[i], JOINED[i], displayFactor);
        return new Snapshot(windows);
    }

    private Window window(int km, int joined, double factor) {
        int wanted = km * 1000 / STRETCH_METRES;
        double distance = metres, time = millis, top = maximum;
        for (int i = count - 1; i >= Math.max(0, count - wanted); i--) {
            distance += STRETCH_METRES;
            time += times[i];
            top = Math.max(top, fastest[i]);
        }
        boolean known = distance > 0 && time > 0;

        float[] points = new float[wanted / joined];
        Arrays.fill(points, Float.NaN);
        double partMetres = metres, partMillis = millis;
        int slot = points.length - 1;
        for (int i = count - 1; i >= -1 && slot >= 0; i--) {
            // The number of the stretch after this one, counted from the beginning of the history.
            long next = total - count + i + 1;
            if (i < 0 || next % joined == 0) {
                // The first metres of a new part say little: until half of it is driven, they belong to the part before.
                boolean enough = partMetres * 2 >= joined * STRETCH_METRES;
                if (partMetres > 0 && partMillis > 0 && (enough || i < 0)) {
                    points[slot--] = (float) (partMetres * 3600 / partMillis * factor);
                    partMetres = partMillis = 0;
                }
            }
            if (i < 0) break;
            partMetres += STRETCH_METRES;
            partMillis += times[i];
        }
        return new Window(points, known ? Double.valueOf(distance * 3600 / time * factor) : null,
                known ? Double.valueOf(top * factor) : null);
    }

    /**
     * The history as text when it is time to write it, otherwise null.
     * @param ending the car has been switched off or the launcher stops: whatever is new is written
     */
    public String saveIfDue(boolean ending) {
        if (!changed || (!ending && total - savedTotal < SAVE_EVERY)) return null;
        changed = false;
        savedTotal = total;
        return save();
    }

    /** "total;metres:ms:km/h;ms:km/h ms:km/h ..." with the speeds in hundredths. */
    String save() {
        StringBuilder text = new StringBuilder(count * 11 + 32);
        text.append(total).append(';').append(Math.min(STRETCH_METRES - 1, Math.round(metres))).append(':')
                .append(Math.round(millis)).append(':').append(Math.round(maximum * 100)).append(';');
        for (int i = 0; i < count; i++) {
            if (i > 0) text.append(' ');
            text.append(times[i]).append(':').append(Math.round(fastest[i] * 100));
        }
        return text.toString();
    }

    /** Takes the history from its text. A text that is not a history leaves it empty, to start anew. */
    public void restore(String saved) {
        clear();
        if (saved == null || saved.trim().isEmpty()) return;
        try {
            String[] parts = saved.trim().split(";", -1);
            if (parts.length != 3) throw new NumberFormatException(saved);
            String[] stretches = parts[2].isEmpty() ? new String[0] : parts[2].split(" ");
            long recorded = Long.parseLong(parts[0]);
            if (stretches.length > LIMIT || recorded < stretches.length) throw new NumberFormatException(parts[0]);
            for (String stretch : stretches) {
                String[] numbers = stretch.split(":", -1);
                if (numbers.length != 2) throw new NumberFormatException(stretch);
                int time = Integer.parseInt(numbers[0]);
                if (time <= 0) throw new NumberFormatException(stretch);
                times[count] = time;
                fastest[count++] = speed(numbers[1]);
            }
            String[] current = parts[1].split(":", -1);
            if (current.length != 3) throw new NumberFormatException(parts[1]);
            int driven = Integer.parseInt(current[0]);
            long time = Long.parseLong(current[1]);
            if (driven < 0 || driven >= STRETCH_METRES || time < 0) throw new NumberFormatException(parts[1]);
            metres = driven;
            millis = time;
            maximum = speed(current[2]);
            total = savedTotal = recorded;
        } catch (RuntimeException damaged) {
            clear();
        }
    }

    private static double speed(String hundredths) {
        double speed = Integer.parseInt(hundredths) / 100.0;
        if (speed < 0 || speed > 300) throw new NumberFormatException(hundredths);
        return speed;
    }

    private void clear() {
        count = 0;
        total = savedTotal = 0;
        metres = millis = maximum = 0;
        changed = false;
        breakContinuity();
    }
}
