package com.welt.launcher;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;

public final class PhoneClockWireTest {
    private static final String NONCE = "0123456789abcdef0123456789abcdef";
    private static final String FRAME = "WELT1 TIME " + NONCE + " 1796331773000 Europe/Moscow";
    private static int checks;

    private static void check(boolean ok) {
        checks++;
        if (!ok) throw new AssertionError("Bluetooth clock assertion " + checks);
    }

    private static String read(String line) throws IOException {
        return PhoneClockWire.read(new ByteArrayInputStream(line.getBytes("UTF-8")));
    }

    private static void reject(String line, long elapsed) throws Exception {
        try {
            PhoneClockWire.parse(read(line), NONCE, elapsed);
            throw new AssertionError("Accepted invalid frame");
        } catch (IOException expected) { checks++; }
    }

    public static void main(String[] args) throws Exception {
        String first = PhoneClockWire.challenge(new SecureRandom());
        check(first.matches("[a-f0-9]{32}") && !first.equals(PhoneClockWire.challenge(new SecureRandom())));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PhoneClockWire.send(out, "WELT1 GET " + NONCE);
        check(out.toString("US-ASCII").equals("WELT1 GET " + NONCE + "\n"));
        PhoneClockWire.Sample sample = PhoneClockWire.parse(read(FRAME + "\n"), NONCE, 248);
        check(sample.utcAtReceipt == 1796331773124L && "Europe/Moscow".equals(sample.zone));
        check(PhoneClockWire.parse(FRAME, NONCE, 5000).utcAtReceipt == 1796331775500L);
        reject(FRAME + "\n", 5001);
        reject(FRAME + "\n", -1);
        reject(FRAME.replace(NONCE, first) + "\n", 0);
        reject(FRAME, 0);
        reject(FRAME + "\r\n", 0);
        reject(FRAME + " EXTRA\n", 0);
        reject(FRAME.replace("TIME", "OK") + "\n", 0);
        reject(FRAME.replace("1796331773000", "9999999999999999999999") + "\n", 0);
        reject(FRAME.replace("Europe/Moscow", "Europe/Москва") + "\n", 0);
        reject(new String(new char[161]).replace('\0', 'a') + "\n", 0);
        System.out.println("PhoneClockWire: " + checks + " checks passed");
    }
}
