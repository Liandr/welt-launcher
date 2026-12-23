package com.welt.launcher;

import android.app.Application;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.os.Looper;
import android.text.Layout;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import com.welt.launcher.vehicle.VehicleState;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static android.view.View.MeasureSpec.AT_MOST;
import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.makeMeasureSpec;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/**
 * The launcher in its three languages: who is asked for the language and when, how it is switched, and whether
 * the texts of every window of the settings fit their places in each language.
 *
 * Every test starts as Robolectric gives it: a launcher that has just been installed, with nothing stored.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {23, 28})
public class LanguageTest {
    private static final String[] NAMES = {"Русский", "English", "中文"};
    private static final String STANDARD = "w1080dp-h1580dp-port-mdpi", TURNED = "w1920dp-h844dp-land-mdpi",
            SHORT = "w720dp-h1002dp-port-mdpi";
    /** Windows of the launcher reached without the settings: the action of the dashboard that opens each. */
    private static final String[] ACTIONS = {"telemetry", "range-settings", "energy", "diagnostics", "trip-reset",
            "brightness", "steering-assist", "esp", "video-settings", "app:0", "edit:0"};
    /** Cyrillic that belongs in every language: the name of Russian, and a product that has only a Russian name. */
    private static final String[] RUSSIAN_NAMES = {"Русский", "Русский SystemUI"};

    private static SharedPreferences prefs() {
        return RuntimeEnvironment.getApplication().getSharedPreferences(LanguageStartup.PREFERENCES, 0);
    }

    private static ActivityController<MainActivity> home() {
        Application app = RuntimeEnvironment.getApplication();
        shadowOf(app).declareComponentUnbindable(new ComponentName(app, LauncherService.class));
        return Robolectric.buildActivity(MainActivity.class).setup();
    }

    /** The launcher with its service running, as on the car: the windows that need the car's data open only so. */
    private static ActivityController<MainActivity> homeWithServices() {
        Application app = RuntimeEnvironment.getApplication();
        ComponentName name = new ComponentName(app, LauncherService.class);
        LauncherService service = Robolectric.setupService(LauncherService.class);
        shadowOf(app).setComponentNameAndServiceForBindService(name,
                service.onBind(new android.content.Intent(app, LauncherService.class)));
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        return controller;
    }

    @Test @Config(qualifiers = STANDARD)
    public void aNewLauncherAsksForTheLanguageOnceAndKeepsTheAnswer() {
        SharedPreferences prefs = prefs();
        assertTrue("a launcher with nothing stored asks", LanguageStartup.asks(prefs));
        assertEquals("until the answer it speaks the language of the head unit",
                Lang.forSystem(Locale.getDefault().getLanguage()), Lang.current());
        Dialog prompt;
        try (ActivityController<MainActivity> controller = home()) {
            prompt = layout(latest());
            assertTrue(prompt.isShowing());
            assertNotNull("the question is put in every language", find(prompt, "Язык · Language · 语言"));
            for (String name : NAMES) {
                TextView choice = find(prompt, name);
                assertNotNull("a language is named in itself: " + name, choice);
                assertTrue(choice.isClickable() && choice.isEnabled());
                assertNull(name, fit(choice));
            }
            // The question cannot be put aside: no close button, and Back or a tap outside leave it open.
            for (View view : all(prompt.getWindow().getDecorView())) {
                if (view.isShown() && view.isClickable()) {
                    assertTrue("only languages can be tapped", view instanceof TextView
                            && Arrays.asList(NAMES).contains(((TextView) view).getText().toString()));
                }
            }
            assertFalse(shadowOf(prompt).isCancelable());
            assertFalse(shadowOf(prompt).isCancelableOnTouchOutside());
            prompt.onBackPressed();
            assertTrue(prompt.isShowing());
            int shown = ShadowDialog.getShownDialogs().size();
            controller.pause().resume();
            idle();
            assertEquals("coming back to the launcher does not ask a second time over the first",
                    shown, ShadowDialog.getShownDialogs().size());

            assertTrue(find(prompt, "中文").performClick());
            idle();
            assertFalse(prompt.isShowing());
            assertEquals("zh", prefs.getString(LanguageStartup.KEY, null));
            assertFalse(LanguageStartup.asks(prefs));
            assertEquals(Lang.CHINESE, Lang.current());
            controller.get().action("settings");
            Dialog menu = layout(latest());
            assertNotNull("the launcher speaks the chosen language at once", find(menu, "设置"));
            menu.dismiss();
        }
        // The next start of the launcher: after a reboot, or as a newer version installed over this one.
        LanguageStartup.apply(RuntimeEnvironment.getApplication());
        assertEquals(Lang.CHINESE, Lang.current());
        assertFalse(LanguageStartup.asks(prefs));
        int shown = ShadowDialog.getShownDialogs().size();
        try (ActivityController<MainActivity> controller = home()) {
            idle();
            assertEquals("the question is not repeated", shown, ShadowDialog.getShownDialogs().size());
        }
    }

    /** An owner who has not answered yet is asked again at the next start: the question is not lost. */
    @Test @Config(qualifiers = STANDARD)
    public void anUnansweredQuestionIsAskedAgain() {
        try (ActivityController<MainActivity> controller = home()) {
            assertTrue(layout(latest()).isShowing());
        }
        LanguageStartup.apply(RuntimeEnvironment.getApplication());
        assertTrue(LanguageStartup.asks(prefs()));
        int shown = ShadowDialog.getShownDialogs().size();
        try (ActivityController<MainActivity> controller = home()) {
            idle();
            assertEquals(shown + 1, ShadowDialog.getShownDialogs().size());
            assertNotNull(find(layout(latest()), "Язык · Language · 语言"));
        }
    }

    /**
     * The launcher of a version that had no languages left its settings behind. The version with languages,
     * installed over it, finds them at its first start: it stays Russian and asks nothing.
     */
    @Test @Config(qualifiers = STANDARD)
    public void anUpdateStaysRussianAndAsksNothing() {
        SharedPreferences prefs = prefs();
        prefs.edit().clear().putString("app_0", "test.maps/.Main").putInt("extra_bottom_dp", 120).commit();
        assertNull(prefs.getString(LanguageStartup.KEY, null));
        LanguageStartup.apply(RuntimeEnvironment.getApplication());
        assertEquals(Lang.RUSSIAN, Lang.current());
        assertEquals("ru", prefs.getString(LanguageStartup.KEY, null));
        assertFalse(LanguageStartup.asks(prefs));
        assertEquals("the settings of the owner are untouched", "test.maps/.Main", prefs.getString("app_0", null));
        try (ActivityController<MainActivity> controller = home()) {
            idle();
            assertTrue("no question at the start", ShadowDialog.getShownDialogs().isEmpty());
            controller.get().action("settings");
            assertNotNull(find(layout(latest()), "Настройки"));
        }
        // And every later start, and every later update.
        LanguageStartup.apply(RuntimeEnvironment.getApplication());
        assertEquals(Lang.RUSSIAN, Lang.current());
        assertFalse(LanguageStartup.asks(prefs));
    }

    @Test @Config(qualifiers = STANDARD)
    public void theSettingsSwitchTheLanguage() {
        SharedPreferences prefs = prefs();
        LanguageStartup.choose(prefs, Lang.RUSSIAN);
        try (ActivityController<MainActivity> controller = home()) {
            MainActivity home = controller.get();
            Dialog choice = openItem(home, SettingsMenuV2.Item.LANGUAGE);
            assertNotNull(find(choice, "Язык"));
            assertTrue("the language in use is marked", find(choice, "Русский").isSelected());
            assertFalse(find(choice, "English").isSelected());
            assertTrue("a choice in the settings can be left without choosing", shadowOf(choice).isCancelable());
            assertTrue(find(choice, "English").performClick());
            idle();
            assertFalse(choice.isShowing());
            assertEquals(Lang.ENGLISH, Lang.current());
            assertEquals("en", prefs.getString(LanguageStartup.KEY, null));

            home.action("settings");
            Dialog menu = layout(latest());
            assertNotNull(find(menu, "Settings"));
            View tile = menu.getWindow().getDecorView().findViewWithTag(SettingsMenuV2.Item.LANGUAGE);
            assertEquals("the tile names the language in use, in that language", "Language\nEnglish",
                    ((TextView) tile).getText().toString());
            assertTrue(tile.performClick());
            choice = layout(latest());
            assertTrue(find(choice, "English").isSelected());
            assertTrue(find(choice, "中文").performClick());
            idle();
            assertEquals(Lang.CHINESE, Lang.current());

            choice = openItem(home, SettingsMenuV2.Item.LANGUAGE);
            assertNotNull(find(choice, "语言"));
            assertTrue(find(choice, "Русский").performClick());
            idle();
            assertEquals(Lang.RUSSIAN, Lang.current());
            assertEquals("ru", prefs.getString(LanguageStartup.KEY, null));
            home.action("settings");
            assertNotNull(find(layout(latest()), "Настройки"));
        }
    }

    // The places of the texts are measured on API 28 only: for API 23 Robolectric has no real text measuring
    // (every letter is one pixel wide there, and nothing is drawn), so a check of sizes on it would pass anything.
    @Test @Config(sdk = 28, qualifiers = STANDARD) public void russianFits() throws Exception { sweep(Lang.RUSSIAN, "standard"); }
    @Test @Config(sdk = 28, qualifiers = STANDARD) public void englishFits() throws Exception { sweep(Lang.ENGLISH, "standard"); }
    @Test @Config(sdk = 28, qualifiers = STANDARD) public void chineseFits() throws Exception { sweep(Lang.CHINESE, "standard"); }
    @Test @Config(sdk = 28, qualifiers = TURNED) public void russianFitsTurned() throws Exception { sweep(Lang.RUSSIAN, "landscape"); }
    @Test @Config(sdk = 28, qualifiers = TURNED) public void englishFitsTurned() throws Exception { sweep(Lang.ENGLISH, "landscape"); }
    @Test @Config(sdk = 28, qualifiers = TURNED) public void chineseFitsTurned() throws Exception { sweep(Lang.CHINESE, "landscape"); }
    @Test @Config(sdk = 28, qualifiers = SHORT) public void russianFitsShort() throws Exception { sweep(Lang.RUSSIAN, "short"); }
    @Test @Config(sdk = 28, qualifiers = SHORT) public void englishFitsShort() throws Exception { sweep(Lang.ENGLISH, "short"); }
    @Test @Config(sdk = 28, qualifiers = SHORT) public void chineseFitsShort() throws Exception { sweep(Lang.CHINESE, "short"); }

    /**
     * Opens every window the settings and the dashboard lead to, then every window one tap further, and looks
     * at each text in them: whole, inside its place, and in the language chosen.
     */
    private void sweep(int language, String screen) throws Exception {
        LanguageStartup.choose(prefs(), language);
        Set<String> problems = new LinkedHashSet<>();
        List<String> opened = new ArrayList<>();
        int[] counts = new int[2];
        try (ActivityController<MainActivity> controller = homeWithServices()) {
            MainActivity home = controller.get();
            closeAll();
            // A reading of the battery, without which the launcher does not offer to match its temperature.
            VehicleState car = new VehicleState();
            car.batteryTemperatureRaw = 40;
            java.lang.reflect.Field shown = MainActivity.class.getDeclaredField("vehicleState");
            shown.setAccessible(true);
            List<Runnable> ways = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (SettingsMenuV2.Item item : SettingsMenuV2.Item.values()) {
                names.add(item.name());
                ways.add(() -> {
                    home.action("settings");
                    Dialog menu = layout(latest());
                    // Set after the launcher's service has had its say: it reports a car that has told it nothing.
                    try { shown.set(home, car); } catch (IllegalAccessException impossible) { throw new AssertionError(impossible); }
                    if (item.ordinal() == 0) inspect(menu, "settings", language, problems, counts);
                    assertTrue(menu.getWindow().getDecorView().findViewWithTag(item).performClick());
                    idle();
                    if (menu.isShowing()) menu.dismiss();
                });
            }
            for (String action : ACTIONS) {
                names.add(action);
                ways.add(() -> { home.action(action); idle(); });
            }
            names.add("data");
            ways.add(() -> TelemetryDialog.show(home, new VehicleState(), new QuickControlsState()));

            home.action("settings");
            save(layout(latest()), language, screen, "settings");
            // The ADB tile with the longest address there can be in its name.
            java.lang.reflect.Field menuShown = MainActivity.class.getDeclaredField("settingsMenu");
            menuShown.setAccessible(true);
            // The reading of the ADB state comes back from its own thread and puts the real address (none here)
            // back, so the address is set once the main thread is idle and the window is measured without idling.
            Dialog withAddress = latest();
            ((SettingsMenuV2) menuShown.get(home)).setAdbAddress("192.168.100.100");
            measured(withAddress);
            android.widget.TextView adb = withAddress.getWindow().getDecorView().findViewWithTag(SettingsMenuV2.Item.ADB);
            assertTrue("the address is in the name of the ADB tile: " + adb.getText(),
                    adb.getText().toString().startsWith("ADB (192.168.100.100)\n"));
            inspect(withAddress, "settings with the address of ADB", language, problems, counts);
            save(withAddress, language, screen, "settings-adb");
            closeAll();
            for (int w = 0; w < ways.size(); w++) {
                String name = names.get(w);
                ways.get(w).run();
                List<Dialog> first = showing();
                if (first.isEmpty()) continue;
                opened.add(name);
                for (Dialog dialog : first) inspect(layout(dialog), name, language, problems, counts);
                save(first.get(first.size() - 1), language, screen, name);
                // The choice of the language is the one window whose buttons would change what is being looked at.
                int targets = name.equals("LANGUAGE") ? 0 : targets(first.get(first.size() - 1)).size();
                closeAll();
                for (int k = 0; k < targets; k++) {
                    ways.get(w).run();
                    List<Dialog> again = showing();
                    if (again.isEmpty()) break;
                    List<View> views = targets(layout(again.get(again.size() - 1)));
                    if (k >= views.size()) { closeAll(); break; }
                    String where = name + " > " + describe(views.get(k));
                    views.get(k).performClick();
                    idle();
                    for (Dialog dialog : showing()) inspect(layout(dialog), where, language, problems, counts);
                    closeAll();
                    assertEquals("the language stays as chosen after " + where, language, Lang.current());
                }
            }
        }
        System.out.printf("API %d %s %s | %d windows, %d texts | opened %s%n", Build.VERSION.SDK_INT, Lang.code(language),
                screen, counts[0], counts[1], opened);
        for (String problem : problems) System.out.println("FIT-PROBLEM " + Lang.code(language) + " " + screen + " | " + problem);
        assertTrue(problems.size() + " texts do not fit or are not translated, the first: "
                + (problems.isEmpty() ? "" : problems.iterator().next()), problems.isEmpty());
        assertTrue("the windows of the settings were opened: " + opened, opened.containsAll(Arrays.asList(
                "RANGE", "AVERAGE_WINDOW", "SPEED", "SOUND_ALERTS", "AUTOPLAY", "THEME", "LANGUAGE",
                "NAVIGATION", "VIDEO", "SHORTCUTS", "CLOCK", "CLIMATE_INSET", "HELP", "data")));
    }

    private static void inspect(Dialog dialog, String where, int language, Set<String> problems, int[] counts) {
        View decor = dialog.getWindow().getDecorView();
        DisplayMetrics screen = decor.getResources().getDisplayMetrics();
        counts[0]++;
        if (decor.getWidth() > screen.widthPixels || decor.getHeight() > screen.heightPixels) {
            problems.add(where + ": the window " + decor.getWidth() + "x" + decor.getHeight() + " is larger than the screen");
        }
        for (View view : all(decor)) {
            if (!view.isShown()) continue;
            CharSequence described = view.getContentDescription();
            if (described != null && foreign(described.toString(), language)) {
                problems.add(where + ": the spoken name is left in Russian: " + described);
            }
            if (!(view instanceof TextView)) continue;
            TextView text = (TextView) view;
            CharSequence hint = text.getHint();
            if (hint != null && foreign(hint.toString(), language)) problems.add(where + ": the hint is left in Russian: " + hint);
            if (text.getText().length() == 0) continue;
            counts[1]++;
            String shown = text.getText().toString().replace('\n', ' ');
            if (foreign(shown, language)) problems.add(where + ": left in Russian: " + shown);
            String misfit = fit(text);
            if (misfit != null) problems.add(where + ": " + misfit + ": " + shown);
        }
    }

    /** Cyrillic in a language that is not written in it, apart from the names that are Russian everywhere. */
    private static boolean foreign(String text, int language) {
        if (language == Lang.RUSSIAN) return false;
        for (String name : RUSSIAN_NAMES) text = text.replace(name, "");
        for (int i = 0; i < text.length(); i++) {
            if (Character.UnicodeBlock.of(text.charAt(i)) == Character.UnicodeBlock.CYRILLIC) return true;
        }
        return false;
    }

    /** What is wrong with the place of a text, or null: cut, taller or wider than its view, or outside what holds it. */
    private static String fit(TextView text) {
        Layout layout = text.getLayout();
        if (layout == null) return "is not laid out";
        boolean typed = text instanceof EditText;
        int usable = text.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight();
        for (int i = 0; i < layout.getLineCount(); i++) {
            if (layout.getEllipsisCount(i) > 0) return "is cut with an ellipsis";
            // The line as its letters measure: a line the layout broke inside a word reports the whole word as its width.
            float wide = Layout.getDesiredWidth(text.getText(), layout.getLineStart(i), layout.getLineVisibleEnd(i), text.getPaint());
            if (!typed && Math.min(wide, layout.getLineMax(i)) > usable + 1) {
                return "is wider than its place by " + Math.round(Math.min(wide, layout.getLineMax(i)) - usable) + " px";
            }
        }
        if (!typed && layout.getHeight() > text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom()) {
            return "is taller than its place";
        }
        // Nothing that holds the text may clip it; what scrolls shows the rest when moved.
        boolean scrollsDown = false;
        Rect place = new Rect(0, 0, text.getWidth(), text.getHeight());
        View child = text;
        for (ViewParent parent = text.getParent(); parent instanceof ViewGroup; parent = parent.getParent()) {
            ViewGroup group = (ViewGroup) parent;
            place.offset(child.getLeft() - group.getScrollX(), child.getTop() - group.getScrollY());
            boolean down = group instanceof ScrollView || group instanceof AbsListView;
            boolean across = group instanceof HorizontalScrollView;
            if (!across && (place.left < -1 || place.right > group.getWidth() + 1)) return "runs out of its window sideways";
            if (!down && !scrollsDown && (place.top < -1 || place.bottom > group.getHeight() + 1)) {
                return "runs out of its window downwards";
            }
            if (down) {
                scrollsDown = true;
                place.top = Math.max(place.top, 0);
                place.bottom = Math.min(place.bottom, group.getHeight());
            }
            if (across) {
                place.left = Math.max(place.left, 0);
                place.right = Math.min(place.right, group.getWidth());
            }
            child = group;
        }
        return null;
    }

    /** What a finger can do in a window, in the order of the screen; typing and sliders are left alone. */
    private static List<View> targets(Dialog dialog) {
        List<View> found = new ArrayList<>();
        for (View view : all(dialog.getWindow().getDecorView())) {
            if (view.isShown() && view.isClickable() && view.isEnabled() && !(view instanceof EditText)
                    && !(view instanceof SeekBar)) {
                found.add(view);
            }
        }
        return found;
    }

    private static String describe(View view) {
        if (view instanceof TextView && ((TextView) view).getText().length() > 0) {
            return ((TextView) view).getText().toString().replace('\n', ' ');
        }
        return view.getContentDescription() != null ? view.getContentDescription().toString() : view.getClass().getSimpleName();
    }

    private static List<View> all(View root) {
        List<View> found = new ArrayList<>();
        collect(root, found);
        return found;
    }

    private static void collect(View view, List<View> found) {
        found.add(view);
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), found);
    }

    private static TextView find(Dialog dialog, String text) {
        for (View view : all(dialog.getWindow().getDecorView())) {
            if (view instanceof TextView && view.isShown() && text.contentEquals(((TextView) view).getText())) return (TextView) view;
        }
        return null;
    }

    private static Dialog openItem(MainActivity home, SettingsMenuV2.Item item) {
        home.action("settings");
        Dialog menu = layout(latest());
        assertTrue(menu.getWindow().getDecorView().findViewWithTag(item).performClick());
        idle();
        assertFalse(menu.isShowing());
        Dialog opened = layout(latest());
        assertNotSame(menu, opened);
        return opened;
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    private static Dialog latest() {
        idle();
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull("a window is open", dialog);
        return dialog;
    }

    private static List<Dialog> showing() {
        idle();
        List<Dialog> open = new ArrayList<>();
        for (Dialog dialog : ShadowDialog.getShownDialogs()) if (dialog.isShowing()) open.add(dialog);
        return open;
    }

    private static void closeAll() {
        for (Dialog dialog : showing()) dialog.dismiss();
        idle();
    }

    private static Dialog layout(Dialog dialog) {
        idle();
        return measured(dialog);
    }

    /** Measures the window as it is now, without letting the main thread run what is waiting for it. */
    private static Dialog measured(Dialog dialog) {
        WindowManager.LayoutParams p = dialog.getWindow().getAttributes();
        View decor = dialog.getWindow().getDecorView();
        DisplayMetrics screen = decor.getResources().getDisplayMetrics();
        // Robolectric gave the window a size of its own when it was shown; every view is measured again for this one.
        for (View view : all(decor)) view.forceLayout();
        decor.measure(p.width > 0 ? makeMeasureSpec(p.width, EXACTLY) : makeMeasureSpec(screen.widthPixels, AT_MOST),
                p.height > 0 ? makeMeasureSpec(p.height, EXACTLY) : makeMeasureSpec(screen.heightPixels, AT_MOST));
        decor.layout(0, 0, decor.getMeasuredWidth(), decor.getMeasuredHeight());
        return dialog;
    }

    /** The window as drawn, for a person to look at: build/preview-language/<code>/windows. */
    private static void save(Dialog dialog, int language, String screen, String name) throws Exception {
        View decor = layout(dialog).getWindow().getDecorView();
        if (decor.getWidth() <= 0 || decor.getHeight() <= 0) return;
        String file = screen + "-" + name.replace(':', '-');
        draw(decor, language, file);
        // A long text scrolls in its window; drawn whole, it shows the lines the window hides.
        for (View view : all(decor)) {
            if (view instanceof TextView && view.getHeight() > decor.getHeight()) draw(view, language, file + "-text");
        }
    }

    private static void draw(View view, int language, String file) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(view instanceof TextView ? 0xffffffff : 0xff0b1220);
        view.draw(canvas);
        File folder = new File(System.getProperty("settings.windows"), Lang.code(language) + "/windows");
        folder.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(folder, file + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
    }
}
