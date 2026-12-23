package com.welt.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Settings use the launcher's visible content area, including its configurable climate inset. */
final class SettingsMenuV2 {
    enum Item {
        RANGE(Lang.key("Запас хода"), Icon.ROUTE),
        AVERAGE_WINDOW(Lang.key("Окно среднего расхода"), Icon.CHART),
        SPEED(Lang.key("Поправка скорости"), Icon.GAUGE),
        SOUND_ALERTS(Lang.key("Звуковые уведомления"), Icon.BELL),
        BLUETOOTH(Lang.key("Телефон Bluetooth"), Icon.BLUETOOTH),
        AUTOPLAY(Lang.key("Автовоспроизведение"), Icon.AUTOPLAY),
        NETWORK(Lang.key("Обновить сеть 4G"), Icon.SIGNAL),
        ADB("ADB", Icon.TERMINAL),
        NAVIGATION(Lang.key("Навигация"), Icon.NAVIGATION),
        VIDEO(Lang.key("Видео"), Icon.VIDEO),
        SHORTCUTS(Lang.key("Ярлыки приложений"), Icon.APPS),
        CLOCK(Lang.key("Коррекция часов"), Icon.CLOCK),
        CLIMATE_INSET(Lang.key("Отступ над климатом"), Icon.INSET),
        PIN_HOME(Lang.key("Домашний экран после загрузки"), Icon.HOME),
        THEME(Lang.key("Тема оформления"), Icon.THEME),
        LANGUAGE(Lang.key("Язык"), Icon.GLOBE),
        SYSTEM(Lang.key("Системные настройки"), Icon.CONTROLS),
        HELP(Lang.key("Помощь"), Icon.HELP);

        private final String key;
        final Icon icon;

        Item(String key, Icon icon) {
            this.key = key;
            this.icon = icon;
        }

        /** The item's name in the current language. */
        String label() { return Lang.t(key); }
    }

    interface Selection { void open(Item item); }

    private final View owner;
    private final int bottomInsetPx;
    private final Selection selection;
    private final Dialog dialog;
    private final LinearLayout panel, groups;
    private final LayoutInflater inflater;
    private final Theme theme = Theme.get();
    private int columns;
    private Button adbButton;
    private String adbStatus = Lang.t("Проверка…");
    /** The address of the head unit that ADB is reached at; null when it is in no network. */
    private String adbAddress;
    private boolean adbActionable;

    static SettingsMenuV2 show(Activity activity, int bottomInsetPx, String version, Selection selection) {
        SettingsMenuV2 menu = new SettingsMenuV2(activity, bottomInsetPx, version, selection);
        menu.open();
        return menu;
    }

    boolean isShowing() {
        return dialog.isShowing();
    }

    void setAdbStatus(String status, boolean actionable) {
        if (adbStatus.equals(status) && adbActionable == actionable) return;
        adbStatus = status;
        adbActionable = actionable;
        updateAdbButton();
    }

    /** The address goes into the name of the tile, in brackets: where to connect to is seen before the press. */
    void setAdbAddress(String address) {
        if (address != null && address.isEmpty()) address = null;
        if (address == null ? adbAddress == null : address.equals(adbAddress)) return;
        adbAddress = address;
        updateAdbButton();
    }

    static String adbLabel(String address) {
        return address == null ? Item.ADB.label() : Item.ADB.label() + " (" + address + ")";
    }

    private void updateAdbButton() {
        if (adbButton == null) return;
        adbButton.setText(adbLabel(adbAddress) + "\n" + adbStatus);
        adbButton.setEnabled(adbActionable);
        adbButton.setAlpha(adbActionable ? 1f : .7f);
    }

    private SettingsMenuV2(Activity activity, int bottomInsetPx, String version, Selection selection) {
        owner = activity.findViewById(android.R.id.content);
        this.bottomInsetPx = bottomInsetPx;
        this.selection = selection;
        dialog = new Dialog(activity, V2Dialogs.dialogTheme());
        dialog.setTitle(Lang.t("Настройки"));
        dialog.setCanceledOnTouchOutside(true);
        inflater = dialog.getLayoutInflater();
        panel = (LinearLayout) inflater.inflate(R.layout.v2_settings_menu, null);
        groups = (LinearLayout) panel.findViewById(R.id.settings_groups);
        panel.setBackground(shape(theme.solidCard(), theme.stroke, 1, 24));
        // The layout file carries the Russian words; the language of the settings replaces them here.
        TextView title = (TextView) panel.findViewById(R.id.settings_title);
        title.setText(Lang.t("Настройки"));
        title.setTextColor(theme.text);
        panel.findViewById(R.id.settings_divider).setBackgroundColor(theme.stroke);
        TextView credit = (TextView) panel.findViewById(R.id.settings_credit);
        credit.setText(Lang.t("Разработано @liandr_ru weltmeister-car.ru"));
        credit.setTextColor(theme.muted);
        ImageButton close = (ImageButton) panel.findViewById(R.id.settings_close);
        close.setContentDescription(Lang.t("Закрыть"));
        close.setBackground(tile());
        close.setImageDrawable(new IconDrawable(Icon.CLOSE, theme.text, 0, dp(24)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dialog.dismiss(); }
        });
        TextView versionLabel = (TextView) panel.findViewById(R.id.settings_version);
        versionLabel.setTextColor(theme.muted);
        if (version == null || version.isEmpty()) versionLabel.setVisibility(View.GONE);
        else versionLabel.setText(Lang.t("Версия ") + version);
        dialog.setContentView(panel);
    }

    private void open() {
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.getDecorView().setPadding(0, 0, 0, 0);
        window.setDimAmount(theme.light ? .32f : .55f);
        fitWindow();
        final View.OnLayoutChangeListener resize = new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) fitWindow();
            }
        };
        owner.addOnLayoutChangeListener(resize);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) { owner.removeOnLayoutChangeListener(resize); }
        });
        dialog.show();
    }

    private void fitWindow() {
        Rect frame = new Rect();
        Rect available = V2Dialogs.visibleContent(owner, frame, bottomInsetPx);
        int width = Math.max(1, Math.min(dp(824), available.width() - dp(32)));
        int heightLimit = Math.max(1, available.height() - dp(32));
        float fontScale = owner.getResources().getConfiguration().fontScale;
        int gridWidth = width - panel.getPaddingLeft() - panel.getPaddingRight();
        int newColumns = gridWidth >= dp(448) * Math.max(1f, fontScale) ? 2 : 1;
        if (columns != newColumns) {
            columns = newColumns;
            groups.removeAllViews();
            addSection(Lang.t("Поездка и батарея"), Item.RANGE, Item.AVERAGE_WINDOW, Item.SPEED, Item.SOUND_ALERTS);
            addSection(Lang.t("Связь и система"), Item.BLUETOOTH, Item.AUTOPLAY, Item.NETWORK, Item.ADB, Item.SYSTEM);
            addSection(Lang.t("Экран лаунчера"), Item.THEME, Item.LANGUAGE, Item.NAVIGATION, Item.VIDEO, Item.SHORTCUTS,
                    Item.CLOCK, Item.CLIMATE_INSET, Item.PIN_HOME, Item.HELP);
        }
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightLimit, View.MeasureSpec.AT_MOST));
        Window window = dialog.getWindow();
        WindowManager.LayoutParams params = window.getAttributes();
        params.width = width;
        params.height = Math.min(heightLimit, panel.getMeasuredHeight());
        params.gravity = Gravity.CENTER;
        params.x = available.centerX() - frame.centerX();
        params.y = available.centerY() - frame.centerY();
        window.setAttributes(params);
    }

    private void addSection(String title, Item... items) {
        TextView heading = new TextView(panel.getContext());
        heading.setText(title);
        heading.setTextSize(15);
        heading.setTextColor(theme.accent);
        heading.setLetterSpacing(.04f);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setIncludeFontPadding(false);
        LinearLayout.LayoutParams headingSize = new LinearLayout.LayoutParams(-1, -2);
        headingSize.topMargin = groups.getChildCount() == 0 ? 0 : dp(20);
        groups.addView(heading, headingSize);
        for (int first = 0; first < items.length; first += columns) {
            LinearLayout row = new LinearLayout(panel.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            LinearLayout.LayoutParams rowSize = new LinearLayout.LayoutParams(-1, -2);
            rowSize.topMargin = dp(first == 0 ? 8 : 12);
            groups.addView(row, rowSize);
            for (int col = 0; col < columns; col++) {
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -1, 1);
                if (col > 0) cell.setMarginStart(dp(12));
                if (first + col < items.length) {
                    final Item item = items[first + col];
                    Button button = (Button) inflater.inflate(R.layout.v2_settings_button, row, false);
                    // The language tile names the current language in itself: it is found in any language.
                    button.setText(item == Item.LANGUAGE ? item.label() + "\n" + Lang.name(Lang.current()) : item.label());
                    button.setTag(item);
                    button.setCompoundDrawablesRelativeWithIntrinsicBounds(
                            new IconDrawable(item.icon, theme.accent, theme.accentSoft, dp(42)), null, null, null);
                    button.setTextColor(theme.text);
                    button.setBackground(tile());
                    if (item == Item.ADB) {
                        adbButton = button;
                        updateAdbButton();
                    }
                    button.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View view) {
                            if (!view.isEnabled()) return;
                            if (item != Item.ADB) dialog.dismiss();
                            selection.open(item);
                        }
                    });
                    row.addView(button, cell);
                } else {
                    row.addView(new android.widget.Space(panel.getContext()), cell);
                }
            }
        }
    }

    /** Tile background in the current theme: a raised card with a focus ring and an accent ripple. */
    private Drawable tile() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, shape(theme.accentSoft, theme.accent, 2, 16));
        states.addState(new int[0], shape(theme.light ? theme.well : theme.cardHigh, theme.stroke, 1, 16));
        return new RippleDrawable(ColorStateList.valueOf(theme.ripple), states, null);
    }

    private GradientDrawable shape(int fill, int stroke, int strokeDp, int radiusDp) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(fill);
        result.setStroke(dp(strokeDp), stroke);
        result.setCornerRadius(dp(radiusDp));
        return result;
    }

    private int dp(int value) {
        return Math.round(value * owner.getResources().getDisplayMetrics().density);
    }
}
