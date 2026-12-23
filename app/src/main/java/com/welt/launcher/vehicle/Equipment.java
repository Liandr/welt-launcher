package com.welt.launcher.vehicle;

import com.welt.launcher.Lang;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Equipment declares support; a non-zero getter never establishes an installed option. */
public final class Equipment {
    public final boolean hasTpms, hasFuelHeater, hasBatteryPtcHeating, hasBatteryFuelHeating, hasDieselHeaterSwitch;
    public final boolean hasSeatHeating, hasPm25, hasAqs, hasFragrance, hasWirelessCharger;
    public final boolean hasRearCamera, hasSurroundCamera, hasPowerTailgate, hasSunroof;
    public final boolean hasRearDefog, hasMirrorHeating, hasReverseSound;
    public final boolean hasAutoHold, hasHdc, hasCreep, hasPowerHandles;
    public final boolean hasSteeringMode, hasEspMode;
    public final int heatConfig, batteryHeatConfig;
    /** Raw car_colour from the configuration, -1 when it is not there. */
    public final int colour;
    /** The stock rule for the 2020 model year: vehicle type 0 with the decorative light. */
    public final boolean my20;
    public final String source;
    public final Map<String, Integer> values;

    private Equipment(Map<String, Integer> map, String source) {
        this(map, source, true);
    }

    private Equipment(Map<String, Integer> map, String source, boolean fromHeadUnit) {
        values = Collections.unmodifiableMap(new HashMap<String, Integer>(map));
        this.source = source;
        heatConfig = get("car_heating_function", -1);
        colour = get("car_colour", -1);
        my20 = get("car_vtype", -1) == 0 && get("car_decorate_light", 0) == 1;
        batteryHeatConfig = get("car_battery_heat", -1);
        hasTpms = get("car_tpms", 0) == 1;
        hasFuelHeater = batteryHeatConfig == 5 || batteryHeatConfig == 6 || batteryHeatConfig == 7;
        hasDieselHeaterSwitch = heatConfig == 1 && (batteryHeatConfig == 6 || batteryHeatConfig == 7);
        hasBatteryPtcHeating = batteryHeatConfig == 4 || batteryHeatConfig == 5 || batteryHeatConfig == 6;
        hasBatteryFuelHeating = hasFuelHeater;
        hasSeatHeating = get("car_seatch", 0) == 1;
        hasPm25 = get("car_pm25", 0) != 0;
        hasAqs = get("car_aqs", 0) != 0;
        hasFragrance = get("car_fs", 0) != 0;
        hasWirelessCharger = get("car_wcm", 0) != 0;
        hasRearCamera = get("car_avm", 0) == 1;
        hasSurroundCamera = get("car_avm", 0) == 2;
        hasPowerTailgate = fromHeadUnit && get("car_ptg", 0) == 1;
        hasSunroof = get("car_psunfoof", 0) == 1;
        hasRearDefog = get("car_rwhd", 0) == 1;
        hasMirrorHeating = get("car_ermh", 0) == 1;
        hasReverseSound = get("car_avas", 0) > 0;
        hasAutoHold = get("car_esc", 0) == 1;
        hasHdc = get("car_esc", 0) == 1;
        hasPowerHandles = get("car_auto_door_handle", 0) == 1;
        hasCreep = true; // Latest stock Launcher includes this control without a configuration filter.
        hasSteeringMode = fromHeadUnit && get("car_eps", 0) == 1;
        hasEspMode = fromHeadUnit && get("car_esc", 0) == 1;
    }

    /**
     * Body picture for this car, chosen exactly as the stock VehicleCenter does it (DriveFragment.initCarColor):
     * the word is the tail of its carset_mark_01_* resource. An unknown colour is shown white there, too.
     */
    public String paint() {
        if (my20) {
            switch (colour) {
                case 1: return "redmy20";
                case 4: return "blackmy20";
                case 5: return "goldmy20";
                case 6: return "bluemy20";
                case 9: return "graymy20";
                default: return "whitemy20";
            }
        }
        switch (colour) {
            case 1: return "red";
            case 3: return "blue";
            case 4: return "black";
            case 5: return "golden";
            case 6: return "bluepro";
            default: return "white";
        }
    }

    public int get(String key, int fallback) {
        Integer value = values.get(key);
        return value == null ? fallback : value;
    }

    public static Equipment projectProfile() {
        // Saved MCU/provider profile from this very vehicle, 2026-11-16 13:48 MSK.
        // Live rows, when readable, replace this profile in their entirety.
        Map<String, Integer> map = new HashMap<String, Integer>();
        map.put("car_tpms", 1); map.put("car_heating_function", 1);
        map.put("car_battery_heat", 6); map.put("car_avm", 1); map.put("car_ptg", 1);
        map.put("car_seatch", 0); map.put("car_pm25", 0); map.put("car_aqs", 0);
        map.put("car_fs", 0); map.put("car_wcm", 0); map.put("car_bsd", 0);
        map.put("car_ldw", 0); map.put("car_frm", 0); map.put("car_fcm", 0);
        map.put("car_v2g", 0); map.put("car_hud", 0);
        map.put("car_rwhd", 1); map.put("car_ermh", 1); map.put("car_avas", 1);
        map.put("car_psunfoof", 1); // Saved profile and native/SDK roof capability audited17Nov.
        map.put("car_esc", 1); map.put("car_auto_door_handle", 1); // Actual saved provider row,16Nov.
        map.put("car_vtype", 0); map.put("car_decorate_light", 1); map.put("car_colour", 6); // MY20, blue.
        return new Equipment(map, Lang.key("Профиль автомобиля из проекта · 16.11.2026"), false);
    }

    /** A whole row that was read from the head unit earlier and kept in the launcher's settings. */
    static Equipment remembered(Map<String, Integer> row) {
        return new Equipment(row, Lang.key("Комплектация из MCU / MainService · сохранённая"));
    }

    static Equipment read(Context context, Equipment fallback) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(Uri.parse(
                    "content://com.yftech.mainservice.ShareDataProvider/data/table_car_config"),
                    null, null, null, null);
            if (cursor == null || !cursor.moveToFirst()) return fallback;
            Map<String, Integer> map = new HashMap<String, Integer>();
            for (String column : cursor.getColumnNames()) {
                int index = cursor.getColumnIndex(column);
                if (!cursor.isNull(index)) {
                    try { map.put(column, cursor.getInt(index)); }
                    catch (RuntimeException ignored) { }
                }
            }
            if (!map.containsKey("car_tpms") && !map.containsKey("car_battery_heat")) return fallback;
            return new Equipment(map, Lang.key("Комплектация из MCU / MainService"));
        } catch (RuntimeException unavailable) {
            return fallback;
        } finally {
            if (cursor != null) cursor.close();
        }
    }
}
