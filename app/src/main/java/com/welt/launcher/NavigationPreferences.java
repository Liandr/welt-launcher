package com.welt.launcher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * The navigation tab always shows Open HeadUnit. Its visibility and its screen arrangement are
 * independent, so hiding the tab remembers the arrangement.
 */
final class NavigationPreferences {
    private NavigationPreferences() { }

    static boolean isEnabled(SharedPreferences prefs) { return LauncherEdition.navigationTabEnabled(prefs); }

    /** Arrangements of the navigation tab, in the order of DashboardV2.NAV_LINE, NAV_MAP_ONLY and NAV_FULL. */
    static final String[] LAYOUT_LABELS = {Lang.key("Карта и ярлыки"), Lang.key("Только карта"), Lang.key("Все приборы")};
    static final String[] LAYOUT_HINTS = {
            Lang.key("Над картой одна строка приборов: скорость, передача, режим, заряд и запас хода. Ярлыки приложений остаются внизу."),
            Lang.key("Та же строка приборов, а ярлыки приложений скрыты — карта занимает всю высоту экрана."),
            Lang.key("Над картой остаются часы, заряд, запас хода, режимы и строка предупреждений; ярлыки внизу. Карта ниже, чем в первых двух видах.")};
    static final String LAYOUT_NOTE = Lang.key("Когда экран повёрнут в альбомное положение, первые два вида отдают карте всю ширину между вкладками и столбцом приборов у правого края. «Все приборы» оставляет справа плеер, приборы и ярлыки, как на остальных вкладках.");

    static int layout(SharedPreferences prefs) { return DashboardV2.navigationStyle(prefs); }

    static void show(Activity activity, SharedPreferences prefs, V2Dialogs.EditGuard guard, Runnable changed) {
        V2Dialogs.Panel panel = new V2Dialogs.Panel(activity, SettingsMenuV2.Item.NAVIGATION.label());
        ScrollView scroll = new ScrollView(activity);
        LinearLayout form = panel.column();
        scroll.addView(form);
        panel.body.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

        Switch enabled = toggle(panel, Lang.t("Показывать вкладку"), isEnabled(prefs));
        form.addView(enabled);

        form.addView(panel.text(Lang.t("Во вкладке работает Open HeadUnit: Android Auto с телефона."), 15, V2Dialogs.MUTED, false));

        LinearLayout layouts = panel.column();
        panel.addRule(layouts);
        layouts.addView(panel.text(Lang.t("Вид экрана навигации"), 16, V2Dialogs.ACCENT, true));
        RadioGroup arrangement = new RadioGroup(activity);
        RadioButton[] styles = new RadioButton[LAYOUT_LABELS.length];
        for (int i = 0; i < styles.length; i++) styles[i] = addChoice(panel, arrangement, Lang.t(LAYOUT_LABELS[i]));
        arrangement.check(styles[layout(prefs)].getId());
        layouts.addView(arrangement);
        TextView layoutHint = panel.text(Lang.t(LAYOUT_HINTS[layout(prefs)]), 15, V2Dialogs.MUTED, false);
        layouts.addView(layoutHint);
        if (ScreenRotation.isSupported()) layouts.addView(panel.text(Lang.t(LAYOUT_NOTE), 15, V2Dialogs.MUTED, false));
        layouts.setVisibility(enabled.isChecked() ? View.VISIBLE : View.GONE);
        form.addView(layouts);
        View.OnClickListener arrange = new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (!guard.mayEdit()) {
                    arrangement.check(styles[layout(prefs)].getId());
                    return;
                }
                int chosen = 0;
                for (int i = 0; i < styles.length; i++) if (view == styles[i]) chosen = i;
                if (layout(prefs) == chosen) return;
                prefs.edit().putInt(DashboardV2.NAV_STYLE_KEY, chosen).apply();
                layoutHint.setText(Lang.t(LAYOUT_HINTS[chosen]));
                changed.run();
            }
        };
        for (RadioButton style : styles) style.setOnClickListener(arrange);

        // The cluster follows Android Auto whether or not the launcher has a navigation tab.
        if (ClusterMapSwitch.isSupported(activity)) {
            LinearLayout cluster = panel.column();
            panel.addRule(cluster);
            cluster.addView(panel.text(Lang.t("Приборная панель"), 16, V2Dialogs.ACCENT, true));
            Switch clusterMap = toggle(panel, Lang.t("Карта при запуске Android Auto"), ClusterMapSwitch.isEnabled(prefs));
            cluster.addView(clusterMap);
            cluster.addView(panel.text(Lang.t("Когда Android Auto начинает показ, приборная панель сама переходит на страницу карты, как после кнопки на руле. Другую страницу по-прежнему выбирает кнопка на руле."),
                    15, V2Dialogs.MUTED, false));
            form.addView(cluster);
            clusterMap.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton control, boolean checked) {
                    if (!guard.mayEdit()) {
                        control.setChecked(ClusterMapSwitch.isEnabled(prefs));
                        return;
                    }
                    prefs.edit().putBoolean(ClusterMapSwitch.PREFERENCE, checked).apply();
                }
            });
        }

        enabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton control, boolean checked) {
                if (!guard.mayEdit()) {
                    control.setChecked(isEnabled(prefs));
                    return;
                }
                prefs.edit().putBoolean(LauncherEdition.NAVIGATION_TAB_ENABLED, checked).apply();
                layouts.setVisibility(checked ? View.VISIBLE : View.GONE);
                changed.run();
            }
        });
        panel.show(.7f);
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
