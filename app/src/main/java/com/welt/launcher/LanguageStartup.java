package com.welt.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.Locale;

/**
 * Settles the interface language when the launcher's process starts, before anything else of it runs.
 *
 * A launcher that has just been installed asks its owner for the language once. A launcher that was already
 * in use and got an update with languages must not ask: it goes on in Russian, the only language it had.
 * The two are told apart by what the launcher has stored so far: a new one has stored nothing. That is why
 * the decision is made first of all and written down at once; later starts read it and never decide again.
 */
final class LanguageStartup {
    static final String PREFERENCES = "ui";
    /** The chosen language as a code of {@link Lang}; absent only until the first start with languages. */
    static final String KEY = "language";
    /** True while a new owner has not picked the language yet. */
    static final String ASK_KEY = "language_ask";

    static final class Decision {
        final int language;
        final boolean ask;

        Decision(int language, boolean ask) {
            this.language = language;
            this.ask = ask;
        }
    }

    private LanguageStartup() {}

    /**
     * @param saved          the stored language code, or null
     * @param askSaved       the stored "still to ask" mark
     * @param hasEarlierData the launcher stored something before it knew about languages: it is an update
     * @param systemLanguage the language of the head unit itself, offered first to a new owner
     */
    static Decision decide(String saved, boolean askSaved, boolean hasEarlierData, String systemLanguage) {
        int stored = Lang.fromCode(saved);
        if (stored >= 0) return new Decision(stored, askSaved);
        if (hasEarlierData) return new Decision(Lang.RUSSIAN, false);
        return new Decision(Lang.forSystem(systemLanguage), true);
    }

    /** Synchronized: LanguageProvider may call it on a binder thread while LauncherApp calls it on the main one. */
    static synchronized void apply(Context context) {
        // Looked at before the preferences are opened, so nothing of this start is taken for earlier data.
        boolean earlier = hasEarlierData(context);
        SharedPreferences prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String saved = prefs.getString(KEY, null);
        Decision decision = decide(saved, prefs.getBoolean(ASK_KEY, false), earlier, Locale.getDefault().getLanguage());
        if (Lang.fromCode(saved) < 0) {
            // Written before anything else stores data: a start cut short must not turn a new launcher into an "update".
            prefs.edit().putString(KEY, Lang.code(decision.language)).putBoolean(ASK_KEY, decision.ask).commit();
        }
        Lang.set(decision.language);
    }

    static boolean asks(SharedPreferences prefs) { return prefs.getBoolean(ASK_KEY, false); }

    static void choose(SharedPreferences prefs, int language) {
        prefs.edit().putString(KEY, Lang.code(language)).putBoolean(ASK_KEY, false).apply();
        Lang.set(language);
    }

    private static boolean hasEarlierData(Context context) {
        File data = new File(context.getApplicationInfo().dataDir);
        return hasFiles(new File(data, "shared_prefs")) || hasFiles(new File(data, "files"))
                || hasFiles(new File(data, "databases"));
    }

    private static boolean hasFiles(File folder) {
        String[] names = folder.list();
        return names != null && names.length > 0;
    }
}
