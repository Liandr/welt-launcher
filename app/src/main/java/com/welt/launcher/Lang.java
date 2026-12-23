package com.welt.launcher;

import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.Locale;

/**
 * Interface language. The sources are written in Russian: a text shown to the driver goes through
 * {@link #t(String)}, which returns it as it is for Russian and looks it up in {@link Translations} for the
 * other languages. A text without a translation is shown in Russian rather than hidden.
 *
 * A text must be translated at the moment it is shown, not when a class is loaded: the language can change
 * while the launcher runs. Lists and enum constants therefore keep the Russian text, marked with
 * {@link #key(String)}, and pass it through {@link #t(String)} where it is used.
 */
public final class Lang {
    public static final int RUSSIAN = 0, ENGLISH = 1, CHINESE = 2;
    private static final String[] CODES = {"ru", "en", "zh"};
    /** Every language is named in itself, so its speaker finds it whatever language is on screen. */
    private static final String[] NAMES = {"Русский", "English", "中文"};
    private static final Locale[] LOCALES = {new Locale("ru"), Locale.US, Locale.SIMPLIFIED_CHINESE};
    private static final String[] DATES = {"EEEE, d MMMM", "EEEE, d MMMM", "M月d日 EEEE"};

    private static volatile int language = RUSSIAN;
    private static volatile HashMap<String, String> table;

    private Lang() {}

    public static int count() { return CODES.length; }

    public static String code(int language) { return CODES[known(language) ? language : RUSSIAN]; }

    public static String name(int language) { return NAMES[known(language) ? language : RUSSIAN]; }

    /** The language of a stored code, or -1 when the code is absent or unknown. */
    public static int fromCode(String code) {
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(code)) return i;
        return -1;
    }

    /** The language offered first to a new owner: the one the head unit itself is set to, English otherwise. */
    public static int forSystem(String systemLanguage) {
        int found = fromCode(systemLanguage);
        return found < 0 ? ENGLISH : found;
    }

    public static int current() { return language; }

    public static void set(int value) {
        if (!known(value)) value = RUSSIAN;
        HashMap<String, String> next = null;
        if (value != RUSSIAN) {
            next = new HashMap<String, String>();
            for (String[][] group : Translations.groups()) {
                for (String[] row : group) next.put(row[0], row[value]);
            }
        }
        // The table goes first: a text asked for between the two lines is then at worst still Russian.
        table = next;
        language = value;
    }

    /** The text in the current language. */
    public static String t(String russian) {
        HashMap<String, String> current = table;
        if (current == null || russian == null) return russian;
        String translated = current.get(russian);
        return translated == null ? russian : translated;
    }

    /** The text in the given language, whatever language is on now. */
    public static String in(int language, String russian) {
        if (language == RUSSIAN || !known(language)) return russian;
        for (String[][] group : Translations.groups()) {
            for (String[] row : group) if (row[0].equals(russian)) return row[language];
        }
        return russian;
    }

    /** Marks a Russian text that is kept as it is here and translated with {@link #t(String)} where it is shown. */
    public static String key(String russian) { return russian; }

    /** A translated pattern of {@link String#format} with its values, numbers written as the language writes them. */
    public static String f(String russianPattern, Object... values) {
        return String.format(locale(), t(russianPattern), values);
    }

    /** How the current language writes numbers and letter case. */
    public static Locale locale() { return LOCALES[language]; }

    /** Weekday with day and month, as on the launcher's clock. */
    public static SimpleDateFormat dateFormat() { return new SimpleDateFormat(DATES[language], LOCALES[language]); }

    private static boolean known(int value) { return value >= 0 && value < CODES.length; }
}
