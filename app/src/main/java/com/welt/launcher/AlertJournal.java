package com.welt.launcher;

import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Dated lines about the sound alerts: what set one off, what sounded and why it ended.
 * The head unit loses its system log at every start, and a false alert is heard once and gone;
 * this file stays. Read it over adb: files/alerts-journal.txt of the launcher.
 */
final class AlertJournal implements VehicleAlertPlayer.Notes {
    private static final long LIMIT = 64 * 1024;
    private final File directory;

    AlertJournal(File directory) {
        this.directory = directory;
    }

    @Override public void note(String line) {
        Log.i("WeltAlerts", line);
        try {
            File file = new File(directory, "alerts-journal.txt");
            if (file.length() > LIMIT) {
                File previous = new File(directory, "alerts-journal.old.txt");
                previous.delete();
                file.renameTo(previous);
            }
            try (FileWriter out = new FileWriter(file, true)) {
                // The clock may still be wrong right after a start; the uptime tells the order anyway.
                out.write(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                        + " up=" + SystemClock.elapsedRealtime() / 1000 + "s " + line + "\n");
            }
        } catch (IOException | RuntimeException unwritable) { /* The log line above is still there. */ }
    }
}
