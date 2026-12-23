package com.welt.launcher.vehicle;

import java.util.Map;
import java.util.TreeMap;

/**
 * Which configuration row to believe while the head unit is still collecting the car's configuration.
 *
 * MainService answers table_car_config from its first moment. Until the MCU has reported the real configuration
 * the row holds what ShareDataProvider.setCarConfig read from the boot settings; on the car this launcher was
 * written for that showed as a red car of another model year without TPMS or the fuel heater. The MCU's answer
 * replaces it afterwards (CarConfigAnalysis). A row that contradicts the configuration known from earlier is
 * therefore believed only once it has stayed that way for {@link #HOLD_MS}: a real change of the configuration
 * is made at a workshop, not while driving, so the wait costs nothing.
 */
public final class EquipmentStartup {
    static final long HOLD_MS = 120000L, EARLY_MS = 180000L, FAST_READ_MS = 2000L, STEADY_READ_MS = 60000L;
    private static final long NEVER = Long.MIN_VALUE;
    private static final int MAX_ROW_CHARS = 8192, MAX_DIFFERENCES = 12;

    private long doubtSince = NEVER;

    /**
     * @param live the row just read, null when it could not be read
     * @param known the configuration believed so far; null or empty when there is none
     * @param now monotonic time
     * @return whether to show {@code live}; it then becomes the known configuration
     */
    public boolean believe(Map<String, Integer> live, Map<String, Integer> known, long now) {
        if (live == null) return false;
        if (known == null || known.isEmpty() || agrees(live, known)) {
            doubtSince = NEVER;
            return true;
        }
        if (doubtSince == NEVER) doubtSince = now;
        if (now - doubtSince < HOLD_MS) return false;
        doubtSince = NEVER;
        return true;
    }

    /** Whether the last row read contradicted the known configuration and is not believed yet. */
    public boolean doubting() { return doubtSince != NEVER; }

    /** How long to wait before the next read; {@code uptime} is the time since the start of the head unit. */
    public long nextReadIn(long uptime) {
        return doubtSince != NEVER || uptime < EARLY_MS ? FAST_READ_MS : STEADY_READ_MS;
    }

    /** Every setting of {@code known} has the same value in {@code live}. */
    static boolean agrees(Map<String, Integer> live, Map<String, Integer> known) {
        for (Map.Entry<String, Integer> setting : known.entrySet()) {
            Integer value = live.get(setting.getKey());
            if (value == null || !value.equals(setting.getValue())) return false;
        }
        return true;
    }

    /** For the log: the settings of {@code live} that contradict {@code known}, as "name=live(known)". */
    public static String difference(Map<String, Integer> live, Map<String, Integer> known) {
        StringBuilder text = new StringBuilder();
        int listed = 0;
        for (Map.Entry<String, Integer> setting : new TreeMap<String, Integer>(known).entrySet()) {
            Integer value = live.get(setting.getKey());
            if (value != null && value.equals(setting.getValue())) continue;
            if (listed++ == MAX_DIFFERENCES) { text.append(" ..."); break; }
            if (text.length() > 0) text.append(' ');
            text.append(setting.getKey()).append('=').append(value).append('(').append(setting.getValue()).append(')');
        }
        return text.toString();
    }

    /** The row as text for the settings store, names in order. */
    public static String encode(Map<String, Integer> row) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Integer> setting : new TreeMap<String, Integer>(row).entrySet()) {
            if (text.length() > 0) text.append(';');
            text.append(setting.getKey()).append('=').append(setting.getValue());
        }
        return text.toString();
    }

    /** The row stored by {@link #encode}; null when the text is not a whole configuration row. */
    public static Map<String, Integer> decode(String text) {
        if (text == null || text.length() == 0 || text.length() > MAX_ROW_CHARS) return null;
        Map<String, Integer> row = new TreeMap<String, Integer>();
        for (String setting : text.split(";")) {
            int split = setting.indexOf('=');
            if (split <= 0 || !setting.substring(0, split).matches("[a-z0-9_]+")) return null;
            try { row.put(setting.substring(0, split), Integer.valueOf(setting.substring(split + 1))); }
            catch (NumberFormatException damaged) { return null; }
        }
        // The same test that makes a live row a configuration row.
        return row.containsKey("car_tpms") || row.containsKey("car_battery_heat") ? row : null;
    }
}
