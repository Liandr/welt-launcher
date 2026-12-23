package com.welt.launcher;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Explicit OEM display, network and debug actions. Construction performs no Binder work. */
public final class SystemControls {
    public interface Callback<T> { void onResult(T value, String error); }
    public enum AdbStatus { RUNNING, STOPPED, TRANSITIONING, UNKNOWN }

    interface Resolver { IBinder get(String name) throws Exception; }
    interface AdbPlatform {
        boolean canControl();
        AdbStatus status() throws Exception;
        String runningPid();
        void request(boolean restart) throws Exception;
        /** Network sessions the daemon holds on its port; -1 when they cannot be read. */
        int sessions();
        /** Service state, daemon threads and network sessions in one line. */
        String snapshot();
        /** One letter per thread of the daemon, as the kernel reports them; empty when unknown. D takes no signal. */
        default String daemonThreads() { return ""; }
        /** The address of this device that ADB is reached at over the network; null when it is in no network. */
        default String address() { return null; }
        /** Keeps the line where it can be read after the fact. */
        void journal(String line);
    }
    private interface Operation<T> { T run() throws Exception; }
    /** Init keeps a service it has just started stopped for up to five seconds before the next start. */
    private static final long ADB_CONFIRM_TIMEOUT_MS = 8000;
    private static final long ADB_CONFIRM_POLL_MS = 150;
    /** No daemon for this long after a restart command: ask init to start it now, without its pause. */
    private static final long ADB_FORCE_START_MS = 1500;
    /** A property write init does not take in this time is reported, not waited for. */
    private static final long ADB_REQUEST_LIMIT_MS = 2000;
    /** The caller has its answer by this time, whatever the worker is doing. */
    private static final long ADB_ANSWER_LIMIT_MS = 12000;
    private final Resolver resolver;
    private final AdbPlatform adb;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread thread, adbThread;
    private Handler worker, adbWorker;
    private volatile boolean closed;
    private boolean adbRequestPending;
    private Thread adbSender;
    private volatile String adbSummary = "";
    private volatile String adbAddress;

    public SystemControls(Context context) {
        this(new Resolver() {
            public IBinder get(String name) throws Exception {
                Method check = Class.forName("android.os.ServiceManager")
                        .getMethod("checkService", String.class);
                return (IBinder) check.invoke(null, name);
            }
        }, new AndroidAdbPlatform(context));
    }

    SystemControls(Resolver resolver) { this(resolver, null); }

    SystemControls(Resolver resolver, AdbPlatform adb) {
        this.resolver = resolver;
        this.adb = adb;
    }

    public synchronized void close() {
        closed = true;
        if (worker != null) worker.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        if (adbWorker != null) adbWorker.removeCallbacksAndMessages(null);
        if (adbThread != null) adbThread.quitSafely();
        worker = null;
        thread = null;
        adbWorker = null;
        adbThread = null;
        main.removeCallbacksAndMessages(null);
    }

    public void readBrightness(Callback<Integer> callback) {
        submit(new Operation<Integer>() {
            public Integer run() throws Exception { return brightness(); }
        }, callback);
    }

    /** A system install can request an init action; the device's property policy makes the final decision. */
    public boolean canControlAdb() { return !closed && adb != null && adb.canControl(); }

    public void readAdbStatus(final Callback<AdbStatus> callback) {
        postAdb(new Runnable() {
            @Override public void run() {
                if (closed) return;
                adbAddress = readAdbAddress();
                deliver(callback, adbStatus(), null);
            }
        }, 0L);
    }

    /**
     * The address of the head unit that ADB is reached at, as of the last {@link #readAdbStatus}: the one a
     * computer is connected to now, otherwise the one in the Wi-Fi or wired network; null when there is none.
     */
    public String adbAddress() { return adbAddress; }

    private String readAdbAddress() {
        if (adb == null) return null;
        try { return adb.address(); }
        catch (RuntimeException unreadable) { return null; }
    }

    /** What the last completed ADB command did, in words for the user; empty before the first one. */
    public String adbSummary() { return adbSummary; }

    /**
     * Starts the daemon or replaces the running one. The callback always comes, on the main thread, within
     * {@link #ADB_ANSWER_LIMIT_MS}: with no error once a new daemon runs, otherwise with what went wrong.
     */
    public void startOrRestartAdb(final Callback<AdbStatus> callback) {
        if (closed) return;
        final AdbAnswer answer = new AdbAnswer(callback);
        main.postDelayed(answer, ADB_ANSWER_LIMIT_MS);
        postAdb(new Runnable() {
            @Override public void run() {
                if (closed) return;
                AdbStatus current = adbStatus();
                if (!canControlAdb()) {
                    deliver(answer, current, Lang.t("Управление ADB доступно системной версии лаунчера на CQ1301"));
                    return;
                }
                if (adbRequestPending) {
                    deliver(answer, current, Lang.t("Команда ADB уже выполняется"));
                    return;
                }
                if (current == AdbStatus.UNKNOWN) {
                    deliver(answer, current, Lang.t("Не удалось прочитать состояние ADB"));
                    return;
                }
                String pid = adb.runningPid();
                // Running: stop it and start again. Stopped by init but still alive: repeat the stop, init
                // starts it once it is gone. No process at all: start it, which also skips init's pause.
                boolean restart = current == AdbStatus.RUNNING
                        || (current == AdbStatus.TRANSITIONING && pid != null);
                AdbRequest request = new AdbRequest(restart, pid, current != AdbStatus.RUNNING,
                        adb.sessions(), SystemClock.elapsedRealtime(), answer);
                adb.journal((restart ? "restart" : "start") + " requested: " + adb.snapshot());
                String refused = request(restart);
                if (refused != null) {
                    adb.journal("not sent: " + refused);
                    deliver(answer, adbStatus(), refused);
                    return;
                }
                adbRequestPending = true;
                confirmAdb(request);
            }
        }, 0L);
    }

    private AdbStatus adbStatus() {
        if (adb != null) {
            try { return adb.status(); }
            catch (Exception unavailable) { /* A missing read must not be interpreted as a stopped daemon. */ }
        }
        return AdbStatus.UNKNOWN;
    }

    /** One command from the press to its answer. Touched on the ADB thread only. */
    private static final class AdbRequest {
        final boolean restart;
        final String previousPid;
        final int sessions;
        final long started;
        final Callback<AdbStatus> answer;
        boolean observedStop, startSent;
        long goneSince = -1;

        AdbRequest(boolean restart, String previousPid, boolean observedStop, int sessions, long started,
                   Callback<AdbStatus> answer) {
            this.restart = restart;
            this.previousPid = previousPid;
            this.observedStop = observedStop;
            this.startSent = !restart;
            this.sessions = sessions;
            this.started = started;
            this.answer = answer;
        }
    }

    /** One answer per press, on the main thread: the worker's, or the time limit's when the worker has none. */
    private final class AdbAnswer implements Callback<AdbStatus>, Runnable {
        private final Callback<AdbStatus> callback;
        private boolean answered;

        AdbAnswer(Callback<AdbStatus> callback) { this.callback = callback; }

        @Override public void onResult(AdbStatus value, String error) {
            if (answered) return;
            answered = true;
            main.removeCallbacks(this);
            if (callback != null) callback.onResult(value, error);
        }

        @Override public void run() {
            if (closed || answered) return;
            if (adb != null) adb.journal("no answer from the ADB thread in " + ADB_ANSWER_LIMIT_MS + " ms");
            onResult(AdbStatus.UNKNOWN, Lang.t("Лаунчер не дождался ответа системы на команду ADB"));
        }
    }

    /** Null once init has taken the command. A full property queue blocks the write for good, so it has its own thread. */
    private String request(final boolean restart) {
        if (adbSender != null && adbSender.isAlive()) return Lang.t("Система не принимает команды ADB: init не отвечает");
        final Exception[] failure = new Exception[1];
        Thread sender = new Thread("WeltAdbRequest") {
            @Override public void run() {
                try { adb.request(restart); }
                catch (Exception denied) { failure[0] = denied; }
            }
        };
        sender.setDaemon(true);
        adbSender = sender;
        sender.start();
        try {
            sender.join(ADB_REQUEST_LIMIT_MS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return Lang.t("Команда ADB прервана");
        }
        if (sender.isAlive()) return Lang.t("Система не принимает команды ADB: init не отвечает");
        return failure[0] == null ? null : Lang.t("Прошивка отклонила команду ADB");
    }

    private void confirmAdb(final AdbRequest request) {
        if (closed) return;
        AdbStatus current = adbStatus();
        long now = SystemClock.elapsedRealtime();
        if (current == AdbStatus.RUNNING) {
            String pid = !request.observedStop && request.previousPid != null ? adb.runningPid() : null;
            if (request.observedStop || (pid != null && !pid.equals(request.previousPid))) {
                finishAdb(request, current, null);
                return;
            }
        }
        boolean down = current == AdbStatus.STOPPED || current == AdbStatus.TRANSITIONING;
        if (down) request.observedStop = true;
        boolean alive = down && adb.runningPid() != null;
        if (!down || alive) {
            request.goneSince = -1;
        } else if (request.goneSince < 0) {
            request.goneSince = now;
        } else if (!request.startSent && now - request.goneSince >= ADB_FORCE_START_MS) {
            request.startSent = true;
            adb.journal("no daemon for " + (now - request.goneSince) + " ms, start sent: " + adb.snapshot());
            String refused = request(false);
            if (refused != null) {
                finishAdb(request, adbStatus(), refused);
                return;
            }
        }
        if (now - request.started >= ADB_CONFIRM_TIMEOUT_MS) {
            String reason = current == AdbStatus.UNKNOWN ? Lang.t("Состояние ADB не читается")
                    : current == AdbStatus.RUNNING ? Lang.t("Система приняла команду, но не перезапустила ADB")
                    : alive ? stuckReason(adb.daemonThreads())
                    : Lang.t("ADB остановлен, система не запускает его снова");
            finishAdb(request, current, reason);
            return;
        }
        postAdb(new Runnable() {
            @Override public void run() { confirmAdb(request); }
        }, ADB_CONFIRM_POLL_MS);
    }

    /**
     * Why a daemon that init has killed is still there. A thread in state D waits inside the kernel and takes no
     * signal, the kill included: neither init nor the launcher can end such a process.
     */
    static String stuckReason(String threads) {
        return threads != null && threads.indexOf('D') >= 0
                ? Lang.t("Процесс ADB завис в ядре системы и не завершается. Перезапустить его может только перезагрузка головного устройства")
                : Lang.t("Система остановила ADB, но его процесс не завершается. Поможет перезагрузка головного устройства");
    }

    private void finishAdb(AdbRequest request, AdbStatus status, String error) {
        adbRequestPending = false;
        long took = SystemClock.elapsedRealtime() - request.started;
        adb.journal((error == null ? "done" : "failed (" + error + ")") + " in " + took + " ms: " + adb.snapshot());
        if (error == null) {
            adbSummary = !request.restart ? Lang.t("ADB запущен")
                    : request.sessions > 0 ? Lang.t("ADB перезапущен, сброшено подключений: ") + request.sessions
                    : request.sessions == 0 ? Lang.t("ADB перезапущен, подключений не было") : Lang.t("ADB перезапущен");
        }
        deliver(request.answer, status, error);
    }

    /** Remote ends of the TCP sockets on a local port, as "address:port state", from the text of /proc/net/tcp. */
    static List<String> tcpSessions(String table, int port) {
        List<String> result = new ArrayList<String>();
        String suffix = String.format(Locale.US, ":%04X", port);
        for (String line : table.split("\n")) {
            String[] field = line.trim().split("\\s+");
            if (field.length < 4 || !field[1].toUpperCase(Locale.US).endsWith(suffix)) continue;
            int state;
            try { state = Integer.parseInt(field[3], 16); }
            catch (NumberFormatException heading) { continue; }
            if (state == 10) continue; // The listening socket.
            result.add(tcpAddress(field[2]) + (state == 1 ? " open" : state == 8 ? " closed-by-peer"
                    : state == 6 ? " time-wait" : " state-" + state));
        }
        return result;
    }

    /**
     * This device's own address in a session held on a local port, from the text of /proc/net/tcp; null when no
     * session is held. A session from the device to itself tells nothing about the network and is passed over.
     */
    static String sessionAddress(String table, int port) {
        String suffix = String.format(Locale.US, ":%04X", port);
        for (String line : table.split("\n")) {
            String[] field = line.trim().split("\\s+");
            if (field.length < 4 || !field[1].toUpperCase(Locale.US).endsWith(suffix)) continue;
            int state;
            try { state = Integer.parseInt(field[3], 16); }
            catch (NumberFormatException heading) { continue; }
            if (state != 1 && state != 8) continue; // Open, or closed by the other side only: see heldSessions.
            String local = tcpAddress(field[1]);
            int colon = local.lastIndexOf(':');
            if (colon < 0 || local.indexOf('.') < 0 || local.startsWith("127.") || local.startsWith("0.")) continue;
            return local.substring(0, colon);
        }
        return null;
    }

    /**
     * "name state" of a process when its parent is one of these, from the text of /proc/PID/stat; null otherwise.
     * The name is in brackets and may itself hold brackets and spaces, so the fields are counted from the last one.
     */
    static String childOf(String stat, List<String> parents) {
        if (stat == null) return null;
        int open = stat.indexOf('('), close = stat.lastIndexOf(')');
        if (open < 0 || close < open) return null;
        String[] field = stat.substring(close + 1).trim().split("\\s+");
        if (field.length < 2 || !parents.contains(field[1])) return null;
        return stat.substring(open + 1, close) + " " + field[0];
    }

    /** Sockets the daemon still has a descriptor for: open ones and those only the other side has closed. */
    static int heldSessions(List<String> sessions) {
        int held = 0;
        for (String session : sessions) if (session.endsWith(" open") || session.endsWith(" closed-by-peer")) held++;
        return held;
    }

    /** The kernel prints an IPv4 address as the 32-bit word the CPU reads, which is byte-reversed on ARM. */
    private static String tcpAddress(String hex) {
        if (hex.indexOf(':') != 8) return hex;
        try {
            long ip = Long.parseLong(hex.substring(0, 8), 16);
            return (ip & 255) + "." + (ip >> 8 & 255) + "." + (ip >> 16 & 255) + "." + (ip >> 24 & 255)
                    + ":" + Integer.parseInt(hex.substring(9), 16);
        } catch (NumberFormatException odd) {
            return hex;
        }
    }

    private static final class AndroidAdbPlatform implements AdbPlatform {
        private static final String TAG = "WeltAdb";
        private static final long JOURNAL_LIMIT = 64 * 1024;
        private final Context context;
        private final boolean canControl;
        private Method getProperty;

        AndroidAdbPlatform(Context context) {
            this.context = context;
            canControl = Build.VERSION.SDK_INT == 23 && "CQ1301".equals(Build.MODEL)
                    && "j6headunit".equals(Build.DEVICE) && LauncherEdition.isV2(context)
                    && isPrivileged(context.getApplicationInfo());
        }

        private static boolean isPrivileged(ApplicationInfo info) {
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) == 0) return false;
            try {
                // The CQ1301 API 23 PackageManager marks priv-app packages with privateFlags bit 3.
                return (ApplicationInfo.class.getField("privateFlags").getInt(info) & (1 << 3)) != 0;
            } catch (ReflectiveOperationException | SecurityException unavailable) {
                return false;
            }
        }

        @Override public boolean canControl() { return canControl; }

        private String property(String name) throws Exception {
            if (getProperty == null) {
                getProperty = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
            }
            return (String) getProperty.invoke(null, name);
        }

        private String propertyOrMark(String name) {
            try { return property(name); }
            catch (Exception unavailable) { return "?"; }
        }

        @Override public AdbStatus status() throws Exception {
            String value = property("init.svc.adbd");
            if ("running".equals(value)) return AdbStatus.RUNNING;
            if ("stopped".equals(value)) return AdbStatus.STOPPED;
            if ("restarting".equals(value) || "stopping".equals(value) || "starting".equals(value)) {
                return AdbStatus.TRANSITIONING;
            }
            return AdbStatus.UNKNOWN;
        }

        private static String firstLine(File file) {
            try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
                return reader.readLine();
            } catch (IOException | SecurityException gone) {
                return null; // The process may have exited or may be inaccessible.
            }
        }

        private static List<File> daemons() {
            List<File> result = new ArrayList<File>();
            try {
                File[] processes = new File("/proc").listFiles();
                if (processes == null) return result;
                for (File process : processes) {
                    if (process.getName().matches("[1-9][0-9]*") && "adbd".equals(firstLine(new File(process, "comm")))) {
                        result.add(process);
                    }
                }
            } catch (SecurityException unavailable) { /* State transitions still allow confirmation. */ }
            return result;
        }

        @Override public String runningPid() {
            List<File> daemons = daemons();
            return daemons.isEmpty() ? null : daemons.get(0).getName();
        }

        @Override public void request(boolean restart) throws Exception {
            Class.forName("android.os.SystemProperties").getMethod("set", String.class, String.class)
                    .invoke(null, restart ? "ctl.restart" : "ctl.start", "adbd");
        }

        private int port() {
            try { return Integer.parseInt(propertyOrMark("service.adb.tcp.port").trim()); }
            catch (NumberFormatException unset) { return 5555; }
        }

        private static String tcpTable() {
            StringBuilder text = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new FileReader("/proc/net/tcp"))) {
                for (String line; (line = reader.readLine()) != null; ) text.append(line).append('\n');
            } catch (IOException | SecurityException unreadable) {
                return null;
            }
            return text.toString();
        }

        @Override public int sessions() {
            String table = tcpTable();
            return table == null ? -1 : heldSessions(tcpSessions(table, port()));
        }

        @Override public String address() {
            String table = tcpTable();
            String session = table == null ? null : sessionAddress(table, port());
            return session != null ? session : networkAddress();
        }

        /** The IPv4 address of the head unit in its Wi-Fi or wired network; null when it is in neither. */
        private String networkAddress() {
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) return null;
            Network[] networks = manager.getAllNetworks();
            if (networks == null) return null;
            for (Network network : networks) {
                NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
                if (capabilities == null || !(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) continue;
                LinkProperties link = manager.getLinkProperties(network);
                if (link == null) continue;
                for (LinkAddress address : link.getLinkAddresses()) {
                    InetAddress host = address.getAddress();
                    if (host instanceof Inet4Address && !host.isLoopbackAddress()) return host.getHostAddress();
                }
            }
            return null;
        }

        @Override public String snapshot() {
            StringBuilder out = new StringBuilder("init.svc.adbd=").append(propertyOrMark("init.svc.adbd"));
            out.append(" adbd=");
            List<File> daemons = daemons();
            if (daemons.isEmpty()) out.append("none");
            List<String> parents = new ArrayList<String>();
            for (int i = 0; i < daemons.size(); i++) {
                parents.add(daemons.get(i).getName());
                out.append(i == 0 ? "" : ",").append(daemons.get(i).getName())
                        .append('[').append(threadStates(daemons.get(i))).append(']');
            }
            // A command the daemon started and has not collected: its terminal is what a hung daemon may wait on.
            if (!parents.isEmpty()) out.append(" kids=").append(children(parents));
            String table = tcpTable();
            out.append(" tcp=").append(table == null ? "?" : tcpSessions(table, port()).toString());
            return out.append(" ffs=").append(propertyOrMark("sys.usb.ffs.ready")).toString();
        }

        @Override public String daemonThreads() {
            StringBuilder out = new StringBuilder();
            for (File daemon : daemons()) out.append(threadStates(daemon));
            return out.toString();
        }

        /** Processes whose parent is one of these, as "pid name state". */
        private static List<String> children(List<String> parents) {
            List<String> result = new ArrayList<String>();
            try {
                File[] processes = new File("/proc").listFiles();
                if (processes == null) return result;
                for (File process : processes) {
                    if (!process.getName().matches("[1-9][0-9]*")) continue;
                    String child = childOf(firstLine(new File(process, "stat")), parents);
                    if (child != null) result.add(process.getName() + " " + child);
                }
            } catch (SecurityException unavailable) { /* The line goes without them. */ }
            return result;
        }

        /** One letter per thread: R runs, S sleeps, D waits in the kernel and takes no signal, Z has exited. */
        private static String threadStates(File process) {
            File[] tasks = null;
            try { tasks = new File(process, "task").listFiles(); }
            catch (SecurityException hidden) { /* The process line alone is used. */ }
            if (tasks == null) tasks = new File[]{process};
            StringBuilder out = new StringBuilder();
            for (File task : tasks) {
                String stat = firstLine(new File(task, "stat"));
                int name = stat == null ? -1 : stat.lastIndexOf(')');
                out.append(name < 0 || name + 2 >= stat.length() ? '?' : stat.charAt(name + 2));
            }
            return out.toString();
        }

        @Override public void journal(String line) {
            Log.i(TAG, line);
            try {
                File file = new File(context.getFilesDir(), "adb-journal.txt");
                if (file.length() > JOURNAL_LIMIT) {
                    File previous = new File(context.getFilesDir(), "adb-journal.old.txt");
                    previous.delete();
                    file.renameTo(previous);
                }
                try (FileWriter out = new FileWriter(file, true)) {
                    out.write(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                            + " up=" + SystemClock.elapsedRealtime() / 1000 + "s " + line + "\n");
                }
            } catch (IOException | RuntimeException unwritable) { /* The log line above is still there. */ }
        }
    }

    /** Stock slider uses 20..100; returns a freshly read, confirmed value. */
    public void setBrightness(final int value, final Callback<Integer> callback) {
        submit(new Operation<Integer>() {
            public Integer run() throws Exception {
                if (value < 20 || value > 100)
                    throw new IllegalArgumentException(Lang.t("Яркость должна быть от 20 до 100"));
                requirePowerOn();
                if (brightness() == value) return value;
                if (nativeInt("yfcarsetup", 63, value) != 1)
                    throw new IllegalStateException(Lang.t("Служба отклонила изменение яркости"));
                return null;
            }
        }, new Callback<Integer>() {
            public void onResult(Integer result, String error) {
                if (error != null || result != null) deliver(callback, result, error);
                else confirmBrightness(value, 0, callback);
            }
        });
    }

    /** OEM KEYCODE_SCREEN_PROTECT_ON, not screen power, suspend or a toggle. */
    public void screensaver(Callback<Boolean> callback) {
        submit(new Operation<Boolean>() {
            public Boolean run() throws Exception { return SystemControls.this.screensaver(); }
        }, callback);
    }

    /** Same OEM screensaver-on request, for the authenticated voice Binder worker. ACK only. */
    public boolean screensaver() throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper())
            throw new IllegalStateException(Lang.t("Заставка должна запрашиваться вне главного потока"));
        if (closed) throw new IllegalStateException(Lang.t("Контроллер экрана закрыт"));
        int accepted = javaInt("Service.Input", "com.yftech.inputmanager.IInputManager", 5, 536, 0);
        if (accepted != 1) throw new IllegalStateException(Lang.t("Заставка не принята службой экрана"));
        return true;
    }

    /** TBox link to the head unit; this does not prove mobile Internet access. */
    public void readNetworkConnected(Callback<Boolean> callback) {
        submit(new Operation<Boolean>() {
            public Boolean run() throws Exception { return networkConnected(); }
        }, callback);
    }

    /** Explicit OEM network recovery; connection restoration may take about two minutes. */
    public void resetNetwork(Callback<Boolean> callback) {
        submit(new Operation<Boolean>() {
            public Boolean run() throws Exception {
                if (!networkConnected()) throw new IllegalStateException(Lang.t("TBox не подключён"));
                int result = javaInt("nativeTboxService", "com.yftech.tbox.aidl.ITboxService", 20);
                if (result != 0)
                    throw new IllegalStateException(Lang.t("Восстановление сети не принято TBox (") + result + ")");
                return true; // Request accepted; Internet recovery has not yet been confirmed.
            }
        }, callback);
    }

    private boolean networkConnected() throws Exception {
        int value = javaInt("nativeTboxService", "com.yftech.tbox.aidl.ITboxService", 1);
        if (value != 0 && value != 1) throw new IllegalStateException(Lang.t("Нет достоверного состояния TBox"));
        return value == 1;
    }

    private void confirmBrightness(final int expected, final int attempt,
                                   final Callback<Integer> callback) {
        post(new Runnable() {
            public void run() {
                if (closed) return;
                try {
                    int actual = brightness();
                    if (actual == expected) deliver(callback, actual, null);
                    else if (attempt < 2) confirmBrightness(expected, attempt + 1, callback);
                    else deliver(callback, actual, Lang.t("Изменение отправлено, подтверждение яркости не получено"));
                } catch (Exception unavailable) { deliver(callback, null, message(unavailable)); }
            }
        }, 300L);
    }

    private int brightness() throws Exception {
        int value = nativeInt("yfcarsetup", 64);
        if (value < 0 || value > 100) throw new IllegalStateException(Lang.t("Нет достоверного значения яркости"));
        return value;
    }

    private void requirePowerOn() throws Exception {
        int mode = nativeInt("yfcarinfo", 22);
        if (mode < 1 || mode > 3)
            throw new IllegalStateException(Lang.t("Действие доступно при включённом автомобиле"));
    }

    private IBinder remote(String name) throws Exception {
        IBinder binder = resolver.get(name);
        if (binder == null || !binder.isBinderAlive())
            throw new IllegalStateException(Lang.t("Штатная служба недоступна"));
        return binder;
    }

    private int nativeInt(String service, int transaction, int... values) throws Exception {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(service);
            for (int value : values) data.writeInt(value);
            if (!remote(service).transact(transaction, data, reply, 0) || reply.dataSize() != 4)
                throw new IllegalStateException(Lang.t("Неподдерживаемый ответ штатной службы"));
            reply.setDataPosition(0);
            return reply.readInt(); // Native CarSetup/CarInfo have no Java exception header.
        } finally { reply.recycle(); data.recycle(); }
    }

    private int javaInt(String service, String descriptor, int transaction, int... values) throws Exception {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(descriptor);
            for (int value : values) data.writeInt(value);
            if (!remote(service).transact(transaction, data, reply, 0))
                throw new IllegalStateException(Lang.t("Штатная служба отклонила запрос"));
            reply.setDataPosition(0);
            reply.readException();
            if (reply.dataAvail() != 4)
                throw new IllegalStateException(Lang.t("Неподдерживаемый ответ штатной службы"));
            return reply.readInt();
        } finally { reply.recycle(); data.recycle(); }
    }

    private synchronized void post(Runnable task, long delay) {
        if (closed) return;
        if (worker == null) {
            thread = new HandlerThread("WeltSystemControls");
            thread.start();
            worker = new Handler(thread.getLooper());
        }
        worker.postDelayed(task, delay);
    }

    /** ADB has a thread of its own: a Binder call an OEM service never answers must not hold it up. */
    private synchronized void postAdb(Runnable task, long delay) {
        if (closed) return;
        if (adbWorker == null) {
            adbThread = new HandlerThread("WeltAdbControl");
            adbThread.start();
            adbWorker = new Handler(adbThread.getLooper());
        }
        adbWorker.postDelayed(task, delay);
    }

    private <T> void submit(final Operation<T> operation, final Callback<T> callback) {
        post(new Runnable() {
            public void run() {
                if (closed) return;
                try { deliver(callback, operation.run(), null); }
                catch (Exception failure) { deliver(callback, null, message(failure)); }
            }
        }, 0L);
    }

    private <T> void deliver(final Callback<T> callback, final T value, final String error) {
        if (callback == null || closed) return;
        main.post(new Runnable() {
            public void run() { if (!closed) callback.onResult(value, error); }
        });
    }

    private static String message(Exception failure) {
        if (failure instanceof SecurityException) return Lang.t("Нет разрешения штатной службы");
        String text = failure.getMessage();
        return text == null || text.length() == 0 ? Lang.t("Штатная служба недоступна") : text;
    }
}
