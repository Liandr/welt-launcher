package com.welt.launcher;

import android.Manifest;
import android.app.Application;
import android.os.SystemClock;
import java.util.TimeZone;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class PhoneClockSyncTest {
    @org.junit.Rule public final RussianTexts russianTexts = new RussianTexts();

    @Test public void onlySuccessfulSystemTimeCanDisableTheOffset() {
        Application app = RuntimeEnvironment.getApplication();
        long start = 1796000000000L;
        final long[] systemWall = {start};
        final boolean[] actuallySet = {false};
        long elapsed = SystemClock.elapsedRealtime();
        String zone = TimeZone.getDefault().getID();
        PhoneClockSync phone = new PhoneClockSync(app, new PhoneClockSync.WallClock() {
            public long read() { return systemWall[0]; }
            public boolean set(long utc) {
                if (actuallySet[0]) systemWall[0] = utc;
                return true;
            }
        });
        shadowOf(app).denyPermissions(Manifest.permission.SET_TIME);
        assertFalse(phone.apply(start + 60000, elapsed, zone));
        assertFalse(phone.confirmed(start, elapsed));
        shadowOf(app).grantPermissions(Manifest.permission.SET_TIME);
        assertFalse(phone.apply(start + 60000, elapsed - 6000, zone));
        assertFalse(phone.apply(start + 60000, elapsed, "Unknown/Welt"));
        assertFalse(phone.apply(2200000000000L, elapsed, zone));
        assertFalse(phone.apply(start + 60000, elapsed, zone)); // Setter acknowledged but wall time did not change.
        assertFalse(phone.confirmed(start, elapsed));
        actuallySet[0] = true;
        assertTrue(phone.apply(start + 60000, elapsed, zone));
        assertEquals(start + 60000, systemWall[0]);
        assertTrue(phone.confirmed(systemWall[0], SystemClock.elapsedRealtime()));
        assertFalse(phone.confirmed(start + 120000, SystemClock.elapsedRealtime()));
    }
}
