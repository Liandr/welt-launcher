package com.welt.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityView;
import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, manifest = Config.NONE, shadows = OpenHeadUnitPanelTest.Container.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class OpenHeadUnitPanelTest {
    @org.junit.Rule public final RussianTexts russianTexts = new RussianTexts();

    private static final String PKG = "com.welt.openheadunit";
    private static final String STOCK = "com.andrerinas.openheadunit.aap.AapProjectionActivity";
    private static final String EMBEDDED = "com.andrerinas.openheadunit.aap.EmbeddedProjectionActivity";
    private static final String CLAIM = "com.andrerinas.openheadunit.ACTION_CLAIM_EMBEDDED_WINDOW";
    private static final String HOST = "com.andrerinas.openheadunit.aap.EmbeddedProjectionHostService";
    private static final String STACK = "android.permission.MANAGE_ACTIVITY_STACKS";
    private static final String HOLD = "com.welt.launcher.ProjectionHoldActivity";

    /** Only the OS virtual activity container is simulated. The launcher panel, adapter,
     * session query and Android view/looper lifecycles are the production implementations.
     * One Container is one ActivityViewVirtualDisplay: the tests count them. */
    @Implements(className = "android.app.ActivityView", isInAndroidSdk = false)
    public static class Container extends org.robolectric.shadows.ShadowViewGroup {
        /** Every container made so far, i.e. every display; a test that counts them clears the list first. */
        static final List<Container> created = new ArrayList<>();
        @RealObject ActivityView view;
        ActivityView.ActivityViewCallback callback;
        /** Projection windows started in this container (the hold is listed apart). */
        final List<Intent> starts = new ArrayList<>();
        final List<Intent> holds = new ArrayList<>();
        int releases;
        /** A firmware that ignores allowEmbedded on the hold. */
        boolean refuseHold;
        /** Android refuses the projection window, e.g. while the launcher is not resumed. */
        boolean refuseWindow;
        /** Android resumes a newly started hold a moment later. */
        boolean autoResumeHold = true;

        @Implementation public void __constructor__(Context context) {
            Shadow.invokeConstructor(ViewGroup.class, view, ClassParameter.from(Context.class, context));
            created.add(this);
        }
        @Implementation public void setCallback(ActivityView.ActivityViewCallback callback) { this.callback = callback; }
        @Implementation public void startActivity(Intent intent) {
            if (HOLD.equals(intent.getComponent().getClassName())) {
                if (refuseHold) throw new SecurityException("Attempt to embed activity that has not set allowEmbedded=\"true\"");
                assertTrue("One hold per container", holds.isEmpty());
                holds.add(intent);
                if (autoResumeHold) new Handler(Looper.getMainLooper()).post(this::resumeHold);
                return;
            }
            if (refuseWindow) throw new android.os.OperationCanceledException();
            starts.add(intent);
        }
        /** What Android does when the hold starts, and again when the window above it finishes. */
        void resumeHold() {
            assertEquals(1, holds.size());
            Android6Projection.holdResumed(holds.get(0).getIntExtra(ProjectionHoldActivity.EXTRA_TOKEN, 0));
        }
        @Implementation public void release() { releases++; }
        @Implementation public void onAttachedToWindow() { }
        @Implementation public void onDetachedFromWindow() { }
        @Implementation protected void onLayout(boolean changed, int l, int t, int r, int b) { }
        @Implementation protected void onVisibilityChanged(View changed, int visibility) { }
    }

    private final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
    private boolean connected;
    private String wifiMode = "OFF";
    private boolean queryUnavailable;
    private boolean taskPermission = true;
    private boolean wirelessRejected;
    private boolean wirelessNoReply;
    private long wirelessDelay;
    private String phase;
    private final List<Intent> wireless = new ArrayList<>();
    private final List<ServiceConnection> bindings = new ArrayList<>();
    private int bindRequests, unbindRequests;
    private boolean refuseBinding;
    private boolean handoff, autoConfirm = true;
    private boolean autoReply = true;
    private final List<Messenger> claimReplies = new ArrayList<>();
    private final List<String> bindActions = new ArrayList<>();
    private String servicePermission;
    private final Context host = new ContextWrapper(activity) {
        @Override public Context getApplicationContext() { return this; }
        @Override public boolean bindService(Intent intent, ServiceConnection connection, int flags) {
            assertEquals(new ComponentName(PKG, HOST), intent.getComponent());
            assertEquals(Context.BIND_AUTO_CREATE, flags);
            assertFalse(bindings.contains(connection));
            bindings.add(connection);
            bindActions.add(intent.getAction());
            bindRequests++;
            if (handoff && autoConfirm && !refuseBinding) connectHost(connection);
            return !refuseBinding;
        }
        @Override public void unbindService(ServiceConnection connection) {
            assertTrue(bindings.remove(connection));
            unbindRequests++;
        }
        @Override public int checkSelfPermission(String permission) {
            return !taskPermission && Manifest.permission.GET_TASKS.equals(permission)
                    ? PackageManager.PERMISSION_DENIED : PackageManager.PERMISSION_GRANTED;
        }
        @Override public void sendOrderedBroadcast(Intent intent, String permission, BroadcastReceiver receiver,
                Handler scheduler, int initialCode, String initialData, Bundle initialExtras) {
            if (intent.getAction().endsWith(".ACTION_START_WIRELESS")) {
                wireless.add(intent);
                if (wirelessNoReply) return;
                boolean rejected = wirelessRejected;
                String receipt = "{\"action\":\"" + intent.getAction() + "\",\"ok\":" + !rejected + "}";
                scheduler.postDelayed(() -> super.sendOrderedBroadcast(intent, null, receiver, scheduler,
                        rejected ? 1 : 0, receipt, null), wirelessDelay);
                return;
            }
            // This test package has no AutomationReceiver. Android delivers the supplied CQ1301
            // fixture as the initial result through the real ordered-broadcast callback.
            String fixture = "{\"ok\":true,\"action\":\"" + intent.getAction()
                    + "\",\"connected\":" + connected + ",\"state\":\"" + (phase != null ? phase : connected ? "g" : "c")
                    + "\",\"wifiMode\":\"" + wifiMode
                    + "\",\"versionCode\":126,\"commit\":\"f5d2ce1d9302\",\"flavor\":\"github\"}";
            super.sendOrderedBroadcast(intent, null, receiver, scheduler, queryUnavailable ? -1 : 0,
                    queryUnavailable ? null : fixture, null);
        }
    };

    private void connectHost(ServiceConnection connection) {
        Messenger service = new Messenger(new Handler(Looper.getMainLooper()) {
            public void handleMessage(Message request) {
                assertEquals(1, request.what);
                assertNotNull(request.replyTo);
                claimReplies.add(request.replyTo);
                if (autoReply) confirmClaim(request.replyTo, false);
            }
        });
        connection.onServiceConnected(new ComponentName(PKG, HOST), service.getBinder());
    }

    private void confirmClaim(Messenger destination, boolean closedFullscreen) {
        try { destination.send(Message.obtain(null, 1, closedFullscreen ? 1 : 0, 0)); }
        catch (RemoteException unavailable) { throw new AssertionError(unavailable); }
    }

    private void install(boolean canEmbed, int mode) {
        PackageInfo pkg = new PackageInfo();
        pkg.packageName = PKG;
        pkg.applicationInfo = new ApplicationInfo();
        pkg.applicationInfo.packageName = PKG;
        pkg.applicationInfo.enabled = true;
        ActivityInfo info = new ActivityInfo();
        info.name = STOCK;
        info.packageName = PKG;
        info.applicationInfo = pkg.applicationInfo;
        info.flags = canEmbed ? 0x80000000 : 0;
        info.launchMode = mode;
        info.taskAffinity = PKG;
        info.enabled = info.exported = true;
        pkg.activities = new ActivityInfo[] {info};
        if (handoff) {
            ActivityInfo embedded = new ActivityInfo(info);
            embedded.name = EMBEDDED;
            embedded.taskAffinity = PKG + ".embedded";
            embedded.launchMode = ActivityInfo.LAUNCH_MULTIPLE;
            embedded.permission = STACK;
            pkg.activities = new ActivityInfo[] {info, embedded};
        }
        if (servicePermission != null) {
            ServiceInfo service = new ServiceInfo();
            service.name = HOST;
            service.packageName = PKG;
            service.applicationInfo = pkg.applicationInfo;
            service.enabled = service.exported = true;
            service.permission = servicePermission;
            if (handoff) {
                service.metaData = new Bundle();
                service.metaData.putBoolean("com.andrerinas.openheadunit.EMBEDDED_WINDOW_HANDOFF", true);
            }
            pkg.services = new ServiceInfo[] {service};
        }
        shadowOf(host.getPackageManager()).installPackage(pkg);
    }

    private OpenHeadUnitPanel show() {
        OpenHeadUnitPanel panel = new OpenHeadUnitPanel(host);
        panel.setHostVisible(true);
        panel.setHostActive(true);
        activity.setContentView(panel);
        panel.layout(0, 0, 640, 800);
        shadowOf(Looper.getMainLooper()).idle();
        return panel;
    }

    private static FrameLayout screen(OpenHeadUnitPanel p) { return (FrameLayout) p.getChildAt(0); }
    private static LinearLayout notice(OpenHeadUnitPanel p) { return (LinearLayout) p.getChildAt(1); }
    private static String message(OpenHeadUnitPanel p) { return ((TextView) notice(p).getChildAt(0)).getText().toString(); }
    private static Container container(OpenHeadUnitPanel p) {
        assertEquals("Panel " + p.getWidth() + "×" + p.getHeight() + ": " + message(p),
                1, screen(p).getChildCount());
        return Shadow.extract(screen(p).getChildAt(0));
    }

    /** The container gets its surface; Android then resumes the hold and the window follows. */
    private static void surface(Container os) {
        os.callback.onSurfaceAvailable(os.view);
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** Open HeadUnit's window finishes: Android uncovers and resumes the hold under it. */
    private static void windowFinishes(Container os) {
        os.resumeHold();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void waitsForLiveSessionAndLeavesTheEmbeddedTaskAloneAcrossPauseAndResume() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        OpenHeadUnitPanel panel = show();
        assertEquals(0, screen(panel).getChildCount());
        assertEquals(View.VISIBLE, notice(panel).getVisibility());
        assertTrue(message(panel).contains("телефон"));
        assertNull(shadowOf(activity).getNextStartedActivity());
        notice(panel).getChildAt(1).performClick();
        assertEquals(1, wireless.size());
        assertEquals("com.andrerinas.openheadunit.ACTION_START_WIRELESS", wireless.get(0).getAction());
        assertEquals(PKG, wireless.get(0).getComponent().getPackageName());
        assertTrue(wireless.get(0).getBooleanExtra("no_ui",false));
        assertEquals(0, screen(panel).getChildCount());
        connected = true;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        Container os = container(panel);
        assertEquals(0, os.starts.size());
        panel.setHostActive(false);
        os.callback.onSurfaceAvailable(os.view);
        assertEquals(0, os.starts.size());
        panel.setHostActive(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, os.holds.size());
        assertEquals(1, os.starts.size());
        assertEquals(STOCK, os.starts.get(0).getComponent().getClassName());
        assertTrue(os.starts.get(0).getBooleanExtra("expect_session", false));
        os.callback.onSurfaceAvailable(os.view);
        os.callback.onSurfaceDestroyed(os.view);
        os.callback.onSurfaceAvailable(os.view);
        assertEquals(1, os.starts.size());
        assertEquals(View.GONE, notice(panel).getVisibility());
        activity.setContentView(new FrameLayout(activity));
        assertEquals(1, os.releases);
        os.callback.onAllActivitiesComplete(os.view);
        os.callback.onSurfaceAvailable(os.view);
        assertEquals(1, os.starts.size());
    }

    private void sizePanel(OpenHeadUnitPanel panel, int width, int height) {
        panel.setLayoutParams(new FrameLayout.LayoutParams(width, height));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(width, panel.getWidth());
        assertEquals(height, panel.getHeight());
    }

    @Test public void cameraTurnedScreenAndLayoutRefitTheOpenWindowAndOnlyTheNextWindowGetsANewSize() {
        installHandoff();
        connected = true;
        OpenHeadUnitPanel panel = show();
        sizePanel(panel, 892, 1300);
        Container original = container(panel);
        surface(original);
        for (int height : new int[]{1540, 1640, 1300, 1640, 1540, 1300}) {
            sizePanel(panel, 892, height);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertSame(original, container(panel));
            assertEquals(0, original.releases);
            assertEquals(1, original.starts.size());
            assertEquals(892, original.view.getWidth());
            assertEquals(1300, original.view.getHeight());
            assertEquals((height - 1300) / 2, original.view.getTop());
            assertEquals(1f, original.view.getScaleY(), 0f);
        }
        // The screen turns while the window is open: Android 6 cannot resize the display, the view is refitted.
        sizePanel(panel, 1517, 802);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertSame(original, container(panel));
        assertEquals(802f / 1300, original.view.getScaleY(), 0.0001f);
        assertEquals(original.view.getScaleY(), original.view.getScaleX(), 0f);
        panel.setLayoutOptions(0, 120);
        sizePanel(panel, 1517, 682);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertSame(original, container(panel));
        assertEquals(0, original.releases);
        assertEquals(682f / 1300, original.view.getScaleY(), 0.0001f);
        // Between two windows the container takes the panel's size: one new display, not one per change.
        windowFinishes(original);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        assertEquals(1, original.releases);
        Container landscape = container(panel);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        assertEquals(1517, landscape.view.getWidth());
        assertEquals(682, landscape.view.getHeight());
        assertEquals(1f, landscape.view.getScaleY(), 0f);
        surface(landscape);
        assertEquals(1, landscape.starts.size());
        // A window that ends with the panel at the container's size reopens in the same container.
        // (A second close in one live session waits for «Повторить», as before.)
        windowFinishes(landscape);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        assertTrue(message(panel).contains("закрыто"));
        assertTrue(notice(panel).getChildAt(1).performClick());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250)); // The tab claims the window again.
        assertSame(landscape, container(panel));
        assertEquals(2, landscape.starts.size());
        assertEquals(0, landscape.releases);
    }

    @Test public void startingBehindCameraFitsTheRestoredPanelWithoutRestarting() {
        installHandoff();
        connected = true;
        OpenHeadUnitPanel panel = show();
        sizePanel(panel, 892, 1640);
        Container original = container(panel);
        surface(original);
        panel.setHostActive(false);
        sizePanel(panel, 892, 1300);
        panel.setHostActive(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(original, container(panel));
        assertEquals(0, original.releases);
        assertEquals(1, original.starts.size());
        assertEquals(1300f / 1640, original.view.getScaleY(), 0.0001f);
        assertEquals(original.view.getScaleY(), original.view.getScaleX(), 0f);

        // The middle of the upper half must stay at the same map location after the fit.
        float[] point = new float[2];
        original.view.setOnTouchListener((v, event) -> {
            point[0] = event.getX();
            point[1] = event.getY();
            return true;
        });
        MotionEvent tap = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 446f, 325f, 0);
        try {
            assertTrue(panel.dispatchTouchEvent(tap));
        } finally {
            tap.recycle();
        }
        assertEquals(446f, point[0], 0.1f);
        assertEquals(410f, point[1], 0.1f);
        sizePanel(panel, 892, 1640);
        assertEquals(1f, original.view.getScaleY(), 0f);
        panel.setLayoutOptions(1, 0);
        sizePanel(panel, 892, 1500);
        assertSame(original, container(panel));
        assertEquals(0, original.releases);
        assertEquals(1500f / 1640, original.view.getScaleY(), 0.0001f);
    }

    @Test public void nativeWifiArmsBeforeHandshakeOnlyOncePerTabVisit() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        wifiMode = "NATIVE";
        OpenHeadUnitPanel panel = show();
        assertEquals(1, wireless.size());
        assertEquals("com.andrerinas.openheadunit.ACTION_START_WIRELESS", wireless.get(0).getAction());
        assertTrue(wireless.get(0).getBooleanExtra("no_ui", false));
        assertEquals(0, screen(panel).getChildCount());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(12));
        assertEquals(View.VISIBLE, notice(panel).getChildAt(1).getVisibility());
        panel.setHostActive(false);
        panel.setHostActive(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, wireless.size());
        panel.leaveTab();
        panel.setHostVisible(true);
        panel.setHostActive(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(2, wireless.size());
    }

    @Test public void nativeWifiDoesNotSendASecondRequestWhenBeta3IsConnecting() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        wifiMode = "NATIVE";
        phase = "b";
        OpenHeadUnitPanel panel = show();
        assertTrue(wireless.isEmpty());
        assertTrue(message(panel).contains("Телефон подключается"));
        assertEquals(0, screen(panel).getChildCount());
    }

    @Test public void wirelessRefusalKeepsManualRetryAvailable() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        wifiMode = "NATIVE";
        wirelessRejected = true;
        OpenHeadUnitPanel panel = show();
        assertEquals(1, wireless.size());
        assertTrue(message(panel).contains("отклонил запрос"));
        wirelessRejected = false;
        assertTrue(notice(panel).getChildAt(1).performClick());
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(2, wireless.size());
        assertTrue(message(panel).contains("Ожидание беспроводного подключения"));
    }

    @Test public void wirelessTimeoutShowsRetryAndStillAcceptsAConnectedPhone() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        wifiMode = "NATIVE";
        wirelessNoReply = true;
        OpenHeadUnitPanel panel = show();
        assertTrue(message(panel).contains("Запрашиваем подключение"));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3500));
        assertTrue(message(panel).contains("не подтвердил запрос"));
        assertEquals(View.VISIBLE, notice(panel).getChildAt(1).getVisibility());
        connected = true;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        Container os = container(panel);
        surface(os);
        assertEquals(1, os.starts.size());
    }

    @Test public void lateWirelessRefusalDoesNotCoverAnActiveProjection() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        wifiMode = "NATIVE";
        wirelessRejected = true;
        wirelessDelay = 3000;
        OpenHeadUnitPanel panel = show();
        connected = true;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        Container os = container(panel);
        surface(os);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertEquals(1, os.starts.size());
        assertEquals(View.GONE, notice(panel).getVisibility());
    }

    @Test public void absentTaskPermissionBlocksSingleTaskWirelessAndEmbedding() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        taskPermission = false;
        wifiMode = "NATIVE";
        OpenHeadUnitPanel panel = show();
        assertTrue(wireless.isEmpty());
        assertTrue(message(panel).contains("Не удалось проверить открытые окна"));
        connected = true;
        notice(panel).getChildAt(1).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, screen(panel).getChildCount());
        assertTrue(message(panel).contains("Не удалось проверить открытые окна"));
    }

    @Test public void liveProjectionHandlesBriefDisconnectWithoutFlashingOrStartingWireless() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        wifiMode = "NATIVE";
        connected = true;
        OpenHeadUnitPanel panel = show();
        Container os = container(panel);
        surface(os);
        connected = false;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(View.GONE, notice(panel).getVisibility());
        connected = true;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(1, os.starts.size());
        assertTrue(wireless.isEmpty());
    }

    @Test public void hostBindingFollowsTabVisibilityAcrossUsbPromptsAndUnbindsBeforeConnectedCallback() {
        servicePermission = STACK;
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        OpenHeadUnitPanel panel = show();
        assertEquals(1, bindRequests);
        assertEquals(1, bindings.size());
        panel.setHostActive(false);
        assertEquals(View.VISIBLE, panel.getVisibility());
        bindings.get(0).onServiceDisconnected(new ComponentName(PKG, HOST));
        panel.setHostActive(true);
        assertEquals(1, bindRequests);
        assertEquals(0, unbindRequests);
        panel.setHostActive(false);
        panel.setHostVisible(false);
        assertEquals(1, unbindRequests);
        panel.setHostVisible(true);
        assertEquals(2, bindRequests);
        panel.leaveTab();
        panel.leaveTab();
        assertEquals(2, unbindRequests);
        panel.setHostVisible(true);
        activity.setContentView(new FrameLayout(activity));
        assertEquals(3, unbindRequests);
        assertTrue(bindings.isEmpty());
    }

    @Test public void receiverRefusingHostBindingCanStillConnectThroughLegacyInterface() {
        servicePermission = STACK;
        refuseBinding = true;
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        OpenHeadUnitPanel panel = show();
        assertTrue(bindRequests > 0);
        assertEquals(bindRequests, unbindRequests);
        assertTrue(bindings.isEmpty());
        assertTrue(notice(panel).getChildAt(1).performClick());
        assertTrue(wireless.get(0).getBooleanExtra("no_ui", false));
    }

    @Test public void unprotectedServiceIsIgnored() {
        servicePermission = "";
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        OpenHeadUnitPanel panel = show();
        assertEquals(0, bindRequests);
        assertTrue(notice(panel).getChildAt(1).performClick());
        assertEquals(1, wireless.size());
    }

    @Test public void windowClosingDuringTheSessionReopensOnceInTheSameContainerAndAllowsManualRetry() {
        servicePermission = STACK;
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        connected = true;
        OpenHeadUnitPanel panel = show();
        Container os = container(panel);
        surface(os);
        assertEquals(1, os.starts.size());
        // A clean disconnect and reconnect between two polls: the phone is checked again first.
        windowFinishes(os);
        assertTrue(message(panel).contains("Проверяем"));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(499));
        assertEquals(1, os.starts.size());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        assertSame(os, container(panel));
        assertEquals(2, os.starts.size());
        windowFinishes(os);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
        assertEquals(2, os.starts.size());
        assertEquals("Повторить", ((TextView)notice(panel).getChildAt(1)).getText().toString());
        assertTrue(notice(panel).getChildAt(1).performClick());
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(os, container(panel));
        assertEquals(3, os.starts.size());
        assertEquals(1, os.holds.size());
        assertEquals(0, os.releases);
        assertEquals(1, bindRequests);
        assertEquals(0, unbindRequests);
    }

    @Test public void withoutTheHoldEachWindowNeedsANewContainerAndManualRetryStillWorks() {
        servicePermission = STACK;
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        connected = true;
        OpenHeadUnitPanel panel = show();
        Container first = container(panel);
        first.refuseHold = true;
        first.callback.onSurfaceAvailable(first.view);
        assertTrue(first.holds.isEmpty());
        assertEquals(1, first.starts.size());
        assertEquals(View.GONE, notice(panel).getVisibility());
        first.callback.onAllActivitiesComplete(first.view);
        assertEquals(1, first.releases);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(499));
        assertEquals(0, screen(panel).getChildCount());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        Container second = container(panel);
        second.refuseHold = true;
        second.callback.onSurfaceAvailable(second.view);
        assertEquals(1, second.starts.size());
        second.callback.onAllActivitiesComplete(second.view);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
        assertEquals(0, screen(panel).getChildCount());
        assertEquals("Повторить", ((TextView)notice(panel).getChildAt(1)).getText().toString());
        assertTrue(notice(panel).getChildAt(1).performClick());
        shadowOf(Looper.getMainLooper()).idle();
        Container third = container(panel);
        third.refuseHold = true;
        third.callback.onSurfaceAvailable(third.view);
        assertEquals(1, third.starts.size());
        assertEquals(1, bindRequests);
        assertEquals(0, unbindRequests);
    }

    @Test public void nativeWifiDoesNotArmOverAnExistingStandaloneWindow() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        wifiMode = "NATIVE";
        setSeparateTask(STOCK);
        OpenHeadUnitPanel panel = show();
        assertTrue(wireless.isEmpty());
        assertTrue(message(panel).contains("отдельно"));
    }

    @Test public void receiverWithoutEmbeddingConsentNeverLaunchesIntoTheMainDisplay() {
        install(false, ActivityInfo.LAUNCH_SINGLE_TASK);
        connected = true;
        OpenHeadUnitPanel panel = show();
        assertEquals(0,screen(panel).getChildCount());
        assertEquals(View.VISIBLE, notice(panel).getVisibility());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    private void setSeparateTask(String className) {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.numRunning = task.numActivities = 1;
        task.baseActivity = task.topActivity = new ComponentName(PKG,className);
        shadowOf((ActivityManager)host.getSystemService(Context.ACTIVITY_SERVICE))
                .setTasks(java.util.Collections.singletonList(task));
    }

    private void installHandoff() {
        handoff = true;
        servicePermission = STACK;
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
    }

    private void clearTasks() {
        shadowOf((ActivityManager)host.getSystemService(Context.ACTIVITY_SERVICE)).setTasks(java.util.Collections.emptyList());
    }

    @Test public void activePhoneMovesFromStandaloneToEmbeddedWithoutAWirelessRestart() {
        installHandoff();
        connected = true;
        autoConfirm = false;
        autoReply = false;
        setSeparateTask(STOCK);
        OpenHeadUnitPanel panel = show();
        assertEquals(java.util.Collections.singletonList(CLAIM), bindActions);
        assertEquals(0, screen(panel).getChildCount());
        connectHost(bindings.get(0));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        assertEquals(0, screen(panel).getChildCount());
        clearTasks();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(201));
        assertEquals(0, screen(panel).getChildCount()); // Wait for onDestroy and release of the old decoder.
        confirmClaim(claimReplies.get(0), true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(201));
        Container next = container(panel);
        surface(next);
        assertEquals(EMBEDDED, next.starts.get(0).getComponent().getClassName());
        assertTrue(wireless.isEmpty());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test public void idleNativeReceiverStartsFromTheTabAfterTheStandaloneHomeCloses() {
        installHandoff();
        wifiMode = "NATIVE";
        setSeparateTask("com.andrerinas.openheadunit.main.MainActivity");
        OpenHeadUnitPanel panel = show();
        assertTrue(wireless.isEmpty());
        clearTasks();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(1, wireless.size());
        assertTrue(wireless.get(0).getBooleanExtra("no_ui", false));
        assertTrue((wireless.get(0).getFlags() & Intent.FLAG_INCLUDE_STOPPED_PACKAGES) != 0);
        assertEquals(0, screen(panel).getChildCount());
        connected = true;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        Container projection = container(panel);
        surface(projection);
        assertEquals(EMBEDDED, projection.starts.get(0).getComponent().getClassName());
        assertEquals(1, wireless.size());
    }

    @Test public void handoffWaitIsBoundedAndAnOldServiceCallbackCannotClaimAnotherVisit() {
        installHandoff();
        autoConfirm = false;
        connected = true;
        OpenHeadUnitPanel panel = show();
        ServiceConnection old = bindings.get(0);
        panel.leaveTab();
        panel.setHostVisible(true);
        panel.setHostActive(true);
        connectHost(old);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(7));
        assertEquals(0, screen(panel).getChildCount());
        assertTrue(message(panel).contains("не передал"));
        assertTrue(wireless.isEmpty());
        assertNull(shadowOf(activity).getNextStartedActivity());
        connectHost(bindings.get(0));
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(notice(panel).getChildAt(1).performClick());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        container(panel);
    }

    @Test public void returningHomeKeepsTheEmbeddedWindowEvenAfterTheFullscreenOneTookOver() {
        installHandoff();
        connected = true;
        OpenHeadUnitPanel panel = show();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(201));
        Container os = container(panel);
        surface(os);
        assertEquals(EMBEDDED, os.starts.get(0).getComponent().getClassName());
        setSeparateTask(EMBEDDED);
        panel.setHostVisible(false);
        panel.setHostVisible(true);
        panel.setHostActive(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(os, container(panel));
        panel.setHostVisible(false);
        // Meanwhile Open HeadUnit raised its full-screen window, which took the decoder.
        setSeparateTask(STOCK);
        panel.setHostVisible(true);
        panel.setHostActive(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(os, container(panel));
        assertTrue(message(panel).contains("Открываем проекцию"));
        // The claim closes the full-screen window; the embedded one resumes and takes the decoder back.
        clearTasks();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(201));
        assertSame(os, container(panel));
        assertEquals(View.GONE, notice(panel).getVisibility());
        assertEquals(1, os.starts.size());
        assertEquals(0, os.releases);
        assertTrue(wireless.isEmpty());
    }

    @Test public void oneContainerServesTabVisitsHomeAndTheNextPhoneSession() {
        installHandoff();
        connected = true;
        OpenHeadUnitPanel panel = show();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(201));
        Container os = container(panel);
        surface(os);
        for (int visit = 0; visit < 3; visit++) {
            panel.leaveTab();                       // another tab of the launcher
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            panel.setHostVisible(true);
            panel.setHostActive(true);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            panel.setHostActive(false);             // another app over the launcher
            panel.setHostVisible(false);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            panel.setHostVisible(true);             // HOME
            panel.setHostActive(true);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertSame(os, container(panel));
            assertEquals(View.GONE, notice(panel).getVisibility());
        }
        // The phone leaves and Open HeadUnit closes its window. The hold keeps the container and its display.
        connected = false;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        windowFinishes(os);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertTrue(message(panel).contains("телефон"));
        assertSame(os, container(panel));
        connected = true;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertSame(os, container(panel));
        assertEquals(2, os.starts.size());
        assertEquals(EMBEDDED, os.starts.get(1).getComponent().getClassName());
        assertEquals(1, os.holds.size());
        assertEquals(0, os.releases);
        assertEquals(View.GONE, notice(panel).getVisibility());
        // Only the launcher itself going away releases it.
        activity.setContentView(new FrameLayout(activity));
        assertEquals(1, os.releases);
    }

    @Test public void windowThatClosedWhileTheTabWasHiddenReopensInTheSameContainer() {
        installHandoff();
        connected = true;
        OpenHeadUnitPanel panel = show();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(201));
        Container os = container(panel);
        surface(os);
        panel.leaveTab();
        // Open HeadUnit gives up a reconnect meanwhile. Without a surface the hold cannot resume yet.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
        panel.setHostVisible(true);
        panel.setHostActive(true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(1, os.starts.size());
        windowFinishes(os);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        assertSame(os, container(panel));
        assertEquals(2, os.starts.size());
        assertEquals(0, os.releases);
        assertEquals(View.GONE, notice(panel).getVisibility());
    }

    @Test public void oldClaimReplyAfterLeavingCannotAuthorizeTheNewHost() {
        installHandoff();
        autoReply = false;
        connected = true;
        OpenHeadUnitPanel panel = show();
        Messenger old = claimReplies.get(0);
        panel.leaveTab();
        panel.setHostVisible(true);
        panel.setHostActive(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(2, claimReplies.size());
        confirmClaim(old, true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(201));
        assertEquals(0, screen(panel).getChildCount());
        confirmClaim(claimReplies.get(1), false);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(201));
        container(panel);
    }

    @Test public void existingSettingsTaskCannotStealTheFullscreen() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        setSeparateTask("com.andrerinas.openheadunit.main.MainActivity");
        connected = true;
        OpenHeadUnitPanel panel = show();
        assertEquals(0, screen(panel).getChildCount());
        assertEquals(View.VISIBLE, notice(panel).getVisibility());
        assertTrue(message(panel).contains("отдельно"));
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test public void unavailableSessionReplyOffersRetryAndDoesNotLaunchAnActivity() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        queryUnavailable = true;
        OpenHeadUnitPanel panel = show();
        assertEquals(0, screen(panel).getChildCount());
        assertTrue(message(panel).contains("не сообщил"));
        assertEquals("Повторить", ((TextView)notice(panel).getChildAt(1)).getText().toString());
        queryUnavailable = false;
        notice(panel).getChildAt(1).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(message(panel).contains("телефон"));
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test public void childClosingBeforeDisconnectReturnsToConnectionControls() {
        servicePermission = STACK;
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        connected = true;
        OpenHeadUnitPanel panel = show();
        Container os = container(panel);
        surface(os);
        assertEquals(1, os.starts.size());
        queryUnavailable = true;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(View.GONE, notice(panel).getVisibility());
        queryUnavailable = false;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        windowFinishes(os);
        assertEquals(0, os.releases);
        connected = false;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(50));
        assertTrue(message(panel).contains("телефон"));
        assertSame(os, container(panel));
        assertEquals(1, bindings.size());
        assertTrue(notice(panel).getChildAt(1).performClick());
        assertTrue(wireless.get(0).getBooleanExtra("no_ui", false));
        connected = true;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertSame(os, container(panel));
        assertEquals(2, os.starts.size());
        assertEquals(0, os.releases);
    }

    @Test public void sessionEndingDuringSurfaceCreationCannotLaunchTheStockWindow() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        connected = true;
        OpenHeadUnitPanel panel = show();
        Container os = container(panel);
        connected = false;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        os.callback.onSurfaceAvailable(os.view);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(os.holds.isEmpty());
        assertTrue(os.starts.isEmpty());
    }

    @Test public void separateTaskAppearingBeforeSurfaceCreationStillBlocksTheLaunch() {
        install(true, ActivityInfo.LAUNCH_SINGLE_TASK);
        connected = true;
        OpenHeadUnitPanel panel = show();
        Container os = container(panel);
        setSeparateTask(STOCK);
        os.callback.onSurfaceAvailable(os.view);
        assertTrue(os.starts.isEmpty());
        assertTrue(message(panel).contains("отдельно"));
    }

    /** Object, not Android6Projection: JUnit reads the test's method signatures outside Robolectric,
     * where the firmware's ActivityView classes do not exist. */
    private Object adapter(int[] events) {
        return new Android6Projection(activity, new ComponentName(PKG, STOCK), new Android6Projection.Listener() {
            public boolean mayStart() { return true; }
            public void started() { events[0]++; }
            public void ended() { events[1]++; }
            public void failed() { events[2]++; }
            public void lost() { events[3]++; }
        });
    }

    @Test public void adapterPutsTheHoldFirstAndOpensEveryWindowInTheSameContainer() {
        int[] events = new int[4];
        Android6Projection projection = (Android6Projection) adapter(events);
        Container os = Shadow.extract(projection.view());
        projection.setActive(true);
        assertTrue(os.holds.isEmpty());
        os.callback.onSurfaceAvailable(os.view);
        assertEquals(1, os.holds.size());
        assertTrue(os.holds.get(0).getComponent().getClassName().equals(ProjectionHoldActivity.class.getName()));
        assertTrue(os.starts.isEmpty()); // The window waits until the hold has resumed.
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, os.starts.size());
        assertEquals(1, events[0]);
        assertTrue(projection.hasWindow());
        projection.setActive(false);
        os.resumeHold();
        assertEquals(1, events[1]);
        assertFalse(projection.hasWindow());
        os.callback.onSurfaceDestroyed(os.view);
        os.callback.onSurfaceAvailable(os.view);
        os.resumeHold(); // The tab shows the empty container again: no window has closed.
        assertEquals(1, events[1]);
        assertEquals(1, os.starts.size());
        projection.setActive(true);
        assertEquals(2, os.starts.size());
        assertEquals(1, os.holds.size());
        assertEquals(2, events[0]);
        // A firmware that drops the container anyway reports it as lost, not as a closed window.
        os.callback.onAllActivitiesComplete(os.view);
        assertEquals(1, events[3]);
        projection.release();
        assertEquals(1, os.releases);
        int token = os.holds.get(0).getIntExtra(ProjectionHoldActivity.EXTRA_TOKEN, 0);
        assertFalse(Android6Projection.holdResumed(token));
        os.callback.onSurfaceAvailable(os.view);
        os.callback.onAllActivitiesComplete(os.view);
        assertArrayEquals(new int[]{2, 1, 0, 1}, events);
    }

    @Test public void refusedHoldStillOpensTheWindowAndAFailedWindowIsReported() {
        int[] events = new int[4];
        Android6Projection projection = (Android6Projection) adapter(events);
        Container os = Shadow.extract(projection.view());
        os.refuseHold = true;
        projection.setActive(true);
        os.callback.onSurfaceAvailable(os.view);
        assertTrue(os.holds.isEmpty());
        assertEquals(1, os.starts.size());
        assertArrayEquals(new int[]{1, 0, 0, 0}, events);
        os.callback.onAllActivitiesComplete(os.view);
        assertArrayEquals(new int[]{1, 0, 0, 1}, events);
        projection.release();

        int[] failing = new int[4];
        Android6Projection broken = (Android6Projection) adapter(failing);
        Container refused = Shadow.extract(broken.view());
        refused.refuseWindow = true;
        broken.setActive(true);
        surface(refused);
        assertEquals(1, refused.holds.size());
        assertFalse(broken.hasWindow());
        assertArrayEquals(new int[]{0, 0, 1, 0}, failing);
        broken.release();
    }

    @Test public void holdThatNeverResumesDelaysTheWindowByThreeSecondsOnly() {
        int[] events = new int[4];
        Android6Projection projection = (Android6Projection) adapter(events);
        Container os = Shadow.extract(projection.view());
        os.autoResumeHold = false; // e.g. Android refused it with a result ActivityView does not throw for
        projection.setActive(true);
        surface(os);
        assertEquals(1, os.holds.size());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Android6Projection.HOLD_WAIT_MS - 1));
        assertTrue(os.starts.isEmpty());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        assertEquals(1, os.starts.size());
        assertArrayEquals(new int[]{1, 0, 0, 0}, events);
        os.callback.onAllActivitiesComplete(os.view);
        assertArrayEquals(new int[]{1, 0, 0, 1}, events);
        projection.release();
    }

    @Test public void holdActivityReportsToItsLiveContainerAndClosesWhenItHasNone() {
        int[] events = new int[4];
        Android6Projection projection = (Android6Projection) adapter(events);
        Container os = Shadow.extract(projection.view());
        os.autoResumeHold = false;
        projection.setActive(true);
        os.callback.onSurfaceAvailable(os.view);
        assertTrue(os.starts.isEmpty());
        org.robolectric.android.controller.ActivityController<ProjectionHoldActivity> hold =
                Robolectric.buildActivity(ProjectionHoldActivity.class, os.holds.get(0)).setup();
        assertFalse(hold.get().isFinishing());
        assertEquals(1, os.starts.size());
        android.view.WindowManager.LayoutParams window = hold.get().getWindow().getAttributes();
        assertEquals(1, window.width);
        assertEquals(1, window.height);
        assertTrue((window.flags & android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        assertTrue((window.flags & android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0);
        hold.pause().resume(); // The window above it finished.
        assertEquals(1, events[1]);
        assertFalse(hold.get().isFinishing());
        projection.release();
        hold.pause().resume();
        assertTrue(hold.get().isFinishing());
    }
}
