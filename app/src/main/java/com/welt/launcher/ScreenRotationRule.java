package com.welt.launcher;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * When the launcher may ask the head unit to turn its screen.
 *
 * The checks are those of the firmware's own rotation key (InputService): the car is switched on, and
 * the drive has not locked itself in D. Two more belong to the launcher: one request at a time, and
 * a warning when SystemUI would turn the screen straight back.
 */
final class ScreenRotationRule {
    /** Raw gear D, as CarInfo reports it. */
    static final int GEAR_D = 2;
    /** A turn takes a few seconds; a second request sooner than this would only reverse it half way. */
    static final long SETTLE_MS = 4000;
    /** How long the answer to the SystemUI warning is taken as "turn anyway". */
    static final long CONFIRM_MS = 10000;

    static final String BUSY = Lang.key("Экран ещё поворачивается");
    static final String NO_DATA = Lang.key("Нет данных от автомобиля. Повторите через несколько секунд.");
    static final String POWER_OFF = Lang.key("Экран поворачивается только при включённом питании автомобиля");
    static final String LOCKED = Lang.key("Автомобиль сейчас не разрешает поворот экрана. Повторите на стоянке.");
    static final String RETURNS = Lang.key("SystemUI на этом головном устройстве через секунду вернёт экран в портрет: в нём нет разрешения для лаунчера. Обновите «Русский SystemUI» в WELT Installer. Чтобы всё же повернуть, нажмите кнопку ещё раз.");

    private ScreenRotationRule() { }

    /**
     * @param powerMode raw power mode of the car, null when unknown; 0 is off
     * @param gear raw gear, null when unknown
     * @param enabled the drive's own flag, the system property sys.rotation.enable; "0" locks it in D
     * @param turning the drive reported that it is moving
     * @param sinceRequestMs time since the launcher's last request
     * @param toLandscape the screen stands in portrait now
     * @param stays whether SystemUI leaves the launcher in landscape; null when that could not be read
     * @param sinceWarningMs time since {@link #RETURNS} was shown, for the second press
     * @return why the screen is not turned now, or null when the request may be sent
     */
    static String refusal(Integer powerMode, Integer gear, String enabled, boolean turning, long sinceRequestMs,
                          boolean toLandscape, Boolean stays, long sinceWarningMs) {
        if (turning || sinceRequestMs >= 0 && sinceRequestMs < SETTLE_MS) return BUSY;
        if (powerMode == null) return NO_DATA;
        if (powerMode == 0) return POWER_OFF;
        if ("0".equals(enabled) && gear != null && gear == GEAR_D) return LOCKED;
        boolean confirmed = sinceWarningMs >= 0 && sinceWarningMs < CONFIRM_MS;
        if (toLandscape && Boolean.FALSE.equals(stays) && !confirmed) return RETURNS;
        return null;
    }

    /**
     * Whether the code of an installed package names another package.
     * The code is classes.dex inside the APK, or the .odex beside it when the APK ships without code.
     * @return null when the package has no code that can be read
     */
    static Boolean names(File apk, String packageName) throws IOException {
        byte[] name = packageName.getBytes("US-ASCII");
        try (ZipFile archive = new ZipFile(apk)) {
            ZipEntry code = archive.getEntry("classes.dex");
            if (code != null) {
                try (InputStream in = archive.getInputStream(code)) {
                    return contains(in, name);
                }
            }
        }
        String base = apk.getName();
        if (base.endsWith(".apk")) base = base.substring(0, base.length() - 4);
        File[] compiled = new File(apk.getParentFile(), "oat").listFiles();
        if (compiled != null) {
            for (File architecture : compiled) {
                File odex = new File(architecture, base + ".odex");
                if (!odex.isFile()) continue;
                try (InputStream in = new FileInputStream(odex)) {
                    return contains(in, name);
                }
            }
        }
        return null;
    }

    /** Looks for a run of bytes in a stream without holding the stream in memory. */
    static boolean contains(InputStream in, byte[] needle) throws IOException {
        if (needle.length == 0) return true;
        // Knuth-Morris-Pratt: the stream is read once, whatever the chunks it arrives in.
        int[] fallback = new int[needle.length];
        for (int i = 1, matched = 0; i < needle.length; i++) {
            while (matched > 0 && needle[i] != needle[matched]) matched = fallback[matched - 1];
            if (needle[i] == needle[matched]) matched++;
            fallback[i] = matched;
        }
        byte[] chunk = new byte[65536];
        int matched = 0;
        for (int count; (count = in.read(chunk)) >= 0; ) {
            for (int i = 0; i < count; i++) {
                while (matched > 0 && chunk[i] != needle[matched]) matched = fallback[matched - 1];
                if (chunk[i] == needle[matched] && ++matched == needle.length) return true;
            }
        }
        return false;
    }
}
