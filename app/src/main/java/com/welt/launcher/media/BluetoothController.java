package com.welt.launcher.media;

import com.welt.launcher.Lang;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.Xml;
import com.welt.launcher.LauncherEdition;
import java.io.File;
import java.io.FileInputStream;
import java.util.Locale;
import org.xmlpull.v1.XmlPullParser;

/**
 * Uses the head unit's nFore/YFTech sink, not Android's phone-side A2DP source API.
 * All synchronous Binder transactions run on one worker. The listener runs on the main thread.
 */
public final class BluetoothController {
    public interface Listener { void onMediaState(MediaState state); }

    private final Context context;
    private final Listener listener;
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final VendorBluetoothApi api = new VendorBluetoothApi();
    private final AutoPlaybackPolicy policy = new AutoPlaybackPolicy(SystemClock.elapsedRealtime());
    /** Second edition only: the first edition keeps the stock behaviour of its releases. */
    private final boolean extended;
    private final PlaybackInference inference = new PlaybackInference();
    private final ClusterWidgetPolicy clusterPolicy = new ClusterWidgetPolicy();
    private final VendorAudioSource audioSource = new VendorAudioSource();
    private final ProjectionMediaControl projection;
    private final ProjectionNowPlaying nowPlaying;
    private final ProjectionPlayback projected = new ProjectionPlayback();
    private final AudioProgramWake audioProgram;
    private final SteeringMediaKeys steeringKeys = new SteeringMediaKeys(new SteeringMediaKeys.Listener() {
        public void onMediaKey(final int keyCode) {
            submit(new Runnable() { public void run() { forwardSteeringKey(keyCode); }});
        }
    });
    private long lastSteeringKeyAt = -10000L;
    private HandlerThread thread;
    private Handler worker;
    private final Object pollLock = new Object();
    private volatile boolean started;
    private volatile MediaState latest;
    private volatile String connectedPhoneAddress = "";
    private volatile boolean autoPlay;
    private volatile boolean autoConnect;
    private boolean automationAllowed = true;
    private boolean ignitionKnown;
    private boolean ignitionOn;
    private int enableAttempts;
    private long lastEnableAt = -10000L;
    private long lastControlAt = -10000L;
    private long lastMetadataAt = -10000L;
    private long explicitConnectUntil;
    private long noticeUntil;
    private String notice = "";
    private String cachedAddress = "", phoneName = "";
    private Bundle metadata;
    private boolean importedStock;
    private volatile int generation;
    private int operationGeneration;

    public BluetoothController(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        extended = LauncherEdition.isV2(context);
        projection = new ProjectionMediaControl(context);
        nowPlaying = new ProjectionNowPlaying(context);
        audioProgram = new AudioProgramWake(context);
        preferences = context.getSharedPreferences("welt_media", Context.MODE_PRIVATE);
        autoPlay = preferences.getBoolean("auto_play", true);
        autoConnect = preferences.getBoolean("auto_connect", true);
        policy.setEnabled(autoPlay);
        policy.setAutoConnectEnabled(autoConnect);
    }

    public synchronized void start() {
        if (started) return;
        started = true;
        final int startedGeneration = ++generation;
        thread = new HandlerThread("WeltBluetooth");
        thread.start();
        worker = new Handler(thread.getLooper());
        final Handler startedWorker = worker;
        startedWorker.post(new Runnable() {
            private boolean initialized;
            public void run() {
                if (!isCurrent(startedGeneration)) return;
                long delay = 1800L;
                synchronized (pollLock) {
                    if (!isCurrent(startedGeneration)) return;
                    operationGeneration = startedGeneration;
                    if (!initialized) {
                        policy.setEnabled(autoPlay && automationAllowed);
                        policy.setAutoConnectEnabled(autoConnect && automationAllowed);
                        initialized = true;
                    }
                    try {
                        if (!api.available()) {
                            publishUnavailable(Lang.t("Служба Bluetooth недоступна")); delay = 5000L;
                        } else {
                            readAndAutomate();
                        }
                    } catch (Exception e) { failed(e); delay = 5000L; }
                }
                if (isCurrent(startedGeneration)) startedWorker.postDelayed(this, delay);
            }
        });
    }

    public synchronized void stop() {
        started = false;
        connectedPhoneAddress = "";
        generation++;
        if (worker != null) worker.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        worker = null;
        thread = null;
        main.removeCallbacksAndMessages(null);
        // Binder calls to the input service; never from the caller's (main) thread.
        if (extended) new Thread(new Runnable() { public void run() {
            steeringKeys.release();
            nowPlaying.release();
        }}, "WeltMediaKeysRelease").start();
    }

    public MediaState getState() { return latest; }
    /** Live HFP/A2DP peer. A remembered pairing alone does not establish a connection. */
    public String getConnectedPhoneAddress() { return started ? connectedPhoneAddress : ""; }
    public boolean isAutoPlay() { return autoPlay; }
    public boolean isAutoConnect() { return autoConnect; }

    public void setAutoPlay(final boolean enabled) {
        autoPlay = enabled;
        preferences.edit().putBoolean("auto_play", enabled).apply();
        submit(new Runnable() { public void run() {
            policy.setEnabled(enabled && automationAllowed);
        }});
    }

    public void setAutoConnect(final boolean enabled) {
        autoConnect = enabled;
        preferences.edit().putBoolean("auto_connect", enabled).apply();
        submit(new Runnable() { public void run() {
            policy.setAutoConnectEnabled(enabled && automationAllowed);
        }});
    }

    /** Convenience preference for callers wanting one switch for all automatic behavior. */
    public void setAutomatic(boolean enabled) { setAutoPlay(enabled); setAutoConnect(enabled); }
    public boolean isAutomatic() { return autoPlay && autoConnect; }

    public String getPreferredPhone() { return preferences.getString("last_phone", ""); }

    /** Optional provisioning entry. Never chooses an arbitrary bonded phone. */
    public void setPreferredPhone(String address) {
        String normalized = normalizeAddress(address);
        if (normalized.length() == 0) throw new IllegalArgumentException("Invalid Bluetooth address");
        preferences.edit().putString("last_phone", normalized).apply();
        submit(new Runnable() { public void run() { policy.reset(SystemClock.elapsedRealtime()); }});
    }

    /** Pass only known vehicle power transitions. Sleep/wake of an activity is not ignition. */
    public void onIgnitionChanged(final boolean on) {
        submit(new Runnable() { public void run() {
            if (ignitionKnown && ignitionOn == on) return;
            boolean newIgnition = ignitionKnown && !ignitionOn && on;
            ignitionKnown = true;
            ignitionOn = on;
            automationAllowed = on;
            if (!on) explicitConnectUntil = 0L;
            policy.setEnabled(autoPlay && on);
            policy.setAutoConnectEnabled(autoConnect && on);
            if (on) {
                policy.reset(SystemClock.elapsedRealtime());
                enableAttempts = 0;
                if (newIgnition)
                    preferences.edit().remove("manual_address").remove("manual_elapsed").apply();
            }
        }});
    }

    /** Short press connects/repairs audio profiles; it never disconnects a working phone. */
    public void connectLastPhone() {
        submit(new Runnable() { public void run() {
            try {
                if (!api.available()) { message(Lang.t("Служба Bluetooth недоступна")); return; }
                policy.reset(SystemClock.elapsedRealtime());
                explicitConnectUntil = SystemClock.elapsedRealtime() + 90000L;
                enableAttempts = 0;
                if (api.state(1) == 10) { api.enable(); message(Lang.t("Включение Bluetooth…")); return; }
                connect(true);
            } catch (Exception e) { failed(e); }
        }});
    }

    public void previous() { control(137); }
    public void next() { control(136); }
    public void togglePlayback() {
        submit(new Runnable() { public void run() {
            MediaState state = latest;
            sendControl(state != null && state.playing ? 133 : 134);
        }});
    }

    private void control(final int action) {
        submit(new Runnable() { public void run() { sendControl(action); }});
    }

    private void sendControl(int action) {
        policy.userControlled();
        try {
            // Every AVRCP command claims the Bluetooth source. While Android Auto has the audio,
            // the same command goes to the phone through the projection instead.
            boolean throughProjection = extended && MediaKeyRoute.projectionOwnsAudio(
                    audioSource.sourcePackage(), projection.target());
            boolean bluetooth = api.available();
            if (!throughProjection && (!bluetooth || api.state(49) != 2 || api.state(65) != 2)) {
                message(Lang.t("Сначала подключите телефон")); return;
            }
            long now = SystemClock.elapsedRealtime();
            // Firmware coalesces AVRCP requests within one second. Do not flood its queue.
            if (now - lastControlAt < 1100L) return;
            if (action == 133) {
                preferences.edit().putString("manual_address", cachedAddress)
                        .putLong("manual_elapsed", now).apply();
            } else if (action == 134) {
                preferences.edit().remove("manual_address").remove("manual_elapsed").apply();
                if (bluetooth && api.callActive()) { message(Lang.t("Музыка после завершения звонка")); return; }
            }
            lastControlAt = now;
            // What the last reading found: without the Bluetooth link "playing" is only the receiver's word.
            MediaState shown = latest;
            String command = MediaKeyRoute.playerCommand(action, shown != null && shown.connected);
            boolean accepted = throughProjection ? projection.send(command) : api.action(action, null);
            if (throughProjection) Log.i("WeltMedia", "Player command " + command + " sent to the projection");
            if (!accepted) message(Lang.t("Телефон не принял команду"));
            else if (extended && (action == 133 || action == 134)) {
                inference.commanded(action == 134, now);
                if (throughProjection) projected.commanded(action == 134, now);
            }
            lastMetadataAt = -10000L;
        } catch (Exception e) { failed(e); }
    }

    /**
     * A media key of the steering wheel. The stock handlers answer while Bluetooth, the stock player or the radio
     * is the source; during Android Auto none of them does, and the key is passed to the projection.
     */
    private void forwardSteeringKey(int keyCode) {
        String command = MediaKeyRoute.command(keyCode);
        if (command == null || !LauncherEdition.ownsAutomation(context)) return;
        String target = projection.target(), source = audioSource.source(), sourcePackage = audioSource.sourcePackage();
        boolean forward = MediaKeyRoute.keyBelongsToProjection(source, sourcePackage, target);
        // One line per press of the driver: enough to see in the car who was expected to answer.
        Log.i("WeltMedia", "Steering key " + keyCode + ": source=" + source + " player=" + sourcePackage
                + (forward ? " -> " + command + " to " + target : " -> left to the stock handler"));
        if (!forward) return;
        long now = SystemClock.elapsedRealtime();
        // One press arrives once; the stock Bluetooth handler drops repeats within half a second as well.
        if (now - lastSteeringKeyAt < 500L) return;
        lastSteeringKeyAt = now;
        if (!projection.send(command)) return;
        MediaState state = latest;
        boolean toggle = "togglepause".equals(command);
        if (toggle || "play".equals(command) || "pause".equals(command)) {
            boolean play = toggle ? state == null || !state.playing : "play".equals(command);
            inference.commanded(play, now);
            projected.commanded(play, now);
        }
        lastMetadataAt = -10000L;
    }

    /** Same action used by the supplied BtPhone's native 'connect Bluetooth' button. */
    public boolean openPairing() {
        try {
            Intent intent = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Exception first) {
            try {
                Intent stock = context.getPackageManager().getLaunchIntentForPackage("com.yftech.btphone");
                if (stock != null) {
                    stock.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(stock);
                    return true;
                }
            } catch (Exception ignored) { Log.w("WeltBluetooth", "Native Bluetooth UI unavailable"); }
            return false;
        }
    }

    private synchronized void submit(Runnable task) {
        if (!started || worker == null) return;
        final Runnable submittedTask = task;
        final int submittedGeneration = generation;
        worker.post(new Runnable() { public void run() {
            synchronized (pollLock) {
                if (isCurrent(submittedGeneration)) {
                    operationGeneration = submittedGeneration;
                    submittedTask.run();
                }
            }
        }});
    }

    private boolean isCurrent(int expectedGeneration) {
        return started && generation == expectedGeneration;
    }

    private void readAndAutomate() throws Exception {
        long now = SystemClock.elapsedRealtime();
        int radio = api.state(1);
        int a2dp = api.state(49), avrcp = api.state(65), hfp = api.state(21);
        boolean connected = a2dp == 2 && avrcp == 2;
        boolean connecting = a2dp == 1 || avrcp == 1 || hfp == 1;
        String address = normalizeAddress(api.info(a2dp == 2 ? 49 : hfp == 2 ? 17 : 65));
        if (address.length() > 0 && (a2dp == 2 || hfp == 2 || avrcp == 2)) {
            if (!address.equals(getPreferredPhone()))
                preferences.edit().putString("last_phone", address).apply();
        }
        if (!address.equals(cachedAddress)) {
            cachedAddress = address;
            phoneName = address.length() == 0 ? "" : clean(api.name(address));
            metadata = null;
            lastMetadataAt = -10000L;
        }
        if (!connected) metadata = null;
        boolean fresh = false;
        if (connected && now - lastMetadataAt >= 2400L) {
            metadata = api.metadata();
            lastMetadataAt = now;
            fresh = metadata != null;
        }
        int playback = metadata == null ? -1 : metadata.getInt("playState", -1);
        if (!connected) inference.reset();
        else if (fresh && extended) {
            inference.report(playback);
            inference.sample(string("title") + '\n' + string("artist"), number("curPostionTime"), now);
        }
        // The sink says "paused" while Android Auto carries the audio; the advancing position says otherwise.
        boolean moving = extended ? inference.moving(connected, playback, now) : connected && playback == 1;
        boolean playing = extended ? inference.playing(connected, playback, now) : moving;
        boolean call = api.callActive();
        policy.observe(connected, moving, now);
        String manualAddress = preferences.getString("manual_address", "");
        long manualElapsed = preferences.getLong("manual_elapsed", -1L);
        if (connected && address.equals(manualAddress) && manualElapsed >= 0L && now >= manualElapsed)
            policy.userControlled();
        if (!connected && a2dp == 0 && hfp == 0 && manualAddress.length() > 0)
            preferences.edit().remove("manual_address").remove("manual_elapsed").apply();

        if (!importedStock && getPreferredPhone().length() == 0) {
            importedStock = true;
            importStockLastPhone();
        }
        if (!isCurrent(operationGeneration)) return;
        boolean ownsAutomation = LauncherEdition.ownsAutomation(context);
        policy.setEnabled(autoPlay && automationAllowed && ownsAutomation);
        boolean connectWanted = (autoConnect && automationAllowed && ownsAutomation) || now < explicitConnectUntil;
        policy.setAutoConnectEnabled(connectWanted);
        if (connected) explicitConnectUntil = 0L;
        if (extended && ownsAutomation) {
            steeringKeys.ensure();
            followInCluster(connected, playback == 1, call, now);
        }
        if (connectWanted && radio == 10 && enableAttempts < 3
                && now - lastEnableAt >= 10000L) {
            api.enable(); lastEnableAt = now; enableAttempts++;
        }
        boolean hasAddress = getPreferredPhone().length() > 0;
        if (radio == 12 && policy.shouldConnect(hasAddress, connecting, now)) {
            policy.connectAttempted(now); connect(false);
        }
        if (policy.shouldPlay(call, playback >= 0 && playback <= 4, now)) {
            policy.playAttempted(now);
            lastControlAt = now;
            // Same rule as for the buttons: do not take the audio source away from Android Auto.
            if (extended && MediaKeyRoute.projectionOwnsAudio(audioSource.sourcePackage(), projection.target()))
                projection.send("play");
            else if (!api.action(134, null)) message(Lang.t("Запуск ожидает аудиофокус"));
        }
        ProjectionPlayback.Shown track = projectedTrack(connected, now);
        if (track != null) {
            String status = call ? Lang.t("Телефонный разговор") : noticeUntil > now ? notice
                    : track.hasTrack ? "Android Auto" : Lang.t("Open HeadUnit не передаёт трек");
            publish(new MediaState(true, false, connecting, playback, track.playing, call,
                    track.title, track.artist, track.album, phoneName, track.positionMs, track.durationMs,
                    now, status, true), hfp == 2 || a2dp == 2 ? address : "");
            return;
        }
        String status = call ? Lang.t("Телефонный разговор") : connected ? Lang.t("Bluetooth подключён")
                : radio == 10 ? Lang.t("Bluetooth выключен") : connecting ? Lang.t("Подключение к телефону…")
                : hasAddress ? Lang.t("Телефон не подключён") : Lang.t("Удерживайте Bluetooth для выбора телефона");
        if (noticeUntil > now) status = notice;
        publish(new MediaState(true, connected, connecting, playback, playing, call,
                string("title"), string("artist"), string("album"), phoneName,
                number("curPostionTime"), number("totalTime"), now, status),
                hfp == 2 || a2dp == 2 ? address : "");
    }

    /**
     * The phone's track as Android Auto tells it, while the projection is the head unit's source and the head
     * unit's own Bluetooth has no link to the phone: then the vendor sink knows nothing about the music.
     * Null in every other case, and when the receiver's media session cannot be read.
     */
    private ProjectionPlayback.Shown projectedTrack(boolean bluetoothLinked, long now) {
        String target = extended && !bluetoothLinked ? projection.target() : "";
        boolean carries = target.length() > 0
                && MediaKeyRoute.projectionOwnsAudio(audioSource.sourcePackage(), target);
        ProjectionPlayback.Reading reading = nowPlaying.read(carries ? target : "", worker);
        if (reading == null) {
            projected.reset();
            return null;
        }
        return projected.show(reading, now);
    }

    /**
     * The instrument cluster's media card is drawn by the player service of the Weltmeister Audio program, which
     * runs only after that program was opened. While Bluetooth music plays, see that it runs: {@link ClusterWidgetPolicy}.
     */
    private void followInCluster(boolean connected, boolean streaming, boolean call, long now) {
        String source = audioSource.source();
        boolean bluetoothOwnsAudio = source == null ? streaming : MediaKeyRoute.BLUETOOTH_SOURCE.equals(source);
        if (!clusterPolicy.observe(connected, streaming, bluetoothOwnsAudio, call, now)) return;
        boolean running = audioProgram.running();
        if (!clusterPolicy.looked(running)) {
            if (!running) Log.w("WeltBluetooth", "Player service of Weltmeister Audio does not start: no cluster card");
            return;
        }
        if (audioProgram.wake()) {
            Log.i("WeltBluetooth", "Player service of Weltmeister Audio woken for the cluster card");
        } else {
            clusterPolicy.unavailable();
            Log.i("WeltBluetooth", "Weltmeister Audio is not installed: no cluster card");
        }
    }

    private void connect(boolean explicit) throws Exception {
        int a2dp = api.state(49), avrcp = api.state(65), hfp = api.state(21);
        if (a2dp == 2 && avrcp == 2) { message(Lang.t("Bluetooth подключён")); return; }
        String current = normalizeAddress(api.info(a2dp == 2 ? 49 : 17));
        if (current.length() > 0 && (a2dp == 2 || hfp == 2)) {
            // req7 first disconnects ALL profiles. Repair individual profiles instead.
            if (a2dp != 2 && a2dp != 1) api.action(97, current);
            else if (a2dp == 2 && avrcp != 2 && avrcp != 1) api.action(129, current);
            message(Lang.t("Подключение аудио…"));
            return;
        }
        String address = getPreferredPhone();
        if (address.length() == 0) {
            importStockLastPhone(); address = getPreferredPhone();
        }
        if (address.length() == 0) {
            if (explicit) message(Lang.t("Удерживайте Bluetooth для выбора телефона"));
            return;
        }
        if (a2dp == 1 || avrcp == 1 || hfp == 1) return;
        // Vendor BT_BOND_BONDED == 2. Do not revive an intentionally unpaired phone.
        if (api.bondState(address) != 2) {
            message(Lang.t("Выберите сопряжённый телефон в Bluetooth")); return;
        }
        if (api.action(7, address)) message(Lang.t("Подключение к телефону…"));
        else message(Lang.t("Повтор подключения к телефону…"));
    }

    private void importStockLastPhone() {
        // Read only if the installation already has access; never chmod, root, or copy private data.
        String[] paths = {
            "/data/data/com.nforetek.bt/shared_prefs/nFore_Service.xml",
            "/data/user/0/com.nforetek.bt/shared_prefs/nFore_Service.xml",
            "/data/data/com.yftech.btservice/shared_prefs/BtService.xml"
        };
        for (String path : paths) {
            File file = new File(path);
            if (!file.canRead() || file.length() > 65536L) continue;
            FileInputStream input = null;
            try {
                input = new FileInputStream(file);
                XmlPullParser parser = Xml.newPullParser();
                parser.setInput(input, "UTF-8");
                for (int event = parser.getEventType(); event != XmlPullParser.END_DOCUMENT;
                        event = parser.next()) {
                    if (event == XmlPullParser.START_TAG && "string".equals(parser.getName())
                            && "auto_connect_address".equals(parser.getAttributeValue(null, "name"))) {
                        String address = normalizeAddress(parser.nextText());
                        if (address.length() > 0) {
                            preferences.edit().putString("last_phone", address).apply(); return;
                        }
                    }
                }
            } catch (Exception ignored) { /* Private stock preferences are optional. */ }
            finally { if (input != null) try { input.close(); } catch (Exception ignored) { } }
        }
    }

    private String string(String key) { return metadata == null ? "" : clean(metadata.getString(key)); }
    private long number(String key) { return metadata == null ? 0L : Math.max(0L, metadata.getLong(key, 0L)); }
    private static String clean(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.startsWith("正在") || trimmed.startsWith("加载") ? "" : trimmed;
    }

    public static String normalizeAddress(String address) {
        if (address == null) return "";
        String normalized = address.trim().toUpperCase(Locale.US);
        return normalized.matches("([0-9A-F]{2}:){5}[0-9A-F]{2}")
                && !"00:00:00:00:00:00".equals(normalized) ? normalized : "";
    }

    private void message(String text) {
        notice = text; noticeUntil = SystemClock.elapsedRealtime() + 5000L;
    }

    private void failed(Exception error) {
        Log.w("WeltBluetooth", "Vendor Bluetooth unavailable: " + error.getClass().getSimpleName());
        api.clear(); metadata = null;
        publishUnavailable(error instanceof SecurityException ? Lang.t("Нет доступа к штатному Bluetooth")
                : Lang.t("Служба Bluetooth недоступна"));
    }

    private void publishUnavailable(String status) {
        publish(new MediaState(false, false, false, -1, false, "", "", "", "", 0L, 0L,
                SystemClock.elapsedRealtime(), status), "");
    }

    private void publish(final MediaState state, String phoneAddress) {
        final int expectedGeneration = operationGeneration;
        if (!isCurrent(expectedGeneration)) return;
        latest = state;
        connectedPhoneAddress = phoneAddress;
        main.post(new Runnable() { public void run() {
            if (started && generation == expectedGeneration && listener != null)
                listener.onMediaState(state);
        }});
    }
}
