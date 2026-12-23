package com.welt.launcher;

import java.io.IOException;
import java.util.Arrays;

/** Packet fixtures; no DNS, network, device time or clock changes. */
public final class SntpClockProbeTest {
    private static final long ERA_ROLLOVER_MS = 2085978496000L;
    private static final long SECONDS_2026 = 3970425600L;
    private static final long UNIX_2026_MS = (SECONDS_2026 - 2208988800L) * 1000;
    private static final byte[] REQUEST = new byte[48];
    private static int checks;

    public static void main(String[] args) throws Exception {
        for (int i = 40; i < REQUEST.length; i++) REQUEST[i] = (byte) (3 * i);
        byte[] packet = reply(SECONDS_2026, 0x40000000L, SECONDS_2026, 0x80000000L);
        DisplayClock.Reference sample = decode(packet, 350);
        check(sample.unixMillis == UNIX_2026_MS + 550);
        check(sample.elapsedMillis == 1350);
        // The caller's wall time is never sampled to calculate receive time; the echoed bytes are only a request ID.
        byte[] anotherRequest = REQUEST.clone(), anotherReply = packet.clone();
        Arrays.fill(anotherRequest, 40, 48, (byte) 0x87);
        System.arraycopy(anotherRequest, 40, anotherReply, 24, 8);
        check(SntpClockProbe.readReply(anotherReply, 48, anotherRequest, 0, 350, 3000).unixMillis == sample.unixMillis);
        byte[] rollover = reply(0xffffffffL, 0xf0000000L, 0, 0x10000000L);
        check(decode(rollover, 225).unixMillis == ERA_ROLLOVER_MS + 112);
        packet[0] = 0x5c; // NTPv3 server, leap indicator 1
        check(decode(packet, 250).unixMillis == UNIX_2026_MS + 500);
        check(decode(packet, 249).unixMillis == UNIX_2026_MS + 500); // millisecond quantization
        rejected(packet, 248);
        rejected(packet, 2400);
        rejected(packet, 3100);
        rejected(packet, -1);
        for (int flags : new int[]{0xe4, 0x14, 0x2c, 0x23, 0x25}) {
            byte[] altered = packet.clone();
            altered[0] = (byte) flags;
            rejected(altered, 350);
        }
        for (int stratum : new int[]{0, 16, 255}) {
            byte[] altered = packet.clone();
            altered[1] = (byte) stratum;
            rejected(altered, 350);
        }
        for (int i = 24; i < 32; i++) {
            byte[] altered = packet.clone();
            altered[i] ^= 1;
            rejected(altered, 350);
        }
        for (int i : new int[]{32, 40}) {
            byte[] zero = packet.clone();
            Arrays.fill(zero, i, i + 8, (byte) 0);
            rejected(zero, 350);
        }
        rejected(reply(SECONDS_2026 + 1, 0, SECONDS_2026, 0), 350);
        rejected(Arrays.copyOf(packet, 47), 350);
        System.out.println("SntpClockProbe: " + checks + " checks passed");
    }

    private static DisplayClock.Reference decode(byte[] packet, long elapsed) throws IOException {
        return SntpClockProbe.readReply(packet, packet.length, REQUEST, 1000, 1000 + elapsed, 3000);
    }

    private static void rejected(byte[] packet, long elapsed) {
        try {
            decode(packet, elapsed);
            throw new AssertionError("Invalid SNTP reply accepted");
        } catch (IOException expected) {
            checks++;
        }
    }

    private static byte[] reply(long receiveSec, long receiveFraction, long transmitSec, long transmitFraction) {
        byte[] bytes = new byte[48];
        bytes[0] = 0x24;
        bytes[1] = 2;
        System.arraycopy(REQUEST, 40, bytes, 24, 8);
        put(bytes, 32, receiveSec);
        put(bytes, 36, receiveFraction);
        put(bytes, 40, transmitSec);
        put(bytes, 44, transmitFraction);
        return bytes;
    }

    private static void put(byte[] data, int offset, long value) {
        for (int i = 0; i < 4; i++) data[offset + i] = (byte) (value >>> (24 - i * 8));
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Unexpected SNTP reference");
        checks++;
    }
}
