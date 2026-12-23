package com.welt.launcher;

import org.junit.rules.ExternalResource;
import org.robolectric.RuntimeEnvironment;

/**
 * The tests are written against the Russian texts. A test starts as a launcher that has just been installed,
 * which speaks the language of the test machine and still has to ask its owner; this rule makes it a launcher
 * whose owner chose Russian. The languages themselves are the subject of LanguageTest.
 */
public final class RussianTexts extends ExternalResource {
    @Override protected void before() {
        LanguageStartup.choose(RuntimeEnvironment.getApplication()
                .getSharedPreferences(LanguageStartup.PREFERENCES, 0), Lang.RUSSIAN);
    }
}
