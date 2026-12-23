package com.welt.launcher;

import android.app.Application;

/** Runs before the home screen, the service and the receivers: the place where the language is settled. */
public final class LauncherApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        LanguageStartup.apply(this);
    }
}
