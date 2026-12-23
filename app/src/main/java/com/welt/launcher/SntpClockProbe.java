package com.welt.launcher;

import android.os.SystemClock;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.security.SecureRandom;

/** A read-only SNTP sample anchored to elapsedRealtime so a simultaneous system clock set is harmless. */
final class SntpClockProbe {
    private static final int NTP_PORT = 123;
    private static final int HEADER_BYTES = 48;
    private static final long NTP_UNIX_EPOCH_SECONDS = 2208988800L;
    private static final long ERA_SECONDS = 1L << 32;
    // Limit one-way uncertainty to about a second for the launcher's five-second agreement check.
    private static final int MAX_NETWORK_DELAY_MS = 2000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private SntpClockProbe() { }

    static DisplayClock.Reference query(String server, int timeoutMillis) throws IOException {
        if (server == null || server.trim().isEmpty() || timeoutMillis <= 0)
            throw new IOException("Missing SNTP server or timeout");
        try (DatagramSocket socket = new DatagramSocket()) {
            InetAddress address = InetAddress.getByName(server);
            socket.connect(address, NTP_PORT); // Only datagrams from this address and port can be received.
            socket.setSoTimeout(timeoutMillis);
            byte[] request = new byte[HEADER_BYTES];
            request[0] = 0x23; // NTPv4, client
            int submillisecond = RANDOM.nextInt((int) (ERA_SECONDS / 1000));
            long wallMillis = System.currentTimeMillis();
            long seconds = wallMillis / 1000;
            long millis = wallMillis % 1000;
            if (millis < 0) { seconds--; millis += 1000; }
            putWord(request, 40, seconds + NTP_UNIX_EPOCH_SECONDS);
            putWord(request, 44, millis * ERA_SECONDS / 1000 + submillisecond);
            byte[] reply = new byte[512];
            DatagramPacket incoming = new DatagramPacket(reply, reply.length);
            DatagramPacket outgoing = new DatagramPacket(request, request.length, address, NTP_PORT);
            long sent = SystemClock.elapsedRealtime();
            socket.send(outgoing);
            socket.receive(incoming);
            return readReply(reply, incoming.getLength(), request, sent, SystemClock.elapsedRealtime(), timeoutMillis);
        } catch (SecurityException denied) {
            throw new IOException("SNTP socket unavailable", denied);
        }
    }

    static DisplayClock.Reference readReply(byte[] reply, int length, byte[] request, long sent, long received,
                                            int timeoutMillis) throws IOException {
        if (length < HEADER_BYTES || length > reply.length || request.length < HEADER_BYTES)
            throw new IOException("Incomplete SNTP header");
        int leap = (reply[0] & 0xc0) >>> 6;
        int version = (reply[0] >>> 3) & 7;
        int mode = reply[0] & 7;
        int stratum = reply[1] & 0xff;
        if (leap == 3 || (version != 3 && version != 4) || mode != 4 || stratum < 1 || stratum > 15)
            throw new IOException("SNTP peer did not return synchronized server time");
        for (int i = 0; i < 8; i++) {
            if (reply[24 + i] != request[40 + i]) throw new IOException("Unmatched SNTP originate timestamp");
        }
        long t2 = readUnixMillis(reply, 32);
        long t3 = readUnixMillis(reply, 40);
        long elapsed = received - sent;
        long processing = t3 - t2;
        if (sent < 0 || elapsed < 0 || elapsed > timeoutMillis || processing < 0 || processing > elapsed + 1)
            throw new IOException("Inconsistent SNTP timestamps");
        long networkDelay = Math.max(0, elapsed - processing);
        if (networkDelay > MAX_NETWORK_DELAY_MS) throw new IOException("Excessive SNTP delay");
        return new DisplayClock.Reference(t3 + networkDelay / 2, received);
    }

    private static long readUnixMillis(byte[] data, int offset) throws IOException {
        long seconds = word(data, offset), fraction = word(data, offset + 4);
        if (seconds == 0 && fraction == 0) throw new IOException("Missing SNTP timestamp");
        // Select the 1968–2104 era window, including the 2036 rollover, independently of the MCU's date.
        if (seconds < ERA_SECONDS / 2) seconds += ERA_SECONDS;
        return (seconds - NTP_UNIX_EPOCH_SECONDS) * 1000 + (fraction * 1000 >>> 32);
    }

    private static long word(byte[] data, int offset) {
        long value = 0;
        for (int i = 0; i < 4; i++) value = (value << 8) | (data[offset + i] & 0xff);
        return value;
    }

    private static void putWord(byte[] data, int offset, long value) {
        for (int i = 3; i >= 0; i--) {
            data[offset + i] = (byte) value;
            value >>>= 8;
        }
    }
}
