package com.welt.launcher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** The video tab: whether it is shown, which site it opens, how the screen is arranged and whether the picture hides in motion. */
final class VideoPreferences {
    static final String ENABLED = "video_tab_enabled";
    static final String SITE = "video_site";
    static final String CUSTOM_URL = "video_custom_url";
    static final String HIDE_IN_MOTION = "video_hide_in_motion";
    private static final String[] WEBVIEW_PACKAGES = {"com.google.android.webview", "com.android.webview"};

    private VideoPreferences() { }

    static boolean isEnabled(SharedPreferences prefs) { return prefs.getBoolean(ENABLED, false); }

    static String site(SharedPreferences prefs) {
        return VideoSites.IDS[VideoSites.index(prefs.getString(SITE, VideoSites.YOUTUBE))];
    }

    static String customUrl(SharedPreferences prefs) { return prefs.getString(CUSTOM_URL, ""); }

    static boolean hidesInMotion(SharedPreferences prefs) { return prefs.getBoolean(HIDE_IN_MOTION, true); }

    /** Arrangements of the video tab, in the order of DashboardV2.NAV_LINE, NAV_MAP_ONLY and NAV_FULL. */
    static final String[] LAYOUT_LABELS = {Lang.key("Видео и ярлыки"), Lang.key("Только видео"), Lang.key("Все приборы")};
    static final String[] LAYOUT_HINTS = {
            Lang.key("Над видео одна строка приборов: скорость, передача, режим, заряд и запас хода. Ярлыки приложений остаются внизу."),
            Lang.key("Та же строка приборов, а ярлыки приложений скрыты — видео занимает всю высоту экрана."),
            Lang.key("Над видео остаются часы, заряд, запас хода, режимы и строка предупреждений; ярлыки внизу. Видео ниже, чем в первых двух видах.")};
    static final String LAYOUT_NOTE = Lang.key("Экран поворачивается кнопкой над видео или кнопкой автомобиля. В альбомном положении первые два вида отдают видео всю ширину между вкладками и столбцом приборов у правого края. «Все приборы» оставляет справа плеер, приборы и ярлыки, как на остальных вкладках.");

    static int layout(SharedPreferences prefs) { return DashboardV2.videoStyle(prefs); }

    /** First page of the tab, or null while an own address is chosen and not typed. */
    static String startUrl(SharedPreferences prefs) { return VideoSites.startUrl(site(prefs), customUrl(prefs)); }

    static String title(SharedPreferences prefs) { return VideoSites.title(site(prefs), customUrl(prefs)); }

    static void show(final Activity activity, final SharedPreferences prefs, final V2Dialogs.EditGuard guard,
                     final Runnable changed) {
        final V2Dialogs.Panel panel = new V2Dialogs.Panel(activity, SettingsMenuV2.Item.VIDEO.label());
        ScrollView scroll = new ScrollView(activity);
        LinearLayout form = panel.column();
        scroll.addView(form);
        panel.body.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

        final Switch enabled = toggle(panel, Lang.t("Показывать вкладку «Видео»"), isEnabled(prefs));
        form.addView(enabled);
        form.addView(panel.text(Lang.t("Вкладка появляется в левом столбце под «Комфортом» и открывает выбранный сайт."),
                15, V2Dialogs.MUTED, false));

        final LinearLayout details = panel.column();
        panel.addRule(details);
        details.addView(panel.text(Lang.t("Сайт"), 16, V2Dialogs.ACCENT, true));
        final RadioGroup choices = new RadioGroup(activity);
        final RadioButton[] sites = new RadioButton[VideoSites.IDS.length];
        for (int i = 0; i < sites.length; i++) sites[i] = addChoice(panel, choices, Lang.t(VideoSites.LABELS[i]));
        choices.check(sites[VideoSites.index(site(prefs))].getId());
        details.addView(choices);

        final LinearLayout own = panel.column();
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final EditText address = new EditText(activity);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setImeOptions(EditorInfo.IME_ACTION_DONE);
        address.setHint("example.com");
        address.setHintTextColor(V2Dialogs.MUTED);
        address.setTextColor(V2Dialogs.INK);
        address.setTextSize(18);
        address.setText(customUrl(prefs));
        address.setContentDescription(Lang.t("Адрес своего сайта"));
        address.setPadding(panel.dp(12), 0, panel.dp(12), 0);
        address.setBackground(panel.shape(V2Dialogs.FIELD, V2Dialogs.LINE, 12));
        row.addView(address, new LinearLayout.LayoutParams(0, panel.dp(52), 1));
        TextView save = panel.button(Lang.t("Сохранить"), true);
        save.setPadding(panel.dp(16), 0, panel.dp(16), 0);
        LinearLayout.LayoutParams saveSize = new LinearLayout.LayoutParams(-2, panel.dp(52));
        saveSize.setMarginStart(panel.dp(12));
        row.addView(save, saveSize);
        own.addView(row);
        final TextView saved = panel.text("", 15, V2Dialogs.MUTED, false);
        saved.setPadding(0, panel.dp(6), 0, 0);
        own.addView(saved);
        describeAddress(saved, customUrl(prefs));
        own.setVisibility(VideoSites.CUSTOM.equals(site(prefs)) ? View.VISIBLE : View.GONE);
        details.addView(own);

        panel.addRule(details);
        details.addView(panel.text(Lang.t("Вид экрана видео"), 16, V2Dialogs.ACCENT, true));
        final RadioGroup arrangement = new RadioGroup(activity);
        final RadioButton[] styles = new RadioButton[LAYOUT_LABELS.length];
        for (int i = 0; i < styles.length; i++) styles[i] = addChoice(panel, arrangement, Lang.t(LAYOUT_LABELS[i]));
        arrangement.check(styles[layout(prefs)].getId());
        details.addView(arrangement);
        final TextView layoutHint = panel.text(Lang.t(LAYOUT_HINTS[layout(prefs)]), 15, V2Dialogs.MUTED, false);
        details.addView(layoutHint);
        if (ScreenRotation.isSupported()) {
            TextView note = panel.text(Lang.t(LAYOUT_NOTE), 15, V2Dialogs.MUTED, false);
            note.setPadding(0, panel.dp(8), 0, 0);
            details.addView(note);
        }
        View.OnClickListener arrange = new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (!guard.mayEdit()) {
                    arrangement.check(styles[layout(prefs)].getId());
                    return;
                }
                int chosen = 0;
                for (int i = 0; i < styles.length; i++) if (view == styles[i]) chosen = i;
                if (layout(prefs) == chosen) return;
                prefs.edit().putInt(DashboardV2.VIDEO_STYLE_KEY, chosen).apply();
                layoutHint.setText(Lang.t(LAYOUT_HINTS[chosen]));
                changed.run();
            }
        };
        for (RadioButton style : styles) style.setOnClickListener(arrange);

        panel.addRule(details);
        final Switch hide = toggle(panel, Lang.t("Скрывать изображение в движении"), hidesInMotion(prefs));
        details.addView(hide);
        details.addView(panel.text(Lang.t("Пока автомобиль едет, страницу закрывает заставка, а звук продолжает играть. На стоянке изображение возвращается."), 15, V2Dialogs.MUTED, false));

        panel.addRule(details);
        details.addView(panel.text(engineNote(activity), 15, V2Dialogs.MUTED, false));
        details.setVisibility(enabled.isChecked() ? View.VISIBLE : View.GONE);
        form.addView(details);

        enabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton control, boolean checked) {
                if (!guard.mayEdit()) {
                    control.setChecked(isEnabled(prefs));
                    return;
                }
                prefs.edit().putBoolean(ENABLED, checked).apply();
                details.setVisibility(checked ? View.VISIBLE : View.GONE);
                changed.run();
            }
        });
        View.OnClickListener choose = new View.OnClickListener() {
            @Override public void onClick(View view) {
                int current = VideoSites.index(site(prefs));
                if (!guard.mayEdit()) {
                    choices.check(sites[current].getId());
                    return;
                }
                int chosen = current;
                for (int i = 0; i < sites.length; i++) if (view == sites[i]) chosen = i;
                own.setVisibility(VideoSites.CUSTOM.equals(VideoSites.IDS[chosen]) ? View.VISIBLE : View.GONE);
                if (chosen == current) return;
                prefs.edit().putString(SITE, VideoSites.IDS[chosen]).apply();
                changed.run();
            }
        };
        for (RadioButton site : sites) site.setOnClickListener(choose);
        final Runnable store = new Runnable() {
            @Override public void run() {
                if (!guard.mayEdit()) return;
                String url = VideoSites.normalize(address.getText().toString());
                if (url == null) {
                    address.setError(Lang.t("Введите адрес сайта, например example.com"));
                    return;
                }
                address.setError(null);
                address.setText(url);
                address.setSelection(url.length());
                prefs.edit().putString(CUSTOM_URL, url).apply();
                describeAddress(saved, url);
                InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
                if (keyboard != null) keyboard.hideSoftInputFromWindow(address.getWindowToken(), 0);
                panel.body.requestFocus();
                changed.run();
            }
        };
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { store.run(); }
        });
        address.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView view, int action, KeyEvent event) {
                boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN;
                if (action != EditorInfo.IME_ACTION_DONE && !enter) return false;
                store.run();
                return true;
            }
        });
        hide.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton control, boolean checked) {
                if (!guard.mayEdit()) {
                    control.setChecked(hidesInMotion(prefs));
                    return;
                }
                prefs.edit().putBoolean(HIDE_IN_MOTION, checked).apply();
                changed.run();
            }
        });
        panel.show(.7f);
    }

    private static void describeAddress(TextView line, String stored) {
        String url = VideoSites.normalize(stored);
        line.setText(url == null ? Lang.t("Адрес не задан. Достаточно имени сайта: https добавится само.")
                : Lang.t("Вкладка откроет ") + url);
    }

    /** Names the browser engine of the head unit, so an old one explains a site that does not work. */
    static String engineNote(Activity activity) {
        String version = null;
        for (String name : WEBVIEW_PACKAGES) {
            try {
                version = activity.getPackageManager().getPackageInfo(name, 0).versionName;
                break;
            } catch (PackageManager.NameNotFoundException | RuntimeException absent) {
                // Try the next provider.
            }
        }
        String engine = version == null ? Lang.t("Системный WebView на этом головном устройстве не найден.")
                : Lang.f("Страницы показывает системный WebView головного устройства, версия %s.", version);
        return engine + Lang.t(" Движок старый: часть сайтов работает в нём не полностью. Открывайте только знакомые сайты.");
    }

    private static Switch toggle(V2Dialogs.Panel panel, String label, boolean checked) {
        Switch control = new Switch(panel.activity);
        control.setText(label);
        control.setTextColor(V2Dialogs.INK);
        control.setTextSize(18);
        control.setGravity(Gravity.CENTER_VERTICAL);
        control.setMinimumHeight(panel.dp(54));
        control.setSwitchPadding(panel.dp(12));
        control.setShowText(false);
        control.setTrackTintList(V2Dialogs.switchTrack());
        control.setThumbTintList(V2Dialogs.switchThumb());
        control.setChecked(checked);
        return control;
    }

    private static RadioButton addChoice(V2Dialogs.Panel panel, RadioGroup choices, String label) {
        RadioButton choice = new RadioButton(panel.activity);
        choice.setId(View.generateViewId());
        choice.setText(label);
        choice.setTextColor(V2Dialogs.INK);
        choice.setTextSize(18);
        choice.setMinimumHeight(panel.dp(52));
        choice.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{V2Dialogs.ACCENT, V2Dialogs.MUTED}));
        choices.addView(choice, new RadioGroup.LayoutParams(-1, -2));
        return choice;
    }
}
