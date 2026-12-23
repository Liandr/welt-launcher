package com.welt.launcher;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.os.SystemProperties;
import com.welt.launcher.SystemControls.AdbStatus;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/** Wire format, failure paths, lifecycle and callback-thread tests for the real controller. */
public final class SystemControlsTest {
    private static int checks;
    private static void check(boolean result, String message) {
        checks++; if (!result) throw new AssertionError(message);
    }
    private static final class Result<T> implements SystemControls.Callback<T> {
        T value; String error; int calls;
        public void onResult(T value, String error) {
            check(Looper.myLooper() == Looper.getMainLooper(), "main callback");
            this.value=value; this.error=error; calls++;
        }
    }
    private static final class Device implements SystemControls.Resolver {
        int power=2, brightness=70, connected=1, resetResult=0, resets, writes, screens, reads;
        boolean available=true, malformedNative, denyInput, applyBrightness=true;
        final ArrayList<String> operations=new ArrayList<String>();
        public IBinder get(final String name) {
            check(Looper.myLooper()!=Looper.getMainLooper(), "no Binder on main");
            reads++;
            if (!available) return null;
            return new IBinder() {
                public boolean isBinderAlive() { return true; }
                public boolean transact(int code, Parcel data, Parcel reply, int flags) {
                    String descriptor=data.readString();
                    operations.add(name+":"+code);
                    check(flags==0,"synchronous flag");
                    if (name.equals("yfcarinfo")) {
                        check(descriptor.equals(name)&&code==22&&data.dataAvail()==0,"fresh power getter wire");
                        reply.writeInt(power); return true;
                    }
                    if (name.equals("yfcarsetup")) {
                        check(descriptor.equals(name),"native token");
                        if (code==64) {
                            check(data.dataAvail()==0,"brightness getter no args");
                            if (malformedNative) reply.writeInt(0);
                            reply.writeInt(brightness); return true;
                        }
                        check(code==63&&data.dataAvail()==4,"brightness setter one int");
                        int requested=data.readInt();writes++;
                        if (applyBrightness) brightness=requested;
                        reply.writeInt(1);return true;
                    }
                    if (name.equals("Service.Input")) {
                        check(descriptor.equals("com.yftech.inputmanager.IInputManager")&&code==5,"input endpoint");
                        check(data.readInt()==536&&data.readInt()==0&&data.dataAvail()==0,"screensaver ON536,flags0");
                        screens++;reply.writeInt(denyInput?-1:0);reply.writeInt(1);return true;
                    }
                    check(name.equals("nativeTboxService")&&descriptor.equals("com.yftech.tbox.aidl.ITboxService"),"TBox endpoint");
                    check(data.dataAvail()==0,"TBox no args");
                    reply.writeInt(0); // TBox C++ server still writes the Java exception header.
                    if (code==1) reply.writeInt(connected);
                    else {check(code==20,"reset endpoint");resets++;reply.writeInt(resetResult);}
                    return true;
                }
            };
        }
    }
    private static void drain() {
        for (int i=0;i<5;i++) {
            Looper.lastWorker().drainReady();Looper.getMainLooper().drainReady();
            SystemClock.advance(300);
        }
        Looper.lastWorker().drainReady();Looper.getMainLooper().drainReady();
    }
    private static SystemControls control(Device device) {
        Looper.resetQueues(); SystemClock.reset(); return new SystemControls(device);
    }

    private static final class AdbDevice implements SystemControls.AdbPlatform {
        AdbStatus state = AdbStatus.STOPPED;
        volatile String pid, threads = "";
        volatile int starts, restarts, sessions = -1;
        volatile String address;
        volatile boolean available = true, deny, failRead, failAddress, requestedOnMain;
        volatile CountDownLatch block;
        final List<String> journal = new ArrayList<String>();

        @Override public boolean canControl() { return available; }
        @Override public AdbStatus status() {
            check(Looper.myLooper() != Looper.getMainLooper(), "ADB read on worker");
            if (failRead) throw new SecurityException("property read denied");
            return state;
        }
        @Override public String runningPid() {
            check(Looper.myLooper() != Looper.getMainLooper(), "ADB PID read on worker");
            return pid;
        }
        @Override public void request(boolean restart) throws Exception {
            // The command is written on a thread of its own, so a failed check here would not reach the test.
            if (Looper.myLooper() == Looper.getMainLooper()) requestedOnMain = true;
            if (restart) restarts++;
            else starts++;
            if (block != null) block.await();
            if (deny) throw new SecurityException("property write denied");
        }
        @Override public int sessions() { return sessions; }
        @Override public String address() {
            check(Looper.myLooper() != Looper.getMainLooper(), "ADB address read on worker");
            if (failAddress) throw new SecurityException("network state denied");
            return address;
        }
        @Override public String snapshot() { return state + " pid=" + pid; }
        @Override public String daemonThreads() { return threads; }
        @Override public synchronized void journal(String line) { journal.add(line); }
        synchronized boolean journalHas(String text) {
            for (String line : journal) if (line.contains(text)) return true;
            return false;
        }
    }

    private static void runAdbWorker() {
        Looper.lastWorker().drainReady();
        Looper.getMainLooper().drainReady();
    }

    private static void testAdb() {
        Looper.resetQueues();
        SystemClock.reset();
        AdbDevice device = new AdbDevice();
        SystemControls controls = new SystemControls(new Device(), device);
        Result<AdbStatus> read = new Result<>();
        controls.readAdbStatus(read);
        runAdbWorker();
        check(read.value == AdbStatus.STOPPED && read.error == null, "ADB reports existing stopped state");
        Result<AdbStatus> start = new Result<>();
        controls.startOrRestartAdb(start);
        runAdbWorker();
        check(device.starts == 1 && device.restarts == 0 && start.calls == 0,
                "ADB sends start once and waits for running readback");
        Result<AdbStatus> duplicate = new Result<>();
        controls.startOrRestartAdb(duplicate);
        runAdbWorker();
        check(device.starts == 1 && duplicate.error != null, "pending ADB command cannot be duplicated");
        device.state = AdbStatus.RUNNING;
        device.pid = "410";
        SystemClock.advance(150);
        runAdbWorker();
        check(start.value == AdbStatus.RUNNING && start.error == null && start.calls == 1,
                "ADB launch confirmed from actual running state");

        Result<AdbStatus> restart = new Result<>();
        controls.startOrRestartAdb(restart);
        runAdbWorker();
        check(device.restarts == 1 && restart.calls == 0, "existing running property alone cannot confirm restart");
        device.pid = "411";
        SystemClock.advance(150);
        runAdbWorker();
        check(restart.value == AdbStatus.RUNNING && restart.error == null, "restart confirmed by daemon PID replacement");

        device.pid = null;
        restart = new Result<>();
        controls.startOrRestartAdb(restart);
        runAdbWorker();
        device.state = AdbStatus.TRANSITIONING;
        SystemClock.advance(150);
        runAdbWorker();
        check(restart.calls == 0, "ADB still restarting");
        device.state = AdbStatus.RUNNING;
        SystemClock.advance(150);
        runAdbWorker();
        check(restart.value == AdbStatus.RUNNING && restart.error == null, "restart confirmed by actual state transition");

        device.pid = "411";
        restart = new Result<>();
        controls.startOrRestartAdb(restart);
        runAdbWorker();
        SystemClock.advance(5001);
        runAdbWorker();
        check(restart.calls == 0, "init may hold a service for five seconds, so the wait is longer than that");
        SystemClock.advance(3000);
        runAdbWorker();
        check(restart.value == AdbStatus.RUNNING && restart.error != null && device.restarts == 3
                        && device.starts == 1, "running with no evidence of restart produces an honest timeout and no retry");

        device.state = AdbStatus.STOPPED;
        device.deny = true;
        start = new Result<>();
        controls.startOrRestartAdb(start);
        runAdbWorker();
        check(start.value == AdbStatus.STOPPED && start.error != null && device.starts == 2,
                "denial reports latest real state without retry");
        device.deny = false;
        device.failRead = true;
        start = new Result<>();
        controls.startOrRestartAdb(start);
        runAdbWorker();
        check(start.value == AdbStatus.UNKNOWN && start.error != null && device.starts == 2,
                "unknown ADB state is not treated as stopped");
        device.failRead = false;
        device.available = false;
        start = new Result<>();
        controls.startOrRestartAdb(start);
        runAdbWorker();
        check(start.value == AdbStatus.STOPPED && start.error != null && device.starts == 2,
                "unsupported installation remains read-only");
        check(!device.requestedOnMain, "ADB request off the main thread");
        controls.close();
    }

    /** The states the settings button used to get stuck in. */
    private static void testAdbRecovery() throws Exception {
        Looper.resetQueues();
        SystemClock.reset();
        AdbDevice device = new AdbDevice();
        SystemControls controls = new SystemControls(new Device(), device);
        check("".equals(controls.adbSummary()), "no summary before the first command");

        // Init stops the daemon and then keeps it stopped: a start command is sent once.
        device.state = AdbStatus.RUNNING;
        device.pid = "500";
        device.sessions = 2;
        Result<AdbStatus> restart = new Result<>();
        controls.startOrRestartAdb(restart);
        runAdbWorker();
        check(device.restarts == 1 && device.starts == 0, "restart sent");
        device.state = AdbStatus.TRANSITIONING;
        device.pid = null;
        for (int step = 0; step < 9; step++) { SystemClock.advance(150); runAdbWorker(); }
        check(device.starts == 0 && restart.calls == 0, "init gets its own time to start the daemon");
        for (int step = 0; step < 3; step++) { SystemClock.advance(150); runAdbWorker(); }
        check(device.starts == 1 && restart.calls == 0, "no daemon for 1.5 s: start sent once");
        for (int step = 0; step < 10; step++) { SystemClock.advance(150); runAdbWorker(); }
        check(device.starts == 1, "start is not repeated");
        device.state = AdbStatus.RUNNING;
        device.pid = "501";
        SystemClock.advance(150);
        runAdbWorker();
        check(restart.value == AdbStatus.RUNNING && restart.error == null && restart.calls == 1,
                "restart confirmed after the forced start");
        check(controls.adbSummary().contains("2"), "summary names the dropped sessions: " + controls.adbSummary());
        check(device.journalHas("restart requested") && device.journalHas("start sent") && device.journalHas("done in"),
                "journal keeps the whole command");

        // The daemon is told to stop and never exits: reported, and the next press is taken, not refused.
        Result<AdbStatus> stuck = new Result<>();
        controls.startOrRestartAdb(stuck);
        runAdbWorker();
        device.state = AdbStatus.TRANSITIONING;
        SystemClock.advance(8001);
        runAdbWorker();
        check(stuck.value == AdbStatus.TRANSITIONING && stuck.error != null && stuck.error.contains("не завершается")
                && device.restarts == 2 && device.starts == 1, "a daemon that does not exit is reported, start not sent");
        check(!stuck.error.contains("ядр") && stuck.error.contains("перезагрузка"),
                "no thread is known to wait in the kernel, so the kernel is not blamed: " + stuck.error);
        Result<AdbStatus> again = new Result<>();
        controls.startOrRestartAdb(again);
        runAdbWorker();
        check(device.restarts == 3 && again.calls == 0, "a press while stopping repeats the stop");
        // The car, 13.12.2026: the killed daemon keeps one thread in state D. The answer names the kernel
        // and the only remedy, and the journal keeps the line.
        device.threads = "D";
        SystemClock.advance(8001);
        runAdbWorker();
        check(again.calls == 1 && again.value == AdbStatus.TRANSITIONING && again.error != null
                        && again.error.contains("завис в ядре") && again.error.contains("не завершается")
                        && again.error.contains("перезагрузка головного устройства"),
                "a daemon hung in the kernel is named as such: " + again.error);
        check(device.journalHas("завис в ядре"), "the journal keeps the reason");
        device.threads = "";
        again = new Result<>();
        controls.startOrRestartAdb(again);
        runAdbWorker();
        check(device.restarts == 4 && again.calls == 0, "the press after a hung daemon is taken too");
        device.state = AdbStatus.RUNNING;
        device.pid = "502";
        SystemClock.advance(150);
        runAdbWorker();
        check(again.value == AdbStatus.RUNNING && again.error == null, "second press completes");

        // Pressed while init keeps the daemon stopped: a start, not a refusal.
        device.state = AdbStatus.TRANSITIONING;
        device.pid = null;
        device.sessions = 0;
        Result<AdbStatus> paused = new Result<>();
        controls.startOrRestartAdb(paused);
        runAdbWorker();
        check(device.starts == 2 && device.restarts == 4 && paused.calls == 0, "a press while restarting starts the daemon");
        device.state = AdbStatus.RUNNING;
        device.pid = "503";
        SystemClock.advance(150);
        runAdbWorker();
        check(paused.value == AdbStatus.RUNNING && paused.error == null && "ADB запущен".equals(controls.adbSummary()),
                "start confirmed");

        // The ADB thread gives no answer at all: the main thread answers once, at the limit.
        Result<AdbStatus> silent = new Result<>();
        controls.startOrRestartAdb(silent);
        SystemClock.advance(11999);
        Looper.getMainLooper().drainReady();
        check(silent.calls == 0, "no answer before the limit");
        SystemClock.advance(1);
        Looper.getMainLooper().drainReady();
        check(silent.calls == 1 && silent.value == AdbStatus.UNKNOWN && silent.error != null, "answer at the limit");
        runAdbWorker();
        device.pid = "504";
        SystemClock.advance(150);
        runAdbWorker();
        check(silent.calls == 1 && device.restarts == 5, "a late worker answer is not delivered twice");

        // Init does not take the property write: reported after two seconds, and no second writer is started.
        device.block = new CountDownLatch(1);
        Result<AdbStatus> blocked = new Result<>();
        long began = System.nanoTime();
        controls.startOrRestartAdb(blocked);
        runAdbWorker();
        long waited = (System.nanoTime() - began) / 1000000;
        check(blocked.calls == 1 && blocked.error != null && blocked.error.contains("init") && device.restarts == 6,
                "a blocked property write is reported");
        check(waited >= 1900 && waited < 6000, "blocked write waited " + waited + " ms");
        Result<AdbStatus> next = new Result<>();
        began = System.nanoTime();
        controls.startOrRestartAdb(next);
        runAdbWorker();
        check(next.error != null && device.restarts == 6 && (System.nanoTime() - began) / 1000000 < 1000,
                "no second writer while the first is still blocked");
        device.block.countDown();
        device.block = null;
        check(!device.requestedOnMain, "ADB request off the main thread");
        controls.close();

        // ADB answers while the thread of the OEM services is busy.
        Looper.resetQueues();
        SystemClock.reset();
        Device services = new Device();
        controls = new SystemControls(services, new AdbDevice());
        Result<Integer> brightness = new Result<>();
        controls.readBrightness(brightness);
        Looper servicesThread = Looper.lastWorker();
        Result<AdbStatus> read = new Result<>();
        controls.readAdbStatus(read);
        check(Looper.lastWorker() != servicesThread && "WeltAdbControl".equals(Looper.lastWorker().name),
                "ADB has its own thread");
        runAdbWorker();
        check(read.calls == 1 && read.value == AdbStatus.STOPPED && brightness.calls == 0 && services.reads == 0,
                "ADB state is read while the services thread has not run");
        controls.close();

        String table =
                "  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode\n"
                + "   0: 00000000:15B3 00000000:0000 0A 00000000:00000000 00:00000000 00000000  2000        0 15057 1\n"
                + "   1: 00000000:0C35 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1013        0 9648 1\n"
                + "   3: B50200C0:15B3 1A0200C0:F6AE 01 00000000:00000000 00:00000000 00000000  2000        0 15058 3\n"
                + "   4: B50200C0:15B3 1A0200C0:F2E7 08 00000000:00000001 00:00000000 00000000  2000        0 15060 1\n"
                + "   5: B50200C0:15B3 1A0200C0:F6A0 06 00000000:00000000 03:00000F9B 00000000     0        0 0 3\n"
                + "   6: 0100007F:0C35 0100007F:DF6C 01 00000000:00000000 02:000A8F7A 00000000  1013        0 9680 2\n";
        List<String> sessions = SystemControls.tcpSessions(table, 5555);
        // The same table gives the address of the head unit that the computer is connected to.
        check("192.0.2.181".equals(SystemControls.sessionAddress(table, 5555)), "own address in a held session");
        check(SystemControls.sessionAddress(table, 3125) == null, "a session of the device with itself gives no address");
        check(SystemControls.sessionAddress(table, 22) == null && SystemControls.sessionAddress("", 5555) == null,
                "no session, no address");
        check(SystemControls.sessionAddress(
                "   0: 00000000:15B3 00000000:0000 0A 00000000:00000000 00:00000000 00000000  2000        0 15057 1\n"
                + "   5: B50200C0:15B3 1A0200C0:F6A0 06 00000000:00000000 03:00000F9B 00000000     0        0 0 3\n", 5555) == null,
                "the listening socket and a session already closed give no address");
        check("192.0.2.181".equals(SystemControls.sessionAddress(
                "   4: B50200C0:15B3 1A0200C0:F2E7 08 00000000:00000001 00:00000000 00000000  2000        0 15060 1\n", 5555)),
                "a session only the computer has closed is still held");
        check("203.0.113.1".equals(SystemControls.sessionAddress(
                "   2: 0100007F:15B3 0100007F:C001 01 00000000:00000000 00:00000000 00000000  2000        0 1 1\n"
                + "   3: 017100CB:15B3 657100CB:C002 01 00000000:00000000 00:00000000 00000000  2000        0 2 1\n", 5555)),
                "a local session is passed over for one from the network");
        check(SystemControls.sessionAddress(
                "   3: 0000000000000000FFFF0000B50200C0:15B3 0000000000000000FFFF00001A0200C0:F6AE 01 0 0 0 0\n", 5555) == null,
                "an address of another kind is not shown as it is");
        check(sessions.equals(Arrays.asList("192.0.2.26:63150 open", "192.0.2.26:62183 closed-by-peer",
                "192.0.2.26:63136 time-wait")), "sockets on the ADB port: " + sessions);
        check(SystemControls.heldSessions(sessions) == 2, "the daemon holds the open and the half-closed socket");
        check(SystemControls.tcpSessions("", 5555).isEmpty(), "empty table");

        // Commands the daemon started, from /proc/PID/stat: "pid (name) state parent ...".
        List<String> daemon = Arrays.asList("13038");
        check("sh S".equals(SystemControls.childOf("13100 (sh) S 13038 13100 13100 34816 13100 4194560 0", daemon)),
                "a shell the daemon started");
        check("logcat D".equals(SystemControls.childOf("13102 (logcat) D 13038 13100 13100 34816", daemon)),
                "its state is kept");
        check("odd) (name S".equals(SystemControls.childOf("7 (odd) (name) S 13038 7 7", daemon)),
                "a name with brackets and spaces is read to its last bracket");
        check(SystemControls.childOf("679 (elt.launcher.v2) S 132 132 0", daemon) == null, "another parent");
        check(SystemControls.childOf("13038 (adbd) D 1 13038 0", daemon) == null, "the daemon is not its own child");
        check(SystemControls.childOf(null, daemon) == null && SystemControls.childOf("", daemon) == null
                && SystemControls.childOf("12 (cut", daemon) == null && SystemControls.childOf("12 (x) S", daemon) == null,
                "an unreadable or cut line gives nothing");
        check(SystemControls.stuckReason("SSDS").contains("завис в ядре")
                        && !SystemControls.stuckReason("SSZ").contains("ядр") && !SystemControls.stuckReason(null).contains("ядр")
                        && SystemControls.stuckReason("").contains("перезагрузка"),
                "only a thread in state D blames the kernel");
    }

    private static void readAddress(SystemControls controls, String expected, String message) {
        Result<AdbStatus> read = new Result<>();
        controls.readAdbStatus(read);
        runAdbWorker();
        String address = controls.adbAddress();
        check(read.calls == 1 && read.error == null, "the state is delivered whatever the address: " + message);
        check(expected == null ? address == null : expected.equals(address), message + ": " + address);
    }

    private static void testAdbAddress() {
        Looper.resetQueues();
        SystemClock.reset();
        AdbDevice device = new AdbDevice();
        SystemControls controls = new SystemControls(new Device(), device);
        check(controls.adbAddress() == null, "no address before the first reading");
        device.address = "192.0.2.181";
        check(controls.adbAddress() == null, "the address is not read on the caller's thread");
        readAddress(controls, "192.0.2.181", "the address is read together with the state");
        device.address = "198.51.100.181";
        readAddress(controls, "198.51.100.181", "another network, another address");
        device.address = null;
        readAddress(controls, null, "the address goes with the network");
        device.address = "198.51.100.181";
        device.failAddress = true;
        readAddress(controls, null, "an address that cannot be read is none");
        controls.close();

        // The installed platform. This computer has no table of the head unit's sessions, so the network answers.
        String saved = SystemProperties.status;
        SystemProperties.status = "running";
        Looper.resetQueues();
        SystemClock.reset();
        controls = new SystemControls(new Context("com.welt.launcher.v2", 1, 8));
        ConnectivityManager.networks.clear();
        readAddress(controls, null, "no network");
        ConnectivityManager.networks.add(new Network(NetworkCapabilities.TRANSPORT_CELLULAR, "10.20.30.40"));
        readAddress(controls, null, "the mobile network is not where a computer connects");
        ConnectivityManager.networks.add(new Network(-1, "10.20.30.41"));
        ConnectivityManager.networks.add(new Network(NetworkCapabilities.TRANSPORT_WIFI, (String[]) null));
        readAddress(controls, null, "a network without its description or its addresses");
        ConnectivityManager.networks.add(new Network(NetworkCapabilities.TRANSPORT_WIFI, "fe80::1", "127.0.0.1", "198.51.100.181"));
        readAddress(controls, "198.51.100.181", "the IPv4 address in the Wi-Fi network");
        ConnectivityManager.networks.clear();
        ConnectivityManager.networks.add(new Network(NetworkCapabilities.TRANSPORT_WIFI, "fe80::1"));
        readAddress(controls, null, "Wi-Fi with no IPv4 address");
        ConnectivityManager.networks.add(new Network(NetworkCapabilities.TRANSPORT_ETHERNET, "192.168.1.5"));
        readAddress(controls, "192.168.1.5", "a wired network");
        ConnectivityManager.denied = true;
        readAddress(controls, null, "the first edition may not read the network state");
        ConnectivityManager.denied = false;
        ConnectivityManager.networks.clear();
        controls.close();
        SystemProperties.status = saved;
    }

    private static void testInstalledAdb() throws Exception {
        String packageName = "com.welt.launcher.v2";
        check(!new SystemControls(new Context(packageName, 0, 0)).canControlAdb(), "no ADB control in user app");
        check(!new SystemControls(new Context(packageName, 1, 0)).canControlAdb(), "no control in ordinary system app");
        check(!new SystemControls(new Context("com.welt.launcher", 1, 8)).canControlAdb(), "ADB restricted to V2");
        Build.DEVICE = "different";
        check(!new SystemControls(new Context(packageName, 1, 8)).canControlAdb(), "ADB restricted to CQ1301 device");
        Build.DEVICE = "j6headunit";
        Looper.resetQueues();
        SystemClock.reset();
        SystemControls controls = new SystemControls(new Context(packageName, 1, 8));
        check(controls.canControlAdb(), "privileged CQ1301 V2 can request daemon actions");
        Result<AdbStatus> read = new Result<>();
        SystemProperties.status = "";
        controls.readAdbStatus(read);
        runAdbWorker();
        check(read.value == AdbStatus.UNKNOWN, "missing init status stays unknown");
        SystemProperties.status = "restarting";
        controls.readAdbStatus(read);
        runAdbWorker();
        check(read.value == AdbStatus.TRANSITIONING, "init reports restarting separately");
        SystemProperties.status = "stopped";
        Result<AdbStatus> start = new Result<>();
        controls.startOrRestartAdb(start);
        runAdbWorker();
        check("ctl.start".equals(SystemProperties.action) && start.value == AdbStatus.RUNNING && start.error == null,
                "privileged app calls the named init start operation and reads its result");
        Result<AdbStatus> restart = new Result<>();
        controls.startOrRestartAdb(restart);
        runAdbWorker();
        check("ctl.restart".equals(SystemProperties.action) && restart.calls == 0,
                "privileged app calls the named init restart operation");
        controls.close();
        SystemClock.advance(20000);
        runAdbWorker();
        check(restart.calls == 0, "no ADB completion after close");
        String journal = new String(Files.readAllBytes(
                new File(System.getProperty("welt.files"), "adb-journal.txt").toPath()), "UTF-8");
        check(journal.contains("start requested: init.svc.adbd=stopped adbd=none")
                && journal.contains("done in 0 ms: init.svc.adbd=running") && journal.contains("restart requested"),
                "journal file written: " + journal);
    }

    public static void main(String[] args) throws Exception {
        Device d=new Device();SystemControls c=control(d);
        check(d.reads==0,"constructor passive");
        Result<Integer> n=new Result<Integer>();c.readBrightness(n);
        check(d.reads==0&&n.calls==0,"read asynchronous");drain();
        check(n.value==70&&n.error==null&&n.calls==1,"native raw int has no exception header");
        n=new Result<Integer>();c.setBrightness(80,n);drain();
        check(d.writes==1&&n.value==80&&n.error==null,"single write, confirmed readback");
        n=new Result<Integer>();c.setBrightness(80,n);drain();
        check(d.writes==1&&n.value==80,"unchanged skips write");
        n=new Result<Integer>();c.setBrightness(19,n);drain();
        check(d.writes==1&&n.error!=null,"stock minimum20 enforced");
        d.power=0;n=new Result<Integer>();c.setBrightness(90,n);drain();
        check(d.writes==1&&n.error!=null,"power-off blocks write");
        d.power=255;n=new Result<Integer>();c.setBrightness(90,n);drain();
        check(d.writes==1&&n.error!=null,"unknown power blocks write");
        d.power=2;d.applyBrightness=false;n=new Result<Integer>();c.setBrightness(90,n);drain();
        check(d.writes==2&&n.value==80&&n.error!=null,"unconfirmed not fabricated or resent");
        d.malformedNative=true;n=new Result<Integer>();c.readBrightness(n);drain();
        check(n.value==null&&n.error!=null,"native header/extra payload rejected");
        d.malformedNative=false;Result<Boolean> b=new Result<Boolean>();c.screensaver(b);drain();
        check(d.screens==1&&Boolean.TRUE.equals(b.value)&&b.error==null,"screen ON accepted");
        d.denyInput=true;b=new Result<Boolean>();c.screensaver(b);drain();
        check(b.value==null&&b.error!=null,"Java security header handled");
        b=new Result<Boolean>();c.readNetworkConnected(b);drain();
        check(Boolean.TRUE.equals(b.value)&&b.error==null,"TBox bool reads past Java header");
        b=new Result<Boolean>();c.resetNetwork(b);drain();
        check(d.resets==1&&Boolean.TRUE.equals(b.value),"TBox reset0 accepted");
        d.resetResult=-1;b=new Result<Boolean>();c.resetNetwork(b);drain();
        check(d.resets==2&&b.error!=null&&b.value==null,"TBox unsupported-1 not accepted");
        d.connected=0;b=new Result<Boolean>();c.resetNetwork(b);drain();
        check(d.resets==2&&b.error!=null,"disconnected blocks reset");
        d.connected=9;b=new Result<Boolean>();c.readNetworkConnected(b);drain();
        check(b.error!=null&&b.value==null,"unknown link not false-off");
        d.available=false;n=new Result<Integer>();c.readBrightness(n);drain();
        check(n.error!=null&&n.value==null,"unavailable no success");
        d.available=true;b=new Result<Boolean>();c.resetNetwork(b);int calls=d.reads;c.close();drain();
        check(d.reads==calls&&b.calls==0,"close cancels queued action/callback");
        check(Parcel.active==0,"all Parcels recycled");
        final Device voiceDevice=new Device();final SystemControls voice=new SystemControls(voiceDevice);
        boolean mainRejected=false;try { voice.screensaver(); } catch(IllegalStateException expected) { mainRejected=true; }
        check(mainRejected&&voiceDevice.reads==0,"synchronous voice entry rejects main thread before Binder");
        final boolean[] voiceAccepted={false};final Exception[] voiceError={null};
        Thread voiceWorker=new Thread(new Runnable(){public void run(){try{voiceAccepted[0]=voice.screensaver();}catch(Exception e){voiceError[0]=e;}}});
        voiceWorker.start();voiceWorker.join();
        check(voiceAccepted[0]&&voiceError[0]==null&&voiceDevice.screens==1,"authenticated worker uses same fixed OEM screensaver ON path");
        voice.close();voiceAccepted[0]=false;voiceError[0]=null;
        voiceWorker=new Thread(new Runnable(){public void run(){try{voiceAccepted[0]=voice.screensaver();}catch(Exception e){voiceError[0]=e;}}});
        voiceWorker.start();voiceWorker.join();
        check(!voiceAccepted[0]&&voiceError[0]!=null&&voiceDevice.screens==1,"closed controller cannot send a delayed voice screensaver");
        testAdb();
        testAdbAddress();
        testAdbRecovery();
        testInstalledAdb();
        System.out.println("SystemControlsTest: "+checks+" assertions passed");
    }
}
