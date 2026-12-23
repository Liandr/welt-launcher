package com.welt.launcher;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

/** Checks satellite time without comparing it to the possibly incorrect wall clock. */
final class GpsTimeConsensus {
    private static final long EARLIEST_UTC_MS = 1577836800000L; // 2020-01-01 UTC
    private static final long LATEST_UTC_MS = 2147483646999L; // CQ1301 32-bit wall clock
    private static final long MAX_SAMPLE_AGE_MS = 5000;
    private static final long MIN_SAMPLE_SPACING_MS = 250;
    private static final long MAX_SAMPLE_SPACING_MS = 5000;
    private static final long MAX_CADENCE_ERROR_MS = 500;
    private static final String[] RMC_HEADERS = {"GPRMC", "GNRMC", "GLRMC", "GARMC", "GBRMC", "BDRMC", "GQRMC"};
    private static final Pattern TIME = Pattern.compile("[0-9]{6}(\\.[0-9]{1,9})?");
    private static final Pattern DATE = Pattern.compile("[0-9]{6}");

    private long previousUtc = -1;
    private long previousElapsed;

    boolean accept(long utc, long elapsed, long nowElapsed, long startedElapsed) {
        if (utc < EARLIEST_UTC_MS || utc > LATEST_UTC_MS || elapsed < startedElapsed
                || elapsed > nowElapsed || nowElapsed - elapsed > MAX_SAMPLE_AGE_MS) return false;
        if (previousUtc == utc || previousUtc >= 0 && elapsed <= previousElapsed) return false;
        long interval = elapsed - previousElapsed;
        long difference = utc - previousUtc;
        boolean consistent = previousUtc >= 0 && interval >= MIN_SAMPLE_SPACING_MS
                && interval <= MAX_SAMPLE_SPACING_MS && difference > 0
                && Math.abs(difference - interval) <= MAX_CADENCE_ERROR_MS;
        previousUtc = utc;
        previousElapsed = elapsed;
        return consistent;
    }

    void reset() { previousUtc = -1; }

    static long rmcUtc(String sentence) {
        if (sentence == null || sentence.length() > 160) return -1;
        String packet = sentence.trim();
        int star = packet.indexOf('*');
        if (packet.length() < 12 || packet.charAt(0) != '$' || packet.charAt(6) != ','
                || star != packet.length() - 3 || !isRmc(packet.substring(1, 6)) || !checksumMatches(packet, star)) return -1;
        // Read UTC, date and validity only. Do not retain or expose coordinates.
        String[] fields = packet.substring(1, star).split(",", -1);
        if (fields.length < 10 || !"A".equals(fields[2]) || !TIME.matcher(fields[1]).matches()
                || !DATE.matcher(fields[9]).matches()) return -1;
        // Valid satellite and differential or carrier-phase modes only.
        if (fields.length > 12 && !fields[12].isEmpty()
                && (fields[12].length() != 1 || "ADFRP".indexOf(fields[12].charAt(0)) < 0)) return -1;
        String time = fields[1];
        String date = fields[9];
        Calendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.US);
        calendar.setLenient(false);
        calendar.clear();
        calendar.set(2000 + Integer.parseInt(date.substring(4, 6)), Integer.parseInt(date.substring(2, 4)) - 1,
                Integer.parseInt(date.substring(0, 2)), Integer.parseInt(time.substring(0, 2)),
                Integer.parseInt(time.substring(2, 4)), Integer.parseInt(time.substring(4, 6)));
        if (time.length() > 6) calendar.set(Calendar.MILLISECOND, Integer.parseInt((time.substring(7) + "000").substring(0, 3)));
        try {
            long utc = calendar.getTimeInMillis();
            return utc >= EARLIEST_UTC_MS && utc <= LATEST_UTC_MS ? utc : -1;
        } catch (IllegalArgumentException malformed) {
            return -1;
        }
    }

    private static boolean isRmc(String name) {
        for (String candidate : RMC_HEADERS) if (candidate.equals(name)) return true;
        return false;
    }

    private static boolean checksumMatches(String packet, int star) {
        int high = Character.digit(packet.charAt(star + 1), 16);
        int low = Character.digit(packet.charAt(star + 2), 16);
        if (high < 0 || low < 0) return false;
        int checksum = 0;
        for (int i = 1; i < star; i++) {
            char value = packet.charAt(i);
            if (value < 32 || value > 126) return false;
            checksum ^= value;
        }
        return checksum == (high << 4 | low);
    }
}
