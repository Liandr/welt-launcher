package com.welt.launcher;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.util.Log;

import java.util.List;

/**
 * Shows the map page on the instrument cluster when Android Auto starts projecting, as the steering-wheel
 * button would.
 *
 * The cluster is a separate unit and owns the page: the button goes to it, and it tells the head unit's display
 * broker (com.wm.multidisplay) which page it shows. The broker also takes that same message from a broadcast
 * meant for its own tests, and then switches its side and sends the page on to the cluster. Checked on the car
 * on 11 December 2026: the cluster went from its first page to the map.
 */
final class ClusterMapSwitch {
    static final String PREFERENCE = "cluster_map_on_projection";
    private static final String TAG = "WeltCluster";
    private static final String BROKER = "com.wm.multidisplay";
    private static final String BROKER_ENTRY = BROKER + ".demo.themechange";
    private static final String BROKER_MESSAGE = "ThemeChanged";
    /** Page 2 of MajorTabType is the map; 1 is the driving-assistance page the cluster starts with. */
    static final String MAP_PAGE =
            "{\"gid\":\"com.wm.hu\",\"uid\":\"server\",\"type\":\"sync\",\"ctlcode\":\"MajorTabType\",\"data\":2}";
    private static final String[] RECEIVERS = {"com.welt.openheadunit", "com.andrerinas.headunitrevived"};
    private static final String SESSION_STATE = ".SESSION_STATE";

    static boolean isEnabled(SharedPreferences ui) { return ui.getBoolean(PREFERENCE, true); }

    /** The option is offered where the display broker exists, which is the CQ1301 head unit. */
    static boolean isSupported(Context context) {
        try {
            context.getPackageManager().getPackageInfo(BROKER, 0);
            return true;
        } catch (PackageManager.NameNotFoundException absent) {
            return false;
        }
    }

    private final Context context;
    private final SharedPreferences ui;
    private final ClusterMapRule rule = new ClusterMapRule();
    private OpenHeadUnitSession probe;
    private boolean started;

    private final BroadcastReceiver sessions = new BroadcastReceiver() {
        @Override public void onReceive(Context ignored, Intent intent) {
            String state = intent.getStringExtra("state");
            if (rule.onSession(state, isEnabled(ui))) showMap("Android Auto is " + state);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener settings =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
            // Switched on while the phone is already connected: the map comes at once.
            if (PREFERENCE.equals(key) && isEnabled(prefs)) findRunningSession();
        }
    };

    ClusterMapSwitch(Context context, SharedPreferences ui) {
        this.context = context.getApplicationContext();
        this.ui = ui;
    }

    void start() {
        if (started || !isSupported(context)) return;
        started = true;
        IntentFilter filter = new IntentFilter();
        for (String receiver : RECEIVERS) filter.addAction(receiver + SESSION_STATE);
        context.registerReceiver(sessions, filter);
        ui.registerOnSharedPreferenceChangeListener(settings);
        findRunningSession(); // The session may have begun before this service did.
    }

    void stop() {
        if (!started) return;
        started = false;
        context.unregisterReceiver(sessions);
        ui.unregisterOnSharedPreferenceChangeListener(settings);
        if (probe != null) probe.stop();
        probe = null;
    }

    /** One question to Open HeadUnit, and only while its session service runs: the question would start its process. */
    private void findRunningSession() {
        if (!started || probe != null) return;
        OpenHeadUnitSession.Target target = OpenHeadUnitSession.find(context);
        if (target == null || !hasRunningService(target.packageName)) {
            rule.idle();
            return;
        }
        probe = new OpenHeadUnitSession(context, target, new OpenHeadUnitSession.Listener() {
            @Override public void onState(OpenHeadUnitSession.State state) {
                if (probe != null) probe.stop();
                probe = null;
                if (state.isIdle()) rule.idle();
                else if (state == OpenHeadUnitSession.State.ACTIVE && rule.live(isEnabled(ui))) {
                    showMap("Android Auto is already running");
                }
            }
        });
        probe.start();
    }

    private boolean hasRunningService(String packageName) {
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningServiceInfo> services = manager == null ? null : manager.getRunningServices(500);
            if (services == null) return false;
            for (ActivityManager.RunningServiceInfo info : services) {
                if (info.pid != 0 && info.service != null && packageName.equals(info.service.getPackageName())) return true;
            }
        } catch (RuntimeException refused) {
            Log.w(TAG, "The list of running services is unavailable: " + refused.getClass().getSimpleName());
        }
        return false;
    }

    private void showMap(String reason) {
        if (!LauncherEdition.ownsAutomation(context)) return;
        try {
            context.sendBroadcast(new Intent(BROKER_ENTRY).setPackage(BROKER).putExtra(BROKER_MESSAGE, MAP_PAGE));
            Log.i(TAG, "Map page requested on the instrument cluster: " + reason);
        } catch (RuntimeException refused) {
            Log.w(TAG, "The display broker did not take the map page request: " + refused.getClass().getSimpleName());
        }
    }
}
