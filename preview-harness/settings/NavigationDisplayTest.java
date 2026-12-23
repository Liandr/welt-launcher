package com.welt.launcher;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/**
 * How many virtual displays the navigation tab makes on the launcher's real home screen, with the real
 * manifest. OpenHeadUnitPanelTest puts the panel into a bare activity, so it cannot see Android recreate
 * the home screen: on the car (18.12.2026, 3.6.3) that made 13 of 14 displays. Open HeadUnit turns the
 * system's car mode on with every session and off after it, and the home screen did not declare uiMode.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, qualifiers = "w1080dp-h1580dp-port-mdpi", application = NavigationDisplayTest.Car.class,
        shadows = OpenHeadUnitPanelTest.Container.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class NavigationDisplayTest {
    private static final String PKG = "com.welt.openheadunit";
    private static final String PROJECTION = "com.andrerinas.openheadunit.aap.AapProjectionActivity";
    private static boolean connected;

    /** The application context answers for Open HeadUnit's receiver, as in OpenHeadUnitPanelTest. */
    public static class Car extends Application {
        @Override public void sendOrderedBroadcast(Intent intent, String permission, BroadcastReceiver receiver,
                Handler scheduler, int initialCode, String initialData, Bundle initialExtras) {
            super.sendOrderedBroadcast(intent, null, receiver, scheduler, 0, "{\"ok\":true,\"action\":\""
                    + intent.getAction() + "\",\"connected\":" + connected + ",\"state\":\"x\",\"wifiMode\":\"OFF\"}", null);
        }
    }

    private final List<OpenHeadUnitPanelTest.Container> displays = OpenHeadUnitPanelTest.Container.created;
    private ActivityController<MainActivity> home;

    @Before public void openTheNavigationTab() {
        displays.clear();
        connected = false;
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences(LanguageStartup.PREFERENCES, 0);
        prefs.edit().putString(LanguageStartup.KEY, "ru").putBoolean(LanguageStartup.ASK_KEY, false).commit();
        Lang.set(Lang.RUSSIAN);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        shadowOf(app).grantPermissions("android.permission.MANAGE_ACTIVITY_STACKS", "android.permission.GET_TASKS");
        PackageInfo receiver = new PackageInfo();
        receiver.packageName = PKG;
        receiver.applicationInfo = new ApplicationInfo();
        receiver.applicationInfo.packageName = PKG;
        receiver.applicationInfo.enabled = true;
        ActivityInfo projection = new ActivityInfo();
        projection.name = PROJECTION;
        projection.packageName = projection.taskAffinity = PKG;
        projection.applicationInfo = receiver.applicationInfo;
        projection.flags = 0x80000000; // allowEmbedded
        projection.launchMode = ActivityInfo.LAUNCH_SINGLE_TASK;
        projection.enabled = projection.exported = true;
        receiver.activities = new ActivityInfo[] {projection};
        shadowOf(app.getPackageManager()).installPackage(receiver);
        home = Robolectric.buildActivity(MainActivity.class).setup();
        dashboard().showNavigation();
        idle(2000);
        assertTrue(dashboard().isNavigationSelected());
        assertEquals("No display before a phone is connected", 0, displays.size());
    }

    @After public void closeTheHomeScreen() { home.close(); }

    private DashboardView dashboard() { return ReflectionHelpers.getField(home.get(), "dashboard"); }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private OpenHeadUnitPanelTest.Container last() { return displays.get(displays.size() - 1); }

    private Configuration configuration() { return new Configuration(home.get().getResources().getConfiguration()); }

    /** Open HeadUnit: UiModeManager.enableCarMode(0) once the session is up, disableCarMode(0) after it. */
    private void carMode(boolean on) {
        Configuration next = configuration();
        next.uiMode = (on ? Configuration.UI_MODE_TYPE_CAR : Configuration.UI_MODE_TYPE_NORMAL) | Configuration.UI_MODE_NIGHT_NO;
        change(next);
    }

    /** As on the car: Android recreates the home screen unless its manifest entry covers the change. */
    private void change(Configuration next) {
        MainActivity before = home.get();
        home.configurationChange(next);
        if (home.get() != before) home.visible(); // Robolectric leaves the new screen without its window.
        idle(2500);
    }

    /** The phone connects: the container gets its surface and the window opens in it. */
    private void connect() {
        connected = true;
        idle(2500);
        surface();
    }

    private void surface() {
        OpenHeadUnitPanelTest.Container os = last();
        os.callback.onSurfaceAvailable(os.view);
        idle(1000);
    }

    /** The phone leaves: Open HeadUnit closes its window and Android resumes the hold under it. */
    private void disconnect() {
        connected = false;
        idle(2500);
        last().resumeHold();
        idle(1000);
    }

    private static String log() {
        StringBuilder text = new StringBuilder();
        for (ShadowLog.LogItem line : ShadowLog.getLogsForTag("WeltNavigation")) text.append(line.msg).append('\n');
        return text.toString();
    }

    @Test public void oneConnectionMakesOneDisplayThoughOpenHeadUnitTurnsCarModeOn() {
        MainActivity screen = home.get();
        connect();
        assertEquals(1, last().starts.size());
        carMode(true); // 16:04:58 on the car: 1.1 s after the display was made
        assertEquals("Displays after one connection\n" + log(), 1, displays.size());
        assertSame("The home screen stays", screen, home.get());
        assertEquals(0, last().releases);
        assertEquals("The window is not reopened", 1, last().starts.size());
    }

    /** On the car the home screen runs under its alias: Android reads configChanges from the alias's record. */
    @Test public void thePinnedHomeAliasCoversCarModeToo() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        ActivityInfo pinned = app.getPackageManager().getActivityInfo(
                new ComponentName(app, "com.welt.launcher.PinnedHomeActivity"), PackageManager.GET_DISABLED_COMPONENTS);
        assertTrue(Integer.toHexString(pinned.configChanges), (pinned.configChanges & ActivityInfo.CONFIG_UI_MODE) != 0);
    }

    @Test public void aSeriesOfReconnectionsKeepsTheFirstDisplay() {
        for (int session = 1; session <= 5; session++) {
            connect();
            carMode(true);
            assertEquals("Displays after session " + session + "\n" + log(), 1, displays.size());
            assertEquals(session, last().starts.size());
            disconnect();
            carMode(false);
        }
        assertEquals(1, displays.size());
        assertEquals(1, last().holds.size());
        assertEquals(0, last().releases);
    }

    @Test public void usbDevicesSimAndATurnedScreenKeepTheDisplay() {
        MainActivity screen = home.get();
        connect();
        Configuration next = configuration();
        next.keyboard = Configuration.KEYBOARD_QWERTY;
        next.keyboardHidden = next.hardKeyboardHidden = Configuration.KEYBOARDHIDDEN_NO;
        next.navigation = Configuration.NAVIGATION_DPAD;
        next.touchscreen = Configuration.TOUCHSCREEN_NOTOUCH;
        change(next);
        next = configuration();
        next.mcc = 250;
        next.mnc = 1;
        change(next);
        next = configuration();
        next.orientation = Configuration.ORIENTATION_LANDSCAPE;
        next.screenWidthDp = 1920;
        next.screenHeightDp = 844;
        next.smallestScreenWidthDp = 844;
        next.screenLayout ^= Configuration.SCREENLAYOUT_LONG_YES ^ Configuration.SCREENLAYOUT_LONG_NO;
        change(next);
        assertSame("The home screen stays", screen, home.get());
        assertEquals("Displays\n" + log(), 1, displays.size());
        assertEquals(0, last().releases);
    }

    @Test public void theLogNamesTheReasonOfEveryNewDisplay() {
        connect();
        assertTrue(log(), log().contains("Projection container #"));
        // The driver switches the language of the head unit itself: the one ordinary change left out of the manifest.
        Configuration next = configuration();
        next.setLocale(Locale.GERMANY);
        change(next);
        assertEquals(2, displays.size());
        assertEquals(1, displays.get(0).releases);
        String recreated = "Android recreates the home screen, changed configuration 0x";
        assertTrue(log(), log().contains("released: " + recreated));
        assertTrue(log(), log().contains("; the one before: " + recreated));
        surface();
        // Android removes the container with its window.
        last().callback.onAllActivitiesComplete(last().view);
        idle(1000);
        assertEquals(3, displays.size());
        assertTrue(log(), log().contains("; the one before: Android removed it with its last window"));
        // The tab is switched off in the settings and on again.
        surface();
        dashboard().setNavigationOptions(false);
        assertTrue(log(), log().contains("released: the panel left the home screen"));
        dashboard().setNavigationOptions(true);
        dashboard().showNavigation();
        idle(2500);
        assertEquals(4, displays.size());
        assertTrue(log(), log().contains("; the one before: the panel left the home screen"));
    }
}
