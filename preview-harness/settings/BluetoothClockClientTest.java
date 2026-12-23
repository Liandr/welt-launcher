package com.welt.launcher;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Looper;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowBluetoothSocket;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
@LooperMode(LooperMode.Mode.PAUSED)
public class BluetoothClockClientTest {
    @org.junit.Rule public final RussianTexts russianTexts = new RussianTexts();

    private static final String PEER = "A0:B1:C2:D3:E4:F5";
    private static final long UTC = 1796331773000L;
    private final ArrayList<String> feedback = new ArrayList<>();
    private String current = PEER;
    private long applied;
    private boolean allow = true;
    private BluetoothClockClient client;
    private BluetoothDevice phone;
    private ShadowBluetoothSocket socket;

    @Before public void setup() throws Exception {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        shadowOf(adapter).setEnabled(true);
        phone = adapter.getRemoteDevice(PEER);
        shadowOf(phone).setBondState(BluetoothDevice.BOND_BONDED);
        BluetoothSocket link = phone.createRfcommSocketToServiceRecord(PhoneClockWire.SERVICE);
        socket = shadowOf(link);
        client = new BluetoothClockClient(new BluetoothClockClient.Listener() {
            public String currentPhone() { return current; }
            public boolean apply(long utc, long elapsed, String zone) {
                assertEquals("Europe/Moscow", zone);
                assertEquals(Looper.getMainLooper(), Looper.myLooper());
                applied = utc;
                return allow;
            }
            public void message(String text) { feedback.add(text); }
        });
    }

    @After public void cleanup() { client.close(); }

    private static void pump(BooleanSupplier ready) throws Exception {
        long stop = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!ready.getAsBoolean() && System.nanoTime() < stop) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }
        assertTrue("No Bluetooth clock event", ready.getAsBoolean());
    }

    private String outbound() throws Exception {
        InputStream out = socket.getOutputStreamSink();
        pump(() -> {
            try { return out.available() > 0; }
            catch (Exception notReady) { return false; }
        });
        return PhoneClockWire.read(out);
    }

    private String request() throws Exception {
        client.requestNow();
        String get = outbound();
        assertTrue(get.matches("WELT1 GET [a-f0-9]{32}"));
        return get.substring("WELT1 GET ".length());
    }

    private void respond(String nonce) throws Exception {
        PhoneClockWire.send(socket.getInputStreamFeeder(), "WELT1 TIME " + nonce + " " + UTC + " Europe/Moscow");
    }

    @Test public void successfulTimeIsAcknowledgedAndNotRequestedAgainOnMediaPoll() throws Exception {
        String nonce = request();
        respond(nonce);
        assertEquals("WELT1 OK " + nonce, outbound());
        pump(() -> !feedback.isEmpty());
        assertTrue(applied >= UTC && applied <= UTC + PhoneClockWire.MAX_RTT_MS / 2);
        client.updatePhone();
        assertEquals(0, socket.getOutputStreamSink().available());
    }

    @Test public void declinedSystemChangeHasOnlyAnErrorAcknowledgment() throws Exception {
        allow = false;
        String nonce = request();
        respond(nonce);
        assertEquals("WELT1 ERROR " + nonce, outbound());
        pump(() -> !feedback.isEmpty());
        assertTrue(feedback.get(0).contains("не подтвердило"));
    }

    @Test public void staleReplyDoesNotSetClock() throws Exception {
        String nonce = request();
        respond((nonce.charAt(0) == '0' ? "1" : "0") + nonce.substring(1));
        pump(() -> !feedback.isEmpty());
        assertEquals(0, applied);
    }

    @Test public void changeOfActivePhoneWhileAwaitingResponseDeclinesSample() throws Exception {
        String nonce = request();
        current = "";
        respond(nonce);
        assertEquals("WELT1 ERROR " + nonce, outbound());
        assertEquals(0, applied);
    }

    @Test public void unpairedPeerIsNotContactedEvenForManualRequest() throws Exception {
        shadowOf(phone).setBondState(BluetoothDevice.BOND_NONE);
        client.requestNow();
        pump(() -> !feedback.isEmpty());
        assertEquals(0, socket.getOutputStreamSink().available());
        assertEquals(0, applied);
    }
}
