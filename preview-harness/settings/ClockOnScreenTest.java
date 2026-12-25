package com.welt.launcher;

import android.app.Application;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/**
 * What the top bar of WELT SystemUI is told about the launcher's clock, through the real home screen: the value
 * of the provider, and the word sent at each change. That the value agrees with what is drawn, the previews
 * check in every picture (PreviewV2.clockAgrees).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, qualifiers = "w1080dp-h1580dp-port-mdpi")
public class ClockOnScreenTest {
    private final Uri clock = Uri.parse("content://com.welt.launcher.v2.language/clock"),
            language = Uri.parse("content://com.welt.launcher.v2.language/language");
    private final Application app = RuntimeEnvironment.getApplication();
    private final SharedPreferences prefs = app.getSharedPreferences(LanguageStartup.PREFERENCES, 0);
    private final List<ActivityController<MainActivity>> opened = new ArrayList<>();
    /** What a follower reads at each word it gets, in order. */
    private final List<Integer> heard = new ArrayList<>();
    private LanguageProvider provider;

    @Before public void aProcessThatHasJustStarted() {
        ReflectionHelpers.setStaticField(ClockOnScreen.class, "shown", false);
        ReflectionHelpers.setStaticField(ClockOnScreen.class, "reported", false);
        ReflectionHelpers.setStaticField(ClockOnScreen.class, "owner", null);
        prefs.edit().putString(LanguageStartup.KEY, "ru").putBoolean(LanguageStartup.ASK_KEY, false).commit();
        Lang.set(Lang.RUSSIAN);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        provider = Robolectric.buildContentProvider(LanguageProvider.class).create().get();
        assertEquals("The address is the one agreed with WELT SystemUI", clock, LanguageProvider.clockUri(app));
        app.getContentResolver().registerContentObserver(clock, false, new ContentObserver(null) {
            @Override public void onChange(boolean self) { heard.add(read()); }
        });
    }

    @After public void close() {
        for (ActivityController<MainActivity> home : opened) home.close();
    }

    private int read() {
        try (Cursor cursor = provider.query(clock, null, null, null, null)) {
            assertEquals(1, cursor.getCount());
            assertArrayEquals(new String[] {"clock"}, cursor.getColumnNames());
            assertTrue(cursor.moveToFirst());
            return cursor.getInt(cursor.getColumnIndexOrThrow("clock"));
        }
    }

    private MainActivity open() {
        ActivityController<MainActivity> home = Robolectric.buildActivity(MainActivity.class).setup();
        opened.add(home);
        idle();
        return home.get();
    }

    private static DashboardView dashboard(MainActivity home) { return ReflectionHelpers.getField(home, "dashboard"); }

    private static void idle() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2)); }

    /** The value now, and the words since the last time: one for a change, none without it. */
    private void now(String where, int value, Integer... words) {
        idle();
        assertEquals(where, value, read());
        assertEquals(where + ": the new value is told once, and can be read by then", Arrays.asList(words), heard);
        heard.clear();
    }

    private void navigation(DashboardView dashboard, int style) {
        prefs.edit().putInt(DashboardV2.NAV_STYLE_KEY, style).commit();
        dashboard.setNavigationOptions(true);
    }

    private void video(DashboardView dashboard, int style) {
        prefs.edit().putInt(DashboardV2.VIDEO_STYLE_KEY, style).commit();
        dashboard.setVideoOptions(true, "YouTube", "https://m.youtube.com/", true);
    }

    private static void tab(DashboardView dashboard, DashboardV2.Tab tab) {
        DashboardV2.Tab[] tabs = ReflectionHelpers.getField(dashboard, "tabs");
        ReflectionHelpers.callInstanceMethod(dashboard, "changeDetailPage",
                ReflectionHelpers.ClassParameter.from(int.class, Arrays.asList(tabs).indexOf(tab)));
    }

    private static WebView browser(View root) {
        if (root instanceof WebView) return (WebView) root;
        if (root instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
                WebView found = browser(((ViewGroup) root).getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void theClockIsToldWhileTheLauncherShowsIt() {
        now("no launcher yet", 0);
        MainActivity home = open();
        now("the launcher opens on a tab with the clock", 1, 1);
        ActivityController<MainActivity> controller = opened.get(0);
        controller.pause();
        now("a window over the launcher leaves the clock in sight", 1);
        controller.resume();
        now("back from that window", 1);
        controller.pause().stop();
        now("another application is in front", 0, 0);
        controller.start().resume();
        now("the launcher is back", 1, 1);
        for (DashboardV2.Tab tab : new DashboardV2.Tab[] {DashboardV2.Tab.BATTERY, DashboardV2.Tab.STATUS, DashboardV2.Tab.CONTROLS, DashboardV2.Tab.TRIP}) {
            tab(dashboard(home), tab);
            now("every tab without a map has the clock: " + tab, 1);
        }
    }

    @Test public void theMapFollowsItsArrangement() { arrangements(); }

    @Test @Config(qualifiers = "w1920dp-h844dp-land-mdpi")
    public void theMapFollowsItsArrangementInLandscape() { arrangements(); }

    private void arrangements() {
        DashboardView dashboard = dashboard(open());
        now("the trip tab", 1, 1);
        dashboard.showNavigation();
        assertTrue(dashboard.isNavigationSelected());
        now("one line of instruments over the map", 0, 0);
        navigation(dashboard, DashboardV2.NAV_MAP_ONLY);
        now("the map alone", 0);
        navigation(dashboard, DashboardV2.NAV_FULL);
        now("all instruments over the map", 1, 1);
        navigation(dashboard, DashboardV2.NAV_LINE);
        now("the line again", 0, 0);
        opened.get(0).pause().stop();
        now("another application over the line", 0);
        opened.get(0).start().resume();
        now("back to the line", 0);
        tab(dashboard, DashboardV2.Tab.TRIP);
        now("from the map to the trip", 1, 1);
    }

    @Test public void theVideoFollowsItsArrangementAndFullScreen() {
        MainActivity home = open();
        DashboardView dashboard = dashboard(home);
        video(dashboard, DashboardV2.NAV_LINE);
        now("the video tab is switched on, not opened", 1, 1);
        tab(dashboard, DashboardV2.Tab.VIDEO);
        assertTrue(dashboard.isVideoSelected());
        now("one line of instruments over the browser", 0, 0);
        WebChromeClient chrome = shadowOf(browser(dashboard)).getWebChromeClient();
        WebChromeClient.CustomViewCallback done = new WebChromeClient.CustomViewCallback() {
            @Override public void onCustomViewHidden() { }
        };
        chrome.onShowCustomView(new View(home), done);
        now("a full-screen video over the line", 0);
        assertTrue(dashboard.handleBack());
        now("and back to the line", 0);

        video(dashboard, DashboardV2.NAV_FULL);
        now("all instruments over the browser", 1, 1);
        chrome.onShowCustomView(new View(home), done);
        now("a full-screen video covers the clock", 0, 0);
        assertTrue(dashboard.handleBack());
        now("the clock is in sight again", 1, 1);
        chrome.onShowCustomView(new View(home), done);
        now("full screen once more", 0, 0);
        opened.get(0).pause().stop();
        now("leaving the launcher from a full-screen video says nothing new", 0);
        opened.get(0).start().resume();
        now("the video is folded by then", 1, 1);
    }

    /** Android can start a new home screen before the old one stops: the old one must not take the clock away. */
    @Test public void theOldHomeScreenDoesNotTakeTheClockOfTheNewOne() {
        open();
        now("the first home screen", 1, 1);
        open();
        now("the second beside it", 1);
        opened.get(0).pause().stop();
        now("the first one stops", 1);
        opened.get(1).pause().stop();
        now("and the second", 0, 0);
    }

    /** The launcher ended without a word while its clock was on the screen, and comes back over the map. */
    @Test public void theFirstWordOfANewProcessIsSaidEvenWhenItIsNo() {
        prefs.edit().putInt(DashboardV2.NAV_STYLE_KEY, DashboardV2.NAV_LINE).commit();
        android.os.Bundle saved = new android.os.Bundle();
        saved.putBoolean("navigation_selected", true);
        opened.add(Robolectric.buildActivity(MainActivity.class).setup(saved));
        assertTrue(dashboard(opened.get(0).get()).isNavigationSelected());
        now("the map with one line of instruments", 0, 0);
    }

    @Test public void theLanguageIsAnsweredAsBefore() {
        for (String code : new String[] {"ru", "en", "zh"}) {
            prefs.edit().putString(LanguageStartup.KEY, code).commit();
            try (Cursor cursor = provider.query(language, null, null, null, null)) {
                assertArrayEquals(new String[] {"language"}, cursor.getColumnNames());
                assertTrue(cursor.moveToFirst());
                assertEquals(code, cursor.getString(0));
            }
        }
        assertEquals("vnd.android.cursor.item/vnd.com.welt.launcher.language", provider.getType(language));
        assertEquals("vnd.android.cursor.item/vnd.com.welt.launcher.clock", provider.getType(clock));
        Uri other = Uri.parse("content://com.welt.launcher.v2.language/other");
        assertNull(provider.query(other, null, null, null, null));
        assertNull(provider.getType(other));
        assertEquals(Collections.emptyList(), heard);
    }
}
