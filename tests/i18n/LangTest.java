package com.welt.launcher;

import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The interface language: how a text is looked up, what the table of translations must hold, and how the
 * launcher decides at its start whether a new owner is to be asked.
 */
public final class LangTest {
    private static int checks;
    private static void check(boolean result, String message) {
        checks++;
        if (!result) throw new AssertionError(message);
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("%[-+0-9.,]*[a-zA-Z%]");
    private static final Pattern CYRILLIC = Pattern.compile("[\\u0400-\\u04FF]");
    private static final Pattern CHINESE = Pattern.compile("[\\u4E00-\\u9FFF]");
    /** A name that stays in Russian in every language: it is how WELT Installer lists the package. */
    private static final String RUSSIAN_NAME = "Русский SystemUI";

    private static String placeholders(String text) {
        StringBuilder found = new StringBuilder();
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) found.append(matcher.group()).append(' ');
        return found.toString();
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) count++;
        return count;
    }

    private static void lookup() {
        Lang.set(Lang.RUSSIAN);
        check("Навигация".equals(Lang.t("Навигация")), "Russian is the language of the sources: no lookup");
        check(Lang.locale().getLanguage().equals("ru"), "Russian numbers and dates in Russian");
        Lang.set(Lang.ENGLISH);
        check(Lang.current() == Lang.ENGLISH, "the chosen language is the current one");
        check("Navigation".equals(Lang.t("Навигация")), "a text is looked up in English");
        check("Нет такого текста".equals(Lang.t("Нет такого текста")), "a text without a translation is shown in Russian");
        check(Lang.t(null) == null, "no text stays no text");
        check("Навигация".equals(Lang.key("Навигация")), "a marked text is kept in Russian until it is shown");
        check("Navigation".equals(Lang.t(Lang.key("Навигация"))), "and is translated where it is shown");
        check(Lang.f("%.1f кВт·ч / 100 км", 17.25).equals("17.3 kWh / 100 km")
                || Lang.f("%.1f кВт·ч / 100 км", 17.25).equals("17.2 kWh / 100 km"), "a pattern is translated and filled, with a decimal point");
        check(Lang.locale().equals(Locale.US), "English numbers with a point");
        Lang.set(Lang.CHINESE);
        check("导航".equals(Lang.t("Навигация")), "a text is looked up in Chinese");
        check("Navigation".equals(Lang.in(Lang.ENGLISH, "Навигация")), "a text of another language than the current one");
        check("Навигация".equals(Lang.in(Lang.RUSSIAN, "Навигация")), "Russian of a text is the text");
        Lang.set(99);
        check(Lang.current() == Lang.RUSSIAN && "Навигация".equals(Lang.t("Навигация")), "an unknown language is Russian");
        Lang.set(Lang.RUSSIAN);
        check(Lang.f("%.1f кВт·ч / 100 км", 17.5).equals("17,5 кВт·ч / 100 км"), "Russian numbers with a comma");
    }

    private static void names() {
        check(Lang.count() == 3, "three languages");
        check("Русский".equals(Lang.name(Lang.RUSSIAN)) && "English".equals(Lang.name(Lang.ENGLISH))
                && "中文".equals(Lang.name(Lang.CHINESE)), "every language is named in itself");
        for (int language = 0; language < Lang.count(); language++) {
            check(Lang.fromCode(Lang.code(language)) == language, "a stored code gives its language back");
        }
        check(Lang.fromCode(null) == -1 && Lang.fromCode("") == -1 && Lang.fromCode("de") == -1, "an unknown code is no language");
        check(Lang.forSystem("ru") == Lang.RUSSIAN && Lang.forSystem("zh") == Lang.CHINESE
                && Lang.forSystem("en") == Lang.ENGLISH, "a head unit in one of the three languages offers it first");
        check(Lang.forSystem("de") == Lang.ENGLISH && Lang.forSystem(null) == Lang.ENGLISH,
                "a head unit in another language offers English first");
        for (int language = 0; language < Lang.count(); language++) {
            Lang.set(language);
            check(Lang.dateFormat().format(new java.util.Date(0)).length() > 0, "the clock has a date in every language");
        }
        Lang.set(Lang.RUSSIAN);
    }

    private static void table() {
        HashMap<String, String[]> seen = new HashMap<String, String[]>();
        int rows = 0;
        for (String[][] group : Translations.groups()) {
            for (String[] row : group) {
                rows++;
                check(row.length == 3, "a row is Russian, English, Chinese: " + row[0]);
                String russian = row[0], english = row[1], chinese = row[2];
                check(russian.length() > 0 && english.length() > 0 && chinese.length() > 0, "no empty text: " + russian);
                check(seen.put(russian, row) == null, "one row for a text: " + russian);
                check(placeholders(russian).equals(placeholders(english)) && placeholders(russian).equals(placeholders(chinese)),
                        "the same values are filled in every language: " + russian);
                check(count(russian, "\n") == count(english, "\n") && count(russian, "\n") == count(chinese, "\n"),
                        "the same lines in every language: " + russian);
                check(russian.endsWith("\n") == english.endsWith("\n") && russian.endsWith("\n") == chinese.endsWith("\n"),
                        "a paragraph ends the same way in every language: " + russian);
                check(!CYRILLIC.matcher(english.replace(RUSSIAN_NAME, "")).find(), "no Russian left in English: " + english);
                check(!CYRILLIC.matcher(chinese.replace(RUSSIAN_NAME, "")).find(), "no Russian left in Chinese: " + chinese);
                check(!CHINESE.matcher(english).find(), "no Chinese in English: " + english);
                // A text that is joined to a value keeps its edge space; Chinese joins without one after its own punctuation.
                check(russian.endsWith(" ") == english.endsWith(" "), "the space before a joined value is kept: " + russian);
                check(russian.startsWith(" ") == english.startsWith(" "), "the space after a joined value is kept: " + russian);
            }
        }
        check(rows > 600, "the table holds the texts of the launcher");
    }

    private static void startup() {
        LanguageStartup.Decision fresh = LanguageStartup.decide(null, false, false, "ru");
        check(fresh.language == Lang.RUSSIAN && fresh.ask, "a new launcher asks, offering the head unit's language");
        fresh = LanguageStartup.decide(null, false, false, "zh");
        check(fresh.language == Lang.CHINESE && fresh.ask, "a new launcher on a Chinese head unit asks, in Chinese");
        fresh = LanguageStartup.decide(null, false, false, "de");
        check(fresh.language == Lang.ENGLISH && fresh.ask, "a new launcher on another head unit asks, in English");

        LanguageStartup.Decision update = LanguageStartup.decide(null, false, true, "zh");
        check(update.language == Lang.RUSSIAN && !update.ask,
                "an update of a launcher without languages stays Russian and does not ask");
        update = LanguageStartup.decide("xx", false, true, "en");
        check(update.language == Lang.RUSSIAN && !update.ask, "an unreadable choice of a used launcher is Russian, unasked");

        LanguageStartup.Decision chosen = LanguageStartup.decide("en", false, true, "ru");
        check(chosen.language == Lang.ENGLISH && !chosen.ask, "a made choice is kept and never asked again");
        chosen = LanguageStartup.decide("zh", false, false, "ru");
        check(chosen.language == Lang.CHINESE && !chosen.ask, "a made choice does not depend on other data");
        LanguageStartup.Decision pending = LanguageStartup.decide("en", true, true, "ru");
        check(pending.language == Lang.ENGLISH && pending.ask,
                "a new owner who has not answered yet is asked again at the next start");
    }

    public static void main(String[] args) {
        lookup();
        names();
        table();
        startup();
        System.out.println("LangTest: " + checks + " assertions passed");
    }
}
