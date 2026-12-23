package com.welt.launcher.vehicle;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.util.Locale;
import java.util.Map;

/**
 * The car's configuration for the second edition: the live row of the head unit, checked against the row
 * remembered from the last time it was believed. See {@link EquipmentStartup} for the reason.
 */
final class EquipmentSource {
    private static final String ROW_PREF = "equipment_row", NOTE_PREF = "equipment_startup_note";

    private final Context context;
    private final SharedPreferences preferences;
    private final EquipmentStartup startup = new EquipmentStartup();
    private Map<String, Integer> known = Equipment.projectProfile().values;
    private long doubtStartedAt = -1;
    private String doubted = "";

    EquipmentSource(Context context, SharedPreferences preferences) {
        this.context = context;
        this.preferences = preferences;
    }

    /** What to show before the first read: the remembered row, else the profile saved in the project. */
    Equipment restored() {
        Map<String, Integer> saved;
        try { saved = EquipmentStartup.decode(preferences.getString(ROW_PREF, null)); }
        catch (RuntimeException damaged) { saved = null; }
        Equipment equipment = saved == null ? Equipment.projectProfile() : Equipment.remembered(saved);
        known = equipment.values;
        return equipment;
    }

    /** Reads the live row and returns it once it is believed, {@code current} until then. */
    Equipment read(Equipment current, long now) {
        Equipment live = Equipment.read(context, null);
        if (live == null) return current;
        boolean believed = startup.believe(live.values, known, now);
        if (startup.doubting()) {
            if (doubtStartedAt < 0) {
                doubtStartedAt = now;
                doubted = EquipmentStartup.difference(live.values, known);
                Log.i("WeltVehicle", "Car configuration is not settled yet, keeping the remembered one: " + doubted);
            }
            return current;
        }
        if (!believed) return current;
        if (doubtStartedAt >= 0) {
            boolean replaced = !EquipmentStartup.agrees(live.values, known);
            String note = String.format(Locale.ROOT, "%s from %.1f s to %.1f s after start: %s",
                    replaced ? "new configuration accepted" : "temporary configuration", doubtStartedAt / 1000.0,
                    now / 1000.0, doubted);
            Log.i("WeltVehicle", "Car configuration settled; " + note);
            preferences.edit().putString(NOTE_PREF, note).apply();
            doubtStartedAt = -1;
        }
        if (!live.values.equals(known)) {
            known = live.values;
            preferences.edit().putString(ROW_PREF, EquipmentStartup.encode(known)).apply();
        }
        return live;
    }

    /** Delay until the next read; {@code uptime} is the time since the start of the head unit. */
    long nextReadIn(long uptime) { return startup.nextReadIn(uptime); }
}
