package com.welt.launcher;

import android.graphics.Canvas;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

/**
 * Looks at every picture the preview draws and tells whether its texts fit: none cut with an ellipsis, none
 * outside the picture, none drawn over another one. It is on with -Dpreview.fit=true, in any language; in
 * English and Chinese it is what the run is for, since the other checks name Russian words.
 */
final class LanguageFit {
    static final boolean ON = Boolean.getBoolean("preview.fit");
    /** What does not fit, each problem once, with the first place it was seen. */
    static final LinkedHashMap<String, String> problems = new LinkedHashMap<>();
    /** Russian texts drawn while another language is on: either a fixture's own words or a text left untranslated. */
    static final TreeSet<String> russian = new TreeSet<>();
    static int drawings, texts;
    /** Words of the fixtures themselves, not of the launcher: app names, a track, a phone. They stay as they are. */
    private static final String[] FIXTURES = {"Карты", "Карты 2", "Музыка", "Настройки", "Радио", "Камера", "Навигация и маршруты",
            "Дорога домой", "Маяк", "Телефон", "Подключено", "Ночная трасса", "Радио Маяк", "В пути", "Любимый плейлист"};

    private static HashSet<String> whole;
    private static int wholeLanguage = -1;

    private LanguageFit() {}

    /** Texts that end with an ellipsis as written ("Connecting…"), in the current language. */
    private static HashSet<String> whole() {
        if (whole != null && wholeLanguage == Lang.current()) return whole;
        whole = new HashSet<>();
        wholeLanguage = Lang.current();
        for (String[][] group : Translations.groups()) {
            for (String[] row : group) if (row[wholeLanguage].endsWith("…")) whole.add(row[wholeLanguage]);
        }
        whole.remove("…");
        return whole;
    }

    /** A fixture's word, whole or cut by the launcher for its length. */
    private static boolean fixture(String text) {
        String stem = text.endsWith("…") ? text.substring(0, text.length() - 1) : null;
        for (String each : FIXTURES) {
            if (each.equals(text) || stem != null && stem.length() > 0 && each.startsWith(stem)) return true;
        }
        return false;
    }

    /** Written with an ellipsis, not cut: "Connecting…", also after a state, as in "Off · Sending…". */
    private static boolean wholeEnding(String text) {
        for (String each : whole()) if (text.endsWith(each)) return true;
        return false;
    }

    private static boolean cyrillic(String text) {
        for (int i = 0; i < text.length(); i++) {
            char letter = text.charAt(i);
            if (letter >= 0x0400 && letter <= 0x04FF) return true;
        }
        return false;
    }

    private static String place(Canvas.TextRecord text) {
        return Math.round(text.left) + "," + Math.round(text.top) + " " + Math.round(text.right - text.left) + "x"
                + Math.round(text.bottom - text.top);
    }

    static void inspect(Canvas canvas, int width, int height) {
        if (!ON) return;
        drawings++;
        String where = " [" + width + "x" + height + "]";
        boolean other = Lang.current() != Lang.RUSSIAN;
        for (Canvas.TextRecord text : canvas.texts) {
            texts++;
            if (fixture(text.text)) continue;
            if (other && cyrillic(text.text)) {
                russian.add(text.text);
                problems.putIfAbsent("left in Russian: " + text.text, place(text) + where);
            }
            if (text.text.endsWith("…") && !wholeEnding(text.text)) problems.putIfAbsent("cut: " + text.text, place(text) + where);
        }
        for (String outside : canvas.overflow) problems.putIfAbsent("outside the picture: " + outside, where);
        int count = canvas.texts.size();
        for (int a = 0; a < count; a++) {
            Canvas.TextRecord first = canvas.texts.get(a);
            if (first.text.trim().isEmpty()) continue;
            for (int b = a + 1; b < count; b++) {
                Canvas.TextRecord second = canvas.texts.get(b);
                if (second.text.trim().isEmpty() || !collide(first, second)) continue;
                problems.putIfAbsent("overlap: " + first.text + " | " + second.text,
                        place(first) + " and " + place(second) + where);
            }
        }
    }

    /**
     * The boxes are whole lines, taller than the letters in them: a quarter is taken off above and a fifth
     * below before they are compared, so that neighbouring lines of a tight block do not count.
     */
    private static boolean collide(Canvas.TextRecord a, Canvas.TextRecord b) {
        double left = Math.max(a.left, b.left), right = Math.min(a.right, b.right);
        if (right - left <= 2) return false;
        double aHeight = a.bottom - a.top, bHeight = b.bottom - b.top;
        double top = Math.max(a.top + aHeight * .28, b.top + bHeight * .28);
        double bottom = Math.min(a.bottom - aHeight * .22, b.bottom - bHeight * .22);
        if (bottom - top <= 2) return false;
        // The same text drawn twice in one place is one text.
        return !(a.text.equals(b.text) && Math.abs(a.left - b.left) < 1 && Math.abs(a.top - b.top) < 1);
    }

    static void report(int tolerated, int stopped) {
        if (!ON) return;
        for (Map.Entry<String, String> each : problems.entrySet()) {
            System.out.println("FIT-PROBLEM " + each.getKey() + " @ " + each.getValue());
        }
        for (String text : russian) System.out.println("FIT-RUSSIAN " + text);
        System.out.println("Fit in " + Lang.code(Lang.current()) + ": " + drawings + " drawings, " + texts + " texts, "
                + problems.size() + " problems, " + tolerated + " Russian-only checks skipped, " + stopped + " stages cut short");
    }
}
