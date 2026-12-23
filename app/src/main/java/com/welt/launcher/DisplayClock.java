package com.welt.launcher;

/** Clock policy for the V2 dashboard only. All intervals are in milliseconds. */
final class DisplayClock {
    enum Source {
        MANUAL, NTP, BLUETOOTH, GPS;

        boolean permitsOffsetEditing() { return this != BLUETOOTH && this != GPS; }
    }
    static final String OFFSET_KEY = "clock_offset_minutes";
    static final int MIN_MINUTES = -60;
    static final int MAX_MINUTES = 60;
    // The CQ1301 NetworkTimeUpdateService accepts this difference without setting the clock.
    private static final long TOLERANCE_MS = 5000;

    private DisplayClock() { }

    static long forDisplay(long systemMillis, boolean systemTimeConfirmed, int minutes) {
        int bounded = Math.max(MIN_MINUTES, Math.min(MAX_MINUTES, minutes));
        return systemTimeConfirmed ? systemMillis : systemMillis + bounded * 60000L;
    }

    /** Verified source UTC at an elapsedRealtime instant. This pair is valid only within its boot. */
    static final class Reference {
        final long unixMillis, elapsedMillis;
        final boolean previouslyConfirmed;

        Reference(long unixMillis, long elapsedMillis) {
            this(unixMillis, elapsedMillis, false);
        }

        Reference(long unixMillis, long elapsedMillis, boolean previouslyConfirmed) {
            this.unixMillis = unixMillis;
            this.elapsedMillis = elapsedMillis;
            this.previouslyConfirmed = previouslyConfirmed;
        }

        boolean matches(long systemMillis, long elapsedNow) {
            if (elapsedMillis < 0 || elapsedNow < elapsedMillis || unixMillis <= 0) return false;
            long age = elapsedNow - elapsedMillis;
            long expected = unixMillis + age;
            // Allow gradual drift after a verified match during long offline trips.
            // Keep the total tolerance below half the smallest manual adjustment (one minute).
            long tolerance = TOLERANCE_MS + (previouslyConfirmed ? Math.min(24000L, age / 10000L) : 0);
            return systemMillis >= expected - tolerance && systemMillis <= expected + tolerance;
        }

        Reference withConfirmation(boolean confirmed) {
            return confirmed == previouslyConfirmed ? this : new Reference(unixMillis, elapsedMillis, confirmed);
        }

        static Reference restore(String currentBoot, String savedBoot, long unixMillis, long elapsedMillis,
                                 boolean wasConfirmed, long now) {
            if (currentBoot == null || currentBoot.isEmpty() || !currentBoot.equals(savedBoot)
                    || unixMillis <= 0 || elapsedMillis < 0 || elapsedMillis > now) return null;
            return new Reference(unixMillis, elapsedMillis, wasConfirmed);
        }
    }
}
