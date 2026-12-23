package com.welt.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.IOException;

/** Read-only verification of the CQ1301 system clock, also while another app is on screen. */
final class NetworkClockMonitor {
    private static final long NORMAL_INTERVAL_MS = 24 * 60 * 60 * 1000L;
    private static final long RETRY_MS = 60000;
    private static final int TIMEOUT_MS = 20000;
    private final Context context;
    private final SharedPreferences cache;
    private final HandlerThread thread = new HandlerThread("WeltNetworkTime");
    private Handler worker;
    private volatile boolean closed;
    private volatile DisplayClock.Reference reference;
    private long lastAttempt = -1;

    NetworkClockMonitor(Context context) {
        this.context = context.getApplicationContext();
        cache = this.context.getSharedPreferences("ntp_reference", Context.MODE_PRIVATE);
        reference = BootClockReference.read(cache);
    }

    // Read the small, boot-scoped cache before the first frame or service bind.
    // Only the worker contacts a server.
    static DisplayClock.Reference atStartup(Context context) {
        return BootClockReference.read(context.getSharedPreferences("ntp_reference", Context.MODE_PRIVATE));
    }

    private final BroadcastReceiver connectivity = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            // A new route may work even if the previous route timed out seconds ago.
            if (!intent.getBooleanExtra(ConnectivityManager.EXTRA_NO_CONNECTIVITY, false)) {
                worker.removeCallbacks(check);
                worker.post(check);
            }
        }
    };

    void start() {
        thread.start();
        worker = new Handler(thread.getLooper());
        worker.post(check);
        context.registerReceiver(connectivity, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
    }

    synchronized boolean confirmed(long wall, long elapsed) {
        DisplayClock.Reference sample = reference;
        if (sample == null) return false;
        if (elapsed < sample.elapsedMillis) return sample.previouslyConfirmed;
        boolean confirmed = sample.matches(wall, elapsed);
        if (confirmed != sample.previouslyConfirmed) remember(sample.withConfirmation(confirmed));
        return confirmed;
    }

    private synchronized void remember(DisplayClock.Reference sample) {
        if (closed) return;
        reference = sample;
        BootClockReference.save(cache, sample);
    }

    private final Runnable check = new Runnable() {
        @Override public void run() {
            if (closed) return;
            worker.removeCallbacks(this);
            long now = SystemClock.elapsedRealtime();
            DisplayClock.Reference previous = reference;
            long delay = previous == null ? 0 : NORMAL_INTERVAL_MS - (now - previous.elapsedMillis);
            if (lastAttempt >= 0) delay = Math.max(delay, 2000 - (now - lastAttempt));
            if (delay > 0) {
                worker.postDelayed(this, delay);
                return;
            }
            lastAttempt = now;
            try {
                String server = Settings.Global.getString(context.getContentResolver(), "ntp_server");
                // This is the audited CQ1301 framework default used by the installer.
                if (server == null || server.trim().isEmpty()) server = "2.android.pool.ntp.org";
                DisplayClock.Reference fresh = SntpClockProbe.query(server.trim(), TIMEOUT_MS);
                remember(fresh.withConfirmation(fresh.matches(System.currentTimeMillis(), SystemClock.elapsedRealtime())));
                delay = NORMAL_INTERVAL_MS;
            } catch (IOException | SecurityException unavailable) {
                // A failed probe does not invalidate an earlier sample from this boot.
                delay = RETRY_MS;
            }
            if (!closed) worker.postDelayed(this, delay);
        }
    };

    void stop() {
        closed = true;
        context.unregisterReceiver(connectivity);
        worker.removeCallbacksAndMessages(null);
        thread.quit();
    }
}
