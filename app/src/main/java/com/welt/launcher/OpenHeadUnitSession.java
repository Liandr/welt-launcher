package com.welt.launcher;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Log;
import org.json.JSONException;
import org.json.JSONObject;

/** Reads the active receiver's Android Auto session while the navigation pane is visible. */
final class OpenHeadUnitSession {
    enum State {
        ACTIVE, CONNECTING, IDLE, IDLE_NATIVE_WIFI, UNKNOWN;

        boolean isIdle() { return this == IDLE || this == IDLE_NATIVE_WIFI; }
    }
    interface Listener { void onState(State state); }
    enum WirelessReply { ACCEPTED, REJECTED, NO_REPLY }
    interface WirelessListener { void onReply(WirelessReply reply); }

    private static final String WELT_PACKAGE = "com.welt.openheadunit";
    private static final String UPSTREAM_PACKAGE = "com.andrerinas.headunitrevived";
    private static final String NAMESPACE = "com.andrerinas.openheadunit";
    private static final String QUERY = NAMESPACE + ".ACTION_QUERY_STATE";
    private static final String START_WIRELESS = NAMESPACE + ".ACTION_START_WIRELESS";
    private static final String RECEIVER = NAMESPACE + ".automation.AutomationReceiver";
    private static final String PROJECTION = NAMESPACE + ".aap.AapProjectionActivity";
    private static final String EMBEDDED_PROJECTION = NAMESPACE + ".aap.EmbeddedProjectionActivity";
    private static final String HOST_SERVICE = NAMESPACE + ".aap.EmbeddedProjectionHostService";
    private static final String HANDOFF = NAMESPACE + ".EMBEDDED_WINDOW_HANDOFF";
    private static final String CLAIM_WINDOW = NAMESPACE + ".ACTION_CLAIM_EMBEDDED_WINDOW";
    private static final String STACK_PERMISSION = "android.permission.MANAGE_ACTIVITY_STACKS";
    // Framework field is hidden from the SDK 23 stubs; verified in the CQ1301 PackageParser.
    private static final int FLAG_ALLOW_EMBEDDED = 0x80000000;
    private static final long QUERY_TIMEOUT_MS = 3500;
    private static final long POLL_MS = 2000;
    private static final long CHILD_EXIT_SETTLE_MS = 500;

    static final class Target {
        final String packageName;
        final ComponentName projection;
        final ComponentName standalone;
        final boolean embeddable;
        final boolean singleTask;

        private Target(ComponentName standalone, ComponentName projection, boolean embeddable, boolean singleTask) {
            this.packageName = projection.getPackageName();
            this.projection = projection;
            this.standalone = standalone;
            this.embeddable = embeddable;
            this.singleTask = singleTask;
        }

        boolean supportsHandoff() { return !standalone.equals(projection); }
    }

    static Target find(Context context) {
        PackageManager pm = context.getPackageManager();
        Target unsupported = null;
        for (String name : new String[]{WELT_PACKAGE, UPSTREAM_PACKAGE}) {
            ComponentName component = new ComponentName(name, PROJECTION);
            try {
                ActivityInfo info = pm.getActivityInfo(component, 0);
                if (!info.exported || !info.enabled || !info.applicationInfo.enabled) continue;
                boolean singleTask = info.launchMode == ActivityInfo.LAUNCH_SINGLE_TASK
                        || info.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE;
                ComponentName embedded = handoffComponent(pm, component, info);
                Target target = new Target(component, embedded == null ? component : embedded,
                        embedded != null || (info.flags & FLAG_ALLOW_EMBEDDED) != 0, singleTask);
                if (target.embeddable) return target;
                if (unsupported == null) unsupported = target;
            } catch (PackageManager.NameNotFoundException missing) {
                // Try the other known distribution.
            }
        }
        return unsupported;
    }

    private static ComponentName handoffComponent(PackageManager pm, ComponentName standalone, ActivityInfo original) {
        ComponentName embedded = new ComponentName(standalone.getPackageName(), EMBEDDED_PROJECTION);
        ComponentName service = new ComponentName(standalone.getPackageName(), HOST_SERVICE);
        try {
            ActivityInfo info = pm.getActivityInfo(embedded, 0);
            if (!info.enabled || !info.exported || (info.flags & FLAG_ALLOW_EMBEDDED) == 0
                    || !STACK_PERMISSION.equals(info.permission) || info.launchMode != ActivityInfo.LAUNCH_MULTIPLE
                    || info.taskAffinity == null || info.taskAffinity.equals(original.taskAffinity)) return null;
            ServiceInfo host = pm.getServiceInfo(service, PackageManager.GET_META_DATA);
            return host.enabled && host.exported && STACK_PERMISSION.equals(host.permission)
                    && host.metaData != null && host.metaData.getBoolean(HANDOFF) ? embedded : null;
        } catch (PackageManager.NameNotFoundException legacy) {
            return null;
        }
    }

    private final Context context;
    private final Target target;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean running;
    private long serial;
    private State reported;
    private long wirelessSerial;
    private WirelessListener wirelessListener;

    private final Runnable poll = new Runnable() {
        @Override public void run() { query(); }
    };
    private final Runnable timeout = new Runnable() {
        @Override public void run() { complete(serial, State.UNKNOWN); }
    };
    private final Runnable wirelessTimeout = new Runnable() {
        @Override public void run() { completeWireless(wirelessSerial, WirelessReply.NO_REPLY); }
    };

    OpenHeadUnitSession(Context context, Target target, Listener listener) {
        this.context = context.getApplicationContext();
        this.target = target;
        this.listener = listener;
    }

    void start() {
        if (running) return;
        running = true;
        reported = null;
        query();
    }

    void stop() {
        running = false;
        serial++;
        main.removeCallbacks(poll);
        main.removeCallbacks(timeout);
        cancelWirelessReply();
    }

    /** A visible host keeps ownership during translucent USB prompts, even while polling is paused. */
    static final class HostBinding {
        private static final int REQUEST_WINDOW = 1;
        private final Context context;
        private ComponentName bound;
        private ServiceConnection connection;
        private boolean claiming, claimed, closedStandalone;
        private Messenger host;
        private long requestId;

        HostBinding(Context context) { this.context = context.getApplicationContext(); }

        void bind(Target target) {
            ComponentName wanted = target != null && target.embeddable
                    ? new ComponentName(target.packageName, HOST_SERVICE) : null;
            boolean claim = target != null && target.supportsHandoff();
            if (wanted != null && wanted.equals(bound) && claim == claiming) return;
            release();
            if (wanted == null) return;
            try {
                ServiceInfo info = context.getPackageManager().getServiceInfo(wanted, 0);
                if (!info.enabled || !info.exported || !STACK_PERMISSION.equals(info.permission)) return;
                // Android may allocate a dispatcher even if the remote service refuses this bind.
                bound = wanted;
                claiming = claim;
                Intent intent = new Intent().setComponent(wanted);
                if (claim) intent.setAction(CLAIM_WINDOW);
                connection = new ServiceConnection() {
                    public void onServiceConnected(ComponentName name, IBinder binder) {
                        if (this == connection && claiming) {
                            host = new Messenger(binder);
                            requestWindow();
                        }
                    }
                    public void onServiceDisconnected(ComponentName name) {
                        if (this == connection) clearClaim();
                    }
                };
                if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) release();
            } catch (PackageManager.NameNotFoundException olderReceiver) {
                // Older receivers can still provide their projection Activity.
            } catch (RuntimeException unavailable) {
                release();
                Log.w("WeltNavigation", "Could not bind optional projection host", unavailable);
            }
        }

        void requestWindow() {
            if (host == null) return;
            claimed = false;
            final long id = ++requestId;
            Message request = Message.obtain(null, REQUEST_WINDOW);
            request.replyTo = new Messenger(new Handler(Looper.getMainLooper()) {
                @Override public void handleMessage(Message reply) {
                    if (id != requestId || reply.what != REQUEST_WINDOW || (reply.arg1 != 0 && reply.arg1 != 1)) return;
                    ++requestId;
                    claimed = true;
                    closedStandalone |= reply.arg1 == 1;
                }
            });
            try { host.send(request); }
            catch (RemoteException unavailable) { Log.w("WeltNavigation", "Projection window request failed", unavailable); }
        }

        private void clearClaim() {
            ++requestId;
            host = null;
            claimed = closedStandalone = false;
        }

        boolean hasClaimedWindow() { return claimed; }
        boolean takeClosedStandalone() {
            boolean result = closedStandalone;
            closedStandalone = false;
            return result;
        }
        void release() {
            if (bound == null) return;
            bound = null;
            claiming = false;
            clearClaim();
            ServiceConnection old = connection;
            connection = null;
            try {
                context.unbindService(old);
            } catch (IllegalArgumentException notRegistered) {
                Log.d("WeltNavigation", "Projection host binding was already released");
            }
        }

    }

    void refreshAfterChildExit() {
        if (!running) return;
        serial++;
        reported = null;
        main.removeCallbacks(poll);
        main.removeCallbacks(timeout);
        main.postDelayed(poll, CHILD_EXIT_SETTLE_MS);
    }

    /** Requests the configured wireless mode without asking Open HeadUnit to open its own window. */
    void startWireless(WirelessListener listener) {
        if (!running || wirelessListener != null) return;
        final long request = ++wirelessSerial;
        wirelessListener = listener;
        Intent intent = command(START_WIRELESS).putExtra("no_ui", true);
        main.postDelayed(wirelessTimeout, QUERY_TIMEOUT_MS);
        try {
            context.sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
                @Override public void onReceive(Context ignored, Intent reply) {
                    if (!running || request != wirelessSerial) return;
                    completeWireless(request, readWirelessReply(getResultCode(), getResultData()));
                }
            }, main, Integer.MIN_VALUE, null, null);
        } catch (RuntimeException unavailable) {
            completeWireless(request, WirelessReply.NO_REPLY);
        }
    }

    void cancelWirelessReply() {
        wirelessSerial++;
        wirelessListener = null;
        main.removeCallbacks(wirelessTimeout);
    }

    private void completeWireless(long request, WirelessReply reply) {
        if (!running || request != wirelessSerial || wirelessListener == null) return;
        WirelessListener listener = wirelessListener;
        cancelWirelessReply();
        listener.onReply(reply);
    }

    private Intent command(String action) {
        return new Intent(action).setComponent(new ComponentName(target.packageName, RECEIVER))
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
    }

    private void query() {
        if (!running) return;
        final long request = ++serial;
        Intent intent = command(QUERY);
        main.postDelayed(timeout, QUERY_TIMEOUT_MS);
        try {
            // Only the explicit receiver can set this result. A missing/older receiver leaves it unset.
            context.sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
                @Override public void onReceive(Context ignored, Intent reply) {
                    if (!running || request != serial) return;
                    complete(request, readReply(getResultCode(), getResultData()));
                }
            }, main, Integer.MIN_VALUE, null, null);
        } catch (RuntimeException unavailable) {
            complete(request, State.UNKNOWN);
        }
    }

    private static WirelessReply readWirelessReply(int resultCode, String data) {
        if (data == null) return WirelessReply.NO_REPLY;
        try {
            JSONObject reply = new JSONObject(data);
            if (!START_WIRELESS.equals(reply.optString("action"))) return WirelessReply.NO_REPLY;
            Object ok = reply.opt("ok");
            if (resultCode == 0 && Boolean.TRUE.equals(ok)) return WirelessReply.ACCEPTED;
            if (resultCode == 1 && Boolean.FALSE.equals(ok)) return WirelessReply.REJECTED;
        } catch (JSONException malformed) {
            // Older or unavailable receiver.
        }
        return WirelessReply.NO_REPLY;
    }

    private void complete(long request, State state) {
        if (!running || request != serial) return;
        serial++;
        main.removeCallbacks(timeout);
        main.postDelayed(poll, POLL_MS);
        if (state != reported) {
            reported = state;
            listener.onState(state);
        }
    }

    static State readReply(int resultCode, String data) {
        if (resultCode != 0 || data == null) return State.UNKNOWN;
        try {
            JSONObject reply = new JSONObject(data);
            if (!Boolean.TRUE.equals(reply.opt("ok")) || !QUERY.equals(reply.optString("action"))) return State.UNKNOWN;
            Object connected = reply.opt("connected");
            if (!(connected instanceof Boolean)) return State.UNKNOWN;
            String phase = reply.optString("state");
            if ("Connecting".equals(phase) || isBeta3Connecting(reply, phase)) return State.CONNECTING;
            if ("Connected".equals(phase) || "StartingTransport".equals(phase)) {
                return Boolean.TRUE.equals(connected) ? State.CONNECTING : State.UNKNOWN;
            }
            // In release builds the diagnostic class name may be obfuscated. The documented
            // boolean stays true from physical connection through handshake and projection.
            // A live link can already host the Activity, which handles the rest of the handshake.
            if (Boolean.TRUE.equals(connected)) return State.ACTIVE;
            return "NATIVE".equals(reply.optString("wifiMode")) ? State.IDLE_NATIVE_WIFI : State.IDLE;
        } catch (JSONException malformed) {
            return State.UNKNOWN;
        }
    }

    private static boolean isBeta3Connecting(JSONObject reply, String phase) {
        // This minified release reports its Connecting class as "b". Other builds can reuse the name.
        return "b".equals(phase) && reply.optInt("versionCode") == 126
                && "f5d2ce1d9302".equals(reply.optString("commit"))
                && "github".equals(reply.optString("flavor"));
    }
}
