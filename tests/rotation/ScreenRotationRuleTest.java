package com.welt.launcher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The screen is turned on the same conditions as by the firmware's own key, and one request at a time. */
public final class ScreenRotationRuleTest {
    private static int checks;
    private static void check(boolean result, String message) {
        checks++;
        if (!result) throw new AssertionError(message);
    }

    private static String refusal(Integer power, Integer gear, String enabled, boolean turning, long sinceRequest,
                                  boolean toLandscape, Boolean stays, long sinceWarning) {
        return ScreenRotationRule.refusal(power, gear, enabled, turning, sinceRequest, toLandscape, stays, sinceWarning);
    }

    /** A stream that hands its bytes out a few at a time, as a compressed entry does. */
    private static InputStream trickle(final byte[] data, final int step) {
        return new InputStream() {
            private int at;
            @Override public int read() { return at < data.length ? data[at++] & 0xff : -1; }
            @Override public int read(byte[] target, int offset, int length) {
                if (at >= data.length) return -1;
                int count = Math.min(Math.min(step, length), data.length - at);
                System.arraycopy(data, at, target, offset, count);
                at += count;
                return count;
            }
        };
    }

    private static boolean found(String text, String needle, int step) throws IOException {
        return ScreenRotationRule.contains(trickle(text.getBytes("US-ASCII"), step), needle.getBytes("US-ASCII"));
    }

    private static File archive(File folder, String name, String entry, String content) throws IOException {
        File file = new File(folder, name);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(content.getBytes("US-ASCII"));
            zip.closeEntry();
        }
        return file;
    }

    private static void write(File file, String content) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes("US-ASCII"));
        }
    }

    private static void delete(File file) {
        File[] inside = file.listFiles();
        if (inside != null) for (File child : inside) delete(child);
        file.delete();
    }

    public static void main(String[] args) throws IOException {
        final int parked = 0, drive = ScreenRotationRule.GEAR_D;
        check(refusal(2, parked, "1", false, -1, true, true, -1) == null, "parked and switched on: the screen turns");
        check(refusal(2, drive, "1", false, -1, true, true, -1) == null, "in D the screen turns while the drive allows it");
        check(refusal(2, null, "", false, -1, true, true, -1) == null, "an unknown gear and an unset flag do not hold it");
        check(refusal(2, parked, "0", false, -1, true, true, -1) == null, "the lock of the drive applies to D only");
        check(ScreenRotationRule.LOCKED.equals(refusal(2, drive, "0", false, -1, true, true, -1)),
                "locked by the drive in D: refused, as the firmware's key is");
        check(ScreenRotationRule.LOCKED.equals(refusal(2, drive, "0", false, -1, false, true, -1)),
                "and that holds on the way back to portrait too");
        check(ScreenRotationRule.POWER_OFF.equals(refusal(0, parked, "1", false, -1, true, true, -1)),
                "with the car switched off the screen stays");
        check(ScreenRotationRule.NO_DATA.equals(refusal(null, parked, "1", false, -1, true, true, -1)),
                "without data from the car nothing is assumed");

        check(ScreenRotationRule.BUSY.equals(refusal(2, parked, "1", true, 60000, true, true, -1)),
                "a turn reported by the drive is not interrupted");
        check(ScreenRotationRule.BUSY.equals(refusal(2, parked, "1", false, 0, true, true, -1))
                        && ScreenRotationRule.BUSY.equals(refusal(2, parked, "1", false, ScreenRotationRule.SETTLE_MS - 1, true, true, -1)),
                "a second press right after the first is not a second turn");
        check(refusal(2, parked, "1", false, ScreenRotationRule.SETTLE_MS, true, true, -1) == null,
                "after the turn has settled the button works again");
        check(ScreenRotationRule.BUSY.equals(refusal(null, parked, "0", true, -1, true, false, -1)),
                "a turn in progress is named first, whatever else is wrong");

        check(ScreenRotationRule.RETURNS.equals(refusal(2, parked, "1", false, -1, true, false, -1)),
                "a SystemUI that would turn the screen back is named before the turn");
        check(refusal(2, parked, "1", false, -1, true, false, 0) == null
                        && refusal(2, parked, "1", false, -1, true, false, ScreenRotationRule.CONFIRM_MS - 1) == null,
                "a second press after the warning turns the screen anyway");
        check(ScreenRotationRule.RETURNS.equals(refusal(2, parked, "1", false, -1, true, false, ScreenRotationRule.CONFIRM_MS)),
                "a press long after the warning is warned again");
        check(refusal(2, parked, "1", false, -1, true, null, -1) == null,
                "a SystemUI that could not be read does not stop the turn");
        check(refusal(2, parked, "1", false, -1, false, false, -1) == null,
                "the way back to portrait needs no warning");
        check(ScreenRotationRule.POWER_OFF.equals(refusal(0, parked, "1", false, -1, true, false, 0)),
                "the answer to the warning does not override the car");
        check(ScreenRotationRule.RETURNS.contains("SystemUI") && ScreenRotationRule.RETURNS.contains("ещё раз"),
                "the warning says what to update and how to turn anyway");

        String name = "com.welt.launcher.v2";
        for (int step : new int[]{1, 3, 7, 65536}) {
            check(found("....com.wm.launcher\0com.welt.launcher.v2\0com.qiyi", name, step), "the name is found, read by " + step);
            check(found("com.welt.launcher.v2", name, step), "the name alone is found, read by " + step);
            check(!found("com.welt.launcher.v\0com.welt.launcher.v1 com.wm.launcher", name, step),
                    "a name that only starts alike is not it, read by " + step);
            check(found("com.welt.com.welt.launcher.v2", name, step), "a false start does not hide the name, read by " + step);
        }
        check(!found("", name, 5) && found("anything", "", 5), "an empty stream has no name; an empty name is in any stream");
        StringBuilder large = new StringBuilder();
        for (int i = 0; i < 20000; i++) large.append("com.welt.launcher.v");
        check(!found(large.toString(), name, 4096), "a long run of near matches is not a match");
        check(found(large.append('2').toString(), name, 4096), "and the name at the very end of a large stream is found");

        // The package of SystemUI, as it lies on the head unit: with its code inside, or compiled beside it.
        File folder = Files.createTempDirectory("rotation").toFile();
        try {
            File allows = archive(folder, "Allows.apk", "classes.dex", "..com.wm.ota\0com.welt.launcher.v2\0com.wm.launcher..");
            File returns = archive(folder, "Returns.apk", "classes.dex", "..com.wm.ota\0com.wm.launcher\0com.yftech.video..");
            check(Boolean.TRUE.equals(ScreenRotationRule.names(allows, name)), "a SystemUI that names the launcher leaves it in landscape");
            check(Boolean.FALSE.equals(ScreenRotationRule.names(returns, name)), "a SystemUI without the name turns the screen back");
            File bare = archive(folder, "SystemUI.apk", "resources.arsc", "com.welt.launcher.v2 in the resources is not code");
            check(ScreenRotationRule.names(bare, name) == null, "a package without code and without compiled code tells nothing");
            File oat = new File(folder, "oat/arm");
            check(oat.mkdirs(), "test folder");
            write(new File(oat, "SystemUI.odex"), "oat\n079\0....com.wm.launcher....");
            check(Boolean.FALSE.equals(ScreenRotationRule.names(bare, name)), "for a package without code its compiled code is read");
            write(new File(oat, "SystemUI.odex"), "oat\n079\0....com.welt.launcher.v2....");
            check(Boolean.TRUE.equals(ScreenRotationRule.names(bare, name)), "and the name is found there");
            check(Boolean.TRUE.equals(ScreenRotationRule.names(allows, name)), "the code inside the package is preferred to a file beside it");
            boolean refused = false;
            try {
                ScreenRotationRule.names(new File(folder, "Absent.apk"), name);
            } catch (IOException missing) {
                refused = true;
            }
            check(refused, "a package that cannot be opened is an error for the caller, not an answer");
        } finally {
            delete(folder);
        }
        System.out.println("ScreenRotationRuleTest: " + checks + " assertions passed");
    }
}
