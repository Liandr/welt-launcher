package com.welt.launcher.vehicle;

import java.util.HashMap;
import java.util.Map;

/** Run with plain javac/java. Which configuration row is shown while the head unit starts. */
public final class EquipmentStartupTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    /** The row read from the head unit on 2026-12-11, the settings the launcher looks at. */
    private static Map<String, Integer> real() {
        Map<String, Integer> row = new HashMap<String, Integer>();
        row.put("car_vtype", 0); row.put("car_decorate_light", 1); row.put("car_colour", 6);
        row.put("car_tpms", 1); row.put("car_heating_function", 1); row.put("car_battery_heat", 6);
        row.put("car_avm", 1); row.put("car_ptg", 1); row.put("car_esc", 1); row.put("car_eps", 1);
        row.put("car_psunfoof", 1); row.put("car_rwhd", 1); row.put("car_ermh", 1); row.put("car_avas", 1);
        row.put("car_auto_door_handle", 1); row.put("car_seatch", 0); row.put("car_pm25", 0);
        row.put("car_aqs", 0); row.put("car_fs", 0); row.put("car_wcm", 0); row.put("car_bsd", 0);
        row.put("car_ldw", 0); row.put("car_frm", 0); row.put("car_fcm", 0); row.put("car_v2g", 0);
        row.put("car_hud", 0); row.put("car_language", 0); row.put("boot_anim_type", 1);
        return row;
    }

    /** What the screen showed right after a start: a red car of another year, no TPMS, no fuel heater. */
    private static Map<String, Integer> early() {
        Map<String, Integer> row = real();
        row.put("car_decorate_light", 0); row.put("car_colour", 1); row.put("car_tpms", 0);
        row.put("car_heating_function", 0); row.put("car_battery_heat", 0);
        return row;
    }

    public static void main(String[] args) {
        long hold = EquipmentStartup.HOLD_MS, early = EquipmentStartup.EARLY_MS;
        long fast = EquipmentStartup.FAST_READ_MS, steady = EquipmentStartup.STEADY_READ_MS;

        // The complaint: the early row is a different car.
        Equipment wrong = Equipment.remembered(early()), right = Equipment.remembered(real());
        check("red".equals(wrong.paint()) && !wrong.hasTpms && !wrong.hasDieselHeaterSwitch && !wrong.hasFuelHeater,
                "The early row draws a red car without the tyre and comfort pages");
        check("bluemy20".equals(right.paint()) && right.hasTpms && right.hasDieselHeaterSwitch && right.hasFuelHeater,
                "The real row is the blue car with both pages");

        // A start with a remembered configuration: the early row is never shown.
        EquipmentStartup s = new EquipmentStartup();
        long t = 15000L;
        check(!s.believe(early(), real(), t) && s.doubting(), "A contradicting row is not believed at once");
        check(s.nextReadIn(t) == fast, "And the next read comes soon");
        check(!s.believe(early(), real(), t + 30000L), "Still not believed half a minute later");
        check(s.believe(real(), real(), t + 32000L) && !s.doubting(), "The real row is believed the moment it arrives");
        check(s.nextReadIn(t + 32000L) == fast, "Reads stay frequent while the head unit is young");
        check(s.nextReadIn(early) == steady && s.nextReadIn(early - 1) == fast, "And become rare afterwards");

        // The remembered configuration may be the profile from the project: it names fewer settings.
        s = new EquipmentStartup();
        Map<String, Integer> profile = Equipment.projectProfile().values;
        check(profile.size() < real().size() + 5 && s.believe(real(), profile, t), "A fuller row that agrees with the profile is believed");
        check(!s.believe(early(), profile, t + 1), "The early row contradicts the profile as well");

        // The configuration really changed: accepted after the hold, measured from the first contradiction.
        s = new EquipmentStartup();
        Map<String, Integer> changed = real();
        changed.put("car_seatch", 1);
        long seen = 10 * steady;
        check(!s.believe(changed, real(), seen), "A change is held back first");
        check(s.nextReadIn(seen) == fast, "A held row is re-read soon even on a head unit that runs for long");
        check(!s.believe(changed, real(), seen + hold - 1), "Until the hold is over");
        check(s.believe(changed, real(), seen + hold) && !s.doubting(), "Then it is accepted");
        check(s.believe(changed, changed, seen + hold + fast) && s.nextReadIn(seen + hold + fast) == steady,
                "And is the known configuration from then on");

        // A contradiction that goes away and comes back starts its hold again.
        s = new EquipmentStartup();
        check(!s.believe(early(), real(), 1000L), "First spell");
        check(s.believe(real(), real(), 3000L), "It went away");
        check(!s.believe(early(), real(), 5000L), "Second spell");
        check(!s.believe(early(), real(), 1000L + hold), "Counted from its own beginning, not from the first");
        check(s.believe(early(), real(), 5000L + hold), "Accepted when the second spell has lasted");

        // Nothing readable, nothing known.
        s = new EquipmentStartup();
        check(!s.believe(null, real(), t) && !s.doubting(), "An unreadable row is neither believed nor a contradiction");
        check(s.nextReadIn(t) == fast && s.nextReadIn(early + t) == steady, "It is retried at the usual pace");
        check(s.believe(early(), null, t) && s.believe(early(), new HashMap<String, Integer>(), t), "With nothing to compare to, the row is taken");
        Map<String, Integer> missing = real();
        missing.remove("car_tpms");
        check(!EquipmentStartup.agrees(missing, real()), "A row that lost a setting does not agree");
        check(EquipmentStartup.agrees(real(), missing), "A row with more settings does");

        // The stored text.
        String stored = EquipmentStartup.encode(real());
        check(real().equals(EquipmentStartup.decode(stored)), "A row survives the store");
        check(stored.startsWith("boot_anim_type=1;car_aqs=0;") && stored.equals(EquipmentStartup.encode(EquipmentStartup.decode(stored))),
                "The text is ordered and stable");
        check("bluemy20".equals(Equipment.remembered(EquipmentStartup.decode(stored)).paint()), "And draws the same car");
        check(EquipmentStartup.decode(null) == null && EquipmentStartup.decode("") == null, "No text, no row");
        check(EquipmentStartup.decode("car_tpms=1;car_colour") == null && EquipmentStartup.decode("car_tpms=x") == null
                && EquipmentStartup.decode("=1;car_tpms=1") == null && EquipmentStartup.decode("Car Tpms=1") == null, "Damaged text is no row");
        check(EquipmentStartup.decode("car_colour=6;car_vtype=0") == null, "Text without the marks of a configuration is no row");
        check(EquipmentStartup.decode("car_battery_heat=6").size() == 1 && EquipmentStartup.decode("car_tpms=-1").get("car_tpms") == -1, "Short rows and negative values are read");

        // The note for the log names what differed.
        String note = EquipmentStartup.difference(early(), real());
        check("car_battery_heat=0(6) car_colour=1(6) car_decorate_light=0(1) car_heating_function=0(1) car_tpms=0(1)".equals(note),
                "Differences are listed by name as live(known): " + note);
        check(EquipmentStartup.difference(real(), real()).length() == 0, "No difference, no note");
        check("car_tpms=null(1)".equals(EquipmentStartup.difference(missing, real())), "A missing setting is named");
        System.out.println("EquipmentStartup: " + assertions + " assertions passed");
    }
}
