package com.welt.launcher;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;

import com.welt.launcher.DashboardView.Surface;
import com.welt.launcher.media.MediaState;
import com.welt.launcher.vehicle.ComfortPreferences;
import com.welt.launcher.vehicle.SpeedHistory;
import com.welt.launcher.vehicle.TelemetryCodec;
import com.welt.launcher.vehicle.TripStatistics;
import com.welt.launcher.vehicle.VehicleState;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumSet;
import java.util.Locale;

/**
 * The second edition keeps the main instruments and app dock visible across tabs.
 * Layout: player bar, header card, alert strip, a narrow tab column on the left with the tab cards
 * beside it, and the app dock. The navigation and video tabs replace the header with one of three
 * arrangements. With the screen turned to landscape the video takes the screen beside a column of
 * instruments.
 */
final class DashboardV2 {
    enum Tab {
        NAVIGATION(Lang.key("Навигация")), TRIP(Lang.key("Поездка")), BATTERY(Lang.key("Батарея")), TIRES(Lang.key("Шины")),
        STATUS(Lang.key("Состояние")), CONTROLS(Lang.key("Управление")), COMFORT(Lang.key("Комфорт")), VIDEO(Lang.key("Видео"));

        private final String key;
        Tab(String key) { this.key = key; }

        /** The tab's name in the current language. */
        String label() { return Lang.t(key); }

        /** True for a tab whose panel is a native view laid over the drawing: the map or the browser. */
        boolean embedded() { return this == NAVIGATION || this == VIDEO; }

        static Tab[] visible(boolean navigation, boolean tires, boolean comfort) {
            return visible(navigation, tires, comfort, false);
        }

        static Tab[] visible(boolean navigation, boolean tires, boolean comfort, boolean video) {
            EnumSet<Tab> tabs = EnumSet.allOf(Tab.class);
            if (!navigation) tabs.remove(NAVIGATION);
            if (!tires) tabs.remove(TIRES);
            if (!comfort) tabs.remove(COMFORT);
            if (!video) tabs.remove(VIDEO);
            return tabs.toArray(new Tab[tabs.size()]);
        }
    }

    static final int[] WINDOWS = {10, 50, 100};
    /** What the chart of the trip tab shows: the speed when true, otherwise the consumption. */
    static final String SPEED_CHART_KEY = "trip_chart_speed";
    private static String dieselBatteryLabel() { return Lang.t("Подогрев АКБ дизелем"); }
    static String dieselHeaterLabel() { return Lang.t("Дизельный подогреватель"); }
    static String driverSeatLabel() { return Lang.t("Обогрев сиденья водителя"); }
    static String passengerSeatLabel() { return Lang.t("Обогрев сиденья пассажира"); }
    private static final long SPEED_BLINK_HALF_MS = 600;
    private static final float EDGE = 20, GAP = 12, PAD = 24, BODY_WIDTH = 312, RAIL_WIDTH = 120;
    private static final String[] DOORS = {Lang.key("Передняя левая"), Lang.key("Передняя правая"), Lang.key("Задняя левая"), Lang.key("Задняя правая")};
    private static final String[] GEARS = {"P", "R", "N", "D"};

    /** A door or a wheel by its place on the car, in the current language. */
    private static String door(int index) { return Lang.t(DOORS[index]); }
    /** Arrangements of the navigation tab: instrument line with shortcuts, instrument line alone, all instruments. */
    static final int NAV_LINE = 0, NAV_MAP_ONLY = 1, NAV_FULL = 2;
    static final String NAV_STYLE_KEY = "navigation_layout";

    static int navigationStyle(SharedPreferences prefs) { return style(prefs, NAV_STYLE_KEY); }

    /** The video tab has the same three arrangements, chosen on their own. */
    static final String VIDEO_STYLE_KEY = "video_layout";

    static int videoStyle(SharedPreferences prefs) { return style(prefs, VIDEO_STYLE_KEY); }

    private static int style(SharedPreferences prefs, String key) {
        int style = prefs.getInt(key, NAV_LINE);
        return style == NAV_MAP_ONLY || style == NAV_FULL ? style : NAV_LINE;
    }

    /**
     * Width of the landscape layout in its own units; the portrait layout is 1080 wide. Landscape is two
     * portrait halves side by side: the tabs with their panel, then the page with the player, the header
     * card, the alerts and the shortcuts. Every block keeps its portrait width, so it is drawn the same.
     */
    static final float WIDE_WIDTH = 2 * (1080 - 2 * EDGE) + GAP + 2 * EDGE;
    /** Height of that layout on the head unit, whose bars leave 1920 by 844 pixels in landscape. */
    private static final float WIDE_HEIGHT = 937, STRIP_WIDTH = 248;

    final RectF album = new RectF(), previous = new RectF(), play = new RectF(), next = new RectF(), bluetooth = new RectF();
    final RectF settings = new RectF(), telemetry = new RectF(), battery = new RectF(), range = new RectF(), speed = new RectF();
    final RectF status = new RectF(), rail = new RectF(), panel = new RectF(), dock = new RectF();
    final RectF trip = new RectF(), energy = new RectF();
    /** Header card (or the one-line instrument strip), player bar and the non-interactive instrument chips. */
    final RectF hero = new RectF(), player = new RectF();
    private final RectF gearChip = new RectF(), modeChip = new RectF(), regenChip = new RectF();
    private final RectF odometer = new RectF(), consumption = new RectF();
    private final RectF tmp = new RectF(), tmp2 = new RectF();
    /** Landscape with a map or a browser: the column of instruments at the right edge and the warning in it. */
    final RectF strip = new RectF();
    private final RectF stripAlert = new RectF();
    private float k = 1, height = 1580, width = 1080;
    /** compact: the short header of the "all instruments" navigation; line: the one-line strip. */
    private boolean compact, line, dockHidden;
    /** True after {@link #layoutWide}: the landscape arrangement. */
    private boolean wide;
    /** Rows of shortcuts: one bar in portrait, two rows of larger tiles on the landscape page. */
    private int dockRows = 1;
    /** One of NAV_LINE, NAV_MAP_ONLY and NAV_FULL; applies to the navigation tab only. */
    int navigationStyle = NAV_LINE;
    private Theme t = Theme.get();
    private boolean lastSpeedAlert;
    private long speedAlertSince, nextSpeedRedraw;
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect glyphs = new Rect();
    private Bitmap heroCar, tireCar, energyCar;
    private String heroPaint;
    private boolean energyCarLight;
    /** Size of every car_hero_* picture; vendor/CarAssets.java prepares them for exactly this size. */
    static final float HERO_WIDTH = 441, HERO_HEIGHT = 249;
    /**
     * Top face of the battery pack in car_energy_*.png (894x490): where its two sides and nine dividers
     * meet the far and the near edge. The ten sections between them show the charge.
     */
    private static final float[] PACK_FAR = {336f, 357.5f, 379.5f, 400.75f, 422f, 443.25f, 465f, 486.5f, 508f, 530f, 552.5f};
    private static final float[] PACK_NEAR = {323f, 348f, 372f, 395.75f, 419.5f, 443.25f, 467f, 491.25f, 515.5f, 540f, 566.25f};
    private static final float PACK_FAR_Y = 265f, PACK_NEAR_Y = 284.3f;
    private Theme shaderTheme;
    private float shaderHeight, shaderHeroTop, chartTop, chartBottom;
    private boolean shaderCompact, shaderWide;
    private float shaderHeroLeft;
    private final CarTopView topView = new CarTopView();
    private Shader backgroundFill, glowFill, heroFill, accentFill, carGlow, chartFill;
    Integer brightness;

    /** Solid colour behind the canvas; the gradient is painted on top of it. */
    static int background() { return Theme.get().bgBottom; }

    void layout(float usableHeight, boolean navigation) {
        layout(usableHeight, navigation, navigationStyle);
    }

    /**
     * @param navigation true for a tab with an embedded view, which takes the place of the player
     * @param style arrangement around that view: NAV_LINE, NAV_MAP_ONLY or NAV_FULL
     */
    void layout(float usableHeight, boolean navigation, int style) {
        k = Math.min(1f, usableHeight / 1580f);
        height = usableHeight;
        width = 1080;
        wide = false;
        dockRows = 1;
        strip.setEmpty();
        stripAlert.setEmpty();
        line = navigation && style != NAV_FULL;
        compact = navigation && !line;
        dockHidden = navigation && style == NAV_MAP_ONLY;
        float left = EDGE, right = 1080 - EDGE, top = 14 * k, bottom = usableHeight - 16;
        if (dockHidden) dock.set(left, bottom, right, bottom);
        else dock.set(left, bottom - 124 * k, right, bottom);
        if (!dockHidden) bottom = dock.top - GAP;

        top = layoutPlayer(left, top, right, !navigation);
        if (line) {
            layoutLine(left, top, right);
            top = hero.bottom + GAP;
        } else {
            top = layoutHeader(left, top, right);
        }

        rail.set(left, top, left + RAIL_WIDTH, bottom);
        panel.set(rail.right + GAP, top, right, bottom);
        layoutPanel();
    }

    /** The player bar, or nothing of it on a tab that gives its place to a map. Returns where the next block starts. */
    private float layoutPlayer(float left, float top, float right, boolean shown) {
        if (!shown) {
            player.set(left, top, right, top);
            album.setEmpty();
            previous.setEmpty();
            play.setEmpty();
            next.setEmpty();
            bluetooth.setEmpty();
            return top;
        }
        float inset = 10 * k;
        player.set(left, top, right, top + 104 * k);
        album.set(player.left + 12, player.top + inset, player.left + 12 + player.height() - 2 * inset, player.bottom - inset);
        bluetooth.set(player.right - 100, player.top, player.right - 6, player.bottom);
        next.set(bluetooth.left - 110, player.top, bluetooth.left - 14, player.bottom);
        play.set(next.left - 104, player.top, next.left, player.bottom);
        previous.set(play.left - 96, player.top, play.left, player.bottom);
        return player.bottom + GAP;
    }

    /** The header card with its readings and the alert strip under it. Returns where the next block starts. */
    private float layoutHeader(float left, float top, float right) {
        hero.set(left, top, right, top + (compact ? 196 : 336) * k);
        float chipHeight = 64 * k, chipTop = hero.bottom - 16 * k - chipHeight, chipBottom = chipTop + chipHeight;
        speed.set(hero.left + 18, chipTop, hero.left + 250, chipBottom);
        gearChip.set(speed.right + 10, chipTop, speed.right + 260, chipBottom);
        modeChip.set(gearChip.right + 10, chipTop, gearChip.right + 186, chipBottom);
        regenChip.set(modeChip.right + 10, chipTop, hero.right - 18, chipBottom);
        settings.set(hero.right - 96, hero.top + 14 * k, hero.right - 18, hero.top + 92 * k);
        telemetry.set(settings.left - 180, settings.top + 7 * k, settings.left - 12, settings.bottom - 7 * k);
        if (compact) {
            battery.set(hero.left + 262, hero.top + 10 * k, hero.left + 500, chipTop - 6 * k);
            range.set(hero.left + 512, hero.top + 10 * k, telemetry.left - 12, chipTop - 6 * k);
        } else {
            battery.set(hero.left + 18, hero.top + 138 * k, hero.left + 318, chipTop - 4 * k);
            range.set(hero.right - 290, hero.top + 100 * k, hero.right - 18, chipTop - 4 * k);
        }
        status.set(left, hero.bottom + GAP, right, hero.bottom + GAP + 60 * k);
        return status.bottom + GAP;
    }

    /** Cards of the trip and the battery tabs inside the panel. */
    private void layoutPanel() {
        float tripHeight = Math.min(232 * k, panel.height() * .34f);
        trip.set(panel.left, panel.top, panel.left + 500, panel.top + tripHeight);
        odometer.set(trip.right + GAP, panel.top, panel.right, trip.bottom);
        consumption.set(panel.left, trip.bottom + GAP, panel.right, panel.bottom);
        energy.set(panel.left, panel.bottom - 96 * k, panel.right, panel.bottom);
    }

    /**
     * Landscape. The tabs stand at the left edge, where they are in portrait, with the panel of the open
     * tab beside them. The rest of the screen is the page of the portrait header: player, header card,
     * alerts, and the shortcuts in two rows.
     *
     * A tab with a map or a browser gives that view the screen instead: the page shrinks to a column of
     * readings at the right edge. Its "all instruments" arrangement keeps the page and a portrait panel.
     *
     * @param usableHeight height in units of a layout {@link #WIDE_WIDTH} wide
     * @param embedded true for a tab with an embedded view
     * @param style arrangement around that view: NAV_LINE, NAV_MAP_ONLY or NAV_FULL
     */
    void layoutWide(float usableHeight, boolean embedded, int style) {
        k = Math.min(1f, usableHeight / WIDE_HEIGHT);
        height = usableHeight;
        width = WIDE_WIDTH;
        wide = true;
        line = compact = false;
        float top = 14 * k, bottom = usableHeight - 16, right = WIDE_WIDTH - EDGE;
        rail.set(EDGE, top, EDGE + RAIL_WIDTH, bottom);
        if (embedded && style != NAV_FULL) {
            dockHidden = true;
            dockRows = 1;
            strip.set(right - STRIP_WIDTH, top, right, bottom);
            panel.set(rail.right + GAP, top, strip.left - GAP, bottom);
            layoutPlayer(strip.left, top, strip.right, false);
            layoutStrip();
            dock.set(strip.left, bottom, strip.right, bottom);
        } else {
            dockHidden = false;
            dockRows = 2;
            strip.setEmpty();
            stripAlert.setEmpty();
            panel.set(rail.right + GAP, top, 1080 - EDGE, bottom);
            float left = panel.right + GAP;
            dock.set(left, layoutHeader(left, layoutPlayer(left, top, right, true), right), right, bottom);
        }
        layoutPanel();
    }

    /** The column of readings: each is a touch target, as in the instrument line of portrait. */
    private void layoutStrip() {
        hero.set(strip.left, strip.top, strip.right, strip.bottom);
        float left = strip.left + 14, right = strip.right - 14, y = strip.top + 10 * k;
        speed.set(strip.left + 8, y, strip.right - 8, y + 148 * k);
        y = speed.bottom + 10 * k;
        gearChip.set(left, y, right, y + 62 * k);
        y = gearChip.bottom + 10 * k;
        modeChip.set(left, y, right, y + 56 * k);
        y = modeChip.bottom + 10 * k;
        regenChip.set(left, y, right, y + 64 * k);
        y = regenChip.bottom + 12 * k;
        battery.set(strip.left + 8, y, strip.right - 8, y + 124 * k);
        range.set(strip.left + 8, battery.bottom, strip.right - 8, battery.bottom + 96 * k);
        // State, data and settings: the three round buttons of the instrument line, at the foot.
        float button = (strip.width() - 16) / 3, buttonTop = strip.bottom - 8 * k - 76 * k, buttonBottom = strip.bottom - 8 * k;
        status.set(strip.left + 8, buttonTop, strip.left + 8 + button, buttonBottom);
        telemetry.set(status.right, buttonTop, status.right + button, buttonBottom);
        settings.set(telemetry.right, buttonTop, strip.right - 8, buttonBottom);
        float alertBottom = buttonTop - 6 * k;
        stripAlert.set(left, Math.max(range.bottom + 8 * k, alertBottom - 96 * k), right, alertBottom);
    }

    /** True in the landscape arrangement. */
    boolean wide() { return wide; }

    /** One line of instruments above the map: every reading stays a touch target of its own. */
    private void layoutLine(float left, float top, float right) {
        hero.set(left, top, right, top + 86 * k);
        float y = hero.top, bottom = hero.bottom, button = 76;
        speed.set(hero.left + 6, y, hero.left + 196, bottom);
        gearChip.set(speed.right + 8, y + 13 * k, speed.right + 8 + 60 * k, bottom - 13 * k);
        modeChip.set(gearChip.right + 8, y, gearChip.right + 148, bottom);
        settings.set(hero.right - 6 - button, y, hero.right - 6, bottom);
        telemetry.set(settings.left - button, y, settings.left, bottom);
        status.set(telemetry.left - button, y, telemetry.left, bottom);
        float room = status.left - 8 - (modeChip.right + 8);
        battery.set(modeChip.right + 8, y, modeChip.right + 8 + room * .47f, bottom);
        range.set(battery.right, y, status.left - 8, bottom);
        regenChip.setEmpty();
    }

    /** Secondary text shrinks less than the layout so that it stays readable on short screens. */
    private float sp(float size) { return size * Math.max(.9f, k); }

    /** Tabs stack from the top of the column; a tall column does not stretch them apart. */
    RectF tab(int i, int count) {
        float inset = 6 * k, cell = Math.min(148 * k, (rail.height() - 2 * inset) / count);
        return new RectF(rail.left, rail.top + inset + i * cell, rail.right, rail.top + inset + (i + 1) * cell);
    }

    /** False on the navigation tab when the map takes the place of the shortcuts. */
    boolean dockVisible() { return !dockHidden; }

    /** False on a tab whose map or browser takes the place of the player. */
    boolean playerVisible() { return !player.isEmpty(); }

    /** Units across the layout: 1080 in portrait, {@link #WIDE_WIDTH} in landscape. */
    float width() { return width; }

    /** True when the header card with the clock is drawn, not the line or the column of instruments. */
    boolean drawsClock() { return !hero.isEmpty() && strip.isEmpty() && !line; }

    /** True when the alert strip is replaced by the state button of the instrument line. */
    boolean instrumentLine() { return line; }

    /** Most shortcuts the dock can hold; the driver shows from MIN_SHORTCUTS to all of them. */
    static final int SHORTCUTS = 8, MIN_SHORTCUTS = 6;
    static final String SHORTCUT_COUNT_KEY = "shortcut_count";
    /** Cells shown in the dock. A hidden cell keeps its application. */
    int shortcuts = SHORTCUTS;

    static int shortcutCount(SharedPreferences prefs) {
        return Math.max(MIN_SHORTCUTS, Math.min(SHORTCUTS, prefs.getInt(SHORTCUT_COUNT_KEY, SHORTCUTS)));
    }

    RectF shortcut(int i) {
        int perRow = (shortcuts + dockRows - 1) / dockRows;
        float inset = 8, gap = 6, width = (dock.width() - 2 * inset - gap * (perRow - 1)) / perRow;
        float x = dock.left + inset + i % perRow * (width + gap), rowHeight = dock.height() / dockRows;
        float y = dock.top + i / perRow * rowHeight;
        return new RectF(x, y, x + width, y + rowHeight);
    }

    /** One third of the segmented distance selector in the card of the chart. */
    RectF window(int i) {
        float width = 104, right = consumption.right - 22 - (WINDOWS.length - 1 - i) * width;
        float top = consumption.top + 22 * k;
        return new RectF(right - width, top, right, top + 62 * k);
    }

    /** One half of the switch at the left of the distances: the chart of the consumption (0) or of the speed (1). */
    RectF chartKind(int i) {
        float width = 158, left = consumption.left + 22 + i * width, top = consumption.top + 22 * k;
        return new RectF(left, top, left + width, top + 62 * k);
    }

    RectF control(int i, int count) {
        int columns = count <= 4 ? 2 : 3;
        int rows = (count + columns - 1) / columns;
        float width = (panel.width() - (columns - 1) * GAP) / columns;
        float tileHeight = Math.min(264 * k, (panel.height() - (rows - 1) * GAP) / rows);
        float x = panel.left + (i % columns) * (width + GAP);
        float y = panel.top + (i / columns) * (tileHeight + GAP);
        return new RectF(x, y, x + width, y + tileHeight);
    }

    static boolean isModeControl(String action) {
        return "steering-assist".equals(action) || "esp".equals(action);
    }

    static String modeLabel(String action, QuickControlsState controls) {
        boolean steering = "steering-assist".equals(action);
        Integer mode = steering ? controls.steeringMode : controls.espMode;
        if (mode == null) return null;
        switch (mode) {
            case 0: return steering ? Lang.t("Стандарт") : Lang.t("Нормальный");
            case 1: return Lang.t("Спорт");
            case 2: return steering ? Lang.t("Комфорт") : Lang.t("Отключён");
            default: return null;
        }
    }

    enum ComfortItem {
        REVERSE_SOUND("comfort:reverse-sound", Lang.key("Внешний звук"), null),
        KEEP_REVERSE("comfort:keep-reverse", Lang.key("Запоминать настройку"), ComfortPreferences.KEEP_REVERSE_SOUND),
        KEEP_DEFOG("comfort:keep-defog", Lang.key("Поддерживать обогрев"), ComfortPreferences.KEEP_REAR_DEFOG),
        AUTO_DEFOG("comfort:auto-defog", Lang.key("Вкл. обогрев при READY"), ComfortPreferences.AUTO_REAR_DEFOG),
        AUTO_DRIVER("comfort:auto-driver", Lang.key("Водитель"), ComfortPreferences.AUTO_DRIVER_SEAT_HEAT),
        AUTO_PASSENGER("comfort:auto-passenger", Lang.key("Пассажир"), ComfortPreferences.AUTO_PASSENGER_SEAT_HEAT);

        final String id, preference;
        private final String key;

        ComfortItem(String id, String key, String preference) {
            this.id = id;
            this.key = key;
            this.preference = preference;
        }

        String label() { return Lang.t(key); }

        Boolean state(VehicleState car, SharedPreferences prefs) {
            if (preference == null) return car.reverseSoundEnabled;
            return prefs.getBoolean(preference, false);
        }

        boolean available(VehicleState car, QuickControlsState controls) {
            return preference != null || (car.reverseSoundEnabled != null &&
                    Integer.valueOf(2).equals(car.powerModeRaw) && controls.pendingAction == null);
        }

        String accessibilityLabel() {
            return this == REVERSE_SOUND ? Lang.t("Внешний звук заднего хода") : label();
        }

        String reading(VehicleState car, QuickControlsState controls, SharedPreferences prefs) {
            if (this == REVERSE_SOUND && "reverse-sound".equals(controls.pendingAction)) return Lang.t("Отправка…");
            Boolean value = state(car, prefs);
            return value == null ? Lang.t("Ожидание данных") : value ? Lang.t("Включено") : Lang.t("Выключено");
        }
    }

    static int comfortCapabilities(VehicleState car) {
        return (car.equipment.hasReverseSound ? 1 : 0) | (car.equipment.hasRearDefog ? 2 : 0) |
                (car.equipment.hasSeatHeating ? 4 : 0);
    }

    static ArrayList<ComfortItem> comfortItems(VehicleState car) {
        ArrayList<ComfortItem> items = new ArrayList<ComfortItem>(6);
        if (car.equipment.hasReverseSound) {
            items.add(ComfortItem.REVERSE_SOUND);
            items.add(ComfortItem.KEEP_REVERSE);
        }
        if (car.equipment.hasRearDefog) {
            items.add(ComfortItem.KEEP_DEFOG);
            items.add(ComfortItem.AUTO_DEFOG);
        }
        if (car.equipment.hasSeatHeating) {
            items.add(ComfortItem.AUTO_DRIVER);
            items.add(ComfortItem.AUTO_PASSENGER);
        }
        return items;
    }

    private float comfortGroupHeight(int count) {
        int groups = Math.max(1, count / 2);
        return Math.min(232 * k, (panel.height() - (groups - 1) * GAP) / groups);
    }

    RectF comfortButton(int index, int count) {
        float groupHeight = comfortGroupHeight(count);
        float groupTop = panel.top + (groupHeight + GAP) * (index / 2);
        float width = (panel.width() - 2 * PAD - GAP) / 2;
        float left = panel.left + PAD + (index % 2) * (width + GAP);
        return new RectF(left, groupTop + 66 * k, left + width, groupTop + groupHeight - 20 * k);
    }

    private void drawComfort(Surface s, VehicleState car, QuickControlsState controls, SharedPreferences prefs) {
        ArrayList<ComfortItem> items = comfortItems(car);
        if (items.isEmpty()) {
            card(s, panel, 24);
            s.fit(Lang.t("Нет доступных функций комфорта"), panel.left + PAD, panel.top + 68,
                    panel.width() - 2 * PAD, 29, t.muted);
            return;
        }
        float groupHeight = comfortGroupHeight(items.size());
        for (int i = 0; i < items.size(); i++) {
            ComfortItem item = items.get(i);
            RectF button = comfortButton(i, items.size());
            if (i % 2 == 0) {
                float groupTop = panel.top + (groupHeight + GAP) * (i / 2);
                tmp.set(panel.left, groupTop, panel.right, groupTop + groupHeight);
                card(s, tmp, 24);
                String heading = item == ComfortItem.REVERSE_SOUND ? Lang.t("Звук заднего хода") :
                        item == ComfortItem.KEEP_DEFOG ? car.rearDefogLabel() : Lang.t("Вкл. обогрев сидений при READY");
                Icon glyph = item == ComfortItem.REVERSE_SOUND ? Icon.SPEAKER
                        : item == ComfortItem.KEEP_DEFOG ? Icon.DEFOG : Icon.SEAT_HEAT;
                float badge = 40 * k, badgeY = groupTop + 35 * k;
                s.dot(panel.left + PAD + badge / 2, badgeY, t.accentSoft, badge / 2);
                icon(s, glyph, panel.left + PAD + badge / 2, badgeY, badge * .68f, t.accent);
                s.fit(heading, panel.left + PAD + badge + 14, groupTop + 44 * k, panel.width() - 2 * PAD - badge - 14,
                        sp(27), t.text);
            }
            Boolean selected = item.state(car, prefs);
            boolean on = yes(selected), available = item.available(car, controls);
            fillStroke(s, button, on ? t.accentSoft : t.well, on ? t.accentStroke : t.stroke, 20);
            float switchWidth = 68, switchHeight = Math.min(38, button.height() * .42f);
            float labelWidth = button.width() - 54 - switchWidth;
            shrink(s, item.label(), button.left + 20, button.top + button.height() * .44f, labelWidth,
                    sp(27), available ? t.text : t.muted, s.medium);
            s.fit(item.reading(car, controls, prefs), button.left + 20, button.top + button.height() * .77f,
                    labelWidth, sp(21), on ? t.accent : t.muted);
            drawSwitch(s, button.right - 20 - switchWidth, button.centerY() - switchHeight / 2,
                    switchWidth, switchHeight, selected);
        }
    }

    private void drawSwitch(Surface s, float x, float y, float width, float switchHeight, Boolean on) {
        tmp2.set(x, y, x + width, y + switchHeight);
        float radius = switchHeight / 2;
        if (yes(on)) gradient(s, tmp2, radius);
        else fillStroke(s, tmp2, t.card, t.stroke, radius);
        float knobX = on == null ? x + width / 2 : on ? x + width - radius : x + radius;
        s.dot(knobX, y + radius, yes(on) ? 0xffffffff : on == null ? t.faint : t.muted, radius - 5);
    }

    void draw(Surface s, VehicleState car, QuickControlsState controls, MediaState media, int page,
              Tab[] tabs, String[] appNames, boolean maximum, int metric,
              Double batteryValue, boolean hasBatteryEnergy, int windowKm, String modeLabel,
              SimpleDateFormat timeFormat, SimpleDateFormat dateFormat, long displayTimeMillis,
              SharedPreferences prefs) {
        t = Theme.get();
        prepareShaders();
        s.c.drawColor(t.bgBottom);
        s.p.setStyle(Paint.Style.FILL);
        s.p.setColor(t.bgBottom);
        s.p.setShader(backgroundFill);
        s.c.drawRect(0, 0, width, height, s.p);
        s.p.setShader(glowFill);
        s.c.drawRect(0, 0, width, Math.min(height, hero.centerY() + 700), s.p);
        s.p.setShader(null);
        if (!player.isEmpty()) drawPlayer(s, media);
        if (!strip.isEmpty()) {
            drawStrip(s, car, maximum, metric, batteryValue);
        } else if (line) {
            drawLine(s, car, maximum, metric, batteryValue, modeLabel);
        } else {
            drawHero(s, car, maximum, metric, batteryValue, hasBatteryEnergy, modeLabel, timeFormat, dateFormat, displayTimeMillis);
            drawStatusStrip(s, car);
        }
        drawTabs(s, tabs, page);
        switch (tabs[page]) {
            case TRIP: drawTrip(s, car, windowKm, prefs.getBoolean(SPEED_CHART_KEY, false)); break;
            case BATTERY: drawBattery(s, car); break;
            case CONTROLS: drawControls(s, controls); break;
            case COMFORT: drawComfort(s, car, controls, prefs); break;
            case STATUS: drawStatus(s, car, controls); break;
            case TIRES: drawTires(s, car); break;
            case NAVIGATION: case VIDEO: card(s, panel, 24); break; // A native view fills the panel.
        }
        if (!dockHidden) drawDock(s, appNames);
    }

    private void prepareShaders() {
        if (shaderTheme == t && shaderHeight == height && shaderCompact == compact && shaderHeroTop == hero.top
                && shaderWide == wide && shaderHeroLeft == hero.left) return;
        shaderTheme = t;
        shaderHeight = height;
        shaderWide = wide;
        shaderCompact = compact;
        shaderHeroTop = hero.top;
        shaderHeroLeft = hero.left;
        int clear = t.accent & 0x00ffffff;
        backgroundFill = new LinearGradient(0, 0, 0, height, t.bgTop, t.bgBottom, Shader.TileMode.CLAMP);
        // The glow stands behind the middle of the header, or behind the column of readings beside a map.
        float glowX = strip.isEmpty() ? hero.left + 590 : strip.centerX();
        glowFill = new RadialGradient(glowX, hero.centerY(), 700, t.glow, t.glow & 0x00ffffff, Shader.TileMode.CLAMP);
        heroFill = new LinearGradient(0, hero.top, 0, hero.bottom, t.cardHigh, t.card, Shader.TileMode.CLAMP);
        // The accent runs across one portrait width. In landscape it starts again on the second half,
        // so a control there is coloured as it is in portrait.
        accentFill = new LinearGradient(0, 0, 1080, 0, t.accentStart, t.accentEnd,
                wide ? Shader.TileMode.REPEAT : Shader.TileMode.CLAMP);
        carGlow = new RadialGradient(0, 0, 300, new int[]{clear | (t.light ? 0x66000000 : 0x80000000),
                clear | 0x24000000, clear}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP);
        chartFill = null;
    }

    private void drawPlayer(Surface s, MediaState media) {
        card(s, player, 28);
        s.box(album, t.accentSoft, 22);
        icon(s, Icon.MUSIC, album.centerX(), album.centerY(), album.height() * .5f, t.accent);
        boolean connected = media != null && media.connected;
        // Android Auto without the head unit's Bluetooth: the track comes from the receiver's media session.
        boolean projected = media != null && media.projection;
        boolean sourced = connected || projected;
        String title = !sourced ? Lang.t("Музыка с телефона") : !media.title.isEmpty() ? media.title
                : projected ? "Android Auto" : "Bluetooth Audio";
        String artist = media == null ? Lang.t("Ожидание Bluetooth") : !sourced ? media.status
                : !media.artist.isEmpty() ? media.artist : projected ? media.status : media.phoneName;
        float x = album.right + 18, width = previous.left - 14 - x;
        boolean progress = sourced && media.durationMs > 0;
        s.fit(title, x, player.top + (progress ? 40 : 46) * k, width, sp(27), t.text);
        s.fit(artist, x, player.top + (progress ? 69 : 77) * k, width, sp(20), t.muted);
        if (progress) {
            float y = player.bottom - 17 * k;
            float done = Math.min(1f, (float) media.positionMs / media.durationMs);
            s.line(x, y, x + width, y, t.stroke, 4);
            if (done > 0) s.line(x, y, x + done * width, y, t.accent, 4);
        }
        icon(s, Icon.PREVIOUS, previous.centerX(), previous.centerY(), 42, t.text);
        boolean playing = media != null && media.playing;
        float radius = Math.min(38, player.height() * .38f);
        tmp.set(play.centerX() - radius, play.centerY() - radius, play.centerX() + radius, play.centerY() + radius);
        gradient(s, tmp, radius);
        icon(s, playing ? Icon.PAUSE : Icon.PLAY, play.centerX(), play.centerY(), radius * 1.05f, t.accentInk);
        icon(s, Icon.NEXT, next.centerX(), next.centerY(), 42, t.text);
        s.line(bluetooth.left - 7, player.top + 28 * k, bluetooth.left - 7, player.bottom - 28 * k, t.stroke, 2);
        icon(s, Icon.BLUETOOTH, bluetooth.centerX(), bluetooth.centerY(), 40,
                connected || media != null && media.connecting ? t.accent : t.muted);
    }

    private void drawHero(Surface s, VehicleState car, boolean maximum, int metric,
                          Double batteryValue, boolean hasEnergy, String modeLabel,
                          SimpleDateFormat timeFormat, SimpleDateFormat dateFormat, long displayTimeMillis) {
        s.p.setShader(heroFill);
        s.box(hero, t.card, 28);
        s.p.setShader(null);
        outline(s, hero, t.stroke, 28, 1.3f);
        Date now = new Date(displayTimeMillis);
        String date = dateFormat.format(now);
        date = date.substring(0, 1).toUpperCase(Lang.locale()) + date.substring(1);
        String time = timeFormat.format(now);
        float x = hero.left + 30;

        String unit = batteryUnit(metric), label = batteryLabel(metric);
        String charge = batteryReading(batteryValue, metric);
        int metrics = hasEnergy ? 4 : 3;
        int selected = metric == 1 ? 0 : metric == 3 ? 1 : metric == 2 ? 2 : 3;
        String km = rangeReading(car);
        String rangeCaption = car.rangeKm == null && car.rangeStatus != null && !car.rangeStatus.isEmpty()
                ? car.rangeStatus : car.rangeFallback ? modeLabel + Lang.t(" · штатный") : modeLabel;

        if (compact) {
            s.text(time, x, hero.top + 68 * k, 62 * k, t.text, s.light);
            shrink(s, date, x, hero.top + 98 * k, 222, sp(19), t.muted, s.medium);
            float bx = battery.left + 14, bw = battery.width() - 28;
            s.fit(label, bx, hero.top + 34 * k, bw - (metrics * 14 + 6), sp(18), t.muted);
            for (int i = 0; i < metrics; i++) {
                s.dot(battery.right - 18 - (metrics - 1 - i) * 14, hero.top + 28 * k, i == selected ? t.accent : t.stroke, 3.5f);
            }
            float end = valueUnit(s, charge, unit, bx, hero.top + 78 * k, bw - 44, 44 * k, t.text, s.light);
            if (yes(car.charging)) icon(s, Icon.BOLT, end + 10 + 15 * k, hero.top + 62 * k, 30 * k, t.accent);
            gauge(s, bx, hero.top + 90 * k, bw, 7 * k, car.socPercent);
            float rx = range.left + 14, rw = range.width() - 28;
            s.fit(Lang.t("Запас хода  ›"), rx, hero.top + 34 * k, rw, sp(18), t.muted);
            valueUnit(s, km, Lang.t("км"), rx, hero.top + 78 * k, rw, 44 * k, t.text, s.light);
            s.fit(rangeCaption, rx, hero.top + 100 * k, rw, sp(16), t.muted);
        } else {
            drawHeroCar(s, car);
            s.text(time, x, hero.top + 88 * k, 80 * k, t.text, s.light);
            shrink(s, date, x, hero.top + 122 * k, 292, sp(23), t.muted, s.medium);
            float bx = battery.left + 12;
            float end = valueUnit(s, charge, unit, bx, hero.top + 196 * k, 240, 56 * k, t.text, s.light);
            if (yes(car.charging)) icon(s, Icon.BOLT, end + 12 + 19 * k, hero.top + 176 * k, 38 * k, t.accent);
            gauge(s, bx, hero.top + 208 * k, 222, 11 * k, car.socPercent);
            s.fit(label, bx, hero.top + 244 * k, 222 - (metrics * 15 + 8), sp(19), t.muted);
            for (int i = 0; i < metrics; i++) {
                s.dot(bx + 218 - (metrics - 1 - i) * 15, hero.top + 238 * k, i == selected ? t.accent : t.stroke, 4);
            }
            float rx = range.right - 12, rw = range.width() - 24;
            valueUnitRight(s, km, Lang.t("км"), rx, hero.top + 162 * k, rw, 58 * k, t.text, s.light);
            alignRight(s, Lang.t("Запас хода  ›"), rx, hero.top + 198 * k, sp(22), t.text);
            fitRight(s, rangeCaption, rx, hero.top + 228 * k, rw, sp(18), t.muted);
        }
        drawSettingsGear(s);
        drawTelemetryButton(s);
        drawSpeedChip(s, car, maximum);
        drawGearChip(s, car);
        drawModeChip(s, car);
        drawRegenChip(s, car);
    }

    private static String batteryUnit(int metric) { return metric == 2 ? Lang.t("В") : metric == 0 ? Lang.t("кВт·ч") : "%"; }

    private static String batteryLabel(int metric) {
        return metric == 2 ? Lang.t("Напряжение") : metric == 3 ? Lang.t("Здоровье · SOH") : metric == 0 ? Lang.t("Остаток энергии") : Lang.t("Заряд");
    }

    private static String batteryReading(Double value, int metric) {
        return number(value, metric == 1 || metric == 3 ? 0 : 1);
    }

    private static String rangeReading(VehicleState car) {
        String km = number(car.rangeKm, 0);
        return car.rangeEstimated && km != null ? "≈" + km : km;
    }

    /**
     * The navigation tab keeps one line of instruments above the map: speed, gear, drive mode,
     * charge, range, then the state, data and settings buttons.
     */
    private void drawLine(Surface s, VehicleState car, boolean maximum, int metric, Double batteryValue, String modeLabel) {
        card(s, hero, 26);
        float captionY = hero.top + 31 * k, valueY = hero.top + 67 * k, value = 32 * k, caption = sp(16);
        boolean alert = speedAlert(car);
        Double kmh = maximum && !alert ? maxSpeed(car) : car.speedKmh;
        int color = speedColor(s, alert);
        if (alert) {
            tmp.set(speed.left + 2, speed.top + 8 * k, speed.right - 2, speed.bottom - 8 * k);
            fillStroke(s, tmp, t.redSoft, color, 18);
        }
        float x = speed.left + 18, width = speed.width() - 28;
        drawSpeedText(s, car, speedCaption(car, maximum, alert), reading(kmh, 0, Lang.t(" км/ч")), color,
                x, width, captionY, valueY, caption, value);

        String gear = car.gearLabel();
        boolean known = false;
        for (String each : GEARS) if (each.equals(gear)) known = true;
        if (known) gradient(s, gearChip, 18);
        else fillStroke(s, gearChip, t.well, t.stroke, 18);
        if (gear == null || gear.isEmpty()) gear = "—";
        float gearSize = Math.min(36 * k, fittedSize(s, gear, gearChip.width() - 10, 36 * k, s.medium));
        centered(s, gear, gearChip.centerX(), baseline(s, gear, gearChip.centerY(), gearSize, s.medium), gearSize,
                known ? t.accentInk : t.muted);
        drawModeChip(s, car);

        float top = hero.top + 20 * k, bottom = hero.bottom - 20 * k;
        s.line(battery.left, top, battery.left, bottom, t.divider, 1.5f);
        float bx = battery.left + 16, bw = battery.width() - 24;
        s.fit(batteryLabel(metric), bx, captionY, bw, caption, t.muted);
        float end = valueUnit(s, batteryReading(batteryValue, metric), batteryUnit(metric), bx, valueY, bw - 34 * k, value, t.text, s.medium);
        if (yes(car.charging)) icon(s, Icon.BOLT, end + 6 + 13 * k, valueY - 11 * k, 26 * k, t.accent);
        s.line(range.left, top, range.left, bottom, t.divider, 1.5f);
        float rx = range.left + 16, rw = range.width() - 24;
        s.fit(narrowRangeCaption(s, car, rw, caption), rx, captionY, rw, caption, t.muted);
        valueUnit(s, rangeReading(car), Lang.t("км"), rx, valueY, rw, value, t.text, s.medium);
        s.line(status.left - 4, top, status.left - 4, bottom, t.divider, 1.5f);

        boolean warning = vehicleAlert(car) != null;
        roundButton(s, status, warning ? Icon.WARNING : Icon.CAR, warning ? t.amber : t.muted,
                warning ? t.amberSoft : t.well, warning ? t.amber : t.stroke);
        roundButton(s, telemetry, Icon.PULSE, t.accent, t.well, t.stroke);
        roundButton(s, settings, Icon.SETTINGS, t.text, t.well, t.stroke);
    }

    /**
     * Landscape beside a map or a browser: speed, gear, drive mode, recuperation, charge and range in a
     * column, then a warning about the car and the state, data and settings buttons.
     */
    private void drawStrip(Surface s, VehicleState car, boolean maximum, int metric, Double batteryValue) {
        card(s, strip, 26);
        boolean alert = speedAlert(car);
        Double kmh = maximum && !alert ? maxSpeed(car) : car.speedKmh;
        int color = speedColor(s, alert);
        if (alert) fillStroke(s, speed, t.redSoft, color, 20);
        float x = speed.left + 16, room = speed.width() - 32, caption = sp(17);
        String above = speedCaption(car, maximum, alert);
        if (car.speedLimitKmh == null) {
            s.fit(above, x, speed.top + 32 * k, room, caption, t.muted);
        } else {
            // Beside the large reading there is no room: here the speed of the alert stands at the right of the caption.
            String limit = Lang.t("Лимит ") + car.speedLimitKmh;
            float limitSize = fittedSize(s, limit, room * .6f, caption, s.medium);
            float limitWidth = measure(s, limit, limitSize, s.medium), left = room - 8 * k - limitWidth;
            s.fit(above, x, speed.top + 32 * k, left, fittedSize(s, above, left, caption, s.medium), t.muted);
            s.text(limit, x + room - limitWidth, speed.top + 32 * k, limitSize, t.muted, s.medium);
        }
        String value = reading(kmh, 0, "");
        float size = fittedSize(s, value, room, 84 * k, s.light);
        s.text(value, speed.centerX() - measure(s, value, size, s.light) / 2, speed.top + 108 * k, size, color, s.light);
        centered(s, Lang.t("км/ч"), speed.centerX(), speed.top + 136 * k, sp(19), t.muted);

        drawGearChip(s, car);
        drawModeChip(s, car);
        drawRegenChip(s, car);

        float bx = battery.left + 16, bw = battery.width() - 32;
        s.line(bx, battery.top, battery.right - 16, battery.top, t.divider, 1.5f);
        s.fit(batteryLabel(metric), bx, battery.top + 34 * k, bw, caption, t.muted);
        float end = valueUnit(s, batteryReading(batteryValue, metric), batteryUnit(metric), bx, battery.top + 78 * k,
                bw - 34 * k, 42 * k, t.text, s.medium);
        if (yes(car.charging)) icon(s, Icon.BOLT, end + 8 + 13 * k, battery.top + 64 * k, 28 * k, t.accent);
        gauge(s, bx, battery.top + 96 * k, bw, 10 * k, car.socPercent);

        float rx = range.left + 16, rw = range.width() - 32;
        s.fit(narrowRangeCaption(s, car, rw, caption), rx, range.top + 30 * k, rw, caption, t.muted);
        valueUnit(s, rangeReading(car), Lang.t("км"), rx, range.top + 74 * k, rw, 42 * k, t.text, s.medium);

        String warning = vehicleAlert(car);
        if (warning != null && stripAlert.height() >= 60 * k) {
            fillStroke(s, stripAlert, t.amberSoft, t.amber, 18);
            float glyph = 28 * k, tx = stripAlert.left + 14, tw = stripAlert.width() - 28, text = sp(19);
            icon(s, Icon.WARNING, tx + glyph / 2, stripAlert.top + 12 * k + glyph / 2, glyph, t.amber);
            String[] lines = twoLines(s, warning, tw, text);
            float base = stripAlert.top + 12 * k + glyph + text * 1.15f;
            s.fit(lines[0], tx, base, tw, text, t.amber);
            if (lines[1] != null) s.fit(lines[1], tx, base + text * 1.2f, tw, text, t.amber);
        }
        roundButton(s, status, warning != null ? Icon.WARNING : Icon.CAR, warning != null ? t.amber : t.muted,
                warning != null ? t.amberSoft : t.well, warning != null ? t.amber : t.stroke);
        roundButton(s, telemetry, Icon.PULSE, t.accent, t.well, t.stroke);
        roundButton(s, settings, Icon.SETTINGS, t.text, t.well, t.stroke);
    }

    /** Breaks a short message at a space so that its first line fits; the rest goes to the second line. */
    static String[] twoLines(Surface s, String message, float max, float size) {
        if (measure(s, message, size, s.medium) <= max) return new String[]{message, null};
        int cut = -1;
        for (int i = message.indexOf(' '); i > 0; i = message.indexOf(' ', i + 1)) {
            if (measure(s, message.substring(0, i), size, s.medium) > max) break;
            cut = i;
        }
        if (cut < 0) return new String[]{message, null};
        return new String[]{message.substring(0, cut), message.substring(cut + 1)};
    }

    private void roundButton(Surface s, RectF bounds, Icon icon, int color, int fill, int edge) {
        float radius = Math.min(bounds.width() - 12, bounds.height() - 18 * k) / 2;
        tmp.set(bounds.centerX() - radius, bounds.centerY() - radius, bounds.centerX() + radius, bounds.centerY() + radius);
        fillStroke(s, tmp, fill, edge, radius);
        icon(s, icon, bounds.centerX(), bounds.centerY(), radius * .98f, color);
    }

    /** The EX5 render stands on a soft accent halo in the middle of the header. */
    /** Stock VehicleCenter pictures, one per paint and model year; Equipment.paint() names them the same way. */
    static int heroResource(String paint) {
        switch (paint) {
            case "red": return R.drawable.car_hero_red;
            case "blue": return R.drawable.car_hero_blue;
            case "black": return R.drawable.car_hero_black;
            case "golden": return R.drawable.car_hero_golden;
            case "bluepro": return R.drawable.car_hero_bluepro;
            case "white": return R.drawable.car_hero_white;
            case "redmy20": return R.drawable.car_hero_redmy20;
            case "blackmy20": return R.drawable.car_hero_blackmy20;
            case "goldmy20": return R.drawable.car_hero_goldmy20;
            case "bluemy20": return R.drawable.car_hero_bluemy20;
            case "graymy20": return R.drawable.car_hero_graymy20;
            default: return R.drawable.car_hero_whitemy20;
        }
    }

    private void drawHeroCar(Surface s, VehicleState car) {
        // The picture follows the paint in the configuration; it changes when the live configuration arrives.
        String paint = car.equipment.paint();
        if (heroCar == null || !paint.equals(heroPaint)) {
            heroPaint = paint;
            heroCar = BitmapFactory.decodeResource(s.getResources(), heroResource(paint));
        }
        s.c.save();
        s.c.translate(hero.left + 546, hero.top + 230 * k);
        s.c.scale(411 * k / 500f, 47.2f * k / 300f);
        s.p.setStyle(Paint.Style.FILL);
        s.p.setColor(t.accent);
        s.p.setShader(carGlow);
        s.c.drawCircle(0, 0, 300, s.p);
        s.p.setShader(null);
        s.c.restore();
        if (heroCar == null) return;
        // Whole pixels: at full size the picture is shown one to one.
        float carWidth = HERO_WIDTH * k, carHeight = HERO_HEIGHT * k;
        float left = Math.round(hero.left + 546 - 3 * k - carWidth / 2), top = Math.round(hero.top + 3 * k);
        tmp.set(left, top, left + carWidth, top + carHeight);
        s.c.drawBitmap(heroCar, null, tmp, bitmapPaint);
    }

    private void drawSpeedChip(Surface s, VehicleState car, boolean maximum) {
        boolean alert = speedAlert(car);
        Double kmh = maximum && !alert ? maxSpeed(car) : car.speedKmh;
        int color = speedColor(s, alert);
        fillStroke(s, speed, alert ? t.redSoft : t.well, alert ? color : t.stroke, 20);
        float x = speed.left + 18, width = speed.width() - 30;
        drawSpeedText(s, car, speedCaption(car, maximum, alert), reading(kmh, 0, Lang.t(" км/ч")), color,
                x, width, speed.top + 23 * k, speed.top + 53 * k, sp(17), 31 * k);
    }

    /**
     * The caption and the reading of the speed in a chip. While the speed alert is switched on, its speed
     * stands at the right of them in a column of its own: «Лимит» beside the caption and the number beside
     * the reading. In one line the two do not fit beside a three-digit speed, on the turned screen above all.
     */
    private void drawSpeedText(Surface s, VehicleState car, String caption, String value, int color,
                               float x, float width, float captionY, float valueY, float captionSize, float valueSize) {
        if (car.speedLimitKmh == null) {
            s.fit(caption, x, captionY, width, captionSize, t.muted);
            s.fit(value, x, valueY, width, valueSize, color);
            return;
        }
        float right = x + width, gap = 8 * k;
        String label = Lang.t("Лимит"), limit = String.valueOf(car.speedLimitKmh);
        // The reading keeps its size while it can: the number of the alert gives way first.
        float limitSize = fittedSize(s, limit, width - gap - measure(s, value, valueSize, s.medium), valueSize * .74f, s.medium);
        float limitWidth = measure(s, limit, limitSize, s.medium), valueRoom = width - gap - limitWidth;
        s.fit(value, x, valueY, valueRoom, fittedSize(s, value, valueRoom, valueSize, s.medium), color);
        s.text(limit, right - limitWidth, valueY, limitSize, t.muted, s.medium);
        float labelSize = fittedSize(s, label, width * .45f, captionSize, s.medium);
        float labelWidth = measure(s, label, labelSize, s.medium), captionRoom = width - gap - labelWidth;
        s.fit(caption, x, captionY, captionRoom, fittedSize(s, caption, captionRoom, captionSize, s.medium), t.muted);
        s.text(label, right - labelWidth, captionY, labelSize, t.muted, s.medium);
    }

    private void drawGearChip(Surface s, VehicleState car) {
        fillStroke(s, gearChip, t.well, t.stroke, 20);
        String gear = car.gearLabel();
        float cell = (gearChip.width() - 12) / GEARS.length;
        for (int i = 0; i < GEARS.length; i++) {
            float left = gearChip.left + 6 + i * cell;
            boolean active = GEARS[i].equals(gear);
            if (active) {
                tmp.set(left, gearChip.top + 6 * k, left + cell, gearChip.bottom - 6 * k);
                gradient(s, tmp, 15);
            }
            float size = (active ? 34 : 28) * k;
            centered(s, GEARS[i], left + cell / 2, baseline(s, GEARS[i], gearChip.centerY(), size, s.medium),
                    size, active ? t.accentInk : t.faint);
        }
    }

    /** Drive mode: a tinted disc with a leaf for ECO or a dial for SPORT, then the mode name. */
    private void drawModeChip(Surface s, VehicleState car) {
        if (!line) fillStroke(s, modeChip, t.well, t.stroke, 20);
        int drive = car.driveModeRaw == null ? -1 : car.driveModeRaw;
        boolean hasIcon = drive == 1 || drive == 2;
        String mode = car.driveModeLabel();
        int color = drive == 1 ? t.green : drive == 2 ? t.amber : t.muted;
        float size = (line ? 25 : 27) * k, disc = (line ? 38 : 42) * k, space = hasIcon ? disc + 9 * k : 0;
        float x = modeChip.centerX() - (measure(s, mode, size, s.medium) + space) / 2;
        if (hasIcon) {
            s.dot(x + disc / 2, modeChip.centerY(), tint(color, t.light ? 0x26 : 0x33), disc / 2);
            icon(s, drive == 1 ? Icon.LEAF : Icon.GAUGE, x + disc / 2, modeChip.centerY(), disc * .62f, color);
        }
        s.text(mode, x + space, baseline(s, mode, modeChip.centerY(), size, s.medium), size, color, s.medium);
    }

    private void drawRegenChip(Surface s, VehicleState car) {
        fillStroke(s, regenChip, t.well, t.stroke, 20);
        Integer level = car.recuperationLevel;
        float x = regenChip.left + 18;
        s.fit(Lang.t("Рекуперация"), x, regenChip.top + 23 * k, regenChip.width() - 96, sp(17), t.muted);
        s.fit(car.recuperationLabel(), x, regenChip.top + 53 * k, regenChip.width() - 96, 27 * k,
                level == null ? t.muted : t.text);
        int filled = level == null ? 0 : level == 1 ? 2 : level == 2 ? 3 : 0;
        float base = regenChip.bottom - 17 * k, barLeft = regenChip.right - 62;
        for (int i = 0; i < 3; i++) {
            tmp.set(barLeft + i * 15, base - (12 + i * 9) * k, barLeft + i * 15 + 9, base);
            s.box(tmp, i < filled ? t.accent : t.stroke, 3);
        }
    }

    private float baseline(Surface s, String label, float center, float size, Typeface face) {
        s.p.setTypeface(face);
        s.p.setTextSize(size);
        s.p.getTextBounds(label, 0, label.length(), glyphs);
        return center - (glyphs.top + glyphs.bottom) / 2f;
    }

    private void fitAtCenter(Surface s, String label, float x, float center, float width, float size, int color) {
        s.fit(label, x, baseline(s, label, center, size, s.medium), width, size, color);
    }

    private void drawSettingsGear(Surface s) {
        float radius = Math.min(settings.width(), settings.height()) / 2;
        tmp.set(settings.centerX() - radius, settings.centerY() - radius, settings.centerX() + radius, settings.centerY() + radius);
        fillStroke(s, tmp, t.well, t.stroke, radius);
        icon(s, Icon.SETTINGS, settings.centerX(), settings.centerY(), radius, t.text);
    }

    private static boolean speedAlert(VehicleState car) {
        return car.speedKmh != null && car.speedAlert;
    }

    private static Double maxSpeed(VehicleState car) {
        return car.trip == null ? null : car.trip.maxSpeedKmh;
    }

    /**
     * The line above the speed. A hold on the block shows the fastest speed of the trip instead of the
     * current one; the alert still interrupts that with the current speed, and the caption then names the
     * maximum. Beside the speed of the alert, which stands at the right, the caption is worded shorter.
     */
    private static String speedCaption(VehicleState car, boolean maximum, boolean alert) {
        if (!maximum) return Lang.t("Скорость");
        if (alert) return Lang.t("Макс. ") + reading(maxSpeed(car), 0, "");
        return car.speedLimitKmh == null ? Lang.t("Макс. за поездку") : Lang.t("Максимум");
    }

    private int speedColor(Surface s, boolean alert) {
        long now = SystemClock.elapsedRealtime();
        if (alert != lastSpeedAlert) {
            lastSpeedAlert = alert;
            speedAlertSince = now;
            nextSpeedRedraw = 0;
        }
        if (!alert) return t.text;
        long elapsed = now - speedAlertSince;
        long delay = SPEED_BLINK_HALF_MS - elapsed % SPEED_BLINK_HALF_MS;
        if (now + delay != nextSpeedRedraw) {
            nextSpeedRedraw = now + delay;
            s.postInvalidateDelayed(delay);
        }
        return elapsed / SPEED_BLINK_HALF_MS % 2 == 0 ? t.speedRed : t.speedRedDim;
    }

    private void drawTelemetryButton(Surface s) {
        fillStroke(s, telemetry, t.well, t.stroke, telemetry.height() / 2);
        float x = telemetry.left + 40, y = telemetry.centerY();
        icon(s, Icon.PULSE, x, y, Math.min(34, telemetry.height() * .58f), t.accent);
        float size = sp(22);
        s.text(Lang.t("Данные"), x + 28, baseline(s, Lang.t("Данные"), y, size, s.medium), size, t.text, s.medium);
    }

    private void gauge(Surface s, float x, float y, float width, float thickness, Double percent) {
        tmp.set(x, y, x + width, y + thickness);
        s.box(tmp, t.light ? t.stroke : t.well, thickness / 2);
        if (percent == null || percent <= 0) return;
        float fill = Math.max(thickness, Math.min(100, percent.floatValue()) * width / 100);
        tmp.set(x, y, x + fill, y + thickness);
        if (percent <= 15) s.box(tmp, percent <= 7 ? t.red : t.amber, thickness / 2);
        else gradient(s, tmp, thickness / 2);
    }

    private void drawStatusStrip(Surface s, VehicleState car) {
        String alert = vehicleAlert(car);
        fillStroke(s, status, alert == null ? t.card : t.amberSoft, alert == null ? t.stroke : t.amber, 20);
        float y = status.centerY(), left = status.left + 20, right = status.right - 20;
        float halfLineSpacing = 13 * k, glyph = 30 * k;
        if (car.equipment.hasFuelHeater) {
            float divider = status.left + 520, second = divider + 22;
            int heat = yes(car.heaterError) ? t.red : yes(car.heaterEnabled) || yes(car.batteryFuelHeating) ? t.amber : t.muted;
            icon(s, Icon.HEAT, left + glyph / 2, y, glyph, heat);
            float textX = left + 46, width = divider - 14 - textX;
            if (car.equipment.hasBatteryFuelHeating && (!yes(car.batteryFuelHeating) || yes(car.heaterError))) {
                fitAtCenter(s, dieselSummary(car), textX, y - halfLineSpacing, width, sp(23), heat);
                fitAtCenter(s, dieselBatteryLabel() + " · " + dieselHeatingState(car).toLowerCase(Lang.locale()),
                        textX, y + halfLineSpacing, width, sp(19), yes(car.batteryFuelHeating) ? t.amber : t.muted);
            } else {
                fitAtCenter(s, dieselSummary(car), textX, y, width, sp(25), heat);
            }
            boolean showFuel = car.isReady();
            if (showFuel || alert != null) {
                s.line(divider, y - 15 * k, divider, y + 15 * k, alert == null ? t.stroke : t.amber, 1.5f);
            }
            if (alert != null) fitAtCenter(s, alert + "  ›", second, showFuel ? y - halfLineSpacing : y,
                    right - second, sp(22), t.amber);
            if (showFuel) {
                int fuelColor = car.fuelLevel != null && car.fuelLevel < 2 ? t.amber : t.muted;
                fitAtCenter(s, car.fuelLabel(), second, alert == null ? y : y + halfLineSpacing, right - second,
                        alert == null ? sp(23) : sp(19), fuelColor);
            }
        } else {
            if (alert == null) s.dot(left + 6, y, car.connected ? t.green : t.faint, 6);
            else icon(s, Icon.WARNING, left + glyph / 2, y, glyph, t.amber);
            float textX = alert == null ? left + 26 : left + glyph + 14;
            fitAtCenter(s, alert == null ? car.statusMessage : alert + "  ›", textX, y, right - textX, sp(24),
                    alert == null ? t.muted : t.amber);
        }
    }

    private String vehicleAlert(VehicleState car) {
        if (openDoorCount(car) > 0) return doorLabel(car);
        if (yes(car.chargePortsOpen[0]) || yes(car.chargePortsOpen[1])) return Lang.t("Открыт зарядный лючок");
        if (yes(car.sunroofOpen) && car.equipment.hasSunroof) return Lang.t("Люк открыт");
        if (car.equipment.hasTpms) for (int i = 0; i < DOORS.length; i++) if (tireWarning(car, i)) return Lang.t("Проверьте шины");
        return null;
    }

    /** Narrow column on the left edge: one icon with a caption per tab, the open tab on the accent fill. */
    private void drawTabs(Surface s, Tab[] tabs, int selected) {
        card(s, rail, 26);
        float size = sp(18), room = rail.width() - 26;
        for (Tab tab : tabs) {
            float width = measure(s, tab.label(), size, s.medium);
            if (width > room) size *= room / width;
        }
        for (int i = 0; i < tabs.length; i++) {
            RectF r = tab(i, tabs.length);
            boolean active = i == selected;
            int color = active ? t.accentInk : t.muted;
            if (active) {
                tmp.set(r.left + 7, r.top + 3 * k, r.right - 7, r.bottom - 3 * k);
                gradient(s, tmp, 22);
            }
            float glyph = Math.min(50, r.height() * .42f), y = r.centerY();
            icon(s, tabIcon(tabs[i]), r.centerX(), y - glyph * .34f, glyph, color);
            centered(s, tabs[i].label(), r.centerX(), y + glyph * .34f + size * 1.12f, size, color);
        }
    }

    /**
     * Kilometres by the odometer today, in the last seven days and in the last thirty, one under another from
     * the baseline of the first line. All three lines have one size: the largest at which the longest fits.
     */
    private void drawMileage(Surface s, VehicleState car, float x, float y, float max) {
        String[] periods = {Lang.t("Сегодня: "), Lang.t("Последние 7д: "), Lang.t("Последние 30д: ")};
        Double[] driven = {car.mileageTodayKm, car.mileageWeekKm, car.mileageMonthKm};
        String[] values = new String[periods.length];
        float size = sp(18);
        for (int i = 0; i < periods.length; i++) {
            // Tenths matter for a short distance only; the odometer itself counts in them.
            values[i] = reading(driven[i], driven[i] != null && driven[i] < 99.95 ? 1 : 0, Lang.t(" км"));
            // The first line ends before the dot that marks incomplete data of the trip.
            size = Math.min(size, fittedSize(s, periods[i] + values[i], i == 0 ? max - 18 : max, size, s.medium));
        }
        for (int i = 0; i < periods.length; i++) {
            float line = y + i * 36 * k, label = measure(s, periods[i], size, s.medium);
            s.text(periods[i], x, line, size, t.muted, s.medium);
            s.fit(values[i], x + label, line, max - label, size, t.text);
        }
    }

    private static Icon tabIcon(Tab tab) {
        switch (tab) {
            case NAVIGATION: return Icon.NAVIGATION;
            case TRIP: return Icon.TRIP;
            case BATTERY: return Icon.BATTERY;
            case TIRES: return Icon.TIRE;
            case STATUS: return Icon.CAR;
            case CONTROLS: return Icon.CONTROLS;
            case VIDEO: return Icon.VIDEO;
            default: return Icon.COMFORT;
        }
    }

    private void drawTrip(Surface s, VehicleState car, int selectedWindow, boolean speedChart) {
        TripStatistics.Snapshot sample = car.trip;
        card(s, trip, 24);
        card(s, odometer, 24);
        card(s, consumption, 24);

        float x = trip.left + PAD, width = trip.width() - 2 * PAD;
        s.text(Lang.t("Эта поездка"), x, trip.top + 42 * k, sp(23), t.muted, s.medium);
        if (sample != null && (sample.incomplete || sample.energyIncomplete)) s.dot(trip.right - PAD - 4, trip.top + 34 * k, t.amber, 5);
        Double distance = sample == null ? null : sample.distanceKm;
        String km = number(distance, 1);
        float column = width / 2, captionY = trip.bottom - 58 * k, valueY = trip.bottom - 22 * k;
        // The reading keeps to its half of the card: the other half holds the distances by day.
        // By the odometer the distance is as exact as the lines by day beside it; only the integral of the speed is an estimate.
        valueUnit(s, km == null ? null : sample.byOdometer ? km : "≈" + km, Lang.t("км"), x, trip.top + 116 * k, column - 12, 68 * k, t.text, s.light);
        drawMileage(s, car, x + column, trip.top + 42 * k, column - 12);
        Double energyUsed = sample == null ? null : sample.estimatedConsumptionKwh;
        s.text(Lang.t("Израсходовано"), x, captionY, sp(19), t.muted, s.medium);
        s.fit(energyUsed == null ? "—" : "≈" + reading(energyUsed, 1, Lang.t(" кВт·ч")), x, valueY, column - 12, 31 * k, t.text);
        s.text(Lang.t("Макс. скорость"), x + column, captionY, sp(19), t.muted, s.medium);
        s.fit(reading(sample == null ? null : sample.maxSpeedKmh, 0, Lang.t(" км/ч")), x + column, valueY, column - 12, 31 * k, t.text);

        String[] names = {Lang.t("Общий пробег"), "Trip A", "Trip B"};
        Double[] kmValues = {car.odometerKm, car.tripAKm, car.tripBKm};
        float row = odometer.height() / names.length, ox = odometer.left + PAD, oright = odometer.right - PAD;
        for (int i = 0; i < names.length; i++) {
            float center = odometer.top + row * (i + .5f);
            if (i > 0) s.line(ox, odometer.top + row * i, oright, odometer.top + row * i, t.divider, 1.5f);
            String value = reading(kmValues[i], 1, Lang.t(" км"));
            float size = 30 * k;
            float valueWidth = measure(s, value, size, s.medium);
            s.text(value, oright - valueWidth, baseline(s, value, center, size, s.medium), size, t.text, s.medium);
            fitAtCenter(s, names[i], ox, center, oright - valueWidth - 14 - ox, sp(22), t.muted);
        }

        segments(s, new RectF[]{chartKind(0), chartKind(1)}, new String[]{Lang.t("Расход"), Lang.t("Скорость")}, speedChart ? 1 : 0);
        RectF[] distances = new RectF[WINDOWS.length];
        String[] captions = new String[WINDOWS.length];
        int selected = 0;
        for (int i = 0; i < WINDOWS.length; i++) {
            distances[i] = window(i);
            captions[i] = WINDOWS[i] + Lang.t(" км");
            if (WINDOWS[i] == selectedWindow) selected = i;
        }
        segments(s, distances, captions, selected);

        float cx = consumption.left + PAD, cright = consumption.right - PAD;
        float second = cx + (cright - cx) / 2, readingWidth = (cright - cx) / 2 - 14;
        RectF chart = new RectF(cx + 52, consumption.top + 216 * k, cright, consumption.bottom - 52 * k);
        if (speedChart) {
            SpeedHistory.Window speeds = car.speeds == null ? null : car.speeds.window(selectedWindow);
            Double average = speeds == null ? null : speeds.averageKmh;
            chartReading(s, Lang.t("Средняя скорость"), number(average, 0), Lang.t("км/ч"), cx, readingWidth);
            chartReading(s, Lang.t("Максимальная скорость"), number(speeds == null ? null : speeds.maximumKmh, 0), Lang.t("км/ч"),
                    second, readingWidth);
            // Every point is already the average speed of its part of the road, so nothing is smoothed.
            drawChart(s, chart, cx, speeds == null ? null : speeds.points, 40, 20, selectedWindow, average, Lang.t("средняя"),
                    Lang.t("История скорости появится во время движения"));
            return;
        }
        Double average = car.averageConsumption(selectedWindow);
        chartReading(s, Lang.t("Средний расход"), number(average, 1), Lang.t("кВт·ч/100 км"), cx, readingWidth);
        // The MCU can retain the previous per-distance consumption after stopping.
        Double instantaneous = car.physicalSpeedKmh != null && car.physicalSpeedKmh > 0 ? car.actualConsumption : null;
        chartReading(s, Lang.t("Мгновенный расход"), number(instantaneous, 1), Lang.t("кВт·ч/100 км"), second, readingWidth);
        int[] history = selectedWindow == 50 ? car.history50 : selectedWindow == 100 ? car.history100 : car.history10;
        drawChart(s, chart, cx, smoothed(history), 10, 10, selectedWindow, average, Lang.t("средний"),
                Lang.t("История расхода пока недоступна"));
    }

    /** A row of choices of which one is selected. */
    private void segments(Surface s, RectF[] cells, String[] captions, int selected) {
        tmp.set(cells[0].left, cells[0].top, cells[cells.length - 1].right, cells[0].bottom);
        fillStroke(s, tmp, t.well, t.stroke, 18);
        for (int i = 0; i < cells.length; i++) {
            RectF cell = cells[i];
            if (i == selected) {
                tmp.set(cell.left + 5, cell.top + 5, cell.right - 5, cell.bottom - 5);
                gradient(s, tmp, 14);
            }
            float size = fittedSize(s, captions[i], cell.width() - 18, sp(22), s.medium);
            // Centred by a digit: the words of both rows then stand on one line, whatever their letters.
            centered(s, captions[i], cell.centerX(), baseline(s, "0", cell.centerY(), size, s.medium),
                    size, i == selected ? t.accentInk : t.muted);
        }
    }

    /** A reading between the choices and the chart. */
    private void chartReading(Surface s, String label, String value, String unit, float x, float width) {
        s.fit(label, x, consumption.top + 122 * k, width, sp(21), t.muted);
        valueUnit(s, value, unit, x, consumption.top + 174 * k, width, 48 * k, t.text, s.medium);
    }

    /**
     * The consumption history of the car for drawing. It jumps from sample to sample, so the line shows its smoothed
     * course. Samples the car did not report stay gaps (NaN); the average above the chart uses the raw data.
     */
    private static float[] smoothed(int[] history) {
        if (history == null) return null;
        float[] smooth = new float[history.length];
        int start = -1;
        for (int i = 0; i <= history.length; i++) {
            boolean valid = i < history.length && history[i] >= 0 && history[i] < 65535;
            if (valid && start < 0) start = i;
            if (!valid && start >= 0) {
                float[] run = smoothHistory(history, start, i - 1);
                System.arraycopy(run, 0, smooth, start, run.length);
                start = -1;
            }
            if (!valid && i < history.length) smooth[i] = Float.NaN;
        }
        return smooth;
    }

    /**
     * The chart of the trip tab: a line over the distance driven and the dashed average.
     * @param values the oldest first, NaN where nothing is known
     * @param least the scale never ends below this value
     * @param unit the scale ends at a multiple of it
     * @param averageName the average in the legend
     * @param absent shown while there is nothing to draw
     */
    private void drawChart(Surface s, RectF chart, float labelX, float[] values, int least, int unit, int selectedWindow,
                           Double average, String averageName, String absent) {
        int count = 0;
        float peak = least;
        if (values != null) for (float value : values) {
            if (Float.isNaN(value)) continue;
            count++;
            peak = Math.max(peak, value);
        }
        if (count < 2 || chart.height() <= 0) {
            s.fit(absent, labelX, chart.centerY() + 8, chart.width(), sp(22), t.muted);
            return;
        }
        int maximum = ((int) Math.ceil(peak - .001f) + unit - 1) / unit * unit, start = -1;
        for (int i = 0; i <= 2; i++) {
            float y = chart.top + chart.height() * i / 2f;
            s.line(chart.left, y, chart.right, y, t.divider, 1.5f);
            s.fit(Integer.toString(maximum * (2 - i) / 2), labelX, y + 7, 46, sp(19), t.muted);
        }
        if (chartFill == null || chartTop != chart.top || chartBottom != chart.bottom) {
            chartTop = chart.top;
            chartBottom = chart.bottom;
            int clear = t.accent & 0x00ffffff;
            chartFill = new LinearGradient(0, chart.top, 0, chart.bottom, clear | (t.light ? 0x40000000 : 0x55000000),
                    clear, Shader.TileMode.CLAMP);
        }
        s.c.save();
        s.c.clipRect(chart.left, chart.top - 3, chart.right, chart.bottom + 2);
        for (int i = 0; i <= values.length; i++) {
            boolean valid = i < values.length && !Float.isNaN(values[i]);
            if (valid && start < 0) start = i;
            if (!valid && start >= 0) {
                drawHistoryRun(s, chart, values, start, i - 1, maximum);
                start = -1;
            }
        }
        s.c.restore();
        float legendY = chart.bottom + 30 * k;
        s.text(selectedWindow + Lang.t(" км назад"), chart.left, legendY, sp(19), t.muted, s.medium);
        alignRight(s, Lang.t("Сейчас"), chart.right, legendY, sp(19), t.muted);
        // The same average as the figure above the chart; the dashes keep it apart from the history line.
        if (average == null || average < 0 || average > maximum) return;
        int dashes = (t.text & 0x00ffffff) | 0xb8000000;
        dashed(s, chart.left, chart.right, averageY(chart, average, maximum), dashes);
        float sample = 3 * AVERAGE_DASH * k + 2 * AVERAGE_GAP * k;
        float left = chart.centerX() - (sample + 12 * k + measure(s, averageName, sp(19), s.medium)) / 2;
        dashed(s, left, left + sample, legendY - 7 * k, dashes);
        s.text(averageName, left + sample + 12 * k, legendY, sp(19), t.muted, s.medium);
    }

    static final float AVERAGE_DASH = 14, AVERAGE_GAP = 9;

    /** Height of the average on the chart whose scale runs from zero at the bottom to maximum at the top. */
    static float averageY(RectF chart, double average, int maximum) {
        return chart.bottom - (float) (average * chart.height() / maximum);
    }

    /** A horizontal dashed line; the last dash is cut at the right end rather than dropped. */
    private void dashed(Surface s, float left, float right, float y, int color) {
        float dash = AVERAGE_DASH * k, gap = AVERAGE_GAP * k;
        for (float x = left; x < right - 1; x += dash + gap) s.line(x, y, Math.min(right, x + dash), y, color, 2.5f);
    }

    /**
     * Smoothed copy of history[from..to] for drawing: repeated 1-2-1 averaging, more passes for a longer run.
     * The ends are mirrored, so the mean of the run is kept and no value leaves the range of the samples.
     */
    static float[] smoothHistory(int[] history, int from, int to) {
        int n = to - from + 1;
        float[] values = new float[n], next = new float[n];
        for (int i = 0; i < n; i++) values[i] = history[from + i];
        if (n < 3) return values;
        int passes = Math.max(2, Math.min(8, n / 12));
        for (int pass = 0; pass < passes; pass++) {
            for (int i = 0; i < n; i++) {
                next[i] = (values[Math.max(0, i - 1)] + 2 * values[i] + values[Math.min(n - 1, i + 1)]) / 4;
            }
            float[] swap = values;
            values = next;
            next = swap;
        }
        return values;
    }

    /**
     * Slopes of a monotone cubic curve through equally spaced values (Fritsch-Carlson): the curve is smooth
     * and never swings past the values it joins, so it cannot dip below zero between two samples.
     */
    static float[] monotoneSlopes(float[] y, int from, int to) {
        int n = to - from + 1;
        float[] slope = new float[n];
        if (n < 2) return slope;
        for (int i = 0; i < n; i++) {
            float before = i == 0 ? 0 : y[from + i] - y[from + i - 1], after = i == n - 1 ? 0 : y[from + i + 1] - y[from + i];
            slope[i] = i == 0 ? after : i == n - 1 ? before : before * after <= 0 ? 0 : (before + after) / 2;
        }
        for (int i = 0; i < n - 1; i++) {
            float delta = y[from + i + 1] - y[from + i];
            if (delta == 0) {
                slope[i] = 0;
                slope[i + 1] = 0;
                continue;
            }
            float a = slope[i] / delta, b = slope[i + 1] / delta, length = a * a + b * b;
            if (length > 9) {
                float limit = 3 / (float) Math.sqrt(length);
                slope[i] = limit * a * delta;
                slope[i + 1] = limit * b * delta;
            }
        }
        return slope;
    }

    private void drawHistoryRun(Surface s, RectF chart, float[] values, int from, int to, int maximum) {
        float step = chart.width() / (values.length - 1f), scale = chart.height() / maximum;
        if (from == to) {
            s.dot(chart.left + step * from, chart.bottom - values[from] * scale, t.accent, 3);
            return;
        }
        float[] slope = monotoneSlopes(values, from, to);
        for (int pass = 0; pass < 2; pass++) {
            s.path.reset();
            s.path.moveTo(chart.left + step * from, chart.bottom - values[from] * scale);
            for (int i = from; i < to; i++) {
                float x = chart.left + step * i, y = chart.bottom - values[i] * scale;
                float nextY = chart.bottom - values[i + 1] * scale;
                s.path.cubicTo(x + step / 3, y - slope[i - from] * scale / 3,
                        x + step * 2 / 3, nextY + slope[i + 1 - from] * scale / 3, x + step, nextY);
            }
            if (pass == 0) {
                s.path.lineTo(chart.left + step * to, chart.bottom);
                s.path.lineTo(chart.left + step * from, chart.bottom);
                s.path.close();
                s.p.setStyle(Paint.Style.FILL);
                s.p.setColor(t.accent);
                s.p.setShader(chartFill);
                s.c.drawPath(s.path, s.p);
                s.p.setShader(null);
            } else {
                s.p.setColor(t.accent);
                s.p.setStyle(Paint.Style.STROKE);
                s.p.setStrokeWidth(3.6f);
                s.p.setStrokeJoin(Paint.Join.ROUND);
                s.p.setStrokeCap(Paint.Cap.ROUND);
                s.c.drawPath(s.path, s.p);
                s.p.setStyle(Paint.Style.FILL);
            }
        }
    }

    /** Every started tenth of the shown charge lights one of the ten sections: 33 % is four of them. */
    static int packSections(Double percent) {
        if (percent == null || percent.isNaN()) return 0;
        long shown = Math.round(Math.max(0, Math.min(100, percent)));
        return (int) ((shown + 9) / 10);
    }

    /** Colour of a lit section; the same thresholds as the charge bar of the top card. */
    static int packColor(Theme t, double percent) {
        return ((percent <= 7 ? t.red : percent <= 15 ? t.amber : t.accent) & 0x00ffffff) | 0xeb000000;
    }

    /** Lights the sections of the pack on the picture, counted from the front of the car. */
    private void drawPackSections(Surface s, RectF image, Double percent) {
        int lit = packSections(percent);
        if (lit == 0) return;
        float sx = image.width() / 894f, sy = image.height() / 490f;
        int color = packColor(t, percent);
        float far = image.top + PACK_FAR_Y * sy, near = image.top + PACK_NEAR_Y * sy;
        s.p.setStyle(Paint.Style.FILL);
        s.p.setShader(null);
        // A soft halo around the lit part, then the sections; the dividers of the picture stay visible between them.
        s.path.reset();
        s.path.moveTo(image.left + (PACK_FAR[0] - 3) * sx, far - 3 * sy);
        s.path.lineTo(image.left + (PACK_FAR[lit] + 3) * sx, far - 3 * sy);
        s.path.lineTo(image.left + (PACK_NEAR[lit] + 3) * sx, near + 3 * sy);
        s.path.lineTo(image.left + (PACK_NEAR[0] - 3) * sx, near + 3 * sy);
        s.path.close();
        s.p.setColor((color & 0x00ffffff) | 0x3d000000);
        s.c.drawPath(s.path, s.p);
        float gap = .8f;
        for (int i = 0; i < lit; i++) {
            section(s, image, sx, i, gap, far + gap * sy, near - gap * sy);
            s.p.setColor(color);
            s.c.drawPath(s.path, s.p);
            // The far third is a little lighter, like light falling on glass.
            float third = far + (near - far) * .36f;
            section(s, image, sx, i, gap, far + gap * sy, third);
            s.p.setColor(0x38ffffff);
            s.c.drawPath(s.path, s.p);
        }
    }

    /** Quadrilateral of one section between two screen heights; its sides follow the perspective of the pack. */
    private void section(Surface s, RectF image, float sx, int i, float gap, float top, float bottom) {
        float sy = image.height() / 490f;
        float far = image.top + PACK_FAR_Y * sy, near = image.top + PACK_NEAR_Y * sy;
        float a = (top - far) / (near - far), b = (bottom - far) / (near - far);
        s.path.reset();
        s.path.moveTo(image.left + (mix(PACK_FAR[i], PACK_NEAR[i], a) + gap) * sx, top);
        s.path.lineTo(image.left + (mix(PACK_FAR[i + 1], PACK_NEAR[i + 1], a) - gap) * sx, top);
        s.path.lineTo(image.left + (mix(PACK_FAR[i + 1], PACK_NEAR[i + 1], b) - gap) * sx, bottom);
        s.path.lineTo(image.left + (mix(PACK_FAR[i], PACK_NEAR[i], b) + gap) * sx, bottom);
        s.path.close();
    }

    private static float mix(float from, float to, float part) { return from + (to - from) * part; }

    private void drawBattery(Surface s, VehicleState car) {
        String chargingStatus = chargingLabel(car);
        String thermal = car.equipment.hasBatteryPtcHeating && yes(car.batteryPtcHeating) ? Lang.t("PTC · нагрев АКБ")
                : yes(car.batteryCooling) ? Lang.t("Охлаждение батареи") : "";
        boolean hasTemperature = s.temperatureValid(car.batteryTempC);
        boolean hasOtherReadings = yes(car.charging) || !thermal.isEmpty() || hasTemperature;
        boolean hasInfo = hasOtherReadings || car.equipment.hasBatteryFuelHeating;
        float available = energy.top - GAP - panel.top;
        // A lone diesel row needs one line; charging, thermal state and the chart share the larger card.
        float infoHeight = !hasInfo ? 0 : hasOtherReadings ? available - GAP - Math.min(268 * k, available * .46f) : 88 * k;
        float overviewHeight = hasInfo ? available - GAP - infoHeight : available;
        RectF overview = new RectF(panel.left, panel.top, panel.right, panel.top + overviewHeight);
        card(s, overview, 24);
        boolean stacked = overviewHeight > 400 * k;
        if (energyCar == null || energyCarLight != t.light) {
            energyCarLight = t.light;
            energyCar = BitmapFactory.decodeResource(s.getResources(),
                    t.light ? R.drawable.car_energy_light : R.drawable.car_energy_dark);
        }
        boolean calibrated = car.isolationResistanceKOhm != null;
        // Keep both operands boxed: a mixed Double/Integer conditional would unbox a missing value.
        Number isolationValue = calibrated ? (Number) car.isolationResistanceKOhm : (Number) car.isolationResistanceRaw;
        String isolation = number(isolationValue, 0);
        String isolationUnit = calibrated ? Lang.t("кОм") : "raw";
        if (stacked) {
            // Large side view on top, the four readings in one row underneath.
            float rowTop = overview.bottom - 136 * k;
            float imageHeight = Math.min(Math.min(rowTop - overview.top - 20 * k, 460), (overview.width() - 2 * PAD) * 490 / 894),
                    imageWidth = imageHeight * 894 / 490;
            float imageY = (overview.top + rowTop) / 2 + 6 * k;
            tmp.set(overview.centerX() - imageWidth / 2, imageY - imageHeight / 2, overview.centerX() + imageWidth / 2,
                    imageY + imageHeight / 2);
            if (energyCar != null) {
                s.c.drawBitmap(energyCar, null, tmp, bitmapPaint);
                drawPackSections(s, tmp, car.socPercent);
            }
            float x = overview.left + PAD, column = (overview.width() - 2 * PAD) / 4;
            s.line(x, rowTop, overview.right - PAD, rowTop, t.divider, 1.5f);
            for (int i = 1; i < 4; i++) {
                s.line(x + column * i - 8, rowTop + 26 * k, x + column * i - 8, overview.bottom - 26 * k, t.divider, 1.5f);
            }
            batteryMetric(s, Lang.t("Заряд"), number(car.socPercent, 0), "%", x, rowTop, overview.bottom, column - 22);
            batteryMetric(s, Lang.t("Здоровье батареи"), number(car.batterySohPercent, 0), "% SOH", x + column + 6, rowTop, overview.bottom, column - 28);
            batteryMetric(s, Lang.t("Напряжение"), number(car.batteryVoltage, 1), Lang.t("В"), x + column * 2 + 6, rowTop, overview.bottom, column - 28);
            batteryMetric(s, Lang.t("Изоляция"), isolation, isolationUnit, x + column * 3 + 6, rowTop, overview.bottom, column - 6);
        } else {
            float imageHeight = Math.min(overviewHeight - 28 * k, 214), imageWidth = imageHeight * 894 / 490;
            tmp.set(overview.left + 14, overview.centerY() - imageHeight / 2, overview.left + 14 + imageWidth,
                    overview.centerY() + imageHeight / 2);
            if (energyCar != null) {
                s.c.drawBitmap(energyCar, null, tmp, bitmapPaint);
                drawPackSections(s, tmp, car.socPercent);
            }
            float gridLeft = tmp.right + 22, gridRight = overview.right - PAD;
            float split = (gridLeft + gridRight) / 2, middle = overview.centerY();
            float columnWidth = split - gridLeft - 14;
            s.line(split, overview.top + 22 * k, split, overview.bottom - 22 * k, t.divider, 1.5f);
            s.line(gridLeft, middle, gridRight, middle, t.divider, 1.5f);
            batteryMetric(s, Lang.t("Заряд"), number(car.socPercent, 0), "%", gridLeft, overview.top, middle, columnWidth);
            batteryMetric(s, Lang.t("Здоровье батареи"), number(car.batterySohPercent, 0), "% SOH", split + 18, overview.top, middle, columnWidth);
            batteryMetric(s, Lang.t("Напряжение"), number(car.batteryVoltage, 1), Lang.t("В"), gridLeft, middle, overview.bottom, columnWidth);
            batteryMetric(s, Lang.t("Сопротивление изоляции"), isolation, isolationUnit, split + 18, middle, overview.bottom, columnWidth);
        }

        if (hasInfo) {
            RectF info = new RectF(panel.left, overview.bottom + GAP, panel.right, energy.top - GAP);
            card(s, info, 24);
            float x = info.left + PAD, right = info.right - PAD;
            float contentBottom = info.bottom;
            if (car.equipment.hasBatteryFuelHeating) {
                float space = info.height();
                float dieselHeight = hasOtherReadings ? Math.min(70 * k, space * .34f) : space;
                contentBottom -= dieselHeight;
                if (hasOtherReadings) s.line(x, contentBottom, right, contentBottom, t.divider, 1.5f);
                drawDieselHeating(s, car, x, right,
                        baseline(s, dieselBatteryLabel(), contentBottom + dieselHeight / 2, sp(25), s.medium), sp(25));
            }
            float rowHeight = contentBottom - info.top;
            if (yes(car.charging)) {
                float badge = Math.min(84 * k, rowHeight * .5f), y = info.top + Math.min(rowHeight * .44f, 74 * k);
                tmp.set(x, y - badge / 2, x + badge, y + badge / 2);
                s.box(tmp, t.accentSoft, badge / 2);
                float icon = badge * .6f;
                icon(s, yes(car.chargingFast) ? Icon.BOLT : yes(car.chargingSlow) ? Icon.PLUG : Icon.BATTERY_CHARGING,
                        tmp.centerX(), y, icon, t.accent);
                float textX = x + badge + 20;
                boolean eta = car.chargeMinutesRemaining != null;
                s.fit(chargingStatus, textX, y + (eta ? -4 : 11) * k, right - textX, sp(32), t.text);
                if (eta) s.fit(Lang.t("До конца ") + chargeTime(car.chargeMinutesRemaining), textX, y + 30 * k,
                        right - textX, sp(24), t.muted);
                float bar = y + badge / 2 + 26 * k;
                if (bar + 14 * k < contentBottom - 14 * k) gauge(s, x, bar, right - x, 14 * k, car.socPercent);
            } else {
                float y = info.top + Math.min(rowHeight * .36f, 50 * k);
                if (!thermal.isEmpty()) {
                    boolean cooling = !(car.equipment.hasBatteryPtcHeating && yes(car.batteryPtcHeating));
                    icon(s, cooling ? Icon.SNOW : Icon.HEAT, x + 17 * k, y - 10 * k, 34 * k, cooling ? t.accent : t.amber);
                    s.fit(thermal, x + 50, y, right - x - 50, sp(28), cooling ? t.accent : t.amber);
                    y += 40 * k;
                }
                if (hasTemperature) {
                    String caption = Lang.t("Температура АКБ · ") + reading(car.batteryTempC, 1, " °C");
                    s.fit(caption, x, y, right - x, sp(26), t.text);
                    if (thermal.isEmpty()) {
                        RectF chart = new RectF(x, y + 26 * k, right, contentBottom - 16 * k);
                        drawTemperatureHistory(s, chart, car);
                    }
                }
            }
        }

        card(s, energy, 24);
        float x = energy.left + PAD, right = energy.right - PAD, y = energy.centerY();
        float badge = Math.min(62, energy.height() - 26 * k);
        tmp.set(x, y - badge / 2, x + badge, y + badge / 2);
        s.box(tmp, t.accentSoft, badge / 2);
        icon(s, Icon.CHART, tmp.centerX(), y, badge * .56f, t.accent);
        s.fit(Lang.t("Энергопотребление"), x + badge + 18, y - 3 * k, right - x - badge - 80, sp(27), t.text);
        s.text("VehicleCenter", x + badge + 18, y + 27 * k, sp(20), t.muted, s.medium);
        icon(s, Icon.EXTERNAL, right - 20, y, 34, t.muted);
    }

    private void batteryMetric(Surface s, String title, String value, String unit, float x, float top, float bottom, float width) {
        float cell = bottom - top;
        shrink(s, title, x, top + cell * .37f, width, sp(20), t.muted, s.medium);
        valueUnit(s, value, unit, x, top + cell * .80f, width, Math.min(50 * k, cell * .42f), t.text, s.medium);
    }

    private String chargingLabel(VehicleState car) {
        if (yes(car.chargingFast)) return Lang.t("Зарядка DC");
        if (yes(car.chargingSlow)) return Lang.t("Зарядка AC");
        return Lang.t("Заряжается");
    }

    private String chargeTime(int minutes) {
        return (minutes >= 60 ? minutes / 60 + Lang.t(" ч ") : "") + minutes % 60 + Lang.t(" мин");
    }

    private void drawTemperatureHistory(Surface s, RectF chart, VehicleState car) {
        long[] times = car.temperatureHistoryElapsedMs;
        Double[] values = car.temperatureHistoryC;
        if (times == null || values == null || chart.height() < 16) return;
        int count = Math.min(times.length, values.length);
        long from = car.temperatureHistoryNowElapsedMs - 1800000;
        long to = car.temperatureHistoryNowElapsedMs;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < count; i++) if (times[i] >= from && times[i] <= to && s.temperatureValid(values[i])) {
            min = Math.min(min, values[i]);
            max = Math.max(max, values[i]);
        }
        if (min == Double.POSITIVE_INFINITY) return;
        min -= 1;
        max += 1;
        s.line(chart.left, chart.bottom, chart.right, chart.bottom, t.divider, 1.5f);
        float lastX = 0, lastY = 0;
        long lastTime = 0;
        boolean previous = false;
        for (int i = 0; i < count; i++) {
            if (!s.temperatureValid(values[i]) || times[i] < from || times[i] > to) { previous = false; continue; }
            float x = chart.left + chart.width() * (times[i] - from) / 1800000f;
            float y = chart.bottom - chart.height() * (float)((values[i] - min) / (max - min));
            if (previous && times[i] > lastTime && times[i] - lastTime <= 30000) s.line(lastX, lastY, x, y, t.accent, 3);
            else s.dot(x, y, t.accent, 3);
            previous = true;
            lastTime = times[i];
            lastX = x;
            lastY = y;
        }
    }

    private void drawTires(Surface s, VehicleState car) {
        if (tireCar == null) tireCar = BitmapFactory.decodeResource(s.getResources(), R.drawable.car_tires);
        // The stock picture is 276x316 with the body in its middle 122x248 and faint dots beside it, so it
        // may reach under the callouts: only its transparent margin does.
        float tileWidth = 284;
        float carWidth = Math.min(440, panel.width() - 2 * tileWidth + 100), carHeight = carWidth * 316 / 276;
        if (carHeight > panel.height() - 8) {
            carHeight = panel.height() - 8;
            carWidth = carHeight * 276 / 316;
        }
        float center = panel.centerX(), middle = panel.centerY();
        float carLeft = center - carWidth / 2, carTop = middle - carHeight / 2;
        s.c.save();
        s.c.translate(center, middle);
        s.c.scale(carWidth * .58f / 300f, carHeight * .52f / 300f);
        s.p.setStyle(Paint.Style.FILL);
        s.p.setColor(t.accent);
        s.p.setShader(carGlow);
        s.c.drawCircle(0, 0, 300, s.p);
        s.p.setShader(null);
        s.c.restore();
        if (tireCar != null) {
            tmp.set(carLeft, carTop, carLeft + carWidth, carTop + carHeight);
            s.c.drawBitmap(tireCar, null, tmp, bitmapPaint);
        }
        float tileHeight = Math.min(292 * k, (panel.height() - GAP) / 2);
        for (int i = 0; i < DOORS.length; i++) {
            boolean warning = tireWarning(car, i), isLeft = i % 2 == 0, front = i < 2;
            // Where the wheel sits under the body edge of the picture.
            float wheelX = carLeft + carWidth * (isLeft ? .288f : .712f);
            float wheelY = carTop + carHeight * (front ? .255f : .745f);
            float tileLeft = isLeft ? panel.left : panel.right - tileWidth;
            // Each callout is centred on its wheel and kept clear of the other axle.
            float tileTop = front ? Math.max(panel.top, Math.min(wheelY - tileHeight / 2, middle - GAP / 2 - tileHeight))
                    : Math.min(panel.bottom - tileHeight, Math.max(wheelY - tileHeight / 2, middle + GAP / 2));
            float tileBottom = tileTop + tileHeight;
            tmp.set(tileLeft, tileTop, tileLeft + tileWidth, tileBottom);
            fillStroke(s, tmp, warning ? t.amberSoft : t.card, warning ? t.amber : t.stroke, 24);
            int color = warning ? t.amber : t.accent;
            float tileEdge = isLeft ? tileLeft + tileWidth : tileLeft;
            float lineY = Math.max(tileTop + 24, Math.min(tileBottom - 24, wheelY));
            s.line(tileEdge, lineY, wheelX, lineY, color, 2);
            if (lineY != wheelY) s.line(wheelX, lineY, wheelX, wheelY, color, 2);
            s.dot(tileEdge, lineY, color, 4);
            s.dot(wheelX, wheelY, tint(color, 0x55), 12);
            s.dot(wheelX, wheelY, color, 6);

            float x = tileLeft + PAD, width = tileWidth - 2 * PAD;
            s.fit(door(i), x, tileTop + tileHeight * .17f, width, sp(22), warning ? t.amber : t.muted);
            Double pressure = car.tirePressureKpa[i];
            float valueY = tileTop + tileHeight * .50f;
            valueUnit(s, number(pressure == null ? null : pressure / 100, 2), Lang.t("бар"), x, valueY, width,
                    tileHeight * .27f, warning ? t.amber : t.text, s.light);
            s.fit(reading(car.tireTempC[i], 0, " °C"), x, valueY + tileHeight * .19f, width, sp(30), t.muted);
            if (warning) s.fit(yes(car.tireCommunicationFault[i]) ? Lang.t("Нет связи с датчиком") : Lang.t("Проверьте давление"),
                    x, tileTop + tileHeight * .88f, width, sp(20), t.amber);
        }
    }

    boolean opensTireAlert(VehicleState car) {
        return Lang.t("Проверьте шины").equals(vehicleAlert(car));
    }

    enum BodyAction {
        ROOF_OPEN("status:roof-open", Lang.key("Открыть"), "sunroof"), ROOF_CLOSE("status:roof-close", Lang.key("Закрыть"), "sunroof"),
        ROOF_IDLE("status:roof-idle", Lang.key("Недоступно"), "sunroof"), DEFOG_ON("status:defog-on", Lang.key("Включить"), "rear-defog"),
        DEFOG_OFF("status:defog-off", Lang.key("Выключить"), "rear-defog"), DEFOG_IDLE("status:defog-idle", Lang.key("Недоступно"), "rear-defog"),
        DIESEL_ON("status:diesel-on", Lang.key("Включить"), "diesel-heater"), DIESEL_OFF("status:diesel-off", Lang.key("Выключить"), "diesel-heater"),
        DIESEL_IDLE("status:diesel-idle", Lang.key("Недоступно"), "diesel-heater"),
        DRIVER_SEAT_ON("status:seat-driver-on", Lang.key("Включить"), "driver-seat-heat"),
        DRIVER_SEAT_OFF("status:seat-driver-off", Lang.key("Выключить"), "driver-seat-heat"),
        DRIVER_SEAT_IDLE("status:seat-driver-idle", Lang.key("Недоступно"), "driver-seat-heat"),
        PASSENGER_SEAT_ON("status:seat-passenger-on", Lang.key("Включить"), "passenger-seat-heat"),
        PASSENGER_SEAT_OFF("status:seat-passenger-off", Lang.key("Выключить"), "passenger-seat-heat"),
        PASSENGER_SEAT_IDLE("status:seat-passenger-idle", Lang.key("Недоступно"), "passenger-seat-heat");

        final String id, control;
        private final String key;
        BodyAction(String id, String key, String control) { this.id = id; this.key = key; this.control = control; }

        String label() { return Lang.t(key); }

        boolean pending(QuickControlsState controls) {
            return control.equals(controls.pendingAction);
        }

        boolean available(VehicleState car, QuickControlsState controls) {
            if (controls.pendingAction != null || !Integer.valueOf(2).equals(car.powerModeRaw)) return false;
            switch (this) {
                case DIESEL_ON: case DIESEL_OFF:
                    return car.equipment.hasDieselHeaterSwitch && dieselInhibitReason(car) == null;
                case DRIVER_SEAT_ON: case DRIVER_SEAT_OFF: case PASSENGER_SEAT_ON: case PASSENGER_SEAT_OFF:
                    return car.equipment.hasSeatHeating;
                case ROOF_IDLE: case DEFOG_IDLE: case DIESEL_IDLE:
                case DRIVER_SEAT_IDLE: case PASSENGER_SEAT_IDLE:
                    return false;
                default: return true;
            }
        }

        String description(VehicleState car) {
            switch (control) {
                case "sunroof": return Lang.t("Люк. ") + roofReading(car.sunroofRaw);
                case "rear-defog": return car.rearDefogLabel() + ". " + defogReading(car.rearDefogEnabled);
                case "driver-seat-heat": return driverSeatLabel() + ". " + TelemetryCodec.seatHeatLabel(car.driverSeatHeating);
                case "passenger-seat-heat": return passengerSeatLabel() + ". " + TelemetryCodec.seatHeatLabel(car.passengerSeatHeating);
                default: return dieselHeaterLabel() + ". " + dieselReading(car);
            }
        }
    }

    static BodyAction roofAction(VehicleState car) {
        if (car.sunroofRaw == null) return BodyAction.ROOF_IDLE;
        switch (car.sunroofRaw) {
            case 3: return BodyAction.ROOF_OPEN;
            case 0: case 1: case 5: case 6: return BodyAction.ROOF_CLOSE;
            default: return BodyAction.ROOF_IDLE;
        }
    }

    static BodyAction defogAction(VehicleState car) {
        return car.rearDefogEnabled == null ? BodyAction.DEFOG_IDLE
                : car.rearDefogEnabled ? BodyAction.DEFOG_OFF : BodyAction.DEFOG_ON;
    }

    static BodyAction dieselAction(VehicleState car) {
        return car.heaterEnabled == null ? BodyAction.DIESEL_IDLE
                : car.heaterEnabled ? BodyAction.DIESEL_OFF : BodyAction.DIESEL_ON;
    }

    static BodyAction seatAction(VehicleState car, boolean driver) {
        Boolean enabled = driver ? car.driverSeatHeating : car.passengerSeatHeating;
        if (enabled == null) return driver ? BodyAction.DRIVER_SEAT_IDLE : BodyAction.PASSENGER_SEAT_IDLE;
        if (enabled) return driver ? BodyAction.DRIVER_SEAT_OFF : BodyAction.PASSENGER_SEAT_OFF;
        return driver ? BodyAction.DRIVER_SEAT_ON : BodyAction.PASSENGER_SEAT_ON;
    }

    private static String dieselInhibitReason(VehicleState car) {
        if (yes(car.heaterError)) return Lang.t("Ошибка подогревателя");
        if (!car.isReady()) return Lang.t("Управление в READY");
        if (Integer.valueOf(0).equals(car.fuelLevel)) return Lang.t("Недостаточно топлива");
        if (car.heaterError == null) return Lang.t("Нет данных об исправности");
        if (car.fuelLevel == null || car.fuelLevel < 1 || car.fuelLevel > 2) return Lang.t("Нет данных о топливе");
        return null;
    }

    private static String dieselSummary(VehicleState car) {
        if (yes(car.heaterError) || yes(car.batteryFuelHeating) || car.heaterEnabled == null) return car.heaterLabel();
        return car.heaterEnabled ? Lang.t("Дизельный подогрев разрешён") : Lang.t("Разрешение догрева снято");
    }

    private static String dieselReading(VehicleState car) {
        String state = car.heaterEnabled == null ? Lang.t("Нет данных") : car.heaterEnabled ? Lang.t("Догрев разрешён") : Lang.t("Разрешение снято");
        String reason = dieselInhibitReason(car);
        if (reason == null || car.heaterEnabled == null && car.heaterError == null && (!car.isReady() || car.fuelLevel == null)) return state;
        return state + " · " + reason;
    }

    static String roofReading(Integer raw) {
        if (raw == null) return Lang.t("Нет данных");
        switch (raw) {
            case 0: return Lang.t("Приподнят");
            case 1: return Lang.t("Вентиляция");
            case 2: case 4: return Lang.t("Защита от защемления");
            case 3: return Lang.t("Закрыт");
            case 5: return Lang.t("Приоткрыт");
            case 6: return Lang.t("Открыт");
            default: return Lang.t("Нет данных");
        }
    }

    static String defogReading(Boolean on) {
        return on == null ? Lang.t("Нет данных") : on ? Lang.t("Включён") : Lang.t("Выключен");
    }

    private static boolean hasLights(VehicleState car) {
        return car.positionLightsOn != null || car.lowBeamOn != null || car.highBeamOn != null;
    }

    /** Both charge ports share one row; every other reading has its own. */
    private static int readingRows(VehicleState car) {
        return 1 + (car.equipment.hasBatteryFuelHeating ? 1 : 0) + (car.equipment.hasBatteryPtcHeating ? 1 : 0)
                + (hasLights(car) ? 1 : 0);
    }

    static boolean statusTargetsChanged(VehicleState a, VehicleState b) {
        return a.equipment.hasSunroof != b.equipment.hasSunroof || a.equipment.hasRearDefog != b.equipment.hasRearDefog
                || a.equipment.hasDieselHeaterSwitch != b.equipment.hasDieselHeaterSwitch
                || a.equipment.hasSeatHeating != b.equipment.hasSeatHeating
                || readingRows(a) != readingRows(b)
                || (b.equipment.hasSunroof && roofAction(a) != roofAction(b))
                || (b.equipment.hasRearDefog && defogAction(a) != defogAction(b))
                || (b.equipment.hasDieselHeaterSwitch && dieselAction(a) != dieselAction(b))
                || (b.equipment.hasSeatHeating && (seatAction(a, true) != seatAction(b, true)
                    || seatAction(a, false) != seatAction(b, false)));
    }

    /** The car card fills the left column; actions and readings share the right column. */
    final class StatusLayout {
        final RectF body = new RectF();
        final RectF roofRow, defogRow, dieselRow, portsRow, dieselHeatingRow, ptcRow, lightsRow;
        final RectF roofButton, defogButton, dieselButton;
        final RectF driverSeatButton, passengerSeatButton;
        private final float step, gap, columnLeft;
        private float top;

        StatusLayout(VehicleState car) {
            int actionCount = (car.equipment.hasSunroof ? 1 : 0) + (car.equipment.hasRearDefog ? 1 : 0)
                    + (car.equipment.hasDieselHeaterSwitch ? 1 : 0);
            int slots = actionCount + (car.equipment.hasSeatHeating ? 1 : 0) + readingRows(car);
            gap = 10 * k;
            step = Math.min(126 * k, (panel.height() - (slots - 1) * gap) / slots);
            columnLeft = panel.left + BODY_WIDTH + GAP;
            top = panel.top;
            body.set(panel.left, panel.top, panel.left + BODY_WIDTH, panel.bottom);
            roofRow = car.equipment.hasSunroof ? row() : null;
            defogRow = car.equipment.hasRearDefog ? row() : null;
            dieselRow = car.equipment.hasDieselHeaterSwitch ? row() : null;
            roofButton = button(roofRow);
            defogButton = button(defogRow);
            dieselButton = button(dieselRow);
            if (car.equipment.hasSeatHeating) {
                RectF seats = row();
                float middle = seats.centerX();
                driverSeatButton = new RectF(seats.left, seats.top, middle - 5, seats.bottom);
                passengerSeatButton = new RectF(middle + 5, seats.top, seats.right, seats.bottom);
            } else {
                driverSeatButton = null;
                passengerSeatButton = null;
            }
            portsRow = row();
            dieselHeatingRow = car.equipment.hasBatteryFuelHeating ? row() : null;
            ptcRow = car.equipment.hasBatteryPtcHeating ? row() : null;
            lightsRow = hasLights(car) ? row() : null;
        }

        private RectF row() {
            RectF result = new RectF(columnLeft, top, panel.right, top + step);
            top += step + gap;
            return result;
        }

        private RectF button(RectF row) {
            if (row == null) return null;
            float inset = Math.min(10 * k, step * .12f);
            return new RectF(row.right - 12 - 172, row.top + inset, row.right - 12, row.bottom - inset);
        }
    }

    private void drawStatus(Surface s, VehicleState car, QuickControlsState controls) {
        StatusLayout layout = new StatusLayout(car);
        RectF body = layout.body;
        card(s, body, 24);
        float bodyHeight = body.height();
        tmp.set(body.left + 10, body.top + 12 * k, body.right - 10, body.top + bodyHeight * .64f);
        topView.draw(s.c, tmp, car, t, s.pixels());
        int count = openDoorCount(car);
        boolean allKnown = true;
        for (Boolean open : car.doorsOpen) if (open == null) allKnown = false;
        float contentX = body.left + 22, width = body.width() - 44;
        float textTop = body.top + bodyHeight * .67f;
        s.line(contentX, textTop, body.right - 22, textTop, t.divider, 1.5f);
        if (count == 1) {
            float labelY = textTop + 42 * k;
            s.fit(door(firstOpenDoor(car)) + Lang.t(" дверь"), contentX, labelY, width, sp(22), t.text);
            s.text(Lang.t("Открыта"), contentX, labelY + 40 * k, sp(31), t.amber, s.medium);
            s.fit(allKnown ? Lang.t("Остальные двери закрыты") : Lang.t("Есть двери без данных"),
                    contentX, labelY + 74 * k, width, sp(19), t.muted);
        } else if (count > 1) {
            float labelY = textTop + 40 * k;
            s.text(Lang.t("Открыто дверей: ") + count, contentX, labelY, sp(25), t.amber, s.medium);
            float doorY = labelY + 34 * k;
            for (int i = 0; i < DOORS.length; i++) if (yes(car.doorsOpen[i])) {
                s.fit(door(i), contentX, doorY, width, sp(21), t.text);
                doorY += 29 * k;
            }
        } else {
            float glyph = 30 * k, labelY = textTop + 48 * k;
            icon(s, allKnown ? Icon.CHECK : Icon.DOOR, contentX + glyph / 2, labelY - 9 * k, glyph, allKnown ? t.green : t.faint);
            // "No data" is the longer of the two and did not fit beside the icon at the full size.
            shrink(s, allKnown ? Lang.t("Двери закрыты") : Lang.t("Двери · нет данных"), contentX + glyph + 10,
                    labelY, width - glyph - 10, sp(25), allKnown ? t.text : t.muted, s.medium);
            if (allKnown) s.fit(Lang.t("Автомобиль закрыт"), contentX, textTop + 84 * k, width, sp(19), t.muted);
        }

        if (layout.roofRow != null) {
            int color = car.sunroofRaw != null && (car.sunroofRaw == 2 || car.sunroofRaw == 4) ? t.red : yes(car.sunroofOpen) ? t.amber : t.muted;
            drawActionRow(s, layout.roofRow, Icon.SUNROOF, Lang.t("Люк"), roofReading(car.sunroofRaw), color,
                    layout.roofButton, roofAction(car), car, controls);
        }
        if (layout.defogRow != null) {
            drawActionRow(s, layout.defogRow, Icon.DEFOG, car.rearDefogLabel(), defogReading(car.rearDefogEnabled),
                    yes(car.rearDefogEnabled) ? t.amber : t.muted, layout.defogButton, defogAction(car), car, controls);
        }
        if (layout.dieselRow != null) {
            boolean fuelEmpty = car.isReady() && Integer.valueOf(0).equals(car.fuelLevel);
            int color = yes(car.heaterError) ? t.red : yes(car.heaterEnabled) || fuelEmpty ? t.amber : t.muted;
            drawActionRow(s, layout.dieselRow, Icon.FUEL, dieselHeaterLabel(), dieselReading(car), color,
                    layout.dieselButton, dieselAction(car), car, controls);
        }
        if (layout.driverSeatButton != null) {
            drawSeat(s, car, controls, layout.driverSeatButton, true);
            drawSeat(s, car, controls, layout.passengerSeatButton, false);
        }
        RectF ports = layout.portsRow;
        float half = ports.centerX();
        tmp2.set(ports.left, ports.top, half - 5, ports.bottom);
        drawPort(s, car, 1, tmp2);
        tmp2.set(half + 5, ports.top, ports.right, ports.bottom);
        drawPort(s, car, 0, tmp2);
        if (layout.dieselHeatingRow != null) {
            RectF row = layout.dieselHeatingRow;
            card(s, row, 20);
            float size = Math.min(sp(24), row.height() * .34f), glyph = Math.min(32 * k, row.height() * .5f);
            icon(s, Icon.HEAT, row.left + 20 + glyph / 2, row.centerY(), glyph, yes(car.batteryFuelHeating) ? t.amber : t.faint);
            drawDieselHeating(s, car, row.left + 32 + glyph, row.right - 20,
                    baseline(s, dieselBatteryLabel(), row.centerY(), size, s.medium), size);
        }
        if (layout.ptcRow != null) {
            RectF row = layout.ptcRow;
            card(s, row, 20);
            boolean active = yes(car.batteryPtcHeating) || yes(car.batteryPtcClimateSignal);
            float glyph = Math.min(32 * k, row.height() * .5f);
            icon(s, Icon.THERMOMETER, row.left + 20 + glyph / 2, row.centerY(), glyph, active ? t.amber : t.faint);
            fitAtCenter(s, car.ptcLabel(), row.left + 32 + glyph, row.centerY(), row.width() - 52 - glyph,
                    Math.min(sp(24), row.height() * .34f), active ? t.amber : t.muted);
        }
        if (layout.lightsRow != null) {
            RectF row = layout.lightsRow;
            card(s, row, 20);
            float sub = (row.width() - 24) / 3, x = row.left + 14;
            lamp(s, Icon.POSITION_LIGHTS, Lang.t("Габариты"), car.positionLightsOn, x, row, sub);
            lamp(s, Icon.LOW_BEAM, Lang.t("Ближний"), car.lowBeamOn, x + sub, row, sub);
            lamp(s, Icon.HIGH_BEAM, Lang.t("Дальний"), car.highBeamOn, x + sub * 2, row, sub);
        }
    }

    private void drawActionRow(Surface s, RectF row, Icon glyph, String label, String reading, int color,
                               RectF button, BodyAction action, VehicleState car, QuickControlsState controls) {
        card(s, row, 20);
        float badge = Math.min(48 * k, row.height() * .5f), center = row.centerY();
        boolean lit = color != t.muted;
        s.dot(row.left + 18 + badge / 2, center, lit ? tint(color, t.light ? 0x26 : 0x33) : t.well, badge / 2);
        icon(s, glyph, row.left + 18 + badge / 2, center, badge * .68f, lit ? color : t.muted);
        float x = row.left + 30 + badge, width = button.left - x - 12;
        int split = reading.indexOf(" · ");
        if (split > 0 && measure(s, reading, 21 * k, s.medium) > width && button.height() >= 70 * k) {
            // A state with its reason reads better on two lines than squeezed into one.
            shrink(s, label, x, center - 19 * k, width, 25 * k, t.text, s.medium);
            shrink(s, reading.substring(0, split), x, center + 5 * k, width, 21 * k, color, s.medium);
            shrink(s, reading.substring(split + 3), x, center + 27 * k, width, 19 * k, color, s.medium);
        } else {
            shrink(s, label, x, center - 6 * k, width, 25 * k, t.text, s.medium);
            shrink(s, reading, x, center + 23 * k, width, 21 * k, color, s.medium);
        }
        boolean enabled = action.available(car, controls), pending = action.pending(controls);
        fillStroke(s, button, pending ? t.amberSoft : enabled ? t.accentSoft : t.well,
                pending ? t.amber : enabled ? t.accentStroke : t.stroke, Math.min(20, button.height() / 2));
        String caption = pending ? Lang.t("Ожидание…") : action.label();
        float size = Math.min(24 * k, button.height() * .42f);
        centered(s, caption, button.centerX(), baseline(s, caption, button.centerY(), size, s.medium), size,
                pending ? t.amber : enabled ? t.accent : t.muted);
    }

    private void drawSeat(Surface s, VehicleState car, QuickControlsState controls, RectF button, boolean driver) {
        BodyAction action = seatAction(car, driver);
        Boolean on = driver ? car.driverSeatHeating : car.passengerSeatHeating;
        boolean enabled = action.available(car, controls), pending = action.pending(controls);
        fillStroke(s, button, pending ? t.amberSoft : enabled ? t.accentSoft : t.well,
                pending ? t.amber : enabled ? t.accentStroke : t.stroke, 20);
        float x = button.left + 16, right = button.right - 16;
        shrink(s, driver ? driverSeatLabel() : passengerSeatLabel(), x,
                button.top + button.height() * .42f, right - x, 23 * k, t.text, s.medium);
        float baseline = button.top + button.height() * .80f, glyph = Math.min(26 * k, button.height() * .26f);
        icon(s, yes(on) ? Icon.SEAT_HEAT : Icon.SEAT, x + glyph / 2, baseline - glyph * .3f, glyph, yes(on) ? t.amber : t.muted);
        String caption = pending ? Lang.t("Ожидание…") : action.label(), state = TelemetryCodec.seatHeatLabel(on);
        // The state and the action share one line, so they get smaller together when the pair is too long.
        float size = 21 * k, floor = size * .72f, free = right - x - glyph - 8 - 12;
        while (size > floor && measure(s, state, size, s.medium) + measure(s, caption, size, s.medium) > free)
            size = Math.max(floor, size - .5f);
        float room = free - measure(s, caption, size, s.medium);
        shrink(s, state, x + glyph + 8, baseline, room, size, yes(on) ? t.amber : t.muted, s.medium);
        alignRight(s, caption, right, baseline, size, pending ? t.amber : enabled ? t.accent : t.muted);
    }

    private static String dieselHeatingState(VehicleState car) {
        if (car.batteryFuelHeating == null) return Lang.t("Нет данных");
        return car.batteryFuelHeating ? Lang.t("Активен") : Lang.t("Не активен");
    }


    private void drawDieselHeating(Surface s, VehicleState car, float x, float right, float y, float size) {
        s.fit(dieselBatteryLabel(), x, y, right - x - 190, size, t.text);
        alignRight(s, dieselHeatingState(car), right, y, size, yes(car.batteryFuelHeating) ? t.amber : t.muted);
    }

    private void drawPort(Surface s, VehicleState car, int i, RectF tile) {
        boolean open = yes(car.chargePortsOpen[i]), plugged = yes(car.connectorsPresent[i]);
        int color = open ? t.amber : plugged ? t.accent : t.muted;
        fillStroke(s, tile, open ? t.amberSoft : t.card, open ? t.amber : t.stroke, 20);
        float glyph = Math.min(36 * k, tile.height() * .46f);
        icon(s, i == 0 ? Icon.BOLT : Icon.PLUG, tile.left + 14 + glyph / 2, tile.centerY(), glyph, color);
        float x = tile.left + 22 + glyph, width = tile.right - 12 - x;
        shrink(s, i == 0 ? Lang.t("Быстрая зарядка · DC") : Lang.t("Медленная зарядка · AC"), x, tile.centerY() - 5 * k, width,
                21 * k, t.text, s.medium);
        String state = car.chargePortsOpen[i] == null ? Lang.t("Нет данных") : open ? Lang.t("Открыт") : Lang.t("Закрыт");
        if (plugged) state = open ? Lang.t("Открыт · кабель") : Lang.t("Кабель подключён");
        s.fit(state, x, tile.centerY() + 21 * k, width, 19 * k, color);
    }

    private void lamp(Surface s, Icon glyph, String label, Boolean on, float x, RectF row, float width) {
        if (on == null) return;
        float size = Math.min(sp(20), row.height() * .32f), mark = Math.min(30 * k, row.height() * .46f);
        String caption = label + (on ? Lang.t(" · вкл.") : Lang.t(" · выкл."));
        icon(s, glyph, x + mark / 2, row.centerY(), mark, on ? t.accent : t.faint);
        shrink(s, caption, x + mark + 8, baseline(s, caption, row.centerY(), size, s.medium), width - mark - 12, size,
                on ? t.accent : t.muted, s.medium);
    }

    private void drawControls(Surface s, QuickControlsState controls) {
        String[] actions = s.quickControlActions();
        for (int i = 0; i < actions.length; i++) {
            String action = actions[i];
            RectF cell = control(i, actions.length);
            boolean active = yes(controls.enabled(action));
            boolean pending = action.equals(controls.pendingAction);
            boolean available = s.quickControlAvailable(action);
            boolean espOff = "esp".equals(action) && Integer.valueOf(2).equals(controls.espMode);
            boolean caution = pending || espOff;
            int color = caution ? t.amber : active ? t.accent : available ? t.text : t.muted;
            fillStroke(s, cell, caution ? t.amberSoft : active ? t.accentSoft : t.card,
                    caution ? t.amber : active ? t.accentStroke : t.stroke, 24);
            float badge = Math.min(78 * k, cell.height() * .34f);
            float textX = cell.left + PAD, width = cell.width() - 2 * PAD;
            tmp.set(textX, cell.top + 20 * k, textX + badge, cell.top + 20 * k + badge);
            if (active && !caution) gradient(s, tmp, badge / 2);
            else s.box(tmp, caution ? t.card : t.well, badge / 2);
            icon(s, controlIcon(action), tmp.centerX(), tmp.centerY(), badge * .62f,
                    active && !caution ? t.accentInk : color);
            String title = "screensaver".equals(action) ? Lang.t("Заставка") : s.quickControlName(action);
            String secondary;
            if ("brightness".equals(action)) secondary = brightness == null ? Lang.t("Настроить экран") : brightness + " %";
            else if ("screensaver".equals(action) || "handles".equals(action) && available && !pending) secondary = "";
            else secondary = s.quickControlStatus(action);
            float titleY = secondary.isEmpty() ? cell.bottom - 34 * k : cell.bottom - 58 * k;
            shrink(s, title, textX, titleY, width, sp(27), caution || active ? color : available ? t.text : t.muted, s.medium);
            if (!secondary.isEmpty()) shrink(s, secondary, textX, cell.bottom - 24 * k, width, sp(21),
                    active || caution ? color : t.muted, s.medium);
            if ("brightness".equals(action) || isModeControl(action) && available) {
                icon(s, Icon.CHEVRON, cell.right - PAD - 12, tmp.centerY(), 32, t.muted);
            } else if (controls.enabled(action) != null && !caution) {
                drawSwitch(s, cell.right - PAD - 60, tmp.centerY() - 16, 60, 32, controls.enabled(action));
            }
        }
    }

    private static Icon controlIcon(String action) {
        switch (action) {
            case "brightness": return Icon.BRIGHTNESS;
            case "screensaver": return Icon.SCREENSAVER;
            case "handles": return Icon.HANDLES;
            case "auto-hold": return Icon.AUTO_HOLD;
            case "creep": return Icon.CREEP;
            case "hdc": return Icon.HILL_DESCENT;
            case "steering-assist": return Icon.STEERING;
            case "esp": return Icon.STABILITY;
            default: return Icon.CAR;
        }
    }

    /** Side of the square plate behind every shortcut icon. */
    /** Two rows of shortcuts have room for larger plates than the bar has. */
    private float plateSize() { return Math.min((dockRows > 1 ? 96 : 72) * k, dock.height() / dockRows * .58f); }

    /** One bar of shortcuts: every app icon sits on a plate of the same size and shape. */
    private void drawDock(Surface s, String[] appNames) {
        card(s, dock, 28);
        float plate = plateSize(), radius = plate * .3f, labelSize = sp(dockRows > 1 ? 20 : 18), room = shortcut(0).width() - 8;
        int cells = Math.min(shortcuts, appNames.length);
        // Up to eight cells are narrow. All labels shrink together, down to 15 sp, before a long one is cut.
        s.p.setTypeface(s.medium);
        s.p.setTextSize(labelSize);
        float widest = 0;
        for (int i = 0; i < cells; i++) {
            if (s.shortcutAssigned(i)) widest = Math.max(widest, s.p.measureText(appNames[i]));
        }
        if (widest > room) labelSize = Math.max(sp(15), (float) Math.floor(labelSize * room / widest));
        for (int i = 0; i < cells; i++) {
            RectF cell = shortcut(i);
            boolean assigned = s.shortcutAssigned(i);
            // In the bar the plate hangs from the top of the cell; in a taller cell it is centred with its name.
            float nameDrop = dockRows > 1 ? 32 * k : cell.height() - 25 * k - plate;
            float top = !assigned ? cell.centerY() - plate / 2 : dockRows > 1 ? cell.centerY() - (plate + nameDrop) / 2
                    : cell.top + 12 * k;
            tmp.set(cell.centerX() - plate / 2, top, cell.centerX() + plate / 2, top + plate);
            if (!assigned) {
                fillStroke(s, tmp, t.well, t.stroke, radius);
                icon(s, Icon.PLUS, tmp.centerX(), tmp.centerY(), plate * .44f, t.faint);
                continue;
            }
            fillStroke(s, tmp, t.light ? 0xffffffff : 0xff1b2a3d, t.stroke, radius);
            float size = plate * .74f;
            s.drawShortcutIcon(i, tmp.centerX() - size / 2, tmp.centerY() - size / 2, size);
            s.p.setTypeface(s.medium);
            s.p.setTextSize(labelSize);
            String name = appNames[i];
            if (s.p.measureText(name) > room) {
                int end = name.length();
                while (end > 0 && s.p.measureText(name.substring(0, end) + "…") > room) end--;
                name = name.substring(0, end) + "…";
            }
            centered(s, name, cell.centerX(), dockRows > 1 ? tmp.bottom + nameDrop : cell.bottom - 13 * k, labelSize, t.text);
        }
    }

    private void card(Surface s, RectF rect, float radius) {
        fillStroke(s, rect, t.card, t.stroke, radius);
    }

    private static void fillStroke(Surface s, RectF rect, int fill, int edge, float radius) {
        s.box(rect, fill, radius);
        outline(s, rect, edge, radius, 1.3f);
    }

    private static void outline(Surface s, RectF rect, int edge, float radius, float width) {
        s.p.setColor(edge);
        s.p.setStyle(Paint.Style.STROKE);
        s.p.setStrokeWidth(width);
        s.c.drawRoundRect(rect, radius, radius, s.p);
        s.p.setStyle(Paint.Style.FILL);
    }

    /** Fills with the screen-wide accent gradient, so neighbouring highlights share one sweep. */
    private void gradient(Surface s, RectF rect, float radius) {
        s.p.setShader(accentFill);
        s.box(rect, t.accent, radius);
        s.p.setShader(null);
    }

    private static void icon(Surface s, Icon icon, float cx, float cy, float size, int color) {
        icon.draw(s.c, s.p, cx, cy, size, color, s.pixels());
    }

    /** The colour with a new opacity, for soft discs behind coloured icons. */
    private static int tint(int color, int alpha) { return (color & 0x00ffffff) | (alpha << 24); }

    private static float measure(Surface s, String text, float size, Typeface face) {
        s.p.setTypeface(face);
        s.p.setTextSize(size);
        return s.p.measureText(text);
    }

    /**
     * The caption of the range in a narrow cell beside a map: why there is no reading, when that fits whole;
     * otherwise the plain name of the cell. A tap on the cell opens the range settings, which give the reason.
     */
    private static String narrowRangeCaption(Surface s, VehicleState car, float max, float size) {
        String plain = Lang.t("Запас хода  ›");
        if (car.rangeKm != null || car.rangeStatus == null || car.rangeStatus.isEmpty()) return plain;
        return measure(s, car.rangeStatus, size, s.medium) <= max ? car.rangeStatus : plain;
    }

    private static void centered(Surface s, String text, float x, float y, float size, int color) {
        s.text(text, x - measure(s, text, size, s.medium) / 2, y, size, color, s.medium);
    }

    private static void alignRight(Surface s, String text, float x, float y, float size, int color) {
        s.text(text, x - measure(s, text, size, s.medium), y, size, color, s.medium);
    }

    /** Largest size up to the requested one at which the whole text fits; never below 72 %. */
    private static float fittedSize(Surface s, String text, float max, float size, Typeface face) {
        float width = measure(s, text, size, face);
        if (width <= max) return size;
        float floor = size * .72f, fitted = Math.max(floor, size * (max - 1) / width);
        // The head unit rounds every glyph advance to a whole pixel, so the width does not scale exactly
        // with the size: measure again and step down until the text really fits.
        while (fitted > floor && measure(s, text, fitted, face) > max) fitted = Math.max(floor, fitted - .5f);
        return fitted;
    }

    /** Prefers smaller type to cutting a reading; only very long text still ends with an ellipsis. */
    private static void shrink(Surface s, String text, float x, float y, float max, float size, int color, Typeface face) {
        if (text == null) text = "";
        size = fittedSize(s, text, max, size, face);
        if (face == s.medium) s.fit(text, x, y, max, size, color);
        else s.text(text, x, y, size, color, face);
    }

    private static void fitRight(Surface s, String text, float right, float y, float max, float size, int color) {
        if (text == null) text = "";
        size = fittedSize(s, text, max, size, s.medium);
        float width = Math.min(max, measure(s, text, size, s.medium));
        s.fit(text, right - width, y, max, size, color);
    }

    /** A large reading followed by its smaller muted unit; returns the right edge. */
    private float valueUnit(Surface s, String value, String unit, float x, float y, float max, float size,
                            int color, Typeface face) {
        if (value == null) {
            s.text("—", x, y, size, t.muted, face);
            return x + measure(s, "—", size, face);
        }
        float unitSize = Math.max(sp(18), size * .42f), gap = size * .16f;
        float total = measure(s, value, size, face) + gap + measure(s, unit, unitSize, s.medium);
        if (total > max) {
            float factor = (max - 1) / total;
            size *= factor;
            unitSize *= factor;
            gap *= factor;
        }
        float valueWidth = measure(s, value, size, face);
        s.text(value, x, y, size, color, face);
        s.text(unit, x + valueWidth + gap, y, unitSize, t.muted, s.medium);
        return x + valueWidth + gap + measure(s, unit, unitSize, s.medium);
    }

    private void valueUnitRight(Surface s, String value, String unit, float right, float y, float max, float size,
                                int color, Typeface face) {
        float width;
        if (value == null) width = measure(s, "—", size, face);
        else {
            float unitSize = Math.max(sp(18), size * .42f);
            width = measure(s, value, size, face) + size * .16f + measure(s, unit, unitSize, s.medium);
            if (width > max) width = max - 1;
        }
        valueUnit(s, value, unit, right - width, y, max, size, color, face);
    }

    /** Localised number without a unit, or null when the value is unknown. */
    private static String number(Number value, int digits) {
        if (value == null || Double.isNaN(value.doubleValue()) || Double.isInfinite(value.doubleValue())) return null;
        return String.format(Lang.locale(), "%,." + digits + "f", value.doubleValue()).replace(' ', ' ');
    }

    private static String reading(Number value, int digits, String unit) {
        if (value == null || Double.isNaN(value.doubleValue()) || Double.isInfinite(value.doubleValue())) return "—";
        return String.format(Lang.locale(), "%,." + digits + "f", value.doubleValue()).replace('\u00a0', ' ') + unit;
    }

    private static boolean yes(Boolean value) { return Boolean.TRUE.equals(value); }

    private static int openDoorCount(VehicleState car) {
        int count = 0;
        for (Boolean open : car.doorsOpen) if (yes(open)) count++;
        return count;
    }

    private static int firstOpenDoor(VehicleState car) {
        for (int i = 0; i < car.doorsOpen.length; i++) if (yes(car.doorsOpen[i])) return i;
        return 0;
    }

    private static String doorLabel(VehicleState car) {
        int count = openDoorCount(car);
        return count == 1 ? door(firstOpenDoor(car)) + Lang.t(" дверь открыта") : Lang.t("Открыто дверей: ") + count;
    }

    private static boolean tireWarning(VehicleState car, int i) {
        return yes(car.tireCommunicationFault[i]) || car.tirePressureWarning[i] != null && car.tirePressureWarning[i] != 0;
    }
}
