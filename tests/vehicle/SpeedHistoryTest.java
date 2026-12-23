package com.welt.launcher.vehicle;

/** The speed by distance: averages, maxima, the points of the chart, what is left out, saving and restoring. */
public final class SpeedHistoryTest {
    private static int assertions;

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static void near(double wanted, Double actual, double tolerance, String message) {
        check(actual != null && Math.abs(wanted - actual) <= tolerance, message + ": wanted " + wanted + ", actual " + actual);
    }

    /** A car that is sampled once a second. */
    private static final class Drive {
        final SpeedHistory history = new SpeedHistory();
        long now = 1000;

        Drive() { history.sample(now, true, 0.0, false); }

        void step(double speed, boolean parked) {
            now += 1000;
            history.sample(now, true, speed, parked);
        }

        Drive at(double speed, int seconds) {
            // The speed is there at once: the sample repeats at the same moment, which adds no road.
            history.breakContinuity();
            history.sample(now, true, speed, false);
            for (int i = 0; i < seconds; i++) step(speed, false);
            return this;
        }

        SpeedHistory.Window window(int km) { return history.snapshot(1).window(km); }
    }

    private static int known(float[] points) {
        int count = 0;
        for (float point : points) if (!Float.isNaN(point)) count++;
        return count;
    }

    public static void main(String[] args) {
        empty();
        steadyDrive();
        stopsAndParking();
        maximumLeavesWithItsRoad();
        gapsAndNonsense();
        pointsKeepTheirPlaces();
        fastSamples();
        displayFactor();
        savingAndRestoring();
        damagedText();
        System.out.println("SpeedHistory: " + assertions + " assertions passed");
    }

    private static void empty() {
        SpeedHistory history = new SpeedHistory();
        for (int km : SpeedHistory.WINDOWS_KM) {
            SpeedHistory.Window window = history.snapshot(1).window(km);
            check(window.averageKmh == null && window.maximumKmh == null, "Nothing is known before the first metres");
            check(known(window.points) == 0, "And there are no points");
        }
        check(history.saveIfDue(true) == null, "Nothing to save");
        check(history.snapshot(1).window(10).points.length == 50 && history.snapshot(1).window(50).points.length == 125
                && history.snapshot(1).window(100).points.length == 100, "Points of 200 m, 400 m and 1 km");
        check(history.snapshot(1).window(7) != null, "Any other distance shows ten kilometres");
        // Switched on and standing: still nothing.
        Drive waiting = new Drive();
        for (int i = 0; i < 60; i++) waiting.step(0, true);
        check(waiting.window(10).averageKmh == null, "Standing in P is no drive");
    }

    private static void steadyDrive() {
        Drive drive = new Drive().at(72, 100); // 20 m a second: two kilometres.
        SpeedHistory.Window window = drive.window(10);
        near(72, window.averageKmh, 1e-6, "The average of a steady drive");
        near(72, window.maximumKmh, 1e-6, "Its maximum");
        check(known(window.points) == 10, "Two kilometres are ten points of 200 m: " + known(window.points));
        check(Float.isNaN(window.points[39]) && Math.abs(window.points[40] - 72) < .01 && Math.abs(window.points[49] - 72) < .01,
                "They stand at the end, the road before them is unknown");
        // Half the road at 40 km/h and half at 120: the time makes the average 60, not 80.
        Drive uneven = new Drive().at(40, 180).at(120, 60);
        near(60, uneven.window(10).averageKmh, .01, "The average is distance by time");
        near(120, uneven.window(10).maximumKmh, 1e-6, "The maximum is the fastest sample");
        // A longer drive: the window forgets what lies behind it.
        Drive longer = new Drive().at(36, 1000).at(90, 440); // 10 km at 36, then 11 km at 90.
        near(90, longer.window(10).averageKmh, .01, "The last ten kilometres only");
        check(longer.window(50).averageKmh < 60 && known(longer.window(50).points) >= 52, "The longer window holds both parts");
        check(known(longer.window(100).points) == 21, "Of one kilometre each: " + known(longer.window(100).points));
    }

    private static void stopsAndParking() {
        Drive drive = new Drive().at(60, 60); // One kilometre in a minute.
        for (int i = 0; i < 61; i++) drive.step(0, false); // A minute at a light. (The braking second is half a step.)
        double withStop = drive.window(10).averageKmh;
        check(withStop > 28 && withStop < 32, "A stop at a light counts towards the average: " + withStop);
        for (int i = 0; i < 3600; i++) drive.step(0, true);
        near(withStop, drive.window(10).averageKmh, 1e-9, "An hour in P does not");
        near(60, drive.window(10).maximumKmh, 1e-6, "Neither changes the maximum");
    }

    private static void maximumLeavesWithItsRoad() {
        Drive drive = new Drive().at(130, 5).at(50, 60);
        near(130, drive.window(10).maximumKmh, 1e-6, "A short burst is the maximum of the window");
        drive.at(50, 760); // 10.5 km on.
        near(50, drive.window(10).maximumKmh, 1e-6, "Ten kilometres later it is out of the short window");
        near(130, drive.window(50).maximumKmh, 1e-6, "And still in the longer ones");
        near(130, drive.window(100).maximumKmh, 1e-6, "Both of them");
        check(drive.window(10).averageKmh <= drive.window(10).maximumKmh + 1e-9, "The average never passes the maximum");
    }

    private static void gapsAndNonsense() {
        Drive drive = new Drive().at(72, 50);
        double before = drive.window(10).averageKmh;
        int points = known(drive.window(10).points);
        drive.now += 3600000;
        drive.history.sample(drive.now, true, 72.0, false);
        near(before, drive.window(10).averageKmh, 1e-9, "An hour without samples adds nothing");
        check(known(drive.window(10).points) == points, "And no road");
        drive.history.sample(drive.now + 1000, true, null, false);
        drive.history.sample(drive.now + 2000, true, Double.NaN, false);
        drive.history.sample(drive.now + 3000, true, -5.0, false);
        drive.history.sample(drive.now + 4000, true, 3000.0, false);
        drive.history.sample(drive.now + 5000, false, 200.0, false);
        near(72, drive.window(10).maximumKmh, 1e-9, "Nonsense and a car that is off are not recorded");
        drive.history.sample(drive.now + 6000, true, 72.0, false);
        near(before, drive.window(10).averageKmh, 1e-9, "Nor is the time around them");
        drive.history.sample(drive.now + 5000, true, 72.0, false);
        near(before, drive.window(10).averageKmh, 1e-9, "A clock that steps back adds nothing");
    }

    private static void pointsKeepTheirPlaces() {
        // The road alternates: 1 km at 40, 1 km at 100. In the 100 km window a point is exactly one of them.
        Drive drive = new Drive();
        for (int i = 0; i < 20; i++) drive.at(i % 2 == 0 ? 40 : 100, i % 2 == 0 ? 90 : 36);
        for (int more = 0; more < 40; more++) {
            float[] points = drive.window(100).points;
            int clean = 0;
            for (float point : points) {
                if (Float.isNaN(point)) continue;
                if (Math.abs(point - 40) < 1.5 || Math.abs(point - 100) < 4) clean++;
            }
            check(clean >= known(points) - 2, "The borders of the points stay where they are: " + clean + " of " + known(points));
            drive.at(40, 5);
        }
        // From sample to sample the chart gains road and never loses any; a new point waits for half of its road.
        Drive slow = new Drive().at(50, 200);
        int last = known(slow.window(10).points);
        for (int i = 0; i < 400; i++) {
            slow.step(50, false);
            int now = known(slow.window(10).points);
            check(now == last || now == last + 1, "Points come one by one");
            check(Math.abs(slow.window(10).points[49] - 50) < .01, "The newest point is true from its first moment");
            last = now;
        }
    }

    private static void fastSamples() {
        // 288 km/h and four seconds between samples: 320 m, more than one stretch in a step.
        SpeedHistory history = new SpeedHistory();
        for (int i = 0; i <= 100; i++) history.sample(1000 + i * 4000L, true, 288.0, false);
        near(288, history.snapshot(1).window(50).averageKmh, .05, "Long steps are cut at the borders");
        check(known(history.snapshot(1).window(50).points) == 80, "32 km are 80 points of 400 m: "
                + known(history.snapshot(1).window(50).points));
        // Much more road than is kept.
        Drive endless = new Drive().at(200, 7200);
        for (int km : SpeedHistory.WINDOWS_KM) {
            SpeedHistory.Window window = endless.window(km);
            check(known(window.points) == window.points.length, "Every point of the window is known: " + km);
            near(200, window.averageKmh, .05, "And right");
        }
        check(endless.history.save().split(";")[2].split(" ").length == SpeedHistory.LIMIT, "The history has its limit");
        check(endless.history.save().length() < 8000, "And its text stays small: " + endless.history.save().length());
    }

    private static void displayFactor() {
        Drive drive = new Drive().at(100, 100);
        SpeedHistory.Window shown = drive.history.snapshot(1.058).window(10);
        near(105.8, shown.averageKmh, 1e-6, "The average is in the units of the display");
        near(105.8, shown.maximumKmh, 1e-6, "So is the maximum");
        check(Math.abs(shown.points[49] - 105.8) < .01, "And the chart");
        near(100, drive.window(10).averageKmh, 1e-6, "The history itself stays physical");
    }

    private static void savingAndRestoring() {
        Drive drive = new Drive().at(72, 40);
        check(drive.history.saveIfDue(false) == null, "800 m are not worth writing yet");
        drive.at(72, 11);
        String text = drive.history.saveIfDue(false);
        check(text != null, "A kilometre is");
        check(drive.history.saveIfDue(false) == null, "It is written once");
        drive.at(72, 3);
        check(drive.history.saveIfDue(false) == null && drive.history.saveIfDue(true) != null, "Switching off writes the rest");
        check(drive.history.saveIfDue(true) == null, "Once");

        Drive mixed = new Drive().at(43.2, 700).at(118.8, 900).at(61.7, 333);
        SpeedHistory again = new SpeedHistory();
        again.restore(mixed.history.save());
        check(again.saveIfDue(true) == null, "What was just read is not written again");
        for (int km : SpeedHistory.WINDOWS_KM) {
            SpeedHistory.Window a = mixed.window(km), b = again.snapshot(1).window(km);
            near(a.averageKmh, b.averageKmh, .02, "The restored average");
            near(a.maximumKmh, b.maximumKmh, .005, "The restored maximum");
            check(known(a.points) == known(b.points), "The restored points");
            for (int i = 0; i < a.points.length; i++) {
                check(Float.isNaN(a.points[i]) ? Float.isNaN(b.points[i]) : Math.abs(a.points[i] - b.points[i]) < .2,
                        "Point " + i + " of " + km + ": " + a.points[i] + " and " + b.points[i]);
            }
        }
        // The first sample after a restart has nothing before it.
        double average = again.snapshot(1).window(10).averageKmh;
        again.sample(5, true, 61.7, false);
        near(average, again.snapshot(1).window(10).averageKmh, 1e-9, "The time of the restart is not counted");
    }

    private static void damagedText() {
        String[] damaged = {"", " ", "x", "5", "5;0:0:0", "1;0:0:0;600:7200 600:7200", "2;0:0:0;600:7200 600", "2;0:0:0;600:7200 0:7200",
                "2;0:0:0;600:7200 -5:7200", "2;200:0:0;600:7200", "2;-1:0:0;600:7200", "2;0:0:99999;600:7200", "2;0:0;600:7200",
                "2;0:0:0;600:7200;", "2;0:0:0;600:-1", "-1;0:0:0;", "2;0:0:0;600:7200  600:7200"};
        for (String text : damaged) {
            Drive drive = new Drive().at(72, 100);
            drive.history.restore(text);
            check(drive.window(10).averageKmh == null && known(drive.window(100).points) == 0, "Starts anew from \"" + text + "\"");
            drive.at(72, 100);
            near(72, drive.window(10).averageKmh, 1e-6, "And works");
        }
        SpeedHistory none = new SpeedHistory();
        none.restore(null);
        check(none.snapshot(1).window(10).averageKmh == null, "No text is an empty history");
        StringBuilder many = new StringBuilder("9999;0:0:0;600:7200");
        for (int i = 0; i < SpeedHistory.LIMIT; i++) many.append(" 600:7200");
        none.restore(many.toString());
        check(none.snapshot(1).window(10).averageKmh == null, "More than the limit is damage too");
        none.restore("7;100:5000:7200;10000:7200 10000:7200");
        near(72, none.snapshot(1).window(10).averageKmh, 1e-6, "A good text is taken");
        check(known(none.snapshot(1).window(10).points) == 3, "With the stretch that was being driven");
    }
}
