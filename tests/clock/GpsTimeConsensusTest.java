package com.welt.launcher;

import java.util.Locale;

public final class GpsTimeConsensusTest {
    public static void main(String[] args) {
        long start = 10_000;
        long utc = 1_796_388_418_000L; // 2026-12-04 12:46:58 UTC
        String packet = sentence("GNRMC,124658.250,A,,,,,,,041226,,,A");
        check(GpsTimeConsensus.rmcUtc(packet) == utc + 250, "parse fractional UTC");
        check(GpsTimeConsensus.rmcUtc(sentence("GNRMC,124658.250,V,,,,,,,041226,,,N")) == -1, "invalid position");
        check(GpsTimeConsensus.rmcUtc(sentence("GNRMC,124658.250,A,,,,,,,041226,,,E")) == -1, "estimated position");
        check(GpsTimeConsensus.rmcUtc(sentence("GNRMC,124658.250,A,,,,,,,041226,,,AA")) == -1, "malformed mode");
        check(GpsTimeConsensus.rmcUtc(sentence("GNRMC,124658,A,,,,,,,310226,,,A")) == -1, "nonexistent date");
        check(GpsTimeConsensus.rmcUtc(sentence("GNRMC,124658,A,,,,,,,041206,,,A")) == -1, "implausible old date");
        check(GpsTimeConsensus.rmcUtc(sentence("GNZDA,124658.250,04,12,2026,00,00")) == -1, "ZDA alone");
        check(GpsTimeConsensus.rmcUtc(packet.replace("124658", "124659")) == -1, "incorrect checksum");

        GpsTimeConsensus sequence = new GpsTimeConsensus();
        check(!sequence.accept(utc, start - 1, start, start), "cached pre-session sample");
        check(!sequence.accept(utc, start + 1, start, start), "future monotonic timestamp");
        check(!sequence.accept(utc, start, start + 5001, start), "stale sample");
        check(!sequence.accept(utc, start + 100, start + 110, start), "first sample");
        check(!sequence.accept(utc, start + 600, start + 610, start), "duplicate UTC");
        check(sequence.accept(utc + 1000, start + 1150, start + 1170, start), "coherent sequence");
        check(!sequence.accept(utc + 8000, start + 2150, start + 2170, start), "UTC jump");
        check(!sequence.accept(utc + 10_000, start + 2200, start + 2220, start), "queued burst");
        sequence.reset();
        check(!sequence.accept(utc + 11_000, start + 3200, start + 3220, start), "fresh subscription");
        System.out.println("GPS time: 16 checks passed");
    }

    private static void check(boolean valid, String name) {
        if (!valid) throw new AssertionError(name);
    }

    private static String sentence(String body) {
        int checksum = 0;
        for (int i = 0; i < body.length(); i++) checksum ^= body.charAt(i);
        return "$" + body + "*" + String.format(Locale.US, "%02X", checksum);
    }
}
