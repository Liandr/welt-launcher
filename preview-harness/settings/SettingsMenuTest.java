package com.welt.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Switch;

import com.welt.launcher.vehicle.AlertConfig;
import com.welt.launcher.vehicle.Equipment;
import com.welt.launcher.vehicle.VehicleAlertPolicy;
import com.welt.launcher.vehicle.VehicleState;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static android.view.View.MeasureSpec.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {23, 28})
public class SettingsMenuTest {
    @org.junit.Rule public final RussianTexts russianTexts = new RussianTexts();

    @Test public void uninstallWhileHomeIsStoppedRemovesOnlyTheMatchingPins() {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", 0);
        prefs.edit().putString("app_0", "test.maps/.Main")
                .putString("shortcut_art_0", "test.maps/test.maps.Main")
                .putString("shortcut_art_0_png", "cached png")
                .putString("shortcut_art_0_label", "Maps")
                .putString("app_2", "test.maps/test.maps.Other")
                .putString("app_5", "test.radio/.Radio").apply();
        android.content.Intent removed = new android.content.Intent(android.content.Intent.ACTION_PACKAGE_REMOVED,
                android.net.Uri.parse("package:test.maps"));
        ShortcutRemovalReceiver receiver = new ShortcutRemovalReceiver();
        receiver.onReceive(app, removed.putExtra(android.content.Intent.EXTRA_REPLACING, true));
        assertTrue(prefs.contains("app_0"));
        assertTrue(prefs.contains("shortcut_art_0_png"));
        receiver.onReceive(app, removed.putExtra(android.content.Intent.EXTRA_REPLACING, false));
        assertFalse(prefs.contains("app_0"));
        assertFalse(prefs.contains("app_2"));
        assertFalse(prefs.contains("shortcut_art_0"));
        assertFalse(prefs.contains("shortcut_art_0_png"));
        assertFalse(prefs.contains("shortcut_art_0_label"));
        assertEquals("test.radio/.Radio", prefs.getString("app_5", null));
    }

    @Test @Config(sdk = 23)
    public void tappingAnIconAfterUninstallClearsItWithoutOpeningThePicker() {
        Application app = RuntimeEnvironment.getApplication();
        ComponentName maps = new ComponentName("test.maps", "test.maps.Main");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(maps);
        SharedPreferences prefs = app.getSharedPreferences("ui", 0);
        prefs.edit().putString("app_0", maps.flattenToString()).apply();
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            shadowOf(app.getPackageManager()).removePackage(maps.getPackageName());
            shadowOf(app).checkActivities(true);
            assertTrue(prefs.contains("app_0")); // No uninstall broadcast delivered yet.
            home.action("app:0");
            assertFalse(prefs.contains("app_0"));
            assertNull(ShadowDialog.getLatestDialog());
            home.action("app:0");
            assertTrue(ShadowDialog.getLatestDialog().isShowing());
        }
    }
    private static final String[] ACTIONS = {"RANGE", "AVERAGE_WINDOW", "SPEED", "SOUND_ALERTS",
            "BLUETOOTH", "AUTOPLAY", "NETWORK", "ADB", "THEME", "LANGUAGE", "NAVIGATION", "VIDEO", "SHORTCUTS", "CLIMATE_INSET", "PIN_HOME",
            "CLOCK", "SYSTEM", "HELP"};

    @Test @Config(qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void standardHeadUnit() throws Exception { checkScreen(1080, 1580, 0, 2, "standard"); }

    /** The head unit with its screen turned: the bars leave 1920 by 844 to the launcher. */
    @Test @Config(qualifiers = "w1920dp-h844dp-land-mdpi")
    public void turnedHeadUnit() throws Exception { checkScreen(1920, 844, 0, 2, "landscape"); }

    @Test @Config(sdk = 23, qualifiers = "w720dp-h1002dp-port-mdpi")
    public void musicArtworkOpensInstalledPlayerAndDropsItsActionAfterRemoval() {
        Application app = RuntimeEnvironment.getApplication();
        ComponentName music = new ComponentName("com.welt.music", "com.welt.music.MainActivity");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(music);
        IntentFilter launcher = new IntentFilter(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(music, launcher);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            View decor = activity.getWindow().getDecorView();
            ArrayList<View> buttons = new ArrayList<>();
            String description = "Открыть приложение «Музыка»";
            decor.findViewsWithText(buttons, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1, buttons.size());
            View cover = buttons.get(0);
            assertTrue(cover.getWidth() >= 48 && cover.getHeight() >= 48);
            assertTrue(cover.performClick());
            Intent started = shadowOf(activity).getNextStartedActivity();
            assertEquals(music, started.getComponent());
            assertTrue(started.hasCategory(Intent.CATEGORY_LAUNCHER));

            shadowOf(app.getPackageManager()).removeActivity(music);
            shadowOf(app.getPackageManager()).removePackage(music.getPackageName());
            app.sendBroadcast(new Intent(Intent.ACTION_PACKAGE_REMOVED,
                    android.net.Uri.fromParts("package", music.getPackageName(), null)));
            shadowOf(Looper.getMainLooper()).idle();
            buttons.clear();
            decor.findViewsWithText(buttons, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertTrue(buttons.isEmpty());
        }
    }

    @Test @Config(sdk = 28, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void themeSettingSwitchesPaletteAndIsRemembered() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", 0);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertEquals(Theme.DARK, Theme.mode());
            int darkPanel = V2Dialogs.PANEL;
            home.action("settings");
            Dialog menu = ShadowDialog.getLatestDialog();
            assertTrue(menu.getWindow().getDecorView().findViewWithTag(SettingsMenuV2.Item.THEME).performClick());
            assertFalse(menu.isShowing());
            Dialog chooser = ShadowDialog.getLatestDialog();
            assertNotSame(menu, chooser);
            ArrayList<View> choices = new ArrayList<>();
            chooser.getWindow().getDecorView().findViewsWithText(choices, "Тёмная", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, choices.size());
            assertTrue(choices.get(0).isSelected());
            choices.clear();
            chooser.getWindow().getDecorView().findViewsWithText(choices, "Светлая", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, choices.size());
            assertFalse(choices.get(0).isSelected());
            assertTrue(choices.get(0).performClick());
            assertFalse(chooser.isShowing());
            assertEquals(Theme.LIGHT, prefs.getInt(Theme.KEY, -1));
            assertEquals(Theme.LIGHT, Theme.mode());
            assertNotEquals(darkPanel, V2Dialogs.PANEL);
            assertEquals(Theme.get().bgTop, home.getWindow().getStatusBarColor());

            home.action("settings");
            Dialog light = ShadowDialog.getLatestDialog();
            assertTrue(light.isShowing());
            shadowOf(Looper.getMainLooper()).idle();
            Button tile = (Button) light.getWindow().getDecorView().findViewWithTag(SettingsMenuV2.Item.THEME);
            assertEquals(Theme.get().text, tile.getCurrentTextColor());
            Rect frame = new Rect();
            home.findViewById(android.R.id.content).getWindowVisibleDisplayFrame(frame);
            savePreview(light, frame, 1080, 1580, false, "settings-light", "tyres-light");
            light.dismiss();
        } finally {
            Theme.set(Theme.DARK);
            V2Dialogs.applyTheme();
        }
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            // The saved choice is applied again by a newly created home screen.
            assertEquals(Theme.LIGHT, Theme.mode());
        } finally {
            Theme.set(Theme.DARK);
            V2Dialogs.applyTheme();
        }
    }

    @Test @Config(qualifiers = "w720dp-h1002dp-port-mdpi")
    public void shortHeadUnitWithClimate() throws Exception { checkScreen(720, 1002, 120, 2, "compact"); }

    @Test @Config(qualifiers = "w400dp-h640dp-port-mdpi")
    public void narrowWithClimate() throws Exception { checkScreen(400, 640, 120, 1, "narrow"); }

    @Test @Config(qualifiers = "w720dp-h1002dp-port-mdpi")
    public void adbTileRefreshesStatusWithoutClosingMenu() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<SettingsMenuV2.Item> calls = new ArrayList<>();
            SettingsMenuV2 menu = SettingsMenuV2.show(controller.get(), 0, "2.5", calls::add);
            Dialog dialog = layoutDialog();
            Button adb = dialog.getWindow().getDecorView().findViewWithTag(SettingsMenuV2.Item.ADB);
            assertEquals("ADB\nПроверка…", adb.getText().toString());
            assertFalse(adb.isEnabled());
            adb.performClick();
            assertTrue(calls.isEmpty());

            menu.setAdbStatus("Отключён", true);
            assertEquals("ADB\nОтключён", adb.getText().toString());
            assertTrue(adb.isEnabled());
            assertTrue(adb.performClick());
            assertEquals(1, calls.size());
            assertEquals(SettingsMenuV2.Item.ADB, calls.get(0));
            assertTrue(menu.isShowing());

            menu.setAdbStatus("Перезапуск…", false);
            assertEquals("ADB\nПерезапуск…", adb.getText().toString());
            assertFalse(adb.isEnabled());
            menu.setAdbStatus("Запущен", true);
            assertEquals("ADB\nЗапущен", adb.getText().toString());
            assertTrue(adb.isEnabled() && menu.isShowing());

            // The address of the head unit goes into the name of the tile, and leaves it with the network.
            menu.setAdbAddress("198.51.100.181");
            assertEquals("ADB (198.51.100.181)\nЗапущен", adb.getText().toString());
            menu.setAdbStatus("Перезапуск…", false);
            assertEquals("ADB (198.51.100.181)\nПерезапуск…", adb.getText().toString());
            menu.setAdbAddress("203.0.113.1");
            assertEquals("ADB (203.0.113.1)\nПерезапуск…", adb.getText().toString());
            menu.setAdbAddress("");
            assertEquals("ADB\nПерезапуск…", adb.getText().toString());
            menu.setAdbAddress("203.0.113.1");
            menu.setAdbAddress(null);
            assertEquals("ADB\nПерезапуск…", adb.getText().toString());
            assertTrue(menu.isShowing());
            dialog.dismiss();
            assertFalse(menu.isShowing());
        }
    }

    @Test @Config(qualifiers = "w400dp-h640dp-port-mdpi")
    public void alertsRemainIndependentAndValidateBeforeSaving() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        SharedPreferences prefs = activity.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        prefs.edit().putInt("extra_bottom_dp", 120).apply();
        boolean[] allowed = {true};
        V2Dialogs.showSoundAlerts(activity, prefs, Equipment.projectProfile(), () -> allowed[0], new FakeSound());
        Dialog page = layoutDialog();
        View decor = page.getWindow().getDecorView();
        // An alert shares its line with its play button, so positions are compared in the window.
        assertTrue(bounds(label(page, "Голосовые предупреждения о топливе")).bottom
                <= bounds(label(page, "Мало топлива в подогревателе")).top);
        assertTrue(bounds(label(page, "Топливо в подогревателе закончилось")).bottom
                <= bounds(label(page, "Скорость")).top);
        // One speed alert, with the red of the reading that flashes; the two thresholds of 3.6.6 are gone.
        Switch first = decor.findViewWithTag(AlertPreferences.SPEED_ENABLED);
        assertEquals("Превышение скорости", first.getText().toString());
        assertNull(findLabel(page, "Первый порог"));
        assertNull(findLabel(page, "Второй порог"));
        assertFalse(first.isChecked());
        first.performClick();
        assertTrue(AlertPreferences.read(prefs).speedEnabled);
        // Switch handles thumb drags via setChecked without a performClick.
        first.setChecked(false);
        assertFalse(AlertPreferences.read(prefs).speedEnabled);
        first.setChecked(true);
        assertTrue(AlertPreferences.read(prefs).speedEnabled);
        for (String voice : new String[]{AlertPreferences.BATTERY_10, AlertPreferences.BATTERY_20,
                AlertPreferences.TIRES_LOW, AlertPreferences.FUEL_LOW, AlertPreferences.FUEL_EMPTY}) {
            Switch toggle = decor.findViewWithTag(voice);
            assertTrue(toggle.isChecked());
            toggle.performClick();
            assertFalse(prefs.getBoolean(voice, true));
        }
        Button speed = decor.findViewWithTag(AlertPreferences.SPEED_KMH);
        assertEquals("Скорость\n90 км/ч", speed.getText().toString());
        assertTrue(speed.performClick());
        Dialog editor = layoutDialog();
        EditText input = (EditText) findDescription(editor, "Превышение скорости, Скорость, км/ч");
        assertNotNull(label(editor, "От 1 до 300 км/ч"));
        for (String refused : new String[]{"0", "301", ""}) {
            input.setText(refused);
            assertTrue(label(editor, "Сохранить").performClick());
            assertTrue(editor.isShowing());
            assertNotNull(input.getError());
            assertEquals(90, AlertPreferences.read(prefs).speedKmh);
        }
        input.setText("73");
        assertTrue(label(editor, "Сохранить").performClick());
        assertFalse(editor.isShowing());
        assertEquals(73, AlertPreferences.read(prefs).speedKmh);
        assertNotNull(label(page, "Скорость\n73 км/ч"));
        assertTrue(decor.findViewWithTag(AlertPreferences.SPEED_REPEAT).performClick());
        editor = layoutDialog();
        input = (EditText) findDescription(editor, "Превышение скорости, Повтор, с");
        input.setText("0");
        assertTrue(label(editor, "Сохранить").performClick());
        assertTrue(editor.isShowing());
        assertNotNull(input.getError());
        input.setText("42");
        assertTrue(label(editor, "Сохранить").performClick());
        assertEquals(42, AlertPreferences.read(prefs).speedRepeatSeconds);
        assertEquals(73, AlertPreferences.read(prefs).speedKmh);
        allowed[0] = false;
        first.performClick();
        assertTrue(first.isChecked());
        assertTrue(AlertPreferences.read(prefs).speedEnabled);
        page.dismiss();
        V2Dialogs.showSoundAlerts(activity, prefs, Equipment.projectProfile(), () -> true, new FakeSound());
        page = layoutDialog();
        Switch emptyFuel = page.getWindow().getDecorView().findViewWithTag(AlertPreferences.FUEL_EMPTY);
        assertFalse(emptyFuel.isChecked());
        emptyFuel.performClick();
        assertTrue(AlertPreferences.read(prefs).fuelEmpty);
        assertFalse(AlertPreferences.read(prefs).fuelLow);
        page.dismiss();
        V2Dialogs.showSoundAlerts(activity, prefs, null, () -> true, new FakeSound());
        decor = layoutDialog().getWindow().getDecorView();
        assertNull(decor.findViewWithTag(AlertPreferences.TIRES_LOW));
        assertNull(decor.findViewWithTag(AlertPreferences.FUEL_LOW));
        assertNull(decor.findViewWithTag(AlertPreferences.FUEL_EMPTY));
        assertTrue(((Switch) decor.findViewWithTag(AlertPreferences.SPEED_ENABLED)).isChecked());
    }

    /**
     * The one speed alert took the place of two thresholds. A threshold the owner had set up is kept: the
     * second as it was, and the first where it alone was switched on. The tap on the speed and the voice
     * assistant change the same settings as the page.
     */
    @Test
    public void speedAlertKeepsTheOwnersThresholdAndFollowsTapAndVoice() {
        Application app = RuntimeEnvironment.getApplication();
        String first = "sound_alert_first_", second = "sound_alert_second_";
        // Both thresholds were on: the second one stays, with its speed and repeat.
        SharedPreferences both = app.getSharedPreferences("alerts-both", Activity.MODE_PRIVATE);
        both.edit().putBoolean(first + "enabled", true).putInt(first + "kmh", 62).putInt(first + "repeat_s", 20)
                .putBoolean(second + "enabled", true).putInt(second + "kmh", 99).putInt(second + "repeat_s", 7).commit();
        AlertConfig config = AlertPreferences.read(both);
        assertTrue(config.speedEnabled);
        assertEquals(99, config.speedKmh);
        assertEquals(7, config.speedRepeatSeconds);
        assertFalse(both.contains(first + "enabled") || both.contains(first + "kmh") || both.contains(first + "repeat_s"));
        // Only the first was on: the owner keeps the warning at that speed.
        SharedPreferences one = app.getSharedPreferences("alerts-first", Activity.MODE_PRIVATE);
        one.edit().putBoolean(first + "enabled", true).putInt(first + "kmh", 62).putInt(first + "repeat_s", 20)
                .putBoolean(second + "enabled", false).putInt(second + "kmh", 99).commit();
        config = AlertPreferences.read(one);
        assertTrue(config.speedEnabled);
        assertEquals(62, config.speedKmh);
        assertEquals(20, config.speedRepeatSeconds);
        assertEquals(62, AlertPreferences.read(one).speedKmh);
        // The first was on with the speed it had from the start, never written.
        SharedPreferences untouched = app.getSharedPreferences("alerts-default", Activity.MODE_PRIVATE);
        untouched.edit().putBoolean(first + "enabled", true).commit();
        config = AlertPreferences.read(untouched);
        assertTrue(config.speedEnabled);
        assertEquals(60, config.speedKmh);
        assertEquals(15, config.speedRepeatSeconds);
        // Neither was on: the alert is off and the speed of the second threshold waits to be switched on.
        SharedPreferences none = app.getSharedPreferences("alerts-none", Activity.MODE_PRIVATE);
        none.edit().putBoolean(first + "enabled", false).putInt(first + "kmh", 62).putInt(second + "kmh", 99).commit();
        config = AlertPreferences.read(none);
        assertFalse(config.speedEnabled);
        assertEquals(99, config.speedKmh);
        // A new installation.
        SharedPreferences fresh = app.getSharedPreferences("alerts-new", Activity.MODE_PRIVATE);
        config = AlertPreferences.read(fresh);
        assertFalse(config.speedEnabled);
        assertEquals(90, config.speedKmh);
        assertEquals(5, config.speedRepeatSeconds);
        // The tap and "switch the speed limit on / off".
        AlertPreferences.setSpeedEnabled(fresh, true);
        assertTrue(AlertPreferences.read(fresh).speedEnabled);
        assertEquals(90, AlertPreferences.read(fresh).speedKmh);
        AlertPreferences.setSpeedEnabled(fresh, false);
        assertFalse(AlertPreferences.read(fresh).speedEnabled);
        // "Set the speed limit to 110": the speed is kept and the alert is switched on.
        assertTrue(AlertPreferences.setSpeedLimit(fresh, 110));
        config = AlertPreferences.read(fresh);
        assertTrue(config.speedEnabled);
        assertEquals(110, config.speedKmh);
        assertEquals(5, config.speedRepeatSeconds);
        for (int refused : new int[]{0, -5, 301}) {
            assertFalse(AlertPreferences.setSpeedLimit(fresh, refused));
            assertEquals(110, AlertPreferences.read(fresh).speedKmh);
        }
        // A speed out of range, written by an older version or by hand, is not used.
        fresh.edit().putInt(second + "kmh", 900).commit();
        assertEquals(90, AlertPreferences.read(fresh).speedKmh);
    }

    /** The sound of the alerts as the head unit serves it: one loudness, 0 to 30, that the unit may also change itself. */
    private static final class FakeSound implements SoundAlertsEditor.Sound {
        final List<VehicleAlertPolicy.Cue> played = new ArrayList<>();
        int steps = 30, level = 12, sets;
        boolean silent, locked;
        @Override public boolean play(VehicleAlertPolicy.Cue cue) {
            if (silent) return false;
            played.add(cue);
            return true;
        }
        @Override public int maxVolume() { return steps; }
        @Override public int volume() { return level; }
        @Override public void setVolume(int index) {
            assertTrue("Loudness out of range: " + index, index >= 0 && index <= steps);
            sets++;
            if (!locked) level = index;
        }
    }

    @Test @Config(qualifiers = "w720dp-h1002dp-port-mdpi")
    public void alertsCanBeHeardAndTheirLoudnessSet() {
        Application app = RuntimeEnvironment.getApplication();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        SharedPreferences prefs = activity.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        boolean[] allowed = {true};
        FakeSound sound = new FakeSound();
        V2Dialogs.showSoundAlerts(activity, prefs, Equipment.projectProfile(), () -> allowed[0], sound);
        Dialog page = layoutDialog();
        View decor = page.getWindow().getDecorView();

        // Every alert has its own button, in front of its name, large enough for a finger.
        String[] keys = {AlertPreferences.FUEL_LOW, AlertPreferences.FUEL_EMPTY, AlertPreferences.SPEED_ENABLED,
                AlertPreferences.BATTERY_20, AlertPreferences.BATTERY_10, AlertPreferences.TIRES_LOW};
        VehicleAlertPolicy.Cue[] cues = {VehicleAlertPolicy.Cue.FUEL_LOW, VehicleAlertPolicy.Cue.FUEL_EMPTY,
                VehicleAlertPolicy.Cue.SPEED, VehicleAlertPolicy.Cue.BATTERY_20,
                VehicleAlertPolicy.Cue.BATTERY_10, VehicleAlertPolicy.Cue.TIRES};
        assertEquals(VehicleAlertPolicy.Cue.values().length, cues.length);
        for (int i = 0; i < keys.length; i++) {
            View play = decor.findViewWithTag(SoundAlertsEditor.PLAY + keys[i]);
            Switch toggle = decor.findViewWithTag(keys[i]);
            assertNotNull("Play button of " + keys[i], play);
            assertEquals("Прослушать: " + toggle.getText(), play.getContentDescription().toString());
            Rect button = bounds(play), name = bounds(toggle);
            assertTrue("Finger-sized: " + button, button.width() >= 48 && button.height() >= 48);
            assertTrue("In front of the name: " + button + " " + name, button.right <= name.left);
            assertTrue("On the line of the name: " + button + " " + name,
                    Math.abs(button.centerY() - name.centerY()) <= 2);
            boolean was = toggle.isChecked();
            assertTrue(play.performClick());
            assertEquals("Playing an alert does not switch it", was, toggle.isChecked());
            assertEquals(i + 1, sound.played.size());
            assertEquals(cues[i], sound.played.get(i));
        }
        assertNull(org.robolectric.shadows.ShadowToast.getLatestToast());
        sound.silent = true;
        assertTrue(decor.findViewWithTag(SoundAlertsEditor.PLAY + AlertPreferences.TIRES_LOW).performClick());
        assertEquals("Сейчас прослушать нельзя: идёт звонок или лаунчер ещё запускается",
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        sound.silent = false;

        // The loudness is the head unit's own: shown as it is, changed step by step or by the slider.
        SeekBar slider = decor.findViewWithTag(SoundAlertsEditor.VOLUME);
        View quieter = decor.findViewWithTag(SoundAlertsEditor.QUIETER), louder = decor.findViewWithTag(SoundAlertsEditor.LOUDER);
        assertEquals(30, slider.getMax());
        assertEquals(12, slider.getProgress());
        assertNotNull(label(page, "12 из 30"));
        assertEquals("Громкость уведомлений, 12 из 30", slider.getContentDescription().toString());
        assertTrue(label(page, "Громкость уведомлений").getBottom() <= bounds(slider).top + slider.getHeight());
        assertTrue("The loudness comes before the alerts",
                bounds(slider).bottom <= bounds(decor.findViewWithTag(AlertPreferences.FUEL_LOW)).top);
        assertTrue(bounds(quieter).width() >= 48 && bounds(louder).height() >= 48);
        assertTrue(louder.performClick());
        assertEquals(13, sound.level);
        assertEquals(13, slider.getProgress());
        assertNotNull(label(page, "13 из 30"));
        assertTrue(quieter.performClick());
        assertTrue(quieter.performClick());
        assertEquals(11, sound.level);
        assertEquals(11, slider.getProgress());
        SeekBar.OnSeekBarChangeListener drag = shadowOf(slider).getOnSeekBarChangeListener();
        drag.onStartTrackingTouch(slider);
        slider.setProgress(25);
        drag.onProgressChanged(slider, 25, true);
        assertEquals(25, sound.level);
        // The unit reports each step while the finger is still on the slider: the thumb must not jump back.
        sound.level = 24;
        activity.sendBroadcast(new Intent(SoundAlertsEditor.VOLUME_CHANGED));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(25, slider.getProgress());
        sound.level = 25;
        drag.onStopTrackingTouch(slider);
        assertEquals(25, slider.getProgress());
        assertNotNull(label(page, "25 из 30"));

        // The knob of the head unit changes the same loudness while the page is open.
        sound.level = 5;
        activity.sendBroadcast(new Intent(SoundAlertsEditor.VOLUME_CHANGED));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(5, slider.getProgress());
        assertNotNull(label(page, "5 из 30"));

        // Ends of the scale.
        sound.level = 29;
        activity.sendBroadcast(new Intent(SoundAlertsEditor.VOLUME_CHANGED));
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(louder.isEnabled());
        assertTrue(louder.performClick());
        assertEquals(30, sound.level);
        assertFalse(louder.isEnabled());
        assertTrue(quieter.isEnabled());
        sound.level = 0;
        activity.sendBroadcast(new Intent(SoundAlertsEditor.VOLUME_CHANGED));
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(quieter.isEnabled());
        assertNotNull(label(page, "0 из 30"));
        assertTrue(louder.performClick());
        assertEquals(1, sound.level);

        // The head unit refuses a change, as while the rear camera is shown: the page shows what it kept.
        sound.locked = true;
        assertTrue(louder.performClick());
        assertEquals(1, slider.getProgress());
        drag.onStartTrackingTouch(slider);
        slider.setProgress(20);
        drag.onProgressChanged(slider, 20, true);
        drag.onStopTrackingTouch(slider);
        assertEquals(1, slider.getProgress());
        assertNotNull(label(page, "1 из 30"));
        sound.locked = false;

        // On the move nothing on the page acts, and the guard is asked once per touch of the slider.
        int[] asked = {0};
        page.dismiss();
        V2Dialogs.showSoundAlerts(activity, prefs, Equipment.projectProfile(), () -> { asked[0]++; return allowed[0]; }, sound);
        page = layoutDialog();
        decor = page.getWindow().getDecorView();
        slider = decor.findViewWithTag(SoundAlertsEditor.VOLUME);
        drag = shadowOf(slider).getOnSeekBarChangeListener();
        allowed[0] = false;
        int sets = sound.sets, played = sound.played.size();
        assertTrue(decor.findViewWithTag(SoundAlertsEditor.LOUDER).performClick());
        assertTrue(decor.findViewWithTag(SoundAlertsEditor.PLAY + AlertPreferences.BATTERY_10).performClick());
        assertEquals(2, asked[0]);
        drag.onStartTrackingTouch(slider);
        for (int step = 2; step <= 9; step++) {
            slider.setProgress(step);
            drag.onProgressChanged(slider, step, true);
        }
        drag.onStopTrackingTouch(slider);
        assertEquals("One question per touch", 3, asked[0]);
        assertEquals(sets, sound.sets);
        assertEquals(played, sound.played.size());
        assertEquals(1, sound.level);
        assertEquals(1, slider.getProgress());
        assertNotNull(label(page, "1 из 30"));

        // The page stops listening to the head unit when it closes.
        assertTrue(shadowOf(app).hasReceiverForIntent(new Intent(SoundAlertsEditor.VOLUME_CHANGED)));
        page.dismiss();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(shadowOf(app).hasReceiverForIntent(new Intent(SoundAlertsEditor.VOLUME_CHANGED)));

        // A device whose channel cannot be set shows the alerts without the loudness.
        sound.steps = 0;
        V2Dialogs.showSoundAlerts(activity, prefs, null, () -> true, sound);
        page = layoutDialog();
        decor = page.getWindow().getDecorView();
        assertNull(decor.findViewWithTag(SoundAlertsEditor.VOLUME));
        assertNull(findLabel(page, "Громкость уведомлений"));
        assertNotNull(decor.findViewWithTag(SoundAlertsEditor.PLAY + AlertPreferences.BATTERY_10));
        assertNull(decor.findViewWithTag(SoundAlertsEditor.PLAY + AlertPreferences.TIRES_LOW));
        assertEquals(0, label(page, "Скорость").getPaddingTop());
        page.dismiss();
    }

    @Test @Config(sdk = 28, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void soundAlertsPreview() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Settings.Global.putString(app.getContentResolver(), "ntp_server", "127.0.0.1");
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            SharedPreferences prefs = home.getSharedPreferences("ui", Activity.MODE_PRIVATE);
            FakeSound sound = new FakeSound();
            sound.level = 22;
            V2Dialogs.showSoundAlerts(home, prefs, Equipment.projectProfile(), () -> true, sound);
            Dialog page = layoutDialog();
            View decor = page.getWindow().getDecorView();
            assertTrue("The page fits the launcher area: " + decor.getWidth() + "x" + decor.getHeight(),
                    decor.getWidth() >= 700 && decor.getHeight() <= 1580);
            for (String name : new String[]{"Громкость уведомлений", "22 из 30", "Скорость", "Состояние автомобиля"}) {
                assertTextFits(label(page, name));
            }
            Rect frame = new Rect();
            home.findViewById(android.R.id.content).getWindowVisibleDisplayFrame(frame);
            savePreview(page, frame, 1080, 1580, false, "settings-sound");
            page.dismiss();
        }
    }

    @Test @Config(qualifiers = "w720dp-h1002dp-port-mdpi")
    public void saveAndCancelClockCorrectionFromHome() {
        Application app = RuntimeEnvironment.getApplication();
        Settings.Global.putString(app.getContentResolver(), "ntp_server", "127.0.0.1");
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            SharedPreferences prefs = activity.getSharedPreferences("ui", Activity.MODE_PRIVATE);
            assertFalse(prefs.contains("clock_offset_minutes"));
            Dialog clock = openClock(activity);
            assertNotNull(label(clock, "0 мин"));
            Switch gps = (Switch) label(clock, "Синхронизация времени по GPS");
            assertTrue(gps.isChecked());
            assertNull(findLabel(clock, "Сверить с телефоном"));
            gps.setChecked(false);
            assertFalse(GpsClockMonitor.isEnabled(prefs));
            SeekBar slider = (SeekBar) findDescription(clock, "Поправка часов, 0 мин");
            assertEquals(120, slider.getMax());
            assertEquals(60, slider.getProgress());
            slider.setProgress(1);
            assertTrue(label(clock, "−").performClick());
            assertNotNull(label(clock, "−60 мин"));
            assertFalse(label(clock, "−").isEnabled());
            assertFalse(prefs.contains("clock_offset_minutes"));
            assertTrue(label(clock, "Сохранить").performClick());
            assertFalse(clock.isShowing());
            assertEquals(-60, prefs.getInt("clock_offset_minutes", 0));

            clock = openClock(activity);
            assertFalse(((Switch) label(clock, "Синхронизация времени по GPS")).isChecked());
            slider = (SeekBar) findDescription(clock, "Поправка часов, −60 мин");
            slider.setProgress(119);
            assertTrue(label(clock, "+").performClick());
            assertNotNull(label(clock, "+60 мин"));
            assertFalse(label(clock, "+").isEnabled());
            assertTrue(findDescription(clock, "Закрыть").performClick());
            assertFalse(clock.isShowing());
            assertEquals(-60, prefs.getInt("clock_offset_minutes", 0));

            clock = openClock(activity);
            slider = (SeekBar) findDescription(clock, "Поправка часов, −60 мин");
            slider.setProgress(120);
            assertTrue(label(clock, "Сохранить").performClick());
            assertEquals(60, prefs.getInt("clock_offset_minutes", 0));
            clock = openClock(activity);
            assertNotNull(label(clock, "+60 мин"));
            ((Switch) label(clock, "Синхронизация времени по GPS")).setChecked(true);
            assertTrue(GpsClockMonitor.isEnabled(prefs));
            clock.onBackPressed();
            assertFalse(clock.isShowing());
        }
    }

    private static Dialog openClock(MainActivity activity) {
        activity.action("settings");
        Dialog menu = layoutDialog();
        Button setting = menu.getWindow().getDecorView().findViewWithTag(SettingsMenuV2.Item.CLOCK);
        assertTrue(setting.performClick());
        assertFalse(menu.isShowing());
        Dialog clock = layoutDialog();
        assertNotNull(label(clock, "Коррекция часов"));
        return clock;
    }

    @Test @Config(sdk = 23, qualifiers = "w720dp-h1002dp-port-mdpi")
    public void navigationTabIsSwitchedInSettingsAndAlwaysShowsOpenHeadUnit() {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertNotNull(navigationTab(home));
            Dialog options = openNavigation(home);
            assertTrue(((Switch) label(options, "Показывать вкладку")).isChecked());
            // The tab has one source; there is nothing to choose it from.
            assertNull(findLabel(options, "Waze"));
            assertNull(findLabel(options, "Open HeadUnit"));
            assertNull(findLabel(options, "Приложение во вкладке"));
            assertTextFits(label(options, "Во вкладке работает Open HeadUnit: Android Auto с телефона."));
            Switch visibility = (Switch) label(options, "Показывать вкладку");
            visibility.performClick();
            assertFalse(visibility.isChecked());
            options.onBackPressed();
            assertNull(navigationTab(home));
            assertFalse(NavigationPreferences.isEnabled(prefs));
        }
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertNull(navigationTab(home));
            Dialog options = openNavigation(home);
            Switch visibility = (Switch) label(options, "Показывать вкладку");
            visibility.performClick();
            assertTrue(visibility.isChecked());
            options.onBackPressed();
            assertNotNull(navigationTab(home));
            assertTrue(NavigationPreferences.isEnabled(prefs));
        }
        // A launcher that had Waze chosen before the update shows Open HeadUnit, with no choice left over.
        prefs.edit().putString("navigation_source", "waze").apply();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertTrue(navigationTab(home).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            assertNotNull("The old choice of Waze opens Open HeadUnit", panel(home.getWindow().getDecorView(), OpenHeadUnitPanel.class));
            Dialog options = openNavigation(home);
            assertNull(findLabel(options, "Waze"));
            options.onBackPressed();
        }
    }

    private static <T extends View> T panel(View root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            T found = panel(group.getChildAt(i), type);
            if (found != null) return found;
        }
        return null;
    }

    @Test @Config(sdk = 23, qualifiers = "w720dp-h1002dp-port-mdpi")
    public void clusterMapSwitchComesWithTheDisplayBrokerAndIsRemembered() {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        String name = "Карта при запуске Android Auto";
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            Dialog options = openNavigation(controller.get());
            assertNull("No option on a device without the cluster's display broker", findLabel(options, name));
            options.onBackPressed();
        }
        android.content.pm.PackageInfo broker = new android.content.pm.PackageInfo();
        broker.packageName = "com.wm.multidisplay";
        shadowOf(app.getPackageManager()).installPackage(broker);
        try {
            assertTrue("On unless switched off", ClusterMapSwitch.isEnabled(prefs));
            try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
                Dialog options = openNavigation(controller.get());
                Switch map = (Switch) label(options, name);
                assertTrue(map.isChecked());
                assertTextFits(map);
                assertNotNull(label(options, "Приборная панель"));
                map.performClick();
                assertFalse(map.isChecked());
                assertFalse(ClusterMapSwitch.isEnabled(prefs));
                // The cluster option does not depend on the launcher's own navigation tab.
                ((Switch) label(options, "Показывать вкладку")).performClick();
                assertFalse(NavigationPreferences.isEnabled(prefs));
                assertTrue(label(options, name).isShown());
                options.onBackPressed();
            }
            try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
                Dialog options = openNavigation(controller.get());
                Switch map = (Switch) label(options, name);
                assertFalse("The choice is remembered", map.isChecked());
                map.performClick();
                assertTrue(map.isChecked() && ClusterMapSwitch.isEnabled(prefs));
                options.onBackPressed();
            }
        } finally {
            shadowOf(app.getPackageManager()).removePackage("com.wm.multidisplay");
        }
    }

    @Test @Config(qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void navigationArrangementIsChosenInSettingsAndReachesTheDashboard() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertEquals(DashboardV2.NAV_LINE, NavigationPreferences.layout(prefs));
            assertEquals(DashboardV2.NAV_LINE, dashboardStyle(home));
            Dialog options = openNavigation(home);
            for (String name : NavigationPreferences.LAYOUT_LABELS) assertNotNull(label(options, name));
            assertTrue(((RadioButton) label(options, "Карта и ярлыки")).isChecked());
            assertTrue(label(options, "Только карта").performClick());
            assertTrue(((RadioButton) label(options, "Только карта")).isChecked());
            assertFalse(((RadioButton) label(options, "Карта и ярлыки")).isChecked());
            assertEquals(DashboardV2.NAV_MAP_ONLY, prefs.getInt(DashboardV2.NAV_STYLE_KEY, -1));
            assertEquals(DashboardV2.NAV_MAP_ONLY, dashboardStyle(home));
            assertTrue(label(options, "Все приборы").performClick());
            assertEquals(DashboardV2.NAV_FULL, NavigationPreferences.layout(prefs));
            assertEquals(DashboardV2.NAV_FULL, dashboardStyle(home));
            assertTrue(((RadioButton) label(options, "Все приборы")).isChecked());
            assertFalse(((RadioButton) label(options, "Только карта")).isChecked());
            assertFalse(((RadioButton) label(options, "Карта и ярлыки")).isChecked());
            assertNotNull(label(options, NavigationPreferences.LAYOUT_HINTS[DashboardV2.NAV_FULL]));
            // The arrangement of the map is not the arrangement of the video tab.
            assertEquals(DashboardV2.NAV_LINE, VideoPreferences.layout(prefs));
            // Hiding the tab hides the arrangement and keeps the choice.
            Switch visibility = (Switch) label(options, "Показывать вкладку");
            visibility.performClick();
            assertNull(findLabel(options, "Все приборы"));
            assertNull(findLabel(options, "Вид экрана навигации"));
            visibility.performClick();
            assertTrue(((RadioButton) label(options, "Все приборы")).isChecked());
            assertNotNull(label(options, "Вид экрана навигации"));
            assertEquals(DashboardV2.NAV_FULL, NavigationPreferences.layout(prefs));
            options.onBackPressed();
        }
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertEquals(DashboardV2.NAV_FULL, dashboardStyle(home));
            Dialog options = openNavigation(home);
            assertTrue(((RadioButton) label(options, "Все приборы")).isChecked());
            assertFalse(((RadioButton) label(options, "Карта и ярлыки")).isChecked());
            assertNotNull(label(options, NavigationPreferences.LAYOUT_HINTS[DashboardV2.NAV_FULL]));
            View decor = options.getWindow().getDecorView();
            assertTrue("The navigation settings fit the launcher area: " + decor.getWidth() + "x" + decor.getHeight(),
                    decor.getWidth() >= 700 && decor.getHeight() >= 380 && decor.getHeight() <= 1580);
            for (String name : NavigationPreferences.LAYOUT_LABELS) assertTextFits(label(options, name));
            Rect frame = new Rect();
            home.findViewById(android.R.id.content).getWindowVisibleDisplayFrame(frame);
            // The test runs on API 23 and 28; only the newer runtime can paint real pixels.
            if (android.os.Build.VERSION.SDK_INT >= 28) savePreview(options, frame, 1080, 1580, false, "settings-navigation");
            assertTrue(label(options, "Карта и ярлыки").performClick());
            assertEquals(DashboardV2.NAV_LINE, dashboardStyle(home));
            options.onBackPressed();
        }
        // An unknown stored value falls back to the default arrangement.
        prefs.edit().putInt(DashboardV2.NAV_STYLE_KEY, 7).apply();
        assertEquals(DashboardV2.NAV_LINE, NavigationPreferences.layout(prefs));
    }

    private static int dashboardStyle(MainActivity home) throws Exception {
        java.lang.reflect.Field dashboard = MainActivity.class.getDeclaredField("dashboard");
        dashboard.setAccessible(true);
        java.lang.reflect.Field v2 = DashboardView.class.getDeclaredField("v2");
        v2.setAccessible(true);
        return ((DashboardV2) v2.get(dashboard.get(home))).navigationStyle;
    }

    private static Dialog openNavigation(MainActivity home) { return openSetting(home, SettingsMenuV2.Item.NAVIGATION); }

    /**
     * The head unit draws a system toast in two lines and cuts the rest: on the car, 13.12.2026, the refusal of the
     * ADB button ended at "…не завершается. П…". The launcher's notice has a plate of its own with the whole text.
     */
    @Test @Config(sdk = 28, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void noticeShowsTheWholeMessage() throws Exception {
        checkNotice(1080);
    }

    @Test @Config(sdk = 28, qualifiers = "w1920dp-h844dp-land-mdpi")
    public void noticeShowsTheWholeMessageOnTheTurnedScreen() throws Exception {
        checkNotice(1920);
    }

    /** Letters are measured for real from API 26 on, so the notice is laid out there. */
    private static void checkNotice(int screen) throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        assertEquals(screen, activity.getResources().getDisplayMetrics().widthPixels);
        String[] texts = {
                SystemControls.stuckReason("D"), SystemControls.stuckReason(""),
                "Сейчас прослушать нельзя: идёт звонок или лаунчер ещё запускается",
                "Закрепление снято. Выберите главный экран в настройках Android.",
                ScreenRotationRule.POWER_OFF, ScreenRotationRule.NO_DATA};
        for (String text : texts) {
            org.robolectric.shadows.ShadowToast.reset();
            Notice.show(activity, text);
            android.widget.Toast toast = org.robolectric.shadows.ShadowToast.getLatestToast();
            assertNotNull(text, toast);
            assertEquals(text, org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertEquals("A text this long stays for the long time: " + text,
                    text.length() > Notice.SHORT_TEXT ? android.widget.Toast.LENGTH_LONG : android.widget.Toast.LENGTH_SHORT,
                    toast.getDuration());
            TextView plate = (TextView) toast.getView();
            plate.measure(makeMeasureSpec(screen, AT_MOST), makeMeasureSpec(0, UNSPECIFIED));
            plate.layout(0, 0, plate.getMeasuredWidth(), plate.getMeasuredHeight());
            assertEquals(text, plate.getText().toString());
            assertTextFits(plate);
            assertTrue("Clear of the screen edges: " + plate.getWidth(), plate.getWidth() <= Math.min(900, screen - 96));
            assertTrue("Large enough to read at arm's length", plate.getTextSize() >= 26);
        }
        Notice.show(activity, SystemControls.stuckReason("D"));
        TextView longest = (TextView) org.robolectric.shadows.ShadowToast.getLatestToast().getView();
        longest.measure(makeMeasureSpec(screen, AT_MOST), makeMeasureSpec(0, UNSPECIFIED));
        longest.layout(0, 0, longest.getMeasuredWidth(), longest.getMeasuredHeight());
        System.out.printf("notice %d: %d letters, %d lines, plate %dx%d, text %.0f px wide%n", screen,
                longest.length(), longest.getLineCount(), longest.getWidth(), longest.getHeight(),
                longest.getPaint().measureText(longest.getText().toString()));
        // The firmware's toast holds two lines of 36 px in at most 708 px; this text takes more than that.
        assertTrue("Longer than the system toast holds", longest.getPaint().measureText(longest.getText().toString())
                * 36 / longest.getTextSize() > 2 * 708);
        assertTrue("So it takes more lines here: " + longest.getLineCount(), longest.getLineCount() >= 3);
        assertTextFits(longest);
        Bitmap bitmap = Bitmap.createBitmap(longest.getWidth() + 48, longest.getHeight() + 48, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Theme.get().light ? 0xffdfe6ee : 0xff0b1420);
        canvas.translate(24, 24);
        longest.draw(canvas);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png));
        java.nio.file.Files.write(new File(System.getProperty("settings.dist"),
                "preview-v2-notice" + (screen > 1080 ? "-landscape" : "") + ".png").toPath(), png.toByteArray());
        Notice.show(activity, "Настройки недоступны");
        android.widget.Toast brief = org.robolectric.shadows.ShadowToast.getLatestToast();
        assertEquals(android.widget.Toast.LENGTH_SHORT, brief.getDuration());
        TextView line = (TextView) brief.getView();
        line.measure(makeMeasureSpec(screen, AT_MOST), makeMeasureSpec(0, UNSPECIFIED));
        assertEquals(1, line.getLineCount());
        org.robolectric.shadows.ShadowToast.reset();
        Notice.show(activity, "");
        Notice.show(activity, null);
        Notice.show(null, "Нет окна");
        assertNull("Nothing to say, nothing shown", org.robolectric.shadows.ShadowToast.getLatestToast());
    }

    /** A refusal of the ADB button says what to do next, so it waits for a tap over the open menu. */
    @Test @Config(sdk = 23, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void adbRefusalWaitsForATap() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            // Off the head unit the button is disabled, so the answer of the ADB control is handed over directly.
            java.lang.reflect.Method result = MainActivity.class.getDeclaredMethod("showAdbResult", String.class);
            result.setAccessible(true);
            String refusal = SystemControls.stuckReason("D");
            home.action("settings");
            Dialog menu = layoutDialog();
            org.robolectric.shadows.ShadowToast.reset();
            result.invoke(home, refusal);
            Dialog answer = layoutDialog();
            assertNotSame("The refusal has a window of its own", menu, answer);
            assertTrue(answer.isShowing());
            assertTrue("The menu stays open under it", menu.isShowing());
            TextView message = (TextView) answer.findViewById(android.R.id.message);
            assertEquals(refusal, message.getText().toString());
            assertTextFits(message);
            Button close = (Button) answer.findViewById(android.R.id.button1);
            assertEquals("Понятно", close.getText().toString());
            assertNull("It does not pass by as a notice", org.robolectric.shadows.ShadowToast.getLatestToast());
            assertTrue(close.performClick());
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(answer.isShowing());
            assertTrue(menu.isShowing());

            // The answer of a late command finds the menu closed: it passes by, whole, and opens no window.
            menu.dismiss();
            shadowOf(Looper.getMainLooper()).idle();
            result.invoke(home, refusal);
            shadowOf(Looper.getMainLooper()).idle();
            assertSame(answer, ShadowDialog.getLatestDialog());
            assertEquals(refusal, org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertEquals(refusal, ((TextView) org.robolectric.shadows.ShadowToast.getLatestToast().getView()).getText().toString());
        }
    }

    private static Dialog openSetting(MainActivity home, SettingsMenuV2.Item setting) {
        home.action("settings");
        Dialog menu = layoutDialog();
        View item = menu.getWindow().getDecorView().findViewWithTag(setting);
        assertTrue(item.performClick());
        assertFalse(menu.isShowing());
        return layoutDialog();
    }

    /** Touch targets of the dashboard with exactly this accessible name. */
    private static ArrayList<View> homeTargets(MainActivity home, String description) {
        ArrayList<View> found = new ArrayList<>(), exact = new ArrayList<>();
        home.getWindow().getDecorView().findViewsWithText(found, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View view : found) {
            if (view.getVisibility() == View.VISIBLE && description.contentEquals(view.getContentDescription())) exact.add(view);
        }
        return exact;
    }

    private static android.webkit.WebView homeBrowser(View root) {
        if (root instanceof android.webkit.WebView) return (android.webkit.WebView) root;
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            android.webkit.WebView found = homeBrowser(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    @Test @Config(sdk = 23, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void videoTabIsSwitchedOnInSettingsAndOpensTheChosenSite() {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        String show = "Показывать вкладку «Видео»", hide = "Скрывать изображение в движении";
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertTrue("No video tab until it is switched on", homeTargets(home, "Видео").isEmpty());
            assertFalse(VideoPreferences.isEnabled(prefs));
            Dialog options = openSetting(home, SettingsMenuV2.Item.VIDEO);
            Switch visibility = (Switch) label(options, show);
            assertFalse(visibility.isChecked());
            assertTextFits(visibility);
            assertNull("The site is chosen once the tab is on", findLabel(options, "YouTube"));
            visibility.performClick();
            options = layoutDialog();
            assertTrue(visibility.isChecked() && VideoPreferences.isEnabled(prefs));
            assertEquals("The tab appears at once", 1, homeTargets(home, "Видео").size());
            for (String site : new String[]{"YouTube", "RUTUBE", "VK Видео", "Свой адрес"}) {
                RadioButton choice = (RadioButton) label(options, site);
                assertTrue(site, choice.isShown());
                assertTextFits(choice);
                assertEquals(site, site.equals("YouTube"), choice.isChecked());
            }
            assertEquals("https://m.youtube.com/", VideoPreferences.startUrl(prefs));
            assertTrue(label(options, "RUTUBE").performClick());
            assertEquals("https://rutube.ru/", VideoPreferences.startUrl(prefs));
            assertTrue(label(options, "VK Видео").performClick());
            assertEquals("https://vkvideo.ru/", VideoPreferences.startUrl(prefs));

            assertNull("The address field belongs to the own site", findLabel(options, "Сохранить"));
            assertTrue(label(options, "Свой адрес").performClick());
            options = layoutDialog();
            EditText address = (EditText) findDescription(options, "Адрес своего сайта");
            assertTrue(address.isShown() && address.getHeight() >= 48);
            assertEquals(VideoSites.CUSTOM, VideoPreferences.site(prefs));
            assertNull("Nothing to open until an address is typed", VideoPreferences.startUrl(prefs));
            Button save = (Button) label(options, "Сохранить");
            for (String bad : new String[]{"", "javascript:alert(1)", "file:///sdcard/a.html", "intent://x#Intent;end", "no spaces.ru"}) {
                address.setText(bad);
                assertTrue(save.performClick());
                assertNotNull("refused: " + bad, address.getError());
                assertEquals("", VideoPreferences.customUrl(prefs));
            }
            address.setText("  Example.com/tv ");
            assertTrue(save.performClick());
            assertNull(address.getError());
            assertEquals("https://example.com/tv", VideoPreferences.customUrl(prefs));
            assertEquals("https://example.com/tv", address.getText().toString());
            assertEquals("https://example.com/tv", VideoPreferences.startUrl(prefs));
            assertEquals("example.com", VideoPreferences.title(prefs));
            options = layoutDialog();
            assertNotNull(label(options, "Вкладка откроет https://example.com/tv"));

            Switch curtain = (Switch) label(options, hide);
            assertTrue("The picture hides in motion unless switched off", curtain.isChecked() && VideoPreferences.hidesInMotion(prefs));
            assertTextFits(curtain);
            curtain.performClick();
            assertFalse(curtain.isChecked() || VideoPreferences.hidesInMotion(prefs));
            curtain.performClick();
            assertTrue(VideoPreferences.hidesInMotion(prefs));
            options.onBackPressed();

            assertNull("The browser starts with the tab, not with the setting", homeBrowser(home.getWindow().getDecorView()));
            assertTrue(homeTargets(home, "Видео").get(0).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            android.webkit.WebView web = homeBrowser(home.getWindow().getDecorView());
            assertNotNull("Opening the tab starts the browser", web);
            assertEquals("https://example.com/tv", shadowOf(web).getLastLoadedUrl());

            // The gear above the page leads to the same settings.
            ArrayList<View> gear = new ArrayList<>();
            home.getWindow().getDecorView().findViewsWithText(gear, "Настройки видео", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1, gear.size());
            assertTrue(gear.get(0).performClick());
            Dialog again = layoutDialog();
            assertTrue(((RadioButton) label(again, "Свой адрес")).isChecked());
            assertTrue(label(again, "YouTube").performClick());
            assertEquals("A new site opens in the tab that is already open", "https://m.youtube.com/", shadowOf(web).getLastLoadedUrl());
            assertEquals("The typed address is kept for later", "https://example.com/tv", VideoPreferences.customUrl(prefs));
            ((Switch) label(again, show)).performClick();
            again.onBackPressed();
            assertTrue("Switching the tab off removes it", homeTargets(home, "Видео").isEmpty());
            assertNull(homeBrowser(home.getWindow().getDecorView()));
            assertTrue(shadowOf(web).wasDestroyCalled());
        }
        prefs.edit().putBoolean(VideoPreferences.ENABLED, true).putString(VideoPreferences.SITE, VideoSites.RUTUBE).apply();
        android.webkit.WebView left;
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertEquals("The tab is back after a restart", 1, homeTargets(home, "Видео").size());
            Dialog options = openSetting(home, SettingsMenuV2.Item.VIDEO);
            assertTrue(((Switch) label(options, show)).isChecked());
            assertTrue(((RadioButton) label(options, "RUTUBE")).isChecked());
            options.onBackPressed();
            assertTrue(homeTargets(home, "Видео").get(0).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            left = homeBrowser(home.getWindow().getDecorView());
            assertEquals("https://rutube.ru/", shadowOf(left).getLastLoadedUrl());
            assertFalse(shadowOf(left).wasDestroyCalled());
        }
        assertTrue("A page does not outlive the launcher's screen", shadowOf(left).wasDestroyCalled());
    }

    private static VideoPanel videoPanel(View root) { return panel(root, VideoPanel.class); }

    private static Object dashboardField(MainActivity home, String name) throws Exception {
        java.lang.reflect.Field dashboard = MainActivity.class.getDeclaredField("dashboard");
        dashboard.setAccessible(true);
        java.lang.reflect.Field field = DashboardView.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(dashboard.get(home));
    }

    @Test @Config(qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void videoArrangementIsChosenInSettingsAndReachesTheDashboard() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        String heading = "Вид экрана видео";
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            Dialog options = openSetting(home, SettingsMenuV2.Item.VIDEO);
            assertNull("The arrangement is chosen once the tab is on", findLabel(options, heading));
            ((Switch) label(options, "Показывать вкладку «Видео»")).performClick();
            options = layoutDialog();
            assertNotNull(label(options, heading));
            assertEquals(DashboardV2.NAV_LINE, VideoPreferences.layout(prefs));
            assertEquals(DashboardV2.NAV_LINE, dashboardField(home, "videoStyle"));
            for (String name : VideoPreferences.LAYOUT_LABELS) assertTextFits(label(options, name));
            assertTrue(((RadioButton) label(options, "Видео и ярлыки")).isChecked());
            assertNotNull(label(options, VideoPreferences.LAYOUT_HINTS[DashboardV2.NAV_LINE]));
            assertTrue(label(options, "Только видео").performClick());
            assertTrue(((RadioButton) label(options, "Только видео")).isChecked());
            assertFalse(((RadioButton) label(options, "Видео и ярлыки")).isChecked());
            assertEquals(DashboardV2.NAV_MAP_ONLY, prefs.getInt(DashboardV2.VIDEO_STYLE_KEY, -1));
            assertEquals(DashboardV2.NAV_MAP_ONLY, dashboardField(home, "videoStyle"));
            assertNotNull(label(options, VideoPreferences.LAYOUT_HINTS[DashboardV2.NAV_MAP_ONLY]));
            assertTrue(label(options, "Все приборы").performClick());
            assertEquals(DashboardV2.NAV_FULL, VideoPreferences.layout(prefs));
            assertEquals(DashboardV2.NAV_FULL, dashboardField(home, "videoStyle"));
            assertTextFits(label(options, VideoPreferences.LAYOUT_HINTS[DashboardV2.NAV_FULL]));
            // The site and the arrangement are separate choices.
            assertTrue(((RadioButton) label(options, "YouTube")).isChecked());
            assertEquals("The arrangement of the map stays as it was", DashboardV2.NAV_LINE, NavigationPreferences.layout(prefs));
            assertEquals(DashboardV2.NAV_LINE, dashboardStyle(home));
            assertNull("No word about turning the screen on a device that has no drive for it",
                    findLabel(options, VideoPreferences.LAYOUT_NOTE));
            options.onBackPressed();

            // On the tab the dashboard is laid out as chosen: with every instrument above the page.
            assertTrue(homeTargets(home, "Видео").get(0).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            View screen = home.getWindow().getDecorView();
            screen.measure(makeMeasureSpec(screen.getWidth(), EXACTLY), makeMeasureSpec(screen.getHeight(), EXACTLY));
            screen.layout(0, 0, screen.getWidth(), screen.getHeight());
            VideoPanel page = videoPanel(screen);
            int fullTop = bounds(page).top, fullHeight = page.getHeight();
            assertEquals("The shortcuts stay under the page", 8, homeTargets(home, "Добавить; удерживайте для замены").size());

            Dialog again = openSetting(home, SettingsMenuV2.Item.VIDEO);
            assertTrue(((RadioButton) label(again, "Все приборы")).isChecked());
            assertTrue(label(again, "Только видео").performClick());
            again.onBackPressed();
            shadowOf(Looper.getMainLooper()).idle();
            screen.measure(makeMeasureSpec(screen.getWidth(), EXACTLY), makeMeasureSpec(screen.getHeight(), EXACTLY));
            screen.layout(0, 0, screen.getWidth(), screen.getHeight());
            assertSame("The open page stays while the arrangement changes", page, videoPanel(screen));
            assertTrue("Only the video: the page is higher and starts higher: " + bounds(page) + " after " + fullTop + "+" + fullHeight,
                    bounds(page).top < fullTop && page.getHeight() > fullHeight + 200);
            assertTrue("And the shortcuts are gone", homeTargets(home, "Добавить; удерживайте для замены").isEmpty());
        }
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertEquals("The choice is remembered", DashboardV2.NAV_MAP_ONLY, dashboardField(home, "videoStyle"));
            Dialog options = openSetting(home, SettingsMenuV2.Item.VIDEO);
            assertTrue(((RadioButton) label(options, "Только видео")).isChecked());
            assertTrue(label(options, "Видео и ярлыки").performClick());
            assertEquals(DashboardV2.NAV_LINE, dashboardField(home, "videoStyle"));
            options.onBackPressed();
        }
        prefs.edit().putInt(DashboardV2.VIDEO_STYLE_KEY, 7).apply();
        assertEquals("An unknown stored value means the default arrangement", DashboardV2.NAV_LINE, VideoPreferences.layout(prefs));
    }

    /**
     * The head unit turns its screen under the running activity, whose content area becomes 1920 by 844.
     * The dashboard keeps the open tab and every action, and lays its blocks out as two halves.
     */
    @Test @Config(sdk = 23, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void turnedScreenKeepsTheTabAndEveryActionInLandscape() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        String shortcut = "Добавить; удерживайте для замены";
        String speed = "Скорость; нажмите, чтобы включить или выключить лимит скорости; удерживайте для максимума за поездку";
        String state = "Открыть сведения об автомобиле";
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            Dialog options = openSetting(home, SettingsMenuV2.Item.VIDEO);
            ((Switch) label(options, "Показывать вкладку «Видео»")).performClick();
            layoutDialog().onBackPressed();
            shadowOf(Looper.getMainLooper()).idle();
            java.lang.reflect.Field field = MainActivity.class.getDeclaredField("dashboard");
            field.setAccessible(true);
            DashboardView dashboard = (DashboardView) field.get(home);
            assertFalse(dashboard.isWide());
            assertTrue(homeTargets(home, "Поездка, выбрано").get(0).isSelected());
            int portraitTargets = dashboard.getChildCount();
            assertEquals(8, homeTargets(home, shortcut).size());

            // A tap on the speed switches the speed alert and says so; a hold shows the fastest speed of the trip.
            SharedPreferences ui = home.getSharedPreferences("ui", Activity.MODE_PRIVATE);
            View speedBlock = homeTargets(home, speed).get(0);
            java.lang.reflect.Field maximum = DashboardView.class.getDeclaredField("maxSpeed");
            maximum.setAccessible(true);
            assertFalse(AlertPreferences.read(ui).speedEnabled);
            assertTrue(speedBlock.performClick());
            assertTrue(AlertPreferences.read(ui).speedEnabled);
            assertEquals("Лимит скорости включён: 90 км/ч", org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertFalse("A tap no longer changes what the block shows", maximum.getBoolean(dashboard));
            assertTrue(speedBlock.performClick());
            assertFalse(AlertPreferences.read(ui).speedEnabled);
            assertEquals("Лимит скорости выключен", org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertTrue(speedBlock.performLongClick());
            assertTrue("A hold shows the fastest speed of the trip", maximum.getBoolean(dashboard));
            assertFalse("A hold leaves the alert as it was", AlertPreferences.read(ui).speedEnabled);
            assertTrue(speedBlock.performLongClick());
            assertFalse(maximum.getBoolean(dashboard));

            turn(dashboard, 1920, 844);
            assertTrue("A view wider than tall is laid out for landscape", dashboard.isWide());
            assertTrue("The open tab stays open", homeTargets(home, "Поездка, выбрано").get(0).isSelected());
            assertNull("Turning the screen does not start the browser", findPanel(dashboard, VideoPanel.class));
            assertEquals("Every portrait target is there", portraitTargets, dashboard.getChildCount());
            View tab = homeTargets(home, "Поездка, выбрано").get(0), play = homeTargets(home, "Воспроизвести").get(0);
            View alerts = homeTargets(home, state).get(0), gear = homeTargets(home, "Настройки лаунчера").get(0);
            assertTrue("The tab column stays at the left edge: " + tab.getLeft(), tab.getLeft() < 40 && tab.getRight() < 160);
            assertTrue("The player is at the top of the right half: " + play.getLeft() + "," + play.getTop(),
                    play.getLeft() > 960 && play.getBottom() < 120);
            assertTrue("The header and the alerts follow under the player",
                    gear.getTop() > play.getBottom() - 2 && gear.getRight() > 1820 && alerts.getTop() > gear.getBottom()
                            && alerts.getLeft() > 960 && alerts.getWidth() > 900);
            ArrayList<View> shortcuts = homeTargets(home, shortcut);
            assertEquals(8, shortcuts.size());
            java.util.TreeSet<Integer> rows = new java.util.TreeSet<>();
            for (View each : shortcuts) {
                rows.add(each.getTop());
                assertTrue("A shortcut on the right half, under the alerts, as a full-size target",
                        each.getLeft() > 960 && each.getTop() >= alerts.getBottom() && each.getBottom() <= 844
                                && each.getWidth() >= 96 && each.getHeight() >= 96);
            }
            assertEquals("The shortcuts stand in two rows", 2, rows.size());
            for (int i = 0; i < dashboard.getChildCount(); i++) {
                View each = dashboard.getChildAt(i);
                if (each.getContentDescription() == null) continue;
                assertTrue("A full-size target inside the screen: " + each.getContentDescription() + " " + each.getWidth()
                                + "x" + each.getHeight(),
                        each.getWidth() >= 48 && each.getHeight() >= 48 && each.getLeft() >= 0 && each.getTop() >= 0
                                && each.getRight() <= 1920 && each.getBottom() <= 844);
            }
            // The real drawing code of Android 6 runs for the landscape picture.
            dashboard.draw(new android.graphics.Canvas(
                    android.graphics.Bitmap.createBitmap(1920, 844, android.graphics.Bitmap.Config.ARGB_8888)));

            // A tab with a browser: the page takes the screen between the tabs and a column of readings.
            assertTrue(homeTargets(home, "Видео").get(0).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            turn(dashboard, 1920, 844);
            VideoPanel page = findPanel(dashboard, VideoPanel.class);
            assertNotNull(page);
            View reading = homeTargets(home, speed).get(0), tabs = homeTargets(home, "Видео, выбрано").get(0);
            assertTrue("The page is wide enough for 16:9 at its height: " + page.getWidth() + "x" + page.getHeight(),
                    page.getWidth() > 1450 && page.getHeight() > 780 && page.getWidth() >= page.getHeight() * 16 / 9);
            assertTrue("Between the tab column and the column of readings",
                    page.getLeft() > tabs.getRight() && page.getRight() < reading.getLeft() && reading.getRight() > 1820
                            && tabs.getLeft() < 40 && tabs.isSelected());
            assertTrue("The player and the shortcuts give their place to the page",
                    homeTargets(home, shortcut).isEmpty() && homeTargets(home, "Воспроизвести").isEmpty());
            for (String id : new String[]{state, "Данные телеметрии автомобиля", "Настройки лаунчера"}) {
                View button = homeTargets(home, id).get(0);
                assertTrue("A button at the foot of the column: " + id,
                        button.getLeft() >= page.getRight() && button.getBottom() > 760 && button.getWidth() >= 48);
            }
            dashboard.draw(new android.graphics.Canvas(
                    android.graphics.Bitmap.createBitmap(1920, 844, android.graphics.Bitmap.Config.ARGB_8888)));

            // Back to portrait: the same page, the portrait places.
            turn(dashboard, 1080, 1580);
            assertFalse(dashboard.isWide());
            assertSame("The open page stays through both turns", page, findPanel(dashboard, VideoPanel.class));
            assertTrue(page.getWidth() < 1000 && homeTargets(home, "Видео, выбрано").get(0).isSelected());
            assertEquals("The shortcuts return under the page", 8, homeTargets(home, shortcut).size());
        }
    }

    /**
     * With the screen turned a dialog has 844 pixels of height in place of 1580. Each one must stay
     * inside the launcher area and keep every control on the screen or within reach of scrolling.
     */
    @Test @Config(sdk = 28, qualifiers = "w1920dp-h844dp-land-mdpi")
    public void settingsDialogsFitTheTurnedScreen() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        prefs.edit().putBoolean(VideoPreferences.ENABLED, true).apply();
        org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.hwrotation", "0");
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            View content = home.findViewById(android.R.id.content);
            Rect frame = new Rect();
            content.getWindowVisibleDisplayFrame(frame);
            assertTrue("The test runs on a turned screen: " + content.getWidth() + "x" + content.getHeight(),
                    content.getWidth() > content.getHeight());
            SettingsMenuV2.Item[] items = {SettingsMenuV2.Item.RANGE, SettingsMenuV2.Item.AVERAGE_WINDOW,
                    SettingsMenuV2.Item.SPEED, SettingsMenuV2.Item.SOUND_ALERTS, SettingsMenuV2.Item.AUTOPLAY,
                    SettingsMenuV2.Item.THEME, SettingsMenuV2.Item.NAVIGATION, SettingsMenuV2.Item.VIDEO,
                    SettingsMenuV2.Item.SHORTCUTS, SettingsMenuV2.Item.CLIMATE_INSET, SettingsMenuV2.Item.CLOCK,
                    SettingsMenuV2.Item.HELP};
            int checked = 0;
            for (SettingsMenuV2.Item item : items) {
                home.action("settings");
                Dialog menu = layoutDialog();
                assertTrue(menu.getWindow().getDecorView().findViewWithTag(item).performClick());
                Dialog dialog = layoutDialog();
                if (dialog == menu || !dialog.isShowing()) {
                    if (menu.isShowing()) menu.dismiss();
                    continue;
                }
                if (dialog.getWindow().getAttributes().width <= 0) {
                    // A stock dialog: Android sizes it to the screen itself.
                    dialog.dismiss();
                    shadowOf(Looper.getMainLooper()).idle();
                    continue;
                }
                View decor = dialog.getWindow().getDecorView();
                assertTrue(item + " stays inside the turned screen: " + decor.getWidth() + "x" + decor.getHeight(),
                        decor.getWidth() <= content.getWidth() && decor.getHeight() <= content.getHeight());
                ArrayList<View> controls = new ArrayList<>();
                collectControls(decor, controls);
                for (View control : controls) {
                    assertTrue(item + ": a control is cut off and cannot be scrolled to: " + describe(control) + " "
                                    + bounds(control) + " in " + bounds(decor),
                            bounds(decor).contains(bounds(control)) || insideScroll(control));
                }
                if (item == SettingsMenuV2.Item.VIDEO || item == SettingsMenuV2.Item.NAVIGATION
                        || item == SettingsMenuV2.Item.SOUND_ALERTS || item == SettingsMenuV2.Item.RANGE) {
                    savePreview(dialog, frame, content.getWidth(), content.getHeight(), false,
                            "settings-" + item.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-') + "-landscape", "tyres-landscape");
                }
                checked++;
                dialog.dismiss();
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertTrue("The launcher's own dialogs were looked at: " + checked, checked >= 6);
        } finally {
            org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.hwrotation", "");
        }
    }

    private static void collectControls(View view, ArrayList<View> out) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof Button || view instanceof android.widget.EditText || view instanceof android.widget.SeekBar
                || view instanceof TextView && view.isClickable()) {
            out.add(view);
        }
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) collectControls(group.getChildAt(i), out);
    }

    private static boolean insideScroll(View view) {
        for (android.view.ViewParent parent = view.getParent(); parent instanceof View; parent = parent.getParent()) {
            if (parent instanceof ScrollView || parent instanceof android.widget.AbsListView) return true;
        }
        return false;
    }

    private static String describe(View view) {
        return view instanceof TextView ? String.valueOf(((TextView) view).getText()) : view.getClass().getSimpleName();
    }

    private static void turn(View dashboard, int width, int height) {
        dashboard.measure(makeMeasureSpec(width, EXACTLY), makeMeasureSpec(height, EXACTLY));
        dashboard.layout(0, 0, width, height);
        shadowOf(Looper.getMainLooper()).idle();
        // The embedded view takes its place on the pass after the one that turned the dashboard.
        dashboard.measure(makeMeasureSpec(width, EXACTLY), makeMeasureSpec(height, EXACTLY));
        dashboard.layout(0, 0, width, height);
    }

    private static <T extends View> T findPanel(ViewGroup root, Class<T> type) {
        for (int i = 0; i < root.getChildCount(); i++) {
            if (type.isInstance(root.getChildAt(i)) && root.getChildAt(i).getVisibility() == View.VISIBLE) {
                return type.cast(root.getChildAt(i));
            }
        }
        return null;
    }

    /** The head unit that turns its screen reports the position in a system property. */
    @Test @Config(sdk = 23, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void turnButtonAsksTheHeadUnitOnlyWhenTheCarAllowsIt() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        prefs.edit().putBoolean(VideoPreferences.ENABLED, true).apply();
        String turn = "android.intent.action.YFTECH_GPIO_KEY", name = "Повернуть экран";
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertTrue(homeTargets(home, "Видео").get(0).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            ArrayList<View> found = new ArrayList<>();
            home.getWindow().getDecorView().findViewsWithText(found, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertTrue("No turn button on a device without the screen drive", found.isEmpty());
            assertEquals("The other buttons of the page are there", 1, homeTargets(home, "Настройки видео").size());
            home.action("rotate-screen");
            assertEquals("Without data from the car the screen is not turned", ScreenRotationRule.NO_DATA,
                    org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertTrue(sent(app, turn).isEmpty());
        }
        org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.hwrotation", "3");
        org.robolectric.shadows.ShadowSystemProperties.override("sys.rotation.enable", "1");
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertTrue(homeTargets(home, "Видео").get(0).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            View screen = home.getWindow().getDecorView();
            screen.measure(makeMeasureSpec(screen.getWidth(), EXACTLY), makeMeasureSpec(screen.getHeight(), EXACTLY));
            screen.layout(0, 0, screen.getWidth(), screen.getHeight());
            ArrayList<View> found = new ArrayList<>();
            screen.findViewsWithText(found, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1, found.size());
            View button = found.get(0);
            assertTrue("The turn button is above the page: " + bounds(button), button.isShown()
                    && button.getWidth() >= 48 && button.getHeight() >= 48);
            ArrayList<View> gear = new ArrayList<>();
            screen.findViewsWithText(gear, "Настройки видео", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertTrue("Beside the settings, on the same line: " + bounds(button) + " " + bounds(gear.get(0)),
                    bounds(button).right <= bounds(gear.get(0)).left && bounds(button).top == bounds(gear.get(0)).top);

            VehicleState off = new VehicleState();
            off.powerModeRaw = 0;
            off.gearRaw = 0;
            home.vehicle(off);
            assertTrue(button.performClick());
            assertEquals(ScreenRotationRule.POWER_OFF, org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertTrue("A switched-off car is not asked to turn its screen", sent(app, turn).isEmpty());

            VehicleState on = new VehicleState();
            on.powerModeRaw = 2;
            on.gearRaw = 0;
            home.vehicle(on);
            waitForSystemUi(home);
            org.robolectric.shadows.ShadowToast.reset();
            assertTrue(button.performClick());
            // Robolectric has no SystemUI package: what cannot be read does not stop the turn.
            assertNull(org.robolectric.shadows.ShadowToast.getLatestToast());
            assertEquals("One request to the screen drive", 1, sent(app, turn).size());
            assertTrue(button.performClick());
            assertEquals("A second press during the turn is not a second turn", ScreenRotationRule.BUSY,
                    org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertEquals(1, sent(app, turn).size());

            Dialog options = openSetting(home, SettingsMenuV2.Item.VIDEO);
            assertTextFits(label(options, VideoPreferences.LAYOUT_NOTE));
            options.onBackPressed();
        } finally {
            org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.hwrotation", "");
            org.robolectric.shadows.ShadowSystemProperties.override("sys.rotation.enable", "");
        }
    }

    private static ArrayList<android.content.Intent> sent(Application app, String action) {
        ArrayList<android.content.Intent> matching = new ArrayList<>();
        for (android.content.Intent intent : shadowOf(app).getBroadcastIntents()) {
            if (action.equals(intent.getAction())) matching.add(intent);
        }
        return matching;
    }

    /** The launcher reads SystemUI's code on its own thread; the first press waits for nothing, the test does. */
    private static void waitForSystemUi(MainActivity home) throws Exception {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if ("welt-rotation".equals(thread.getName())) thread.join(10000);
        }
    }

    private static void savePanel(VideoPanel panel, String name) throws Exception {
        shadowOf(Looper.getMainLooper()).idle();
        panel.measure(makeMeasureSpec(panel.getWidth(), EXACTLY), makeMeasureSpec(panel.getHeight(), EXACTLY));
        panel.layout(panel.getLeft(), panel.getTop(), panel.getRight(), panel.getBottom());
        Bitmap bitmap = Bitmap.createBitmap(panel.getWidth(), panel.getHeight(), Bitmap.Config.ARGB_8888);
        panel.draw(new Canvas(bitmap));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png));
        java.nio.file.Files.write(new File(System.getProperty("settings.dist"), "preview-v2-video-" + name + ".png").toPath(),
                png.toByteArray());
    }

    /** Pictures of the new settings and of the tab's own controls, to look at before the car. */
    @Test @Config(sdk = 28, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void videoAndShortcutSettingsFitTheScreen() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        prefs.edit().putBoolean(VideoPreferences.ENABLED, true).putString(VideoPreferences.SITE, VideoSites.CUSTOM).apply();
        // As on the head unit: its screen turns, so the settings and the toolbar say so.
        org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.hwrotation", "3");
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            Rect frame = new Rect();
            home.findViewById(android.R.id.content).getWindowVisibleDisplayFrame(frame);
            Dialog options = openSetting(home, SettingsMenuV2.Item.VIDEO);
            for (String name : VideoPreferences.LAYOUT_LABELS) assertTextFits(label(options, name));
            assertTextFits(label(options, VideoPreferences.LAYOUT_NOTE));
            View decor = options.getWindow().getDecorView();
            assertTrue("The video settings fit the launcher area: " + decor.getWidth() + "x" + decor.getHeight(),
                    decor.getWidth() >= 700 && decor.getHeight() >= 500 && decor.getHeight() <= 1580);
            for (String name : VideoSites.LABELS) assertTextFits(label(options, name));
            assertTextFits(label(options, "Сохранить"));
            assertTextFits(label(options, "Адрес не задан. Достаточно имени сайта: https добавится само."));
            TextView engine = null;
            ArrayList<View> notes = new ArrayList<>();
            decor.findViewsWithText(notes, "Открывайте только знакомые сайты", View.FIND_VIEWS_WITH_TEXT);
            for (View note : notes) if (note instanceof TextView) engine = (TextView) note;
            assertNotNull("The settings say that the browser engine is old", engine);
            assertTextFits(engine);
            assertTrue("The whole form is on the screen without scrolling",
                    bounds(engine).bottom <= bounds(decor).bottom && engine.getGlobalVisibleRect(new Rect()));
            savePreview(options, frame, 1080, 1580, false, "settings-video");
            options.onBackPressed();

            Dialog count = openSetting(home, SettingsMenuV2.Item.SHORTCUTS);
            assertNotNull(label(count, "Ярлыков в нижней строке"));
            savePreview(count, frame, 1080, 1580, false, "settings-shortcuts");
            count.onBackPressed();

            assertTrue(homeTargets(home, "Видео").get(0).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            View screen = home.getWindow().getDecorView();
            screen.measure(makeMeasureSpec(screen.getWidth(), EXACTLY), makeMeasureSpec(screen.getHeight(), EXACTLY));
            screen.layout(0, 0, screen.getWidth(), screen.getHeight());
            VideoPanel panel = videoPanel(screen);
            assertNotNull(panel);
            assertTrue("The browser takes most of the screen: " + panel.getWidth() + "x" + panel.getHeight(),
                    panel.getWidth() >= 880 && panel.getHeight() >= 1250);
            savePanel(panel, "no-address");
            panel.setSite("RUTUBE", "https://rutube.ru/");
            panel.setMoving(true);
            savePanel(panel, "moving");
            panel.setMoving(false);
            savePanel(panel, "page");
        } finally {
            org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.hwrotation", "");
        }
    }

    @Test @Config(sdk = 23, qualifiers = "w1080dp-h1580dp-port-mdpi")
    public void numberOfShortcutsIsChosenInSettings() {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        String empty = "Добавить; удерживайте для замены";
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity home = controller.get();
            assertEquals("Eight cells unless chosen otherwise", 8, homeTargets(home, empty).size());
            Dialog choices = openSetting(home, SettingsMenuV2.Item.SHORTCUTS);
            for (String number : new String[]{"6", "7", "8"}) {
                Button choice = (Button) label(choices, number);
                assertEquals(number, number.equals("8"), choice.isSelected());
                assertTrue(choice.getHeight() >= 56);
            }
            assertTextFits(label(choices, "Скрытые ячейки сохраняют своё приложение и возвращаются вместе с ним."));
            assertTrue(label(choices, "6").performClick());
            assertFalse(choices.isShowing());
            assertEquals(6, prefs.getInt(DashboardV2.SHORTCUT_COUNT_KEY, -1));
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("The row changes at once", 6, homeTargets(home, empty).size());
            choices = openSetting(home, SettingsMenuV2.Item.SHORTCUTS);
            assertTrue(label(choices, "6").isSelected());
            assertTrue(label(choices, "7").performClick());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(7, homeTargets(home, empty).size());
        }
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertEquals("The number is remembered", 7, homeTargets(controller.get(), empty).size());
        }
    }

    private static View navigationTab(MainActivity home) {
        ArrayList<View> buttons = new ArrayList<>();
        home.getWindow().getDecorView().findViewsWithText(buttons, "Навигация", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View button : buttons) {
            if (button.getVisibility() == View.VISIBLE && "Навигация".contentEquals(button.getContentDescription()))
                return button;
        }
        return null;
    }

    @Test @Config(qualifiers = "w720dp-h1002dp-port-mdpi")
    public void soundSettingsOpenFromHome() {
        Application app = RuntimeEnvironment.getApplication();
        Settings.Global.putString(app.getContentResolver(), "ntp_server", "127.0.0.1");
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.action("settings");
            Dialog menu = layoutDialog();
            View item = menu.getWindow().getDecorView().findViewWithTag(SettingsMenuV2.Item.SOUND_ALERTS);
            assertTrue(item.performClick());
            assertFalse(menu.isShowing());
            Dialog page = layoutDialog();
            assertNotNull(label(page, "Звуковые уведомления"));
            assertNotNull(page.getWindow().getDecorView().findViewWithTag(AlertPreferences.BATTERY_10));
            // The service is not bound here, so a sample cannot sound: the page says so and goes on.
            View play = page.getWindow().getDecorView().findViewWithTag(SoundAlertsEditor.PLAY + AlertPreferences.BATTERY_10);
            assertTrue(play.performClick());
            assertEquals("Сейчас прослушать нельзя: идёт звонок или лаунчер ещё запускается",
                    org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            // This runtime has no loudness for the prompt stream, and the page then offers none.
            assertNull(page.getWindow().getDecorView().findViewWithTag(SoundAlertsEditor.VOLUME));
            page.onBackPressed();
        }
    }

    @Test @Config(sdk = 23, qualifiers = "w400dp-h640dp-port-mdpi")
    public void espChoiceKeepsSportAvailableDuringMotion() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            int[] selected = {-1};
            String reason = "Отключение ESP доступно после остановки";
            V2Dialogs.showChoices(controller.get(), "ESP", new String[]{"Нормальный", "Спорт", "Отключить"},
                    0, 2, reason, (dialog, choice) -> { selected[0] = choice; dialog.dismiss(); });
            Dialog dialog = layoutDialog();
            assertTrue(label(dialog, "Нормальный").isSelected());
            assertFalse(label(dialog, "Отключить").isEnabled());
            assertTextFits(label(dialog, reason));
            assertTrue(label(dialog, "Спорт").isEnabled());
            assertTrue(label(dialog, "Спорт").performClick());
            assertEquals(1, selected[0]);
            assertFalse(dialog.isShowing());
        }
    }

    private static TextView label(Dialog dialog, String text) {
        TextView match = findLabel(dialog, text);
        if (match == null) throw new AssertionError("Missing label: " + text);
        return match;
    }

    private static TextView findLabel(Dialog dialog, String text) {
        ArrayList<View> found = new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
        for (View child : found) {
            if (child instanceof TextView && text.contentEquals(((TextView) child).getText())) return (TextView) child;
        }
        return null;
    }

    private static View findDescription(Dialog dialog, String description) {
        ArrayList<View> found = new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(found, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View child : found) {
            if (description.contentEquals(child.getContentDescription())) return child;
        }
        throw new AssertionError("Missing accessible control: " + description);
    }

    private void checkScreen(int width, int height, int inset, int columns, String name) throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getSharedPreferences("ui", Activity.MODE_PRIVATE).edit().putInt("extra_bottom_dp", inset).apply();
        String version = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        View owner = activity.findViewById(android.R.id.content);
        List<SettingsMenuV2.Item> calls = new ArrayList<>();
        Dialog dialog = open(activity, inset, version, calls);
        WindowManager.LayoutParams params = dialog.getWindow().getAttributes();
        Rect frame = new Rect();
        owner.getWindowVisibleDisplayFrame(frame);
        int[] origin = new int[2];
        owner.getLocationOnScreen(origin);
        Rect visible = new Rect(origin[0], origin[1], origin[0] + owner.getWidth(), origin[1] + owner.getHeight());
        assertTrue(visible.intersect(frame));
        visible.bottom -= inset;
        int left = frame.centerX() + params.x - params.width / 2;
        int top = frame.centerY() + params.y - params.height / 2;
        Rect window = new Rect(left, top, left + params.width, top + params.height);
        assertTrue("window beyond available content " + window + " vs " + visible, visible.contains(window));
        ViewGroup group = (ViewGroup) dialog.findViewById(R.id.settings_groups);
        ScrollView scroll = (ScrollView) dialog.findViewById(R.id.settings_scroll);
        assertEquals(left - visible.left, visible.right - window.right, 1);
        assertTrue(window.width() <= 824);
        assertTrue(visible.bottom - window.bottom >= 16);
        EnumMap<SettingsMenuV2.Item, Button> buttons = new EnumMap<>(SettingsMenuV2.Item.class);
        int rowCount = 0, sectionCount = 0;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!(child instanceof ViewGroup)) {
                sectionCount++;
                continue;
            }
            ViewGroup row = (ViewGroup) child;
            assertEquals(columns, row.getChildCount());
            rowCount++;
            for (int c = 0; c < columns; c++) {
                View cell = row.getChildAt(c);
                if (!(cell instanceof Button)) continue;
                Button b = (Button) cell;
                SettingsMenuV2.Item item = (SettingsMenuV2.Item) b.getTag();
                assertNull(buttons.put(item, b));
                assertEquals(item == SettingsMenuV2.Item.ADB ? "ADB\nЗапущен"
                        : item == SettingsMenuV2.Item.LANGUAGE ? "Язык\nРусский" : item.label(), b.getText().toString());
                assertNotNull(b.getCompoundDrawablesRelative()[0]);
                assertTrue(b.isEnabled() && b.isClickable());
                assertEquals(row.getHeight(), b.getHeight());
                assertTrue(b.getHeight() >= 72);
                if (c == 0) assertEquals(0, b.getLeft());
                else {
                    assertEquals(12, b.getLeft() - row.getChildAt(c - 1).getRight());
                    assertEquals(row.getWidth(), b.getRight());
                }
                assertTextFits(b);
            }
        }
        assertEquals(3, sectionCount);
        assertEquals(columns == 1 ? ACTIONS.length : 10, rowCount);
        assertEquals(ACTIONS.length, buttons.size());
        for (String action : ACTIONS) assertNotNull(buttons.get(SettingsMenuV2.Item.valueOf(action)));
        TextView versionLabel = (TextView) dialog.findViewById(R.id.settings_version);
        TextView credit = (TextView) dialog.findViewById(R.id.settings_credit);
        assertEquals("Версия " + version, versionLabel.getText().toString());
        assertEquals("Разработано @liandr_ru weltmeister-car.ru", credit.getText().toString());
        assertEquals(bounds(scroll).left, bounds(credit).left);
        assertEquals(bounds(scroll).left, bounds(versionLabel).left);
        assertEquals(bounds(scroll).right, bounds(dialog.findViewById(R.id.settings_close)).right);
        assertTrue(bounds(scroll).bottom < bounds(versionLabel).top);
        assertTextFits(credit);
        if (Build.VERSION.SDK_INT == 28 && "landscape".equals(name)) {
            savePreview(dialog, frame, width, height, false, "settings-landscape", "tyres-landscape");
        } else if (Build.VERSION.SDK_INT == 28 && !"narrow".equals(name)) {
            savePreview(dialog, frame, width, height, name.equals("compact"), "settings");
        }
        for (Button button : buttons.values()) {
            Rect location = new Rect(0, 0, button.getWidth(), button.getHeight());
            scroll.offsetDescendantRectToMyCoords(button, location);
            scroll.scrollTo(0, location.top);
            assertTrue("setting is unreachable: " + button.getText(), bounds(scroll).contains(bounds(button)));
        }
        scroll.scrollTo(0, Integer.MAX_VALUE / 4);
        boolean scrolled = scroll.getScrollY() > 0;
        if (columns == 1) assertTrue("narrow screen should scroll", scrolled);
        assertTrue(dialog.findViewById(R.id.settings_close).performClick());
        assertFalse(dialog.isShowing());
        assertTrue(calls.isEmpty());

        for (String action : ACTIONS) {
            SettingsMenuV2.Item item = SettingsMenuV2.Item.valueOf(action);
            Dialog next = open(activity, inset, version, calls);
            Button button = (Button) next.getWindow().getDecorView().findViewWithTag(item);
            assertTrue(button.performClick());
            assertEquals(item == SettingsMenuV2.Item.ADB, next.isShowing());
            if (next.isShowing()) next.dismiss();
            assertEquals(item, calls.get(calls.size() - 1));
        }
        assertEquals(ACTIONS.length, calls.size());
        checkChoices(activity, "Окно среднего расхода", new String[]{"10 км", "50 км", "100 км"}, visible, frame);
        checkChoices(activity, "Отступ над климатом", new String[]{"Авто", "+120 dp", "+240 dp", "+340 dp"}, visible, frame);
        checkClockStatus(activity, visible, frame, width, height);
        System.out.printf("API %d %s | window %s | %d columns | scroll %b%n",
                Build.VERSION.SDK_INT, name, window, columns, scrolled);
    }

    private static void checkClockStatus(Activity activity, Rect visible, Rect frame, int width, int height) throws Exception {
        DisplayClock.Source[] source = {DisplayClock.Source.MANUAL};
        boolean[] gpsEnabled = {true};
        V2Dialogs.showClockOffset(activity, 12, new V2Dialogs.ClockOffsetSelection() {
            public DisplayClock.Source source() { return source[0]; }
            public boolean gpsSyncEnabled() { return gpsEnabled[0]; }
            public boolean setGpsSyncEnabled(boolean enabled) { gpsEnabled[0] = enabled; return true; }
            public boolean save(int value) { throw new AssertionError("Unexpected save"); }
        });
        Dialog clock = layoutDialog();
        TextView status = label(clock, "Действует ручная поправка");
        assertTrue("clock status is attached", status.isAttachedToWindow());
        assertTextFits(status);
        assertTextFits(label(clock, "+12 мин"));
        int panelBottom = frame.centerY() + clock.getWindow().getAttributes().y + clock.getWindow().getDecorView().getHeight() / 2;
        assertTrue("clock correction bottom " + panelBottom + " exceeds available bottom " + visible.bottom,
                panelBottom <= visible.bottom);
        assertTrue(label(clock, "Сохранить").getGlobalVisibleRect(new Rect()));
        if (Build.VERSION.SDK_INT == 28 && width == 1080) savePreview(clock, frame, width, height, false, "clock-correction");
        source[0] = DisplayClock.Source.BLUETOOTH;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertTextFits(label(clock, "Часы ГУ синхронизированы по Bluetooth"));
        assertFalse(findDescription(clock, "Поправка часов, +12 мин").isEnabled());
        assertFalse(label(clock, "−").isEnabled());
        assertFalse(label(clock, "+").isEnabled());
        assertFalse(label(clock, "Сохранить").isEnabled());
        assertNull(findLabel(clock, "Сверить с телефоном"));
        assertTextFits(label(clock, "Синхронизация времени по GPS"));
        source[0] = DisplayClock.Source.GPS;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertTextFits(label(clock, "Часы ГУ синхронизированы по GPS"));
        assertFalse(findDescription(clock, "Поправка часов, +12 мин").isEnabled());
        assertFalse(label(clock, "Сохранить").isEnabled());
        source[0] = DisplayClock.Source.NTP;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        layoutDialog();
        assertTextFits(label(clock, "Время ГУ подтверждено по NTP"));
        assertTrue(label(clock, "Сохранить").isEnabled());
        assertNotNull(label(clock, "+12 мин"));
        clock.onBackPressed();
        assertFalse(clock.isShowing());
    }

    private static void savePreview(Dialog dialog, Rect frame, int width, int height, boolean compact, String name) throws Exception {
        savePreview(dialog, frame, width, height, compact, name, "tyres");
    }

    private static void savePreview(Dialog dialog, Rect frame, int width, int height, boolean compact, String name,
                                    String backdrop) throws Exception {
        View decor = dialog.getWindow().getDecorView();
        WindowManager.LayoutParams params = dialog.getWindow().getAttributes();
        ByteArrayOutputStream slice = new ByteArrayOutputStream();
        Bitmap bitmap = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(bitmap));
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, slice));
        String suffix = compact ? "-compact-short" : "";
        File dist = new File(System.getProperty("settings.dist"));
        BufferedImage background = ImageIO.read(new File(dist, "preview-v2-" + backdrop + suffix + ".png"));
        assertEquals(width, background.getWidth());
        assertEquals(height, background.getHeight());
        Graphics2D graphics = background.createGraphics();
        graphics.setColor(new java.awt.Color(0, 0, 0, Math.round(params.dimAmount * 255)));
        graphics.fillRect(0, 0, width, height);
        int left = frame.centerX() + params.x - decor.getWidth() / 2;
        int top = frame.centerY() + params.y - decor.getHeight() / 2;
        graphics.drawImage(ImageIO.read(new ByteArrayInputStream(slice.toByteArray())), left, top, null);
        graphics.dispose();
        ImageIO.write(background, "png", new File(dist, "preview-v2-" + name + suffix + ".png"));
    }

    private static Dialog open(Activity activity, int inset, String version, List<SettingsMenuV2.Item> calls) {
        SettingsMenuV2 menu = SettingsMenuV2.show(activity, inset, version, calls::add);
        menu.setAdbStatus("Запущен", true);
        return layoutDialog();
    }

    private static Dialog layoutDialog() {
        shadowOf(Looper.getMainLooper()).idle();
        Dialog dialog = ShadowDialog.getLatestDialog();
        WindowManager.LayoutParams p = dialog.getWindow().getAttributes();
        View decor = dialog.getWindow().getDecorView();
        int height = p.height > 0 ? p.height : decor.getResources().getDisplayMetrics().heightPixels;
        decor.measure(makeMeasureSpec(p.width, EXACTLY), makeMeasureSpec(height, p.height > 0 ? EXACTLY : AT_MOST));
        decor.layout(0, 0, decor.getMeasuredWidth(), decor.getMeasuredHeight());
        return dialog;
    }

    private static Rect bounds(View v) {
        int[] pos = new int[2];
        v.getLocationInWindow(pos);
        return new Rect(pos[0], pos[1], pos[0] + v.getWidth(), pos[1] + v.getHeight());
    }

    private static void assertTextFits(TextView text) {
        Layout layout = text.getLayout();
        assertNotNull(layout);
        String name = text.getText().toString();
        assertTrue(name, layout.getHeight() <= text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom());
        int usable = text.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight();
        for (int i = 0; i < layout.getLineCount(); i++) {
            assertEquals(name, 0, layout.getEllipsisCount(i));
            assertTrue(name, layout.getLineMax(i) <= usable + 1);
        }
    }

    private static void checkChoices(Activity activity, String title, String[] labels, Rect visible, Rect frame) {
        for (int i = 0; i < labels.length; i++) {
            final int[] clicked = {-1};
            V2Dialogs.showChoices(activity, title, labels, 1, (d, index) -> { clicked[0] = index; d.dismiss(); });
            Dialog dialog = layoutDialog();
            ViewGroup root = (ViewGroup) dialog.findViewById(android.R.id.content);
            ArrayList<View> found = new ArrayList<>();
            root.findViewsWithText(found, labels[i], View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, found.size());
            Button button = (Button) found.get(0);
            assertEquals(i == 1, button.isSelected());
            assertTrue(button.getHeight() >= 48);
            ViewGroup row = (ViewGroup) button.getParent();
            int indexInRow = row.indexOfChild(button);
            assertEquals(row.getHeight(), button.getHeight());
            if (indexInRow == 0) assertEquals(0, button.getLeft());
            else assertEquals(12, button.getLeft() - row.getChildAt(indexInRow - 1).getRight());
            WindowManager.LayoutParams p = dialog.getWindow().getAttributes();
            int bottom = frame.centerY() + p.y + dialog.getWindow().getDecorView().getHeight() / 2;
            assertTrue("choice panel overlaps climate", bottom <= visible.bottom);
            assertTextFits(button);
            assertTrue(button.performClick());
            assertEquals(i, clicked[0]);
            assertFalse(dialog.isShowing());
        }
    }
}
