package com.welt.launcher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.GpsStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;

/** Short-lived Android 6 GPS subscription. Coordinates are neither used nor persisted. */
@SuppressWarnings("deprecation") // Android 6 NMEA listener interface.
final class GpsTimeSamples {
    interface Listener {
        void onFix(long utcMillis, long elapsedMillis, String source);
    }

    private final Context context;
    private final Listener listener;
    private LocationManager gps;
    private Session session;

    GpsTimeSamples(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    // Both lifecycle calls and Android callbacks run on the main looper.
    void start() {
        if (session != null || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return;
        gps = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (gps == null) return;
        try {
            if (!gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) return;
            session = new Session();
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, session, Looper.getMainLooper());
        } catch (IllegalArgumentException | SecurityException unavailable) {
            stop();
            return;
        }
        try {
            gps.addNmeaListener(session);
        } catch (IllegalArgumentException | SecurityException unavailable) {
            // GPS_PROVIDER remains available if the vendor HAL does not expose NMEA.
        }
    }

    void stop() {
        Session old = session;
        session = null;
        if (old == null) return;
        try { gps.removeNmeaListener(old); } catch (RuntimeException unavailable) { }
        try { gps.removeUpdates(old); } catch (RuntimeException unavailable) { }
    }

    private final class Session implements LocationListener, GpsStatus.NmeaListener {
        private final GpsTimeConsensus locations = new GpsTimeConsensus();
        private final GpsTimeConsensus rmc = new GpsTimeConsensus();
        private final long started = SystemClock.elapsedRealtime();

        @Override public void onLocationChanged(Location location) {
            if (session != this || location == null || location.isFromMockProvider()
                    || !LocationManager.GPS_PROVIDER.equals(location.getProvider())) return;
            long utc = location.getTime();
            long elapsed = location.getElapsedRealtimeNanos() / 1000000L;
            if (locations.accept(utc, elapsed, SystemClock.elapsedRealtime(), started))
                listener.onFix(utc, elapsed, "GPS_PROVIDER");
        }

        @Override public void onNmeaReceived(long ignoredWallClock, String packet) {
            if (session != this) return;
            // Standalone ZDA can repeat time injected into the receiver during startup.
            long utc = GpsTimeConsensus.rmcUtc(packet);
            long elapsed = SystemClock.elapsedRealtime();
            if (rmc.accept(utc, elapsed, elapsed, started)) listener.onFix(utc, elapsed, "RMC");
        }

        @Override public void onProviderDisabled(String provider) {
            locations.reset();
            rmc.reset();
        }

        @Override public void onProviderEnabled(String provider) { }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    }
}
