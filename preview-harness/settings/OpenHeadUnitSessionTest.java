package com.welt.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import static com.welt.launcher.OpenHeadUnitSession.State.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class OpenHeadUnitSessionTest {
    @org.junit.Rule public final RussianTexts russianTexts = new RussianTexts();

    private static final String WELT = "com.welt.openheadunit";
    private static final String UPSTREAM = "com.andrerinas.headunitrevived";
    private static final String LEGACY = "com.andrerinas.openheadunit.aap.AapProjectionActivity";
    private static final String ACTION = "com.andrerinas.openheadunit.ACTION_QUERY_STATE";
    private final Context app = RuntimeEnvironment.getApplication();

    private static ActivityInfo activity(String name, boolean allowed, int mode) {
        ActivityInfo info = new ActivityInfo();
        info.name = name;
        info.enabled = info.exported = true;
        info.flags = allowed ? Integer.MIN_VALUE : 0;
        info.launchMode = mode;
        return info;
    }

    private void install(String pkg, ActivityInfo... activities) {
        PackageInfo entry = new PackageInfo();
        entry.packageName = pkg;
        entry.applicationInfo = new ApplicationInfo();
        entry.applicationInfo.enabled = true;
        entry.applicationInfo.packageName = pkg;
        entry.activities = activities;
        for (ActivityInfo info : activities) {
            info.packageName = pkg;
            info.applicationInfo = entry.applicationInfo;
        }
        shadowOf(app.getPackageManager()).installPackage(entry);
    }

    @Test public void findsInstalledOptedInScreenAndReportsTaskReuseMode() {
        assertNull(OpenHeadUnitSession.find(app));
        install(WELT, activity(LEGACY, false, ActivityInfo.LAUNCH_SINGLE_TASK));
        assertFalse(OpenHeadUnitSession.find(app).embeddable);
        install(UPSTREAM, activity(LEGACY, false, ActivityInfo.LAUNCH_MULTIPLE));
        assertFalse(OpenHeadUnitSession.find(app).embeddable);
        install(UPSTREAM, activity(LEGACY, true, ActivityInfo.LAUNCH_MULTIPLE));
        assertEquals(UPSTREAM, OpenHeadUnitSession.find(app).packageName);
        assertFalse(OpenHeadUnitSession.find(app).singleTask);
        install(WELT, activity(LEGACY, true, ActivityInfo.LAUNCH_SINGLE_TASK));
        assertEquals(WELT, OpenHeadUnitSession.find(app).packageName);
        assertEquals(LEGACY, OpenHeadUnitSession.find(app).projection.getClassName());
        assertTrue(OpenHeadUnitSession.find(app).embeddable);
        assertTrue(OpenHeadUnitSession.find(app).singleTask);
    }

    @Test public void wirelessButtonTargetsTheInstalledReceiverWithoutRaisingItsFullScreenActivity() {
        install(WELT, activity(LEGACY, true, ActivityInfo.LAUNCH_SINGLE_TASK));
        final List<Intent> sent = new ArrayList<>();
        Context context = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public void sendOrderedBroadcast(Intent intent, String permission, BroadcastReceiver receiver,
                    Handler scheduler, int initialCode, String initialData, Bundle initialExtras) {
                if (!ACTION.equals(intent.getAction())) sent.add(intent);
            }
        };
        OpenHeadUnitSession session = new OpenHeadUnitSession(context, OpenHeadUnitSession.find(app), state -> {});
        session.start();
        session.startWireless(reply -> {});
        session.stop();
        assertEquals(1, sent.size());
        assertEquals("com.andrerinas.openheadunit.ACTION_START_WIRELESS", sent.get(0).getAction());
        assertEquals(WELT, sent.get(0).getComponent().getPackageName());
        assertEquals("com.andrerinas.openheadunit.automation.AutomationReceiver",
                sent.get(0).getComponent().getClassName());
        assertTrue(sent.get(0).getBooleanExtra("no_ui", false));
    }

    @Test public void onlyKnownBeta3BuildReportsConnectingAsB() throws Exception {
        JSONObject data = new JSONObject().put("action", ACTION).put("ok", true)
                .put("state", "b").put("connected", false).put("wifiMode", "NATIVE")
                .put("versionCode", 126).put("commit", "f5d2ce1d9302").put("flavor", "github");
        assertEquals(CONNECTING, OpenHeadUnitSession.readReply(0, data.toString()));
        assertEquals(IDLE_NATIVE_WIFI, OpenHeadUnitSession.readReply(0, data.put("commit", "different").toString()));
    }

    @Test public void readsBothDebugAndMinifiedReleaseReplies() throws Exception {
        JSONObject data = new JSONObject().put("action", ACTION).put("ok", true).put("connected", false);
        assertEquals(IDLE, OpenHeadUnitSession.readReply(0, data.put("state", "Disconnected").toString()));
        assertEquals(CONNECTING, OpenHeadUnitSession.readReply(0, data.put("state", "Connecting").toString()));
        data.put("connected", true);
        assertEquals(CONNECTING, OpenHeadUnitSession.readReply(0, data.put("state", "StartingTransport").toString()));
        assertEquals(ACTIVE, OpenHeadUnitSession.readReply(0, data.put("state", "HandshakeComplete").toString()));
        assertEquals(ACTIVE, OpenHeadUnitSession.readReply(0, data.put("state", "g").toString()));
        assertEquals(UNKNOWN, OpenHeadUnitSession.readReply(1, data.toString()));
        assertEquals(UNKNOWN, OpenHeadUnitSession.readReply(0, data.put("ok", false).toString()));
        assertEquals(UNKNOWN, OpenHeadUnitSession.readReply(0, "{"));
        assertEquals(UNKNOWN, OpenHeadUnitSession.readReply(0, null));
    }

    @Test public void timedOutAndStoppedQueriesCannotTakeOverANewTab() {
        install(WELT, activity(LEGACY, true, ActivityInfo.LAUNCH_SINGLE_TASK));
        final List<BroadcastReceiver> replies = new ArrayList<>();
        Context context = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public void sendOrderedBroadcast(Intent intent, String permission, BroadcastReceiver receiver,
                    Handler scheduler, int initialCode, String initialData, Bundle initialExtras) {
                assertEquals(WELT, intent.getComponent().getPackageName());
                assertEquals("com.andrerinas.openheadunit.automation.AutomationReceiver",
                        intent.getComponent().getClassName());
                assertEquals(ACTION, intent.getAction());
                replies.add(receiver);
            }
        };
        List<OpenHeadUnitSession.State> states = new ArrayList<>();
        OpenHeadUnitSession session = new OpenHeadUnitSession(context, OpenHeadUnitSession.find(app), states::add);
        session.start();
        session.start();
        assertEquals(1, replies.size());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3500));
        assertEquals(java.util.Collections.singletonList(UNKNOWN), states);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000));
        assertEquals(2, replies.size());
        replies.get(0).onReceive(context, null); // obsolete timeout reply
        session.stop();
        session.start();
        replies.get(1).onReceive(context, null); // reply from prior tab
        assertEquals(1, states.size());
        session.stop();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(15));
        assertEquals(3, replies.size());
        assertEquals(1, states.size());
    }
}
