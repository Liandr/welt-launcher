package com.welt.launcher;

public final class DisplayClockTest {
    private static int assertions;
    private static void check(boolean condition) {
        assertions++;
        if (!condition) throw new AssertionError("Clock check " + assertions);
    }

    public static void main(String[] args) {
        long utc = 1794922035593L, elapsed = 217478L;
        DisplayClock.Reference sample = new DisplayClock.Reference(utc, elapsed);
        // The system is wrong when our first response arrives. Android corrects it after Wi-Fi is lost.
        check(!sample.matches(utc + 836522, elapsed));
        check(sample.matches(utc + 15020, elapsed + 15000));
        check(sample.matches(utc - 5000, elapsed));
        check(sample.matches(utc + 5000, elapsed));
        check(!sample.matches(utc - 5001, elapsed));
        check(!sample.matches(utc + 5001, elapsed));
        check(!sample.matches(utc, elapsed - 1));
        DisplayClock.Reference verified = sample.withConfirmation(true);
        long week = 7 * 86400000L;
        check(verified.matches(utc + week + 11000, elapsed + week));
        check(!sample.matches(utc + week + 11000, elapsed + week));
        check(!verified.matches(utc + week - 60000, elapsed + week));
        check(!verified.withConfirmation(false).matches(utc + week + 11000, elapsed + week));
        // A reboot may already have greater uptime than the saved response.
        check(DisplayClock.Reference.restore("new", "old", utc, elapsed, true, elapsed + week) == null);
        check(DisplayClock.Reference.restore(null, null, utc, elapsed, true, elapsed) == null);
        check(DisplayClock.Reference.restore("", "", utc, elapsed, true, elapsed) == null);
        check(DisplayClock.Reference.restore("boot", "boot", 0, elapsed, true, elapsed) == null);
        check(DisplayClock.Reference.restore("boot", "boot", utc, -1, true, elapsed) == null);
        check(DisplayClock.Reference.restore("boot", "boot", utc, elapsed, true, elapsed - 1) == null);
        DisplayClock.Reference restored = DisplayClock.Reference.restore("boot", "boot", utc, elapsed, true, elapsed + week);
        check(restored != null && restored.matches(utc + week - 11000, elapsed + week));
        check(DisplayClock.forDisplay(utc, true, -60) == utc);
        check(DisplayClock.forDisplay(utc, false, 0) == utc);
        check(DisplayClock.forDisplay(utc, false, 17) == utc + 17 * 60000L);
        check(DisplayClock.forDisplay(utc, false, -61) == utc - 3600000);
        check(DisplayClock.forDisplay(utc, false, 61) == utc + 3600000);
        System.out.println("Display clock: " + assertions + " checks passed");
    }
}
