package com.welt.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.welt.launcher.vehicle.VehicleState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Displays the existing vehicle snapshots without triggering additional reads. */
final class TelemetryDialog {
    private final int PANEL, LINE, INK, MUTED, ACCENT, SELECTED, RIPPLE;

    private final Activity activity;
    private final Dialog dialog;
    private final TextView transport;
    private final LinearLayout tabs;
    private final LinearLayout values;
    private final ScrollView readings;
    private final List<RowView> rowViews = new ArrayList<RowView>();
    private final Map<String, Integer> savedOffsets = new HashMap<String, Integer>();
    private List<TelemetryDetails.Section> sections = Collections.emptyList();
    private String selected;

    static TelemetryDialog show(Activity activity, VehicleState state, QuickControlsState controls) {
        TelemetryDialog view = new TelemetryDialog(activity);
        view.update(state, controls);
        view.dialog.show();
        view.sizeWindow();
        return view;
    }

    private TelemetryDialog(Activity activity) {
        this.activity = activity;
        Theme theme = Theme.get();
        PANEL = theme.solidCard();
        LINE = theme.stroke;
        INK = theme.text;
        MUTED = theme.muted;
        ACCENT = theme.accent;
        SELECTED = theme.accentSoft;
        RIPPLE = theme.ripple;
        dialog = new Dialog(activity, V2Dialogs.dialogTheme());
        dialog.setTitle(Lang.t("Телеметрия"));
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout panel = column();
        panel.setBackground(shape(PANEL, LINE, 24));
        panel.setPadding(dp(14), dp(6), dp(14), dp(12));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout heading = column();
        heading.addView(text(Lang.t("Телеметрия"), 24, INK, true));
        transport = text(Lang.t("Ожидание автомобиля"), 13, MUTED, false);
        heading.addView(transport);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = button("×");
        close.setTextSize(30);
        close.setContentDescription(Lang.t("Закрыть телеметрию"));
        close.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE), null,
                new ColorDrawable(Color.WHITE)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View ignored) { dismiss(); }
        });
        header.addView(close, new LinearLayout.LayoutParams(dp(52), dp(52)));
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));
        addRule(panel);

        LinearLayout body = new LinearLayout(activity);
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        ScrollView tabScroll = new ScrollView(activity);
        tabs = column();
        tabScroll.addView(tabs, new ScrollView.LayoutParams(-1, -2));
        int tabWidth = Math.min(dp(146), Math.round(metrics.widthPixels * 0.31f));
        body.addView(tabScroll, new LinearLayout.LayoutParams(tabWidth, -1));

        View separator = new View(activity);
        separator.setBackgroundColor(LINE);
        LinearLayout.LayoutParams edge = new LinearLayout.LayoutParams(dp(1), -1);
        edge.leftMargin = dp(6);
        body.addView(separator, edge);

        readings = new ScrollView(activity);
        readings.setClipToPadding(false);
        readings.setPadding(dp(12), 0, dp(8), 0);
        readings.setFillViewport(true);
        values = column();
        readings.addView(values, new ScrollView.LayoutParams(-1, -2));
        body.addView(readings, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams bodyLayout = new LinearLayout.LayoutParams(-1, 0, 1);
        bodyLayout.topMargin = dp(8);
        panel.addView(body, bodyLayout);
        dialog.setContentView(panel);
    }

    private void sizeWindow() {
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0.38f);
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        View content = activity.findViewById(android.R.id.content);
        int contentHeight = content == null ? 0 : content.getHeight();
        if (contentHeight <= 0) contentHeight = metrics.heightPixels;
        int width = Math.min(dp(700), metrics.widthPixels - dp(26));
        window.setLayout(width, Math.round(contentHeight * 0.9f));
    }

    boolean isShowing() { return dialog.isShowing(); }

    void dismiss() { dialog.dismiss(); }

    void update(VehicleState state, QuickControlsState controls) {
        String status = state == null ? Lang.t("Ожидание автомобиля") : state.statusMessage;
        if (TextUtils.isEmpty(status)) status = Lang.t("Ожидание автомобиля");
        updateText(transport, status);
        List<TelemetryDetails.Section> next = TelemetryDetails.sections(state, controls);
        boolean tabsChanged = !sameTitles(sections, next);
        sections = next;
        if (tabsChanged) drawTabs();
        TelemetryDetails.Section active = sectionNamed(selected);
        if (active == null) {
            select(sections.isEmpty() ? null : sections.get(0).title);
            return;
        }
        if (!sameRows(active.rows)) {
            saveOffset();
            drawRows(active);
            restoreOffset();
        } else {
            for (int index = 0; index < active.rows.size(); index++) {
                rowViews.get(index).update(active.rows.get(index));
            }
        }
    }

    private void select(String title) {
        saveOffset();
        selected = title;
        highlightTab();
        drawRows(sectionNamed(title));
        restoreOffset();
    }

    private TelemetryDetails.Section sectionNamed(String title) {
        for (TelemetryDetails.Section section : sections) {
            if (section.title.equals(title)) return section;
        }
        return null;
    }

    private boolean sameTitles(List<TelemetryDetails.Section> before, List<TelemetryDetails.Section> after) {
        if (before.size() != after.size()) return false;
        for (int index = 0; index < before.size(); index++) {
            if (!before.get(index).title.equals(after.get(index).title)) return false;
        }
        return true;
    }

    private boolean sameRows(List<TelemetryDetails.Row> rows) {
        if (rowViews.size() != rows.size()) return false;
        for (int index = 0; index < rows.size(); index++) {
            if (!TextUtils.equals(rowViews.get(index).label.getText(), rows.get(index).label)) return false;
        }
        return true;
    }

    private void drawTabs() {
        tabs.removeAllViews();
        for (TelemetryDetails.Section section : sections) {
            final String title = section.title;
            Button tab = button(title);
            tab.setTextSize(15);
            tab.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            tab.setPadding(dp(10), dp(6), dp(7), dp(6));
            tab.setMinimumHeight(dp(54));
            tab.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View ignored) {
                    if (!title.equals(selected)) select(title);
                }
            });
            LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
            row.bottomMargin = dp(4);
            tabs.addView(tab, row);
        }
        highlightTab();
    }

    private void highlightTab() {
        for (int index = 0; index < sections.size(); index++) {
            boolean active = sections.get(index).title.equals(selected);
            Button tab = (Button) tabs.getChildAt(index);
            tab.setSelected(active);
            tab.setTextColor(active ? ACCENT : MUTED);
            tab.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE),
                    shape(active ? SELECTED : PANEL, active ? ACCENT : PANEL, 14), null));
        }
    }

    private void drawRows(TelemetryDetails.Section section) {
        rowViews.clear();
        values.removeAllViews();
        if (section == null || section.rows.isEmpty()) {
            TextView empty = text(Lang.t("Данных пока нет"), 16, MUTED, false);
            empty.setPadding(0, dp(12), 0, 0);
            values.addView(empty);
            return;
        }
        for (TelemetryDetails.Row row : section.rows) rowViews.add(new RowView(row));
    }

    private void saveOffset() {
        if (selected != null) savedOffsets.put(selected, readings.getScrollY());
    }

    private void restoreOffset() {
        final String title = selected;
        final Integer offset = savedOffsets.get(title);
        readings.post(new Runnable() {
            @Override public void run() {
                if (TextUtils.equals(title, selected)) readings.scrollTo(0, offset == null ? 0 : offset);
            }
        });
    }

    private final class RowView {
        final TextView label, value, detail;

        RowView(TelemetryDetails.Row row) {
            LinearLayout group = column();
            group.setPadding(0, dp(10), 0, dp(10));
            label = text(row.label, 15, MUTED, true);
            value = text("", 18, INK, false);
            detail = text("", 13, MUTED, false);
            group.addView(label, new LinearLayout.LayoutParams(-1, -2));
            group.addView(value, new LinearLayout.LayoutParams(-1, -2));
            group.addView(detail, new LinearLayout.LayoutParams(-1, -2));
            update(row);
            values.addView(group, new LinearLayout.LayoutParams(-1, -2));
            addRule(values);
        }

        void update(TelemetryDetails.Row row) {
            updateText(value, row.value);
            updateText(detail, row.detail);
            int visible = TextUtils.isEmpty(row.detail) ? View.GONE : View.VISIBLE;
            if (detail.getVisibility() != visible) detail.setVisibility(visible);
        }
    }

    private static void updateText(TextView view, String text) {
        String display = text == null ? "" : text;
        if (!TextUtils.equals(view.getText(), display)) view.setText(display);
    }

    private Button button(String label) {
        Button button = new Button(activity);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextColor(INK);
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);
        button.setStateListAnimator(null);
        return button;
    }

    private TextView text(String label, int size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private void addRule(LinearLayout layout) {
        View rule = new View(activity);
        rule.setBackgroundColor(LINE);
        layout.addView(rule, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private GradientDrawable shape(int fill, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setStroke(dp(1), stroke);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
