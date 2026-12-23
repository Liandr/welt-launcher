package com.welt.launcher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** The service feeds the current nFore HFP/A2DP address on the main thread. */
final class BluetoothClockClient {
    interface Listener {
        String currentPhone();
        boolean apply(long utcAtReceipt, long receivedElapsed, String zone);
        void message(String text);
    }

    private static final long[] RETRY_MS = {10000L, 60000L, 300000L, 900000L};
    private static final String NO_REPLY = Lang.key("Телефон не ответил. Проверьте подключение и передачу времени в приложении «Часы WELT» на телефоне.");
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor();
    private final SecureRandom random = new SecureRandom();
    private String phone = "";
    private boolean closed, synced;
    private int failures;
    private long nextTry;
    private Attempt attempt;

    BluetoothClockClient(Listener listener) { this.listener = listener; }

    void updatePhone() { update(false); }

    void requestNow() { update(true); }

    private void update(boolean manual) {
        if (closed) return;
        String current = listener.currentPhone();
        if (!phone.equals(current)) {
            if (attempt != null) {
                if (attempt.manual) listener.message(Lang.t("Подключённый телефон изменился. Повторите синхронизацию."));
                attempt.cancel();
                attempt = null;
            }
            phone = current;
            synced = false;
            failures = 0;
            nextTry = 0L;
        }
        if (phone.isEmpty()) {
            if (manual) listener.message(Lang.t("Для синхронизации подключите телефон к Bluetooth ГУ."));
            return;
        }
        if (attempt != null) {
            if (manual) attempt.manual = true;
            return;
        }
        if (!manual && (synced || SystemClock.elapsedRealtime() < nextTry)) return;
        attempt = new Attempt(phone, manual);
        io.execute(attempt);
    }

    private void finished(Attempt ending, boolean applied, String message) {
        if (attempt != ending || closed) return;
        attempt = null;
        if (applied) {
            synced = true;
            failures = 0;
        } else {
            nextTry = SystemClock.elapsedRealtime() + RETRY_MS[Math.min(failures, RETRY_MS.length - 1)];
            if (failures < RETRY_MS.length) failures++;
        }
        if (ending.manual) listener.message(message);
    }

    void close() {
        closed = true;
        if (attempt != null) attempt.cancel();
        attempt = null;
        io.shutdownNow();
        deadlines.shutdown();
    }

    private final class Attempt implements Runnable {
        final String address;
        boolean manual;
        volatile boolean cancelled;
        private BluetoothSocket socket;

        Attempt(String address, boolean manual) { this.address = address; this.manual = manual; }

        void cancel() {
            cancelled = true;
            deadlines.execute(new Runnable() {
                @Override public void run() { closeSocket(); }
            });
        }

        private ScheduledFuture<?> timeout(long millis) {
            return deadlines.schedule(new Runnable() {
                @Override public void run() {
                    cancelled = true;
                    closeSocket();
                }
            }, millis, TimeUnit.MILLISECONDS);
        }

        private synchronized void attach(BluetoothSocket link) throws IOException {
            if (cancelled) {
                link.close();
                throw new IOException("Phone disconnected");
            }
            socket = link;
        }

        private void closeSocket() {
            BluetoothSocket link;
            synchronized (this) { link = socket; socket = null; }
            if (link != null) try { link.close(); } catch (IOException ignored) { }
        }

        @Override public void run() {
            boolean applied = false;
            String message = Lang.t(NO_REPLY);
            ScheduledFuture<?> limit = null;
            try {
                BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                if (adapter == null || !adapter.isEnabled() || cancelled) return;
                BluetoothDevice peer = adapter.getRemoteDevice(address);
                if (peer.getBondState() != BluetoothDevice.BOND_BONDED) return;
                BluetoothSocket link = peer.createRfcommSocketToServiceRecord(PhoneClockWire.SERVICE);
                attach(link);
                limit = timeout(12000L);
                link.connect();
                limit.cancel(false);
                // Includes the reply, main-thread time check, and acknowledgment.
                limit = timeout(PhoneClockWire.MAX_RTT_MS + 3000L);
                OutputStream out = link.getOutputStream();
                String nonce = PhoneClockWire.challenge(random);
                long sent = SystemClock.elapsedRealtime();
                PhoneClockWire.send(out, "WELT1 GET " + nonce);
                String line = PhoneClockWire.read(new BufferedInputStream(link.getInputStream()));
                long received = SystemClock.elapsedRealtime();
                PhoneClockWire.Sample sample = PhoneClockWire.parse(line, nonce, received - sent);
                if (cancelled || peer.getBondState() != BluetoothDevice.BOND_BONDED) return;
                applied = applyOnMain(sample, received);
                message = applied ? Lang.t("Часы ГУ синхронизированы с телефоном.")
                        : Lang.t("ГУ не подтвердило установку времени с телефона.");
                PhoneClockWire.send(out, "WELT1 " + (applied ? "OK " : "ERROR ") + nonce);
            } catch (Exception unavailable) {
                // The next vendor poll retries with backoff. Only a manual request displays a message.
            } finally {
                if (limit != null) limit.cancel(false);
                closeSocket();
                final boolean success = applied;
                final String result = message;
                main.post(new Runnable() {
                    @Override public void run() { finished(Attempt.this, success, result); }
                });
            }
        }

        private boolean applyOnMain(final PhoneClockWire.Sample sample, final long received) throws Exception {
            FutureTask<Boolean> change = new FutureTask<Boolean>(new Callable<Boolean>() {
                @Override public Boolean call() {
                    return !cancelled && !closed && attempt == Attempt.this
                            && address.equals(listener.currentPhone())
                            && SystemClock.elapsedRealtime() - received <= PhoneClockWire.MAX_RTT_MS
                            && listener.apply(sample.utcAtReceipt, received, sample.zone);
                }
            });
            main.post(change);
            try { return change.get(PhoneClockWire.MAX_RTT_MS, TimeUnit.MILLISECONDS); }
            finally { change.cancel(false); }
        }
    }
}
