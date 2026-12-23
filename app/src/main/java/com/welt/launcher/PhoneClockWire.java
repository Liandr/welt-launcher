package com.welt.launcher;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.UUID;

/** One challenge and one response on an authenticated RFCOMM connection. */
final class PhoneClockWire {
    static final UUID SERVICE = UUID.fromString("4455f648-263c-4c10-bf2a-673a5cf816bf");
    static final long MAX_RTT_MS = 5000L;
    private static final int MAX_LINE = 160;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    static final class Sample {
        final long utcAtReceipt;
        final String zone;

        Sample(long utcAtReceipt, String zone) {
            this.utcAtReceipt = utcAtReceipt;
            this.zone = zone;
        }
    }

    static String challenge(SecureRandom random) {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            result[2 * i] = HEX[(bytes[i] & 255) >>> 4];
            result[2 * i + 1] = HEX[bytes[i] & 15];
        }
        return new String(result);
    }

    static void send(OutputStream out, String line) throws IOException {
        out.write((line + "\n").getBytes("US-ASCII"));
        out.flush();
    }

    static String read(InputStream input) throws IOException {
        StringBuilder text = new StringBuilder();
        for (;;) {
            int b = input.read();
            if (b < 0) throw new EOFException("Incomplete Bluetooth time frame");
            if (b == '\n') return text.toString();
            if (text.length() == MAX_LINE || b < 32 || b > 126) throw new IOException("Invalid Bluetooth time frame");
            text.append((char) b);
        }
    }

    static Sample parse(String reply, String nonce, long rttMillis) throws IOException {
        String[] parts = reply.split(" ", -1);
        if (rttMillis < 0 || rttMillis > MAX_RTT_MS || parts.length != 5
                || !"WELT1".equals(parts[0]) || !"TIME".equals(parts[1]) || !nonce.equals(parts[2])
                || !parts[3].matches("[0-9]{13}") || !parts[4].matches("[A-Za-z0-9_+./-]{1,64}"))
            throw new IOException("Invalid or stale Bluetooth time response");
        long utc = Long.parseLong(parts[3]);
        return new Sample(utc + rttMillis / 2L, parts[4]);
    }

    private PhoneClockWire() { }
}
