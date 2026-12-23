package com.welt.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.welt.launcher.vehicle.RangeEstimator;
import com.welt.launcher.vehicle.Equipment;
import com.welt.launcher.vehicle.VehicleRepository;

import java.util.List;
import java.util.Locale;

final class V2Dialogs {
    /** Dialog palette; follows the launcher theme, see {@link #applyTheme()}. */
    static int PANEL, FIELD, LINE, INK, MUTED, ACCENT, ACCENT_INK, RIPPLE, TRACK_ON, TRACK_OFF;
    static { applyTheme(); }

    static void applyTheme() {
        Theme theme = Theme.get();
        PANEL = theme.solidCard();
        FIELD = theme.well;
        LINE = theme.stroke;
        INK = theme.text;
        MUTED = theme.muted;
        ACCENT = theme.accent;
        ACCENT_INK = theme.accentInk;
        RIPPLE = theme.ripple;
        TRACK_ON = theme.accentStroke;
        TRACK_OFF = theme.stroke;
    }

    /** Window theme of the custom panels: it supplies cursor, list and scrollbar colours. */
    static int dialogTheme() {
        return Theme.get().light ? android.R.style.Theme_Material_Light_Dialog_NoActionBar
                : android.R.style.Theme_Material_Dialog_NoActionBar;
    }

    static ColorStateList switchTrack() {
        return new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{TRACK_ON, TRACK_OFF});
    }

    static ColorStateList switchThumb() {
        return new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ACCENT, MUTED});
    }
    private static final int[] WINDOWS = {10, 50, 100};

    interface AppSelection { boolean select(ResolveInfo app); }
    interface EditGuard { boolean mayEdit(); }
    interface ClockOffsetSelection {
        DisplayClock.Source source();
        boolean gpsSyncEnabled();
        boolean setGpsSyncEnabled(boolean enabled);
        boolean save(int minutes);
        default boolean needsGpsPermission() { return false; }
        default void requestGpsPermission() { }
    }
    interface RangeSelection {
        boolean save(RangeEstimator.Mode mode, double factor, int windowKm, double capacity);
    }

    private V2Dialogs() { }

    static Rect visibleContent(View owner, Rect frame, int bottomInsetPx) {
        owner.getWindowVisibleDisplayFrame(frame);
        int[] origin = new int[2];
        owner.getLocationOnScreen(origin);
        Rect available = new Rect(origin[0], origin[1], origin[0] + owner.getWidth(), origin[1] + owner.getHeight());
        if (!available.intersect(frame)) available.set(frame);
        available.bottom -= Math.min(Math.max(0, bottomInsetPx), Math.max(0, available.height() - 1));
        return available;
    }

    static void showApps(Activity activity, List<ResolveInfo> apps, boolean canClear, AppSelection callback) {
        Panel panel = new Panel(activity, Lang.t("Выбор приложения"));
        AppPickerAdapter adapter = new AppPickerAdapter(activity, apps, true, canClear);
        if (adapter.getCount() == 0) {
            TextView empty = panel.text(Lang.t("Нет приложений для запуска"), 17, MUTED, false);
            empty.setPadding(0, panel.dp(14), 0, panel.dp(18));
            panel.body.addView(empty);
        } else {
            ListView list = new ListView(activity);
            list.setAdapter(adapter);
            list.setCacheColorHint(Color.TRANSPARENT);
            list.setDivider(new ColorDrawable(LINE));
            list.setDividerHeight(panel.dp(1));
            list.setSelector(new RippleDrawable(ColorStateList.valueOf(RIPPLE), null,
                    new ColorDrawable(Color.WHITE)));
            list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override public void onItemClick(AdapterView<?> parent, View row, int position, long id) {
                    if (callback.select(adapter.getItem(position))) panel.dialog.dismiss();
                }
            });
            int maxHeight = Math.round(panel.available().height() * 0.43f);
            int rowsHeight = panel.dp(Math.min(adapter.getCount(), 7) * 59);
            panel.body.addView(list, new LinearLayout.LayoutParams(-1, Math.min(maxHeight, rowsHeight)));
        }
        panel.addAction(Lang.t("Отмена"), false, new View.OnClickListener() {
            @Override public void onClick(View view) { panel.dialog.dismiss(); }
        });
        panel.show(0.76f);
    }

    static void showRange(Activity activity, VehicleRepository repository, RangeSelection callback) {
        new RangeEditor(new Panel(activity, Lang.t("Запас хода")), repository, callback).show();
    }

    static void showSoundAlerts(Activity activity, SharedPreferences prefs, Equipment equipment, EditGuard guard,
                                SoundAlertsEditor.Sound sound) {
        new SoundAlertsEditor(new Panel(activity, Lang.t("Звуковые уведомления")), prefs, guard, sound).show(equipment);
    }

    static void showClockOffset(Activity activity, int savedMinutes, final ClockOffsetSelection selection) {
        final Panel panel = new Panel(activity, Lang.t("Коррекция часов"));
        ScrollView scroll = new ScrollView(activity);
        LinearLayout form = panel.column();
        scroll.addView(form, new ScrollView.LayoutParams(-1, -2));
        panel.body.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

        LinearLayout stepper = new LinearLayout(activity);
        stepper.setGravity(Gravity.CENTER_VERTICAL);
        stepper.setBaselineAligned(false);
        final Button minus = panel.button("−", false);
        final Button plus = panel.button("+", false);
        minus.setTextSize(24);
        plus.setTextSize(24);
        minus.setContentDescription(Lang.t("Уменьшить поправку на минуту"));
        plus.setContentDescription(Lang.t("Увеличить поправку на минуту"));
        final TextView value = panel.text("", 26, INK, true);
        value.setGravity(Gravity.CENTER);
        stepper.addView(minus, new LinearLayout.LayoutParams(panel.dp(56), panel.dp(52)));
        stepper.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
        stepper.addView(plus, new LinearLayout.LayoutParams(panel.dp(56), panel.dp(52)));
        form.addView(stepper);

        final SeekBar slider = new SeekBar(activity);
        slider.setMax(DisplayClock.MAX_MINUTES - DisplayClock.MIN_MINUTES);
        slider.setKeyProgressIncrement(1);
        slider.setProgressTintList(ColorStateList.valueOf(ACCENT));
        slider.setThumbTintList(ColorStateList.valueOf(ACCENT));
        int bounded = Math.min(DisplayClock.MAX_MINUTES, Math.max(DisplayClock.MIN_MINUTES, savedMinutes));
        slider.setProgress(bounded - DisplayClock.MIN_MINUTES);
        SeekBar.OnSeekBarChangeListener changed = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int minutes = DisplayClock.MIN_MINUTES + progress;
                String label = (minutes < 0 ? "−" : minutes > 0 ? "+" : "") + Math.abs(minutes) + Lang.t(" мин");
                value.setText(label);
                bar.setContentDescription(Lang.t("Поправка часов, ") + label);
                minus.setEnabled(bar.isEnabled() && minutes > DisplayClock.MIN_MINUTES);
                plus.setEnabled(bar.isEnabled() && minutes < DisplayClock.MAX_MINUTES);
                minus.setAlpha(minus.isEnabled() ? 1f : 0.4f);
                plus.setAlpha(plus.isEnabled() ? 1f : 0.4f);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        };
        slider.setOnSeekBarChangeListener(changed);
        changed.onProgressChanged(slider, slider.getProgress(), false);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { slider.setProgress(slider.getProgress() - 1); }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { slider.setProgress(slider.getProgress() + 1); }
        });
        form.addView(slider, new LinearLayout.LayoutParams(-1, panel.dp(48)));
        LinearLayout scale = new LinearLayout(activity);
        scale.setPadding(slider.getPaddingLeft(), 0, slider.getPaddingRight(), 0);
        scale.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        scale.addView(panel.text("−60", 14, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        scale.addView(panel.text("+60", 14, MUTED, false));
        form.addView(scale);
        panel.addRule(form);
        final int statusIndex = form.getChildCount();
        Switch gps = new Switch(activity);
        gps.setText(Lang.t("Синхронизация времени по GPS"));
        gps.setTextSize(18);
        gps.setTextColor(INK);
        gps.setGravity(Gravity.CENTER_VERTICAL);
        gps.setMinimumHeight(panel.dp(54));
        gps.setSwitchPadding(panel.dp(12));
        gps.setShowText(false);
        gps.setTrackTintList(switchTrack());
        gps.setThumbTintList(switchThumb());
        gps.setChecked(selection.gpsSyncEnabled());
        form.addView(gps, new LinearLayout.LayoutParams(-1, -2));
        Button allowGps = panel.button(Lang.t("Разрешить GPS для часов"), false);
        allowGps.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { selection.requestGpsPermission(); }
        });
        form.addView(allowGps, new LinearLayout.LayoutParams(-1, -2));
        TextView explanation = panel.text(Lang.t("GPS сверяет время без интернета. После успешной сверки по GPS или Bluetooth ручная поправка отключается."), 16, MUTED, false);
        explanation.setPadding(0, panel.dp(8), 0, 0);
        form.addView(explanation);
        View save = panel.addAction(Lang.t("Сохранить"), true, new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (selection.source().permitsOffsetEditing()
                        && selection.save(DisplayClock.MIN_MINUTES + slider.getProgress())) panel.dialog.dismiss();
            }
        });
        final ClockSourceStatus status = new ClockSourceStatus(activity, selection, slider, minus, plus, save, allowGps);
        gps.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton control, boolean enabled) {
                if (!selection.setGpsSyncEnabled(enabled)) control.setChecked(selection.gpsSyncEnabled());
                status.updateStatus();
            }
        });
        form.addView(status, statusIndex);
        panel.show(0.7f, true);
    }

    private static final class ClockSourceStatus extends TextView implements Runnable {
        private final ClockOffsetSelection selection;
        private final SeekBar slider;
        private final View minus, plus, save, allowGps;
        private final Handler updates = new Handler(Looper.getMainLooper());

        ClockSourceStatus(Activity activity, ClockOffsetSelection selection, SeekBar slider,
                          View minus, View plus, View save, View allowGps) {
            super(activity);
            this.selection = selection;
            this.slider = slider;
            this.minus = minus;
            this.plus = plus;
            this.save = save;
            this.allowGps = allowGps;
            setTextSize(17);
            setTextColor(INK);
            setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            updateStatus();
        }

        private void updateStatus() {
            DisplayClock.Source source = selection.source();
            String status = source == DisplayClock.Source.BLUETOOTH ? Lang.t("Часы ГУ синхронизированы по Bluetooth") :
                    source == DisplayClock.Source.GPS ? Lang.t("Часы ГУ синхронизированы по GPS") :
                    source == DisplayClock.Source.NTP ? Lang.t("Время ГУ подтверждено по NTP") : Lang.t("Действует ручная поправка");
            if (!status.contentEquals(getText())) setText(status);
            allowGps.setVisibility(selection.gpsSyncEnabled() && selection.needsGpsPermission() ? View.VISIBLE : View.GONE);
            boolean editable = source.permitsOffsetEditing();
            if (slider.isEnabled() != editable) {
                slider.setEnabled(editable);
                minus.setEnabled(editable && slider.getProgress() > 0);
                plus.setEnabled(editable && slider.getProgress() < slider.getMax());
                save.setEnabled(editable);
                minus.setAlpha(minus.isEnabled() ? 1f : .4f);
                plus.setAlpha(plus.isEnabled() ? 1f : .4f);
                save.setAlpha(editable ? 1f : .4f);
            }
        }

        @Override public void run() {
            updateStatus();
            updates.postDelayed(this, 1000);
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            updates.removeCallbacks(this);
            run();
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (updates == null || !isAttachedToWindow()) return;
            updates.removeCallbacks(this);
            if (visibility == View.VISIBLE) run();
        }
        @Override protected void onDetachedFromWindow() {
            updates.removeCallbacks(this);
            super.onDetachedFromWindow();
        }
    }

    static void showChoices(Activity activity, String title, String[] labels, int selected,
                            DialogInterface.OnClickListener select) {
        showChoices(activity, title, labels, selected, -1, null, select);
    }

    /**
     * The languages, each named in itself. A new owner must pick one: that dialog offers nothing but the choice
     * and is headed in all the languages, since nobody knows yet which one the owner reads.
     */
    static Dialog showLanguages(Activity activity, boolean mustChoose, DialogInterface.OnClickListener select) {
        String[] names = new String[Lang.count()];
        StringBuilder every = new StringBuilder();
        for (int i = 0; i < names.length; i++) {
            names[i] = Lang.name(i);
            every.append(i == 0 ? "" : " · ").append(Lang.in(i, "Язык"));
        }
        return showChoices(activity, mustChoose ? every.toString() : Lang.t("Язык"), names, Lang.current(), -1, null,
                mustChoose, select);
    }

    static void showChoices(Activity activity, String title, String[] labels, int selected,
                            int disabledChoice, String explanation, DialogInterface.OnClickListener select) {
        showChoices(activity, title, labels, selected, disabledChoice, explanation, false, select);
    }

    private static Dialog showChoices(Activity activity, String title, String[] labels, int selected, int disabledChoice,
                                      String explanation, boolean mustChoose, DialogInterface.OnClickListener select) {
        Panel panel = new Panel(activity, title);
        if (mustChoose) panel.requireAnswer();
        ScrollView scroll = new ScrollView(activity);
        LinearLayout choices = panel.column();
        scroll.addView(choices, new ScrollView.LayoutParams(-1, -2));
        panel.body.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        int width = panel.dialogWidth(0.72f);
        int columns = labels.length == 3 ? 3 : 2;
        float fontScale = activity.getResources().getConfiguration().fontScale;
        if ((width - 2 * panel.body.getPaddingLeft() - (columns - 1) * panel.dp(12)) / columns
                < panel.dp(Math.round(72 * Math.max(1f, fontScale)))) columns = 1;
        for (int start = 0; start < labels.length; start += columns) {
            LinearLayout row = new LinearLayout(activity);
            row.setBaselineAligned(false);
            for (int i = start; i < Math.min(start + columns, labels.length); i++) {
                final int index = i;
                Button choice = panel.button(labels[i], i == selected);
                choice.setMinHeight(panel.dp(56));
                if (i == disabledChoice) {
                    choice.setEnabled(false);
                    choice.setAlpha(0.55f);
                }
                choice.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { select.onClick(panel.dialog, index); }
                });
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -1, 1);
                if (i > start) cell.setMarginStart(panel.dp(12));
                row.addView(choice, cell);
            }
            LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, -2);
            if (start > 0) line.topMargin = panel.dp(12);
            choices.addView(row, line);
        }
        if (explanation != null) {
            LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, -2);
            line.topMargin = panel.dp(12);
            choices.addView(panel.text(explanation, 15, MUTED, false), line);
        }
        panel.show(0.72f);
        return panel.dialog;
    }

    private static final class RangeEditor {
        private final Panel panel;
        private final VehicleRepository repository;
        private final RangeSelection callback;
        private final LinearLayout autoFields, manualFields;
        private final TextView[] windows = new TextView[WINDOWS.length];
        private final RadioGroup modes;
        private final TextView consumption, consumptionWindow;
        private final EditText factor, capacity;
        private final double previousFactor, previousCapacity;
        private RangeEstimator.Mode mode;
        private int windowKm;

        RangeEditor(Panel panel, VehicleRepository repository, RangeSelection callback) {
            this.panel = panel;
            this.repository = repository;
            this.callback = callback;
            previousFactor = repository.getManualRangeFactor();
            previousCapacity = repository.getNominalBatteryCapacityKwh();
            windowKm = repository.getAutoRangeWindowKm();
            mode = repository.getRangeMode();

            ScrollView scroll = new ScrollView(panel.activity);
            scroll.setClipToPadding(false);
            LinearLayout form = panel.column();
            scroll.addView(form, new ScrollView.LayoutParams(-1, -2));
            panel.body.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

            modes = new RadioGroup(panel.activity);
            modes.setOrientation(LinearLayout.VERTICAL);
            addMode(RangeEstimator.Mode.SYSTEM, Lang.t("Система"), Lang.t("Показание автомобиля"));
            addMode(RangeEstimator.Mode.MANUAL, Lang.t("Коэффициент"), Lang.t("Поправка к показанию автомобиля"));
            addMode(RangeEstimator.Mode.AUTO, Lang.t("Автоматически"), Lang.t("По заряду и расходу"));
            form.addView(modes);

            manualFields = panel.column();
            panel.addRule(manualFields);
            factor = addNumber(manualFields, Lang.t("Ручной коэффициент"), null, previousFactor);
            TextView explanation = panel.text(Lang.t("От 0 до 1. Коэффициент 0,8 уменьшает показание на 20%."), 14, MUTED, false);
            explanation.setPadding(0, panel.dp(8), 0, 0);
            manualFields.addView(explanation);
            form.addView(manualFields);

            autoFields = panel.column();
            panel.addRule(autoFields);
            autoFields.addView(panel.text(Lang.t("Расход за последние"), 17, INK, true));
            LinearLayout choices = new LinearLayout(panel.activity);
            choices.setOrientation(LinearLayout.HORIZONTAL);
            for (int index = 0; index < WINDOWS.length; index++) {
                final int distance = WINDOWS[index];
                TextView chip = panel.button(distance + Lang.t(" км"), false);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { updateWindow(distance); }
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, panel.dp(48), 1);
                if (index > 0) params.setMarginStart(panel.dp(12));
                choices.addView(chip, params);
                windows[index] = chip;
            }
            LinearLayout.LayoutParams choicesParams = new LinearLayout.LayoutParams(-1, -2);
            choicesParams.topMargin = panel.dp(8);
            autoFields.addView(choices, choicesParams);
            panel.addRule(autoFields);
            capacity = addNumber(autoFields, Lang.t("Ёмкость батареи"), Lang.t("кВт·ч"), previousCapacity);
            panel.addRule(autoFields);
            consumption = panel.text("", 23, INK, true);
            consumption.setGravity(Gravity.CENTER);
            autoFields.addView(consumption);
            consumptionWindow = panel.text("", 14, MUTED, false);
            consumptionWindow.setGravity(Gravity.CENTER);
            autoFields.addView(consumptionWindow);
            form.addView(autoFields);

            modes.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(RadioGroup group, int id) {
                    if (id <= 0) return;
                    mode = RangeEstimator.Mode.values()[id - 1];
                    hideKeyboard();
                    showModeFields();
                }
            });
            modes.check(mode.ordinal() + 1);
            panel.addAction(Lang.t("Готово"), true, new View.OnClickListener() {
                @Override public void onClick(View view) { save(); }
            });
        }

        private void addMode(RangeEstimator.Mode choice, String name, String description) {
            RadioButton button = new RadioButton(panel.activity);
            button.setId(choice.ordinal() + 1);
            button.setTextColor(INK);
            button.setTextSize(20);
            button.setMinimumHeight(panel.dp(60));
            button.setPadding(panel.dp(8), panel.dp(8), 0, panel.dp(8));
            button.setGravity(Gravity.CENTER_VERTICAL);
            button.setButtonTintList(new ColorStateList(
                    new int[][] {{android.R.attr.state_checked}, {}}, new int[] {ACCENT, MUTED}));
            SpannableString title = new SpannableString(name + "\n" + description);
            int start = name.length() + 1;
            title.setSpan(new ForegroundColorSpan(MUTED), start, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            title.setSpan(new RelativeSizeSpan(0.75f), start, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            button.setText(title);
            modes.addView(button, new RadioGroup.LayoutParams(-1, -2));
        }

        private EditText addNumber(LinearLayout parent, String name, String unit, double value) {
            LinearLayout row = new LinearLayout(panel.activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = panel.text(name, 17, INK, true);
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            EditText input = new EditText(panel.activity);
            input.setSingleLine(true);
            // CQ1301's numeric IME does not expose a decimal separator.
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setSelectAllOnFocus(true);
            input.setContentDescription(unit == null ? name : name + ", " + unit);
            input.setTextColor(INK);
            input.setTextSize(18);
            input.setText(Double.toString(value).replace('.', ','));
            input.setGravity(Gravity.CENTER);
            input.setPadding(panel.dp(8), 0, panel.dp(8), 0);
            input.setBackground(panel.shape(FIELD, LINE, 12));
            LinearLayout.LayoutParams editor = new LinearLayout.LayoutParams(panel.dp(96), panel.dp(48));
            editor.setMarginStart(panel.dp(8));
            row.addView(input, editor);
            if (unit != null) {
                TextView units = panel.text(unit, 14, MUTED, false);
                units.setPadding(panel.dp(8), 0, 0, 0);
                row.addView(units);
            }
            parent.addView(row);
            return input;
        }

        private void updateWindow(int selected) {
            windowKm = selected;
            for (int index = 0; index < WINDOWS.length; index++) {
                panel.styleButton(windows[index], WINDOWS[index] == selected);
            }
            Double average = repository.getRangeConsumptionForWindow(selected);
            consumption.setText(average == null ? Lang.t("Расход пока недоступен")
                    : String.format(Lang.locale(), Lang.t("%.1f кВт·ч / 100 км"), average));
            consumptionWindow.setText(Lang.t("Средний расход за последние ") + selected + Lang.t(" км"));
        }

        private void showModeFields() {
            manualFields.setVisibility(mode == RangeEstimator.Mode.MANUAL ? View.VISIBLE : View.GONE);
            autoFields.setVisibility(mode == RangeEstimator.Mode.AUTO ? View.VISIBLE : View.GONE);
            if (mode == RangeEstimator.Mode.AUTO) updateWindow(windowKm);
        }

        private void hideKeyboard() {
            View focused = panel.dialog.getCurrentFocus();
            if (!(focused instanceof EditText)) return;
            InputMethodManager ime = panel.activity.getSystemService(InputMethodManager.class);
            if (ime != null) ime.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            panel.body.requestFocus();
        }

        private void save() {
            double selectedFactor = previousFactor;
            double selectedCapacity = previousCapacity;
            if (mode == RangeEstimator.Mode.MANUAL) {
                selectedFactor = readNumber(factor);
                if (!RangeEstimator.validManualFactor(selectedFactor)) {
                    factor.setError(Lang.t("Введите коэффициент от 0 до 1"));
                    return;
                }
            } else if (mode == RangeEstimator.Mode.AUTO) {
                selectedCapacity = readNumber(capacity);
                if (!RangeEstimator.validNominalCapacity(selectedCapacity)) {
                    capacity.setError(Lang.t("Введите ёмкость от 1 до 200 кВт·ч"));
                    return;
                }
            }
            if (callback.save(mode, selectedFactor, windowKm, selectedCapacity)) panel.dialog.dismiss();
        }

        private static double readNumber(EditText input) {
            try { return Double.parseDouble(input.getText().toString().trim().replace(',', '.')); }
            catch (NumberFormatException invalid) { return Double.NaN; }
        }

        void show() { panel.show(0.70f); }
    }

    static final class Panel {
        final Activity activity;
        final Dialog dialog;
        final LinearLayout body;
        final View owner;
        final Rect frame = new Rect();
        final int bottomInsetPx;
        private final View closeButton;

        Panel(Activity activity, String title) {
            this.activity = activity;
            owner = activity.findViewById(android.R.id.content);
            bottomInsetPx = dp(activity.getSharedPreferences("ui", Activity.MODE_PRIVATE).getInt("extra_bottom_dp", 0));
            applyTheme();
            dialog = new Dialog(activity, dialogTheme());
            dialog.setTitle(title);
            dialog.setCanceledOnTouchOutside(true);
            body = new LinearLayout(activity) {
                @Override protected void onMeasure(int widthSpec, int heightSpec) {
                    int limit = Math.max(1, available().height() - dp(32));
                    if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED || MeasureSpec.getSize(heightSpec) > limit)
                        heightSpec = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
                    super.onMeasure(widthSpec, heightSpec);
                }
            };
            body.setOrientation(LinearLayout.VERTICAL);
            body.setBackground(shape(PANEL, LINE, 24));
            body.setPadding(dp(24), dp(16), dp(24), dp(16));
            body.setFocusableInTouchMode(true);

            LinearLayout header = new LinearLayout(activity);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView heading = text(title, 26, INK, true);
            header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
            TextView close = button("×", false);
            close.setTextSize(29);
            close.setContentDescription(Lang.t("Закрыть"));
            close.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE), null,
                    new ColorDrawable(Color.WHITE)));
            close.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { dialog.dismiss(); }
            });
            header.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
            closeButton = close;
            body.addView(header);
            addRule(body);
            dialog.setContentView(body);
        }

        void show(float fraction) {
            show(fraction, false);
        }

        /** Leaves the dialog no exit but an answer: no close button, no tap outside, no Back. */
        void requireAnswer() {
            closeButton.setVisibility(View.GONE);
            dialog.setCancelable(false);
            dialog.setCanceledOnTouchOutside(false);
        }

        void show(float fraction, boolean fitHeight) {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.getDecorView().setPadding(0, 0, 0, 0);
                window.setDimAmount(0.38f);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                Rect area = available();
                WindowManager.LayoutParams params = window.getAttributes();
                params.width = dialogWidth(fraction);
                params.height = WindowManager.LayoutParams.WRAP_CONTENT;
                if (fitHeight) {
                    int limit = Math.max(1, area.height() - dp(32));
                    body.measure(View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST));
                    params.height = Math.min(limit, body.getMeasuredHeight());
                }
                params.gravity = Gravity.CENTER;
                params.x = area.centerX() - frame.centerX();
                params.y = area.centerY() - frame.centerY();
                window.setAttributes(params);
            }
            body.requestFocus();
            dialog.show();
        }

        Rect available() {
            return visibleContent(owner, frame, bottomInsetPx);
        }

        int dialogWidth(float fraction) {
            int available = available().width();
            int preferred = Math.max(dp(360), Math.round(available * fraction));
            return Math.max(1, Math.min(available - dp(32), preferred));
        }

        View addAction(String label, boolean selected, View.OnClickListener listener) {
            TextView action = button(label, selected);
            action.setOnClickListener(listener);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(52));
            params.topMargin = dp(12);
            body.addView(action, params);
            return action;
        }

        void addRule(LinearLayout parent) {
            View divider = new View(activity);
            divider.setBackgroundColor(LINE);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
            params.topMargin = dp(8);
            params.bottomMargin = dp(8);
            parent.addView(divider, params);
        }

        LinearLayout column() {
            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            return column;
        }

        TextView text(String label, int size, int color, boolean bold) {
            TextView text = new TextView(activity);
            text.setText(label);
            text.setTextSize(size);
            text.setTextColor(color);
            if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            return text;
        }

        Button button(String label, boolean selected) {
            Button button = new Button(activity);
            button.setText(label);
            button.setAllCaps(false);
            button.setTextSize(17);
            button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            button.setGravity(Gravity.CENTER);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setPadding(0, 0, 0, 0);
            button.setStateListAnimator(null);
            styleButton(button, selected);
            return button;
        }

        void styleButton(TextView button, boolean selected) {
            button.setSelected(selected);
            button.setTextColor(selected ? ACCENT_INK : INK);
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE),
                    shape(selected ? ACCENT : FIELD, selected ? ACCENT : LINE, 14), null));
        }

        GradientDrawable shape(int fill, int stroke, int radius) {
            GradientDrawable result = new GradientDrawable();
            result.setColor(fill);
            result.setStroke(dp(1), stroke);
            result.setCornerRadius(dp(radius));
            return result;
        }

        int dp(int value) {
            return Math.round(value * activity.getResources().getDisplayMetrics().density);
        }
    }
}
