package com.welt.launcher.vehicle;

import java.util.TimeZone;

/** Run with plain javac/java. The days and the odometer are given by hand: no clock and no car are needed. */
public final class MileageJournalTest {
    private static int assertions;
    /** A day after {@link MileageJournal#EARLIEST_DAY}: 16 December 2026. */
    private static final int DAY = 20803;

    private static void check(boolean result, String description) {
        assertions++;
        if (!result) throw new AssertionError(description);
    }

    private static void km(double expected, Double actual, String description) {
        check(actual != null && Math.abs(expected - actual) < 0.0000001,
                description + ": expected " + expected + ", got " + actual);
    }

    private static void distances(MileageJournal journal, int day, double today, double week, double month,
                                  String description) {
        MileageJournal.Snapshot s = journal.snapshot(day);
        km(today, s.todayKm, description + ", today");
        km(week, s.weekKm, description + ", seven days");
        km(month, s.monthKm, description + ", thirty days");
    }

    /** A reading that is far from the last one comes as many times as it takes to be believed. */
    private static void repeat(MileageJournal journal, int day, double odometer, int times) {
        for (int i = 0; i < times; i++) journal.sample(day, odometer);
    }

    public static void main(String[] args) {
        days();
        firstDays();
        periods();
        gaps();
        wrongReadings();
        anotherOdometer();
        clocks();
        saving();
        capacity();
        System.out.println("MileageJournal: " + assertions + " assertions passed");
    }

    private static void days() {
        TimeZone utc = TimeZone.getTimeZone("UTC"), moscow = TimeZone.getTimeZone("Europe/Moscow"),
                west = TimeZone.getTimeZone("GMT-08:00");
        long noon = 20803L * 86400000L + 12 * 3600000L;
        check(MileageJournal.day(noon, utc) == 20803, "Noon of 16 December 2026 is day 20803");
        check(MileageJournal.day(20803L * 86400000L, utc) == 20803, "A day begins at midnight");
        check(MileageJournal.day(20803L * 86400000L - 1, utc) == 20802, "The millisecond before midnight is the day before");
        // 21:00 UTC is midnight in Moscow: the day there is already the next one.
        check(MileageJournal.day(20803L * 86400000L + 21 * 3600000L, moscow) == 20804, "The day is the local one, east");
        check(MileageJournal.day(20803L * 86400000L + 20 * 3600000L + 3599999L, moscow) == 20803, "East, a moment earlier");
        check(MileageJournal.day(20803L * 86400000L + 7 * 3600000L, west) == 20802, "The day is the local one, west");
        check(MileageJournal.day(-1, utc) == -1 && MileageJournal.day(0, utc) == 0, "Time before 1970 rounds down too");
    }

    private static void firstDays() {
        MileageJournal journal = new MileageJournal();
        MileageJournal.Snapshot none = journal.snapshot(DAY);
        check(none.todayKm == null && none.weekKm == null && none.monthKm == null, "Nothing is known before a reading");
        check(!journal.sample(DAY, null) && !journal.sample(DAY, Double.NaN) && !journal.sample(DAY, 0.0)
                && !journal.sample(DAY, -3.0) && !journal.sample(DAY, Double.POSITIVE_INFINITY),
                "An odometer that is not read, or reads nothing, is not a reading");
        check(journal.snapshot(DAY).todayKm == null, "And the journal stays empty");

        check(journal.sample(DAY, 46120.3), "The first reading starts the journal");
        distances(journal, DAY, 0, 0, 0, "Nothing is driven at the first reading");
        check(!journal.sample(DAY, 46120.3), "The same reading changes nothing");
        check(journal.sample(DAY, 46120.4), "A new reading does");
        repeat(journal, DAY, 46157.1, MileageJournal.AHEAD_REPEATS);
        distances(journal, DAY, 36.8, 36.8, 36.8, "The first day: every period holds what was driven since the start");

        distances(journal, DAY + 1, 0, 36.8, 36.8, "A new day starts from nothing, before any reading of its own");
        journal.sample(DAY + 1, 46157.1);
        distances(journal, DAY + 1, 0, 36.8, 36.8, "And with the car standing");
        journal.sample(DAY + 1, 46160.0);
        distances(journal, DAY + 1, 2.9, 39.7, 39.7, "The second day adds to the periods");
        distances(journal, DAY + 3, 0, 39.7, 39.7, "Days without a drive leave the periods as they are");
    }

    private static void periods() {
        // Ten kilometres every day for fifty days, in two halves of the day.
        MileageJournal journal = new MileageJournal();
        double odometer = 1000;
        for (int day = DAY; day < DAY + 50; day++) {
            journal.sample(day, odometer);
            journal.sample(day, odometer += 4);
            journal.sample(day, odometer += 4);
            journal.sample(day, odometer += 2);
            int age = day - DAY + 1;
            distances(journal, day, 10, 10 * Math.min(age, 7), 10 * Math.min(age, 30), "Day " + age + " of a steady drive");
        }
        int last = DAY + 49;
        distances(journal, last + 1, 0, 60, 290, "The next morning the oldest day has left both periods");
        distances(journal, last + 6, 0, 10, 240, "Six days later one day is left in the week");
        distances(journal, last + 7, 0, 0, 230, "A week later the week is empty");
        distances(journal, last + 29, 0, 0, 10, "The last day of the month");
        distances(journal, last + 30, 0, 0, 0, "A month later nothing is left");

        // A drive on some days only: the week takes the seven calendar days, today included.
        journal = new MileageJournal();
        journal.sample(DAY, 500.0);
        journal.sample(DAY, 503.0);           // 3 km, seven days before the last one
        journal.sample(DAY + 1, 510.0 - 5);
        journal.sample(DAY + 1, 510.0);       // 7 km, six days before
        journal.sample(DAY + 5, 512.5);       // 2.5 km
        journal.sample(DAY + 7, 513.0);       // 0.5 km today
        distances(journal, DAY + 7, 0.5, 10, 13, "The day seven days ago is outside the week, the day six days ago inside");
        distances(journal, DAY + 30, 0, 0, 10, "Thirty days after the first day it has left the month");
    }

    private static void gaps() {
        // The car was driven while the launcher did not run: the distance is counted when the odometer is seen again.
        MileageJournal journal = new MileageJournal();
        journal.sample(DAY, 2000.0);
        journal.sample(DAY, 2003.0);
        check(!journal.sample(DAY + 2, 2040.0), "A reading far ahead waits for its repeats");
        distances(journal, DAY + 2, 0, 3, 3, "And is not counted until then");
        repeat(journal, DAY + 2, 2040.0, MileageJournal.AHEAD_REPEATS - 2);
        distances(journal, DAY + 2, 0, 3, 3, "One repeat short");
        check(journal.sample(DAY + 2, 2040.1), "The repeats may move on with the car");
        distances(journal, DAY + 2, 37.1, 40.1, 40.1, "The distance of the gap is counted on the day it is seen");
        journal.sample(DAY + 2, 2045.1);
        distances(journal, DAY + 2, 42.1, 45.1, 45.1, "A step of five kilometres needs no repeat");
    }

    private static void wrongReadings() {
        MileageJournal journal = new MileageJournal();
        check(journal.reading() == -1, "No reading before the first");
        journal.sample(DAY, 3000.0);
        journal.sample(DAY, 3004.0);
        check(journal.reading() == 30040, "The reading the trip is counted from is the last one accepted");
        // Single wrong frames, each different, and right readings between them.
        for (double wrong : new double[]{1677721.4, 12.0, 3104.0, 2990.0, 900000.0}) {
            check(!journal.sample(DAY, wrong), "A wrong frame is not taken: " + wrong);
            distances(journal, DAY, 4, 4, 4, "And moves nothing: " + wrong);
            check(journal.reading() == 30040, "Nor does it reach the trip: " + wrong);
            journal.sample(DAY, 3004.0);
        }
        // A wrong number that repeats, but not often enough, and with a right reading before the last repeat.
        repeat(journal, DAY, 5000.0, MileageJournal.AHEAD_REPEATS - 1);
        journal.sample(DAY, 3004.1);
        repeat(journal, DAY, 5000.0, MileageJournal.AHEAD_REPEATS - 1);
        distances(journal, DAY, 4.1, 4.1, 4.1, "Repeats are counted in a row only");
        // Different numbers far away do not confirm each other.
        for (int i = 0; i < 20; i++) journal.sample(DAY, 6000.0 + i * 100);
        distances(journal, DAY, 4.1, 4.1, 4.1, "Readings far from each other are not repeats");
        // A lower number for a while: the cache of the MCU after a start, for example.
        repeat(journal, DAY, 2999.0, MileageJournal.BACK_REPEATS - 1);
        journal.sample(DAY, 3005.0);
        distances(journal, DAY, 5, 5, 5, "A lower number that goes away changes nothing");
    }

    private static void anotherOdometer() {
        MileageJournal journal = new MileageJournal();
        journal.sample(DAY, 7000.0);
        journal.sample(DAY, 7005.0);
        journal.sample(DAY + 1, 7010.0);
        journal.sample(DAY + 1, 7012.0);
        distances(journal, DAY + 1, 7, 12, 12, "Before the odometer is replaced");
        repeat(journal, DAY + 1, 5.0, MileageJournal.BACK_REPEATS - 1);
        distances(journal, DAY + 1, 7, 12, 12, "A lower number is not believed at once");
        check(journal.sample(DAY + 1, 5.0), "It is, once it has stayed");
        distances(journal, DAY + 1, 7, 12, 12, "The days keep their distances");
        check(journal.save().startsWith((DAY - 1) + ":-70 "), "Earlier readings are counted back from the new number");
        journal.sample(DAY + 1, 6.5);
        distances(journal, DAY + 1, 8.5, 13.5, 13.5, "And the new odometer counts on");
        MileageJournal again = new MileageJournal();
        again.restore(journal.save());
        distances(again, DAY + 2, 0, 13.5, 13.5, "Readings below zero after the change are saved and read back");
    }

    private static void clocks() {
        // The clock is not set after a start: the distance goes to the last day known and the history stays.
        MileageJournal journal = new MileageJournal();
        journal.sample(DAY, 100.0);
        journal.sample(DAY, 104.0);
        journal.sample(DAY + 1, 106.0);
        int unset = 16436;   // 1 January 2015
        check(unset < MileageJournal.EARLIEST_DAY, "The date of an unset clock is older than the journal can be");
        journal.sample(unset, 109.0);
        distances(journal, unset, 5, 9, 9, "With the clock unset the last day known goes on");
        journal.sample(DAY + 1, 110.0);
        distances(journal, DAY + 1, 6, 10, 10, "And nothing is lost when the clock is right again");
        journal.sample(DAY + 2, 111.0);
        distances(journal, DAY + 2, 1, 11, 11, "The next day is a day of its own");

        // The clock was a year ahead for a while: its day is folded into the real one, the history stays.
        journal = new MileageJournal();
        journal.sample(DAY, 200.0);
        journal.sample(DAY, 203.0);
        journal.sample(DAY + 1, 204.0);
        journal.sample(DAY + 366, 206.0);
        distances(journal, DAY + 366, 2, 2, 2, "As far as a clock ahead knows, the earlier days are long past");
        check(journal.sample(DAY + 1, 206.0), "The right date comes back");
        distances(journal, DAY + 1, 3, 6, 6, "What the wrong date took belongs to the real day");
        journal.sample(DAY + 2, 210.0);
        distances(journal, DAY + 2, 4, 10, 10, "And the days go on");

        // A journal that began with the clock unset.
        journal = new MileageJournal();
        journal.sample(unset, 300.0);
        journal.sample(unset, 302.0);
        distances(journal, unset, 2, 2, 2, "A journal may start with the clock unset");
        journal.sample(DAY, 303.0);
        distances(journal, DAY, 1, 1, 1, "The first right date starts a day of its own");

        // The clock ahead from the very first reading: nothing is left behind when it is set right.
        journal = new MileageJournal();
        journal.sample(DAY + 400, 400.0);
        journal.sample(DAY + 400, 402.0);
        journal.sample(DAY, 403.0);
        distances(journal, DAY, 3, 3, 3, "A journal that began in days to come keeps its first reading");
    }

    private static void saving() {
        MileageJournal journal = new MileageJournal();
        check(journal.save().isEmpty(), "An empty journal is an empty text");
        journal.sample(DAY, 46120.3);
        journal.sample(DAY, 46123.0);
        journal.sample(DAY + 2, 46126.9);
        check(journal.save().equals((DAY - 1) + ":461203 " + DAY + ":461230 " + (DAY + 2) + ":461269"),
                "Days and their last readings, in tenths of a kilometre: " + journal.save());
        MileageJournal restored = new MileageJournal();
        restored.restore(journal.save());
        check(restored.save().equals(journal.save()), "The text is read back as it was written");
        distances(restored, DAY + 2, 3.9, 6.6, 6.6, "And gives the same distances");
        restored.sample(DAY + 2, 46127.0);
        distances(restored, DAY + 2, 4, 6.7, 6.7, "The journal goes on after a restart of the launcher");

        for (String damaged : new String[]{null, "", "  ", "nonsense", "20803", "20803:", ":5", "20803:1 20803:2",
                "20804:1 20803:2", "20803:10 20804:9", "20803:1  20804:2", "20803:1,20804:2", "20803:1.5"}) {
            restored.restore(damaged);
            check(restored.save().isEmpty() && restored.snapshot(DAY).todayKm == null,
                    "A text that is not a journal leaves it empty: " + damaged);
        }
        restored.restore(" " + DAY + ":10 " + (DAY + 1) + ":25 ");
        distances(restored, DAY + 1, 1.5, 1.5, 1.5, "Spaces around the text do not matter");
    }

    private static void capacity() {
        // A drive every day for half a year: the journal keeps what the periods need and no more.
        MileageJournal journal = new MileageJournal();
        double odometer = 10000;
        for (int day = DAY; day < DAY + 180; day++) {
            journal.sample(day, odometer);
            journal.sample(day, odometer += 3);
        }
        distances(journal, DAY + 179, 3, 21, 90, "After half a year");
        check(journal.save().split(" ").length == MileageJournal.LIMIT, "The journal holds its limit of days");
        check(MileageJournal.LIMIT > MileageJournal.MONTH + 1, "Which is more than the longest period needs");
        MileageJournal restored = new MileageJournal();
        restored.restore(journal.save());
        distances(restored, DAY + 179, 3, 21, 90, "A full journal is read back whole");
    }
}
