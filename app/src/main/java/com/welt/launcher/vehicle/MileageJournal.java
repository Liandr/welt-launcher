package com.welt.launcher.vehicle;

import java.util.TimeZone;

/**
 * Distance by calendar day, from the odometer. Deliberately independent of Android for verification.
 *
 * For every day on which the odometer was read the journal keeps its last reading of that day. The distance of a
 * period is the reading now less the last reading before the period began, so what was driven while the launcher
 * did not run is counted too, on the day the launcher saw the odometer again. Nothing is known about the time
 * before the first reading: until the journal is as old as a period, the period holds what was driven since then.
 */
public final class MileageJournal {
    /** The periods shown, in days, today included. */
    static final int WEEK = 7, MONTH = 30;
    /** Days kept: twice the longest period, so that a clock set wrong for a while does not cost the history. */
    static final int LIMIT = 64;
    /** A reading further than this from the last one, in tenths of a kilometre, has to repeat to be believed. */
    static final int STEP = 50;
    /** How many readings in a row confirm a jump ahead, and how many a lower number on the odometer. */
    static final int AHEAD_REPEATS = 5, BACK_REPEATS = 120;
    /** 1 December 2026, older than this code: an earlier date means that the clock of the head unit is not set. */
    static final int EARLIEST_DAY = 20788;

    /** Kilometres today, in the last seven days and in the last thirty; null before the first reading. */
    public static final class Snapshot {
        public final Double todayKm, weekKm, monthKm;

        Snapshot(Double todayKm, Double weekKm, Double monthKm) {
            this.todayKm = todayKm;
            this.weekKm = weekKm;
            this.monthKm = monthKm;
        }
    }

    private static final Snapshot NONE = new Snapshot(null, null, null);

    /** Days in ascending order and the last reading of each, in tenths of a kilometre. */
    private final int[] days = new int[LIMIT];
    private final long[] readings = new long[LIMIT];
    private int count;
    /** A reading that waits for its repeats, and how many times it has come. */
    private long pending;
    private int repeats;

    /** The number of the calendar day at this moment in this time zone, counted from 1 January 1970. */
    public static int day(long wallMs, TimeZone zone) {
        long local = wallMs + zone.getOffset(wallMs), day = local / 86400000L;
        return (int) (local % 86400000L < 0 ? day - 1 : day);
    }

    /** Takes a reading of the odometer on a day. True when the journal has changed. */
    public boolean sample(int day, Double odometerKm) {
        if (odometerKm == null || odometerKm.isNaN() || odometerKm.isInfinite() || odometerKm <= 0) return false;
        long reading = Math.round(odometerKm * 10);
        if (count == 0) {
            // The day begins with this reading: it is kept as the end of the day before.
            add(day - 1, reading);
            add(day, reading);
            return true;
        }
        long step = reading - readings[count - 1];
        if (step < 0 || step > STEP) {
            // One wrong frame must not move the journal.
            repeats = repeats > 0 && reading >= pending && reading - pending <= STEP ? repeats + 1 : 1;
            pending = reading;
            if (repeats < (step < 0 ? BACK_REPEATS : AHEAD_REPEATS)) return false;
            // A lower number that stays is another odometer: the days keep their distances.
            if (step < 0) for (int i = 0; i < count; i++) readings[i] += step;
        }
        repeats = 0;
        int last = days[count - 1];
        // The clock is not set: the distance belongs to the last day known.
        if (day < last && day < EARLIEST_DAY) day = last;
        if (day < last) {
            // The clock was ahead before. What it put into days still to come has been driven by now.
            long first = readings[0];
            while (count > 0 && days[count - 1] > day) count--;
            if (count == 0) add(day - 1, first);
        }
        if (days[count - 1] < day) add(day, reading);
        else if (readings[count - 1] != reading) readings[count - 1] = reading;
        else return step < 0 || day < last;
        return true;
    }

    private void add(int day, long reading) {
        if (count == LIMIT) {
            System.arraycopy(days, 1, days, 0, LIMIT - 1);
            System.arraycopy(readings, 1, readings, 0, LIMIT - 1);
            count--;
        }
        days[count] = day;
        readings[count++] = reading;
    }

    /** The last reading the journal accepted, in tenths of a kilometre; -1 before the first. */
    public long reading() {
        return count == 0 ? -1 : readings[count - 1];
    }

    /** The distances as of a day, by the last reading taken. */
    public Snapshot snapshot(int day) {
        if (count == 0) return NONE;
        int today = Math.max(day, days[count - 1]);
        return new Snapshot(since(today), since(today - (WEEK - 1)), since(today - (MONTH - 1)));
    }

    /** Kilometres from the last reading before a day to the last reading of all. */
    private double since(int day) {
        long from = readings[0];
        for (int i = count - 1; i >= 0; i--) {
            if (days[i] < day) {
                from = readings[i];
                break;
            }
        }
        return (readings[count - 1] - from) / 10.0;
    }

    /** The journal as text: "day:reading" for every day, readings in tenths of a kilometre. */
    public String save() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) text.append(' ');
            text.append(days[i]).append(':').append(readings[i]);
        }
        return text.toString();
    }

    /** Takes the journal from its text. A text that is not a journal leaves it empty, to start anew. */
    public void restore(String saved) {
        count = repeats = 0;
        if (saved == null || saved.trim().isEmpty()) return;
        try {
            for (String pair : saved.trim().split(" ")) {
                int colon = pair.indexOf(':');
                int day = Integer.parseInt(pair.substring(0, colon));
                long reading = Long.parseLong(pair.substring(colon + 1));
                if (count == LIMIT || (count > 0 && (day <= days[count - 1] || reading < readings[count - 1]))) {
                    throw new NumberFormatException(pair);
                }
                add(day, reading);
            }
        } catch (RuntimeException damaged) {
            count = 0;
        }
    }
}
