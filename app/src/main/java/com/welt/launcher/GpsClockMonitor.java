package com.welt.launcher;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Uses the receiver as a clock source while the head unit has no validated internet route. */
final class GpsClockMonitor implements GpsTimeSamples.Listener {
    private static final String STORE = "gps_time_reference";
    private static final String ENABLED_KEY = "gps_time_sync_enabled";
    private static final long EARLIEST = 1577836800000L;
    private static final long LATEST = 2147483646999L;
    private static final long START_DELAY = 8000, CHECK_DELAY = 10000;
    private static final long LISTEN_WINDOW = 240000, RETRY_DELAY = 60000;
    private static final long MAX_SAMPLE_AGE = 5000, ACCEPTABLE_ERROR = 1500;
    private final Context context;
    private final SharedPreferences preferences;
    private final SharedPreferences cache;
    private final LocationManager locations;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final GpsTimeSamples samples;
    private DisplayClock.Reference reference;
    private boolean running;
    private long listeningSince = -1, offlineSince = -1, retryAt;
    private String previousState;

    GpsClockMonitor(Context owner) {
        context = owner.getApplicationContext();
        preferences = context.getSharedPreferences("ui", Context.MODE_PRIVATE);
        cache = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        locations = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        samples = new GpsTimeSamples(context, this);
        reference = BootClockReference.read(cache);
    }

    static boolean isEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(ENABLED_KEY, true);
    }

    static void setEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(ENABLED_KEY, enabled).apply();
    }

    static DisplayClock.Reference atStartup(Context context) {
        if (!isEnabled(context.getSharedPreferences("ui", Context.MODE_PRIVATE))) return null;
        return BootClockReference.read(context.getSharedPreferences(STORE, Context.MODE_PRIVATE));
    }

    static boolean hasInternet(Context context) {
        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) return false;
        try {
            Network network = manager.getActiveNetwork();
            NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
            return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException unavailable) {
            // If network state cannot be checked, do not overwrite another time source.
            return true;
        }
    }

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { refresh(); }
    };

    private final Runnable check = new Runnable() {
        @Override public void run() { refresh(); }
    };

    void start() {
        if (running) return;
        running = true;
        IntentFilter filter = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
        filter.addAction(LocationManager.PROVIDERS_CHANGED_ACTION);
        context.registerReceiver(changes, filter);
        refresh();
    }

    void stop() {
        if (!running) return;
        running = false;
        handler.removeCallbacks(check);
        stopListening();
        context.unregisterReceiver(changes);
    }

    boolean confirmed(long wall, long elapsed) {
        return isEnabled(preferences) && reference != null && reference.matches(wall, elapsed);
    }

    void refresh() {
        if (!running) return;
        handler.removeCallbacks(check);
        long now = SystemClock.elapsedRealtime();
        if (!isEnabled(preferences)) {
            offlineSince = -1;
            retryAt = 0;
            stopListening();
            record("gps_disabled", now);
            return;
        }
        if (hasInternet(context)) {
            offlineSince = -1;
            retryAt = 0;
            stopListening();
            record("network_validated", now);
        } else if (confirmed(System.currentTimeMillis(), now)) {
            stopListening();
            record("gps_confirmed", now);
        } else {
            if (offlineSince < 0) {
                offlineSince = now;
                cache.edit().putString("offline_boot", BootClockReference.bootId())
                        .putLong("offline_started_elapsed", now)
                        .putLong("offline_started_wall", System.currentTimeMillis()).apply();
            }
            if (!canReadGps()) {
                stopListening();
                record("location_unavailable", now);
            } else if (listeningSince >= 0 && now - listeningSince >= LISTEN_WINDOW) {
                stopListening();
                retryAt = now + RETRY_DELAY;
                record("no_trusted_gps_time", now);
            } else if (listeningSince < 0 && now >= retryAt && now - offlineSince >= START_DELAY) {
                listeningSince = now;
                record("waiting_for_gps", now);
                samples.start();
            }
        }
        handler.postDelayed(check, CHECK_DELAY);
    }

    private boolean canReadGps() {
        if (locations == null || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return false;
        try { return locations.isProviderEnabled(LocationManager.GPS_PROVIDER); }
        catch (RuntimeException unavailable) { return false; }
    }

    private void stopListening() {
        if (listeningSince < 0) return;
        listeningSince = -1;
        samples.stop();
    }

    @Override public void onFix(long utc, long elapsed, String source) {
        long now = SystemClock.elapsedRealtime();
        long age = now - elapsed;
        if (!running || !isEnabled(preferences) || listeningSince < 0 || elapsed < listeningSince || age < 0 || age > MAX_SAMPLE_AGE
                || utc < EARLIEST || utc > LATEST - age || hasInternet(context)) return;
        long before = System.currentTimeMillis() - (utc + age);
        // A newly disconnected but NTP-synchronized unit must reject a contradictory GPS date.
        DisplayClock.Reference ntp = NetworkClockMonitor.atStartup(context);
        if (ntp != null && ntp.matches(System.currentTimeMillis(), now) && Math.abs(before) > 60000) {
            record("gps_disagrees_with_ntp", now);
            stopListening();
            retryAt = now + RETRY_DELAY;
            return;
        }
        boolean needsWrite = Math.abs(before) > 250;
        boolean apiResult = false;
        if (needsWrite && context.checkSelfPermission(Manifest.permission.SET_TIME) == PackageManager.PERMISSION_GRANTED) {
            try { apiResult = SystemClock.setCurrentTimeMillis(utc + age); }
            catch (RuntimeException unavailable) { /* Verify the clock below, even if the vendor API failed. */ }
        }
        long readElapsed = SystemClock.elapsedRealtime();
        long after = System.currentTimeMillis() - (utc + readElapsed - elapsed);
        // CQ1301 writes the system clock before returning an error for its absent hardware RTC.
        boolean verified = Math.abs(after) <= ACCEPTABLE_ERROR
                && (!needsWrite || apiResult || Math.abs(after - before) >= Math.min(125, Math.abs(before) / 2));
        cache.edit().putString("last_boot", BootClockReference.bootId())
                .putString("last_source", source).putLong("last_elapsed", readElapsed)
                .putLong("last_utc", utc).putLong("last_before_ms", before).putLong("last_after_ms", after)
                .putBoolean("last_write_attempted", needsWrite).putBoolean("last_api_result", apiResult)
                .putBoolean("last_verified", verified).apply();
        if (verified) {
            reference = new DisplayClock.Reference(utc, elapsed, true);
            BootClockReference.save(cache, reference);
        }
        stopListening();
        retryAt = now + RETRY_DELAY;
        record(verified ? "gps_confirmed" : "clock_not_confirmed", readElapsed);
    }

    private void record(String state, long now) {
        if (state.equals(previousState)) return;
        previousState = state;
        cache.edit().putString("state", state).putString("attempt_boot", BootClockReference.bootId())
                .putLong("state_elapsed", now).apply();
    }
}
