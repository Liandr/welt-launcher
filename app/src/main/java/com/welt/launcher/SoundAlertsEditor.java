package com.welt.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.welt.launcher.vehicle.AlertConfig;
import com.welt.launcher.vehicle.Equipment;
import com.welt.launcher.vehicle.VehicleAlertPolicy.Cue;

/** The V2 sound controls share the dashboard's climate-aware dialog and the service's settings. */
final class SoundAlertsEditor {
    /** Tags of the loudness controls; a play button carries PLAY and the key of its alert. */
    static final String VOLUME = "alert-volume", QUIETER = "alert-volume-down", LOUDER = "alert-volume-up";
    static final String PLAY = "play:";
    /** The head unit announces every change of a loudness with it, the turn of its own knob too. */
    static final String VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION";

    /** The sound of the alerts, as the page hears and sets it. */
    interface Sound {
        /** Plays the alert as a sample. False when nothing can sound now. */
        boolean play(Cue cue);
        /** Steps of loudness of the channel of the alerts; 0 when it cannot be set from here. */
        int maxVolume();
        int volume();
        void setVolume(int index);
    }

    private final V2Dialogs.Panel panel;
    private final SharedPreferences prefs;
    private final V2Dialogs.EditGuard guard;
    private final Sound sound;

    SoundAlertsEditor(V2Dialogs.Panel panel, SharedPreferences prefs, V2Dialogs.EditGuard guard, Sound sound) {
        this.panel = panel;
        this.prefs = prefs;
        this.guard = guard;
        this.sound = sound;
    }

    void show(Equipment equipment) {
        AlertConfig current = AlertPreferences.read(prefs);
        ScrollView scroll = new ScrollView(panel.activity);
        LinearLayout form = panel.column();
        scroll.addView(form, new ScrollView.LayoutParams(-1, -2));
        panel.body.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        int steps = sound.maxVolume();
        if (steps > 0) form.addView(volume(steps));
        if (equipment != null && equipment.hasFuelHeater) {
            form.addView(heading(form, Lang.t("Голосовые предупреждения о топливе"), 0));
            form.addView(alert(Cue.FUEL_LOW, Lang.t("Мало топлива в подогревателе"), AlertPreferences.FUEL_LOW,
                    current.fuelLow, V2Dialogs.INK));
            form.addView(alert(Cue.FUEL_EMPTY, Lang.t("Топливо в подогревателе закончилось"), AlertPreferences.FUEL_EMPTY,
                    current.fuelEmpty, V2Dialogs.INK));
        }
        form.addView(heading(form, Lang.t("Скорость"), 0));
        TextView summary = panel.text(Lang.t("Выше заданной скорости показание мигает красным и повторяется двойной сигнал. Нажатие на блок скорости на главном экране включает и выключает предупреждение."), 15, V2Dialogs.MUTED, false);
        summary.setPadding(0, panel.dp(5), 0, panel.dp(10));
        form.addView(summary);

        form.addView(speedCard(current), new LinearLayout.LayoutParams(-1, -2));

        form.addView(heading(form, Lang.t("Состояние автомобиля"), 4));
        form.addView(alert(Cue.BATTERY_20, Lang.t("Заряд батареи 20 %"), AlertPreferences.BATTERY_20, current.battery20,
                V2Dialogs.INK));
        form.addView(alert(Cue.BATTERY_10, Lang.t("Заряд батареи 10 %"), AlertPreferences.BATTERY_10, current.battery10,
                V2Dialogs.INK));
        if (equipment != null && equipment.hasTpms) {
            form.addView(alert(Cue.TIRES, Lang.t("Давление в шине ниже 2 бар"), AlertPreferences.TIRES_LOW, current.tiresLow,
                    V2Dialogs.INK));
        }
        panel.show(.82f);
    }

    private TextView heading(LinearLayout form, String title, int bottomDp) {
        TextView heading = panel.text(title, 18, V2Dialogs.ACCENT, true);
        heading.setPadding(0, form.getChildCount() > 0 ? panel.dp(20) : 0, 0, panel.dp(bottomDp));
        return heading;
    }

    /** The loudness of the channel the alerts play through, as the head unit keeps it. */
    private LinearLayout volume(int steps) {
        LinearLayout block = panel.column();
        LinearLayout title = new LinearLayout(panel.activity);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(panel.text(Lang.t("Громкость уведомлений"), 18, V2Dialogs.ACCENT, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = panel.text("", 18, V2Dialogs.INK, true);
        title.addView(value);
        block.addView(title);

        LinearLayout row = new LinearLayout(panel.activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        Button quieter = panel.button("−", false), louder = panel.button("+", false);
        quieter.setTextSize(24);
        louder.setTextSize(24);
        quieter.setContentDescription(Lang.t("Тише"));
        louder.setContentDescription(Lang.t("Громче"));
        quieter.setTag(QUIETER);
        louder.setTag(LOUDER);
        SeekBar slider = new SeekBar(panel.activity);
        slider.setMax(steps);
        slider.setKeyProgressIncrement(1);
        slider.setProgressTintList(ColorStateList.valueOf(V2Dialogs.ACCENT));
        slider.setThumbTintList(ColorStateList.valueOf(V2Dialogs.ACCENT));
        slider.setTag(VOLUME);
        row.addView(quieter, new LinearLayout.LayoutParams(panel.dp(56), panel.dp(52)));
        row.addView(slider, new LinearLayout.LayoutParams(0, panel.dp(52), 1));
        row.addView(louder, new LinearLayout.LayoutParams(panel.dp(56), panel.dp(52)));
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, -2);
        line.topMargin = panel.dp(6);
        block.addView(row, line);
        TextView hint = panel.text(Lang.t("Общая с голосовыми подсказками головного устройства. Значок ▶ проигрывает уведомление."), 15, V2Dialogs.MUTED, false);
        hint.setPadding(0, panel.dp(6), 0, 0);
        block.addView(hint);
        new Volume(slider, value, quieter, louder);
        return block;
    }

    private final class Volume extends BroadcastReceiver implements SeekBar.OnSeekBarChangeListener,
            View.OnAttachStateChangeListener {
        private final SeekBar slider;
        private final TextView value;
        private final View quieter, louder;
        private boolean dragging, allowed;

        Volume(SeekBar slider, TextView value, View quieter, View louder) {
            this.slider = slider;
            this.value = value;
            this.quieter = quieter;
            this.louder = louder;
            slider.setOnSeekBarChangeListener(this);
            slider.addOnAttachStateChangeListener(this);
            quieter.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { step(-1); }
            });
            louder.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { step(1); }
            });
            slider.setProgress(sound.volume());
            show(slider.getProgress());
        }

        private void show(int level) {
            String label = level + Lang.t(" из ") + slider.getMax();
            value.setText(label);
            slider.setContentDescription(Lang.t("Громкость уведомлений, ") + label);
            quieter.setEnabled(level > 0);
            louder.setEnabled(level < slider.getMax());
            quieter.setAlpha(quieter.isEnabled() ? 1f : .4f);
            louder.setAlpha(louder.isEnabled() ? 1f : .4f);
        }

        private void step(int by) {
            if (!guard.mayEdit()) return;
            sound.setVolume(Math.max(0, Math.min(slider.getMax(), slider.getProgress() + by)));
            // The head unit may refuse a change, as while the rear camera is shown.
            slider.setProgress(sound.volume());
        }

        /** Takes the loudness from the head unit: it changes with the unit's own knob as well. */
        private void sync() {
            if (!dragging) slider.setProgress(sound.volume());
        }

        @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            if (fromUser) {
                if (!(dragging ? allowed : guard.mayEdit())) {
                    if (!dragging) sync();
                    return;
                }
                sound.setVolume(progress);
            }
            show(progress);
        }

        // The guard is asked once per touch: it answers a refusal with a message on the screen.
        @Override public void onStartTrackingTouch(SeekBar bar) {
            dragging = true;
            allowed = guard.mayEdit();
        }

        @Override public void onStopTrackingTouch(SeekBar bar) {
            dragging = false;
            sync();
        }

        @Override public void onReceive(Context context, Intent intent) { sync(); }

        @Override public void onViewAttachedToWindow(View view) {
            panel.activity.registerReceiver(this, new IntentFilter(VOLUME_CHANGED));
            sync();
        }

        @Override public void onViewDetachedFromWindow(View view) {
            panel.activity.unregisterReceiver(this);
        }
    }

    /** One alert: the button that plays it, then its name and switch. */
    private LinearLayout alert(Cue cue, String title, String key, boolean current, int color) {
        LinearLayout row = new LinearLayout(panel.activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        ImageView play = new ImageView(panel.activity);
        play.setImageDrawable(new IconDrawable(Icon.PLAY, V2Dialogs.ACCENT, Theme.get().accentSoft, panel.dp(40)));
        play.setScaleType(ImageView.ScaleType.CENTER);
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(Color.WHITE);
        play.setBackground(new RippleDrawable(ColorStateList.valueOf(V2Dialogs.RIPPLE), null, disc));
        play.setContentDescription(Lang.t("Прослушать: ") + title);
        play.setTag(PLAY + key);
        play.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (guard.mayEdit() && !sound.play(cue)) {
                    Notice.show(panel.activity, Lang.t("Сейчас прослушать нельзя: идёт звонок или лаунчер ещё запускается"));
                }
            }
        });
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(panel.dp(52), panel.dp(52));
        cell.setMarginEnd(panel.dp(8));
        row.addView(play, cell);
        row.addView(toggle(title, key, current, color), new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private LinearLayout speedCard(AlertConfig current) {
        LinearLayout card = panel.column();
        card.setPadding(panel.dp(12), 0, panel.dp(12), panel.dp(12));
        card.setBackground(panel.shape(V2Dialogs.FIELD, V2Dialogs.LINE, 16));
        String title = Lang.t("Превышение скорости");
        card.addView(alert(Cue.SPEED, title, AlertPreferences.SPEED_ENABLED, current.speedEnabled, Theme.get().red));
        LinearLayout params = new LinearLayout(panel.activity);
        params.setBaselineAligned(false);
        numberButton(params, title, AlertPreferences.SPEED_KMH, Lang.t("Скорость"), Lang.t("км/ч"), current.speedKmh);
        numberButton(params, title, AlertPreferences.SPEED_REPEAT, Lang.t("Повтор"), Lang.t("с"),
                current.speedRepeatSeconds);
        card.addView(params, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private Switch toggle(String title, String key, boolean current, int color) {
        Switch toggle = new Switch(panel.activity);
        toggle.setText(title);
        toggle.setTextSize(17);
        toggle.setTextColor(color);
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setMinimumHeight(panel.dp(54));
        toggle.setSwitchPadding(panel.dp(12));
        toggle.setShowText(false);
        toggle.setTag(key);
        toggle.setTrackTintList(V2Dialogs.switchTrack());
        toggle.setThumbTintList(V2Dialogs.switchThumb());
        toggle.setChecked(current);
        toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton control, boolean checked) {
                if (guard.mayEdit()) {
                    prefs.edit().putBoolean(key, checked).apply();
                } else {
                    control.setOnCheckedChangeListener(null);
                    control.setChecked(!checked);
                    control.setOnCheckedChangeListener(this);
                }
            }
        });
        return toggle;
    }

    private void numberButton(LinearLayout row, String cardTitle, String key, String label, String unit, int current) {
        Button button = panel.button("", false);
        button.setPadding(panel.dp(4), panel.dp(5), panel.dp(4), panel.dp(5));
        button.setMinimumHeight(panel.dp(56));
        button.setTextSize(16);
        button.setTag(key);
        updateNumberButton(button, cardTitle, label, unit, current);
        button.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (guard.mayEdit()) editNumber(button, cardTitle, key, label, unit);
            }
        });
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -1, 1);
        if (row.getChildCount() > 0) cell.setMarginStart(panel.dp(8));
        row.addView(button, cell);
    }

    private static void updateNumberButton(Button button, String title, String label, String unit, int value) {
        button.setText(label + "\n" + value + " " + unit);
        button.setContentDescription(title + ", " + label + ", " + value + " " + unit);
    }

    private void editNumber(Button origin, String cardTitle, String key, String label, String unit) {
        AlertConfig config = AlertPreferences.read(prefs);
        boolean speed = AlertPreferences.SPEED_KMH.equals(key);
        int min = speed ? AlertConfig.MIN_SPEED : AlertConfig.MIN_REPEAT;
        int max = speed ? AlertConfig.MAX_SPEED : AlertConfig.MAX_REPEAT;
        int value = speed ? config.speedKmh : config.speedRepeatSeconds;
        V2Dialogs.Panel editor = new V2Dialogs.Panel(panel.activity, cardTitle + " · " + label);
        EditText input = new EditText(panel.activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        input.setGravity(Gravity.CENTER);
        input.setSelectAllOnFocus(true);
        input.setTextColor(V2Dialogs.INK);
        input.setTextSize(24);
        input.setText(String.valueOf(value));
        input.setContentDescription(cardTitle + ", " + label + ", " + unit);
        input.setBackground(editor.shape(V2Dialogs.FIELD, V2Dialogs.LINE, 12));
        String range = Lang.t("От ") + min + Lang.t(" до ") + max + " " + unit;
        TextView hint = editor.text(range, 15, V2Dialogs.MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, editor.dp(6), 0, 0);
        editor.body.addView(input, new LinearLayout.LayoutParams(-1, editor.dp(52)));
        editor.body.addView(hint);
        View.OnClickListener save = new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (!guard.mayEdit()) return;
                int number;
                try { number = Integer.parseInt(input.getText().toString()); }
                catch (NumberFormatException invalid) { number = 0; }
                if (number < min || number > max) {
                    input.setError(range);
                    input.requestFocus();
                    return;
                }
                prefs.edit().putInt(key, number).apply();
                updateNumberButton(origin, cardTitle, label, unit, number);
                editor.dialog.dismiss();
            }
        };
        editor.addAction(Lang.t("Сохранить"), true, save);
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView view, int action, KeyEvent event) {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                save.onClick(input);
                return true;
            }
        });
        editor.show(.56f);
    }
}
