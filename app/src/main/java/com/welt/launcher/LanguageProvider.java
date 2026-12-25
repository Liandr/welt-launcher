package com.welt.launcher;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/**
 * Tells the other apps of the head unit the launcher's interface language, so they can follow it, and whether
 * the launcher's clock is on the screen.
 *
 * Read only: content://com.welt.launcher.v2.language/language gives one row with the column "language",
 * holding a code of {@link Lang} (ru, en or zh). When the owner picks another language the launcher calls
 * notifyChange on the same address. Weltmeister Audio (com.welt.music) reads it from launcher 3.6.1 on.
 *
 * content://com.welt.launcher.v2.language/clock gives one row with the column "clock": 1 while the launcher is on
 * the screen and draws its clock, else 0. notifyChange follows every change, when the new value can already be
 * read. The top bar of WELT SystemUI hides its own clock by it, from launcher 3.6.11 on.
 *
 * Neither is a secret, so the provider is open to every app without a permission.
 */
public final class LanguageProvider extends ContentProvider {
    static final String PATH = "language";
    static final String COLUMN = "language";
    /** Both the path and the column. */
    static final String CLOCK = "clock";

    static Uri uri(Context context) {
        return Uri.parse("content://" + context.getPackageName() + ".language/" + PATH);
    }

    static Uri clockUri(Context context) {
        return Uri.parse("content://" + context.getPackageName() + ".language/" + CLOCK);
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                                  String sortOrder) {
        if (CLOCK.equals(uri.getLastPathSegment())) {
            MatrixCursor clock = new MatrixCursor(new String[] {CLOCK}, 1);
            clock.addRow(new Object[] {ClockOnScreen.shown() ? 1 : 0});
            return clock;
        }
        if (!PATH.equals(uri.getLastPathSegment())) return null;
        Context context = getContext();
        SharedPreferences prefs = context.getSharedPreferences(LanguageStartup.PREFERENCES, Context.MODE_PRIVATE);
        int language = Lang.fromCode(prefs.getString(LanguageStartup.KEY, null));
        if (language < 0) {
            // A query that starts the launcher's process can come in before LauncherApp.onCreate has settled
            // the language of a new launcher: settle it here then. It is decided once, whichever comes first.
            LanguageStartup.apply(context);
            language = Lang.current();
        }
        MatrixCursor cursor = new MatrixCursor(new String[] {COLUMN}, 1);
        cursor.addRow(new Object[] {Lang.code(language)});
        return cursor;
    }

    @Override public String getType(Uri uri) {
        return PATH.equals(uri.getLastPathSegment()) ? "vnd.android.cursor.item/vnd.com.welt.launcher.language"
                : CLOCK.equals(uri.getLastPathSegment()) ? "vnd.android.cursor.item/vnd.com.welt.launcher.clock" : null;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
