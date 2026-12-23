package com.welt.launcher.vehicle;

import android.content.Context;
import android.content.SharedPreferences;

/** Test source only: the configured test equipment, no content provider and no stored row. */
final class EquipmentSource {
    private final Context context;
    EquipmentSource(Context context, SharedPreferences preferences) { this.context = context; }
    Equipment restored() { return Equipment.projectProfile(); }
    Equipment read(Equipment current, long now) { return Equipment.read(context, current); }
    long nextReadIn(long uptime) { return 60000L; }
}
