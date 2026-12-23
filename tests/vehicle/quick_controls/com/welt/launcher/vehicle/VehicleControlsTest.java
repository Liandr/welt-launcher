package com.welt.launcher.vehicle;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class VehicleControlsTest {
    private static int checks;
    private static void check(boolean pass, String why) { checks++; if (!pass) throw new AssertionError(why); }
    private static void same(Object expected, Object actual, String why) {
        check(expected == null ? actual == null : expected.equals(actual), why + ": expected=" + expected + " actual=" + actual);
    }
    private static final class Observer implements VehicleControls.Listener {
        final List<VehicleControls.State> states = new ArrayList<VehicleControls.State>();
        final List<VehicleControls.Result> results = new ArrayList<VehicleControls.Result>();
        public void onControlsState(VehicleControls.State state) {
            check(Looper.myLooper() == Looper.getMainLooper(), "State callback must use main queue"); states.add(state);
        }
        public void onControlResult(VehicleControls.Result result) {
            check(Looper.myLooper() == Looper.getMainLooper(), "Result callback must use main queue"); results.add(result);
        }
        VehicleControls.Result last() { return results.get(results.size() - 1); }
    }
    private static final class FakeTransport implements VehicleControls.Transport {
        final Equipment equipment = new Equipment();
        final EnumMap<VehicleControls.Control, Integer> flags = new EnumMap<VehicleControls.Control, Integer>(VehicleControls.Control.class);
        final EnumMap<VehicleControls.Control, Integer> stateReads = new EnumMap<VehicleControls.Control, Integer>(VehicleControls.Control.class);
        Integer power = 2, powertrain = 2, door = 0, speed = 0, reply = 1;
        Integer roofEquipped = 1, defogEquipped = 1, dieselEquipped = 1;
        Integer seatsEquipped = 1, reverseSoundEquipped = 1;
        Integer dieselError = 0, dieselFuel = 2;
        int sends, readCycles, dieselFuelReads;
        boolean updateOnSend, failRead, failSend;
        VehicleControls.Control sentControl;
        boolean sentValue;
        volatile CountDownLatch readEntered, readRelease;
        FakeTransport() {
            for (VehicleControls.Control c : VehicleControls.Control.values()) flags.put(c, 0);
            flags.put(VehicleControls.Control.SUNROOF, 3);
        }
        public Equipment readEquipment() {
            readCycles++;
            if (failRead) throw new IllegalStateException("host read failure");
            return equipment;
        }
        public Integer readState(VehicleControls.Control control) {
            Integer n = stateReads.get(control); stateReads.put(control, n == null ? 1 : n + 1); return flags.get(control);
        }
        public Integer readControlEquipment(VehicleControls.Control control) {
            if (control == VehicleControls.Control.SUNROOF) return roofEquipped;
            if (control == VehicleControls.Control.REAR_DEFOG) return defogEquipped;
            if (control == VehicleControls.Control.DIESEL_HEATER) return dieselEquipped;
            if (control == VehicleControls.Control.DRIVER_SEAT_HEAT || control == VehicleControls.Control.PASSENGER_SEAT_HEAT)
                return seatsEquipped;
            if (control == VehicleControls.Control.REVERSE_SOUND) return reverseSoundEquipped;
            throw new AssertionError("Unexpected live equipment check for " + control);
        }
        public Integer readPowerMode() {
            CountDownLatch entered = readEntered, release = readRelease;
            if (entered != null) {
                entered.countDown();
                try { if (!release.await(2, TimeUnit.SECONDS)) throw new AssertionError("Timed out waiting for test release"); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            }
            return power;
        }
        public Integer readPowertrain() { return powertrain; }
        public Integer readDriverDoor() { return door; }
        public Integer readSpeedRaw() { return speed; }
        public Integer send(VehicleControls.Control control, boolean enabled) {
            check(Looper.myLooper() != Looper.getMainLooper(), "Send must not run on main queue");
            sends++; sentControl = control; sentValue = enabled;
            if (failSend) throw new IllegalStateException("host send failure");
            if (updateOnSend && Integer.valueOf(1).equals(reply)) {
                int target = control == VehicleControls.Control.SUNROOF ? (enabled ? 6 : 3) : (enabled ? 1 : 0);
                if (enabled && (control == VehicleControls.Control.DRIVER_SEAT_HEAT || control == VehicleControls.Control.PASSENGER_SEAT_HEAT))
                    target = 3;
                flags.put(control, target);
            }
            return reply;
        }
        public Integer call(String service, int transaction, int... args) {
            if ("yfcarinfo".equals(service) && transaction == 22) return readPowerMode();
            if ("yfcarinfo".equals(service) && transaction == 24) return readPowertrain();
            if ("yfcarcontrol".equals(service)) {
                if (transaction == 46) return readState(VehicleControls.Control.SUNROOF);
                if (transaction == 37 && args.length == 1) return send(VehicleControls.Control.SUNROOF, args[0] == 0);
                if (transaction == 26 && args.length == 1 && args[0] == 5) return readState(VehicleControls.Control.REVERSE_SOUND);
                if (transaction == 25 && args.length == 2 && args[0] == 5 && (args[1] == 0 || args[1] == 1))
                    return send(VehicleControls.Control.REVERSE_SOUND, args[1] == 1);
            }
            if ("yfaircondition".equals(service)) {
                if (transaction == 20) return readState(VehicleControls.Control.REAR_DEFOG);
                if (transaction == 19 && args.length == 1) return send(VehicleControls.Control.REAR_DEFOG, args[0] == 1);
                if (transaction == 35 && args.length == 1) {
                    if (args[0] == 0) return readState(VehicleControls.Control.DRIVER_SEAT_HEAT);
                    if (args[0] == 1) return readState(VehicleControls.Control.PASSENGER_SEAT_HEAT);
                    if (args[0] == -236) return readState(VehicleControls.Control.DIESEL_HEATER);
                    if (args[0] == -235) return dieselError;
                    if (args[0] == -231) {
                        dieselFuelReads++;
                        return dieselFuel;
                    }
                }
                if (transaction == 34 && args.length == 2 && args[0] == -236 && (args[1] == 0 || args[1] == 1))
                    return send(VehicleControls.Control.DIESEL_HEATER, args[1] == 1);
                if (transaction == 34 && args.length == 2 && (args[0] == 0 || args[0] == 1) && (args[1] == 0 || args[1] == 3))
                    return send(args[0] == 0 ? VehicleControls.Control.DRIVER_SEAT_HEAT
                            : VehicleControls.Control.PASSENGER_SEAT_HEAT, args[1] == 3);
            }
            throw new AssertionError("Unexpected OEM call " + service + " " + transaction);
        }
    }
    private static final class Fixture {
        final FakeTransport transport = new FakeTransport();
        final Observer observer = new Observer();
        final VehicleControls controls;
        Looper worker;
        Fixture() {
            Looper.resetQueues(); SystemClock.reset();
            controls = new VehicleControls(new Context(), observer, transport);
        }
        void start() { controls.start(); worker = Looper.lastWorker(); drain(); }
        void drain() { worker.drainReady(); Looper.getMainLooper().drainReady(); }
        void advance(long elapsedMs) { SystemClock.advance(elapsedMs); drain(); }
        void refresh() { controls.refresh(); drain(); }
        VehicleControls.State state() { return controls.getState(); }
        void command(VehicleControls.Control control, boolean enabled) {
            switch (control) {
                case AUTO_HOLD: controls.setAutoholdEnabled(enabled); break;
                case CREEP: controls.setCreepEnabled(enabled); break;
                case HDC: controls.setHdcEnabled(enabled); break;
                case SUNROOF: controls.setSunroofOpen(enabled); break;
                case REAR_DEFOG: controls.setRearDefogEnabled(enabled); break;
                case DIESEL_HEATER: controls.setDieselHeaterEnabled(enabled); break;
                default: controls.extendHandles();
            }
            drain();
        }
    }

    private static void commandMapping() {
        VehicleControls.Control[] controls = {VehicleControls.Control.AUTO_HOLD, VehicleControls.Control.CREEP, VehicleControls.Control.HDC};
        int[] codes = {16, 14, 10};
        for (int i = 0; i < controls.length; i++) for (boolean enable : new boolean[]{false, true}) {
            VehicleControls.Command command = VehicleControls.commandFor(controls[i], enable);
            same("yfcarsetup", command.service, "Exact native setup service");
            same(codes[i], command.transaction, "Exact native setter transaction");
            same(enable ? 1 : 0, command.value, "Exact boolean payload");
        }
        VehicleControls.Command handle = VehicleControls.commandFor(VehicleControls.Control.HANDLES, true);
        same("yfcarcontrol", handle.service, "Handle service"); same(76, handle.transaction, "Handle setter"); same(1, handle.value, "Extension only");
        boolean refused = false;
        try { VehicleControls.commandFor(VehicleControls.Control.HANDLES, false); } catch (IllegalArgumentException expected) { refused = true; }
        check(refused, "No retract endpoint"); refused = false;
        try { VehicleControls.commandFor(null, true); } catch (IllegalArgumentException expected) { refused = true; }
        check(refused, "No null/arbitrary control");
    }

    private static void readOnlyLifecycle() {
        Fixture f = new Fixture();
        check(f.state().autoHoldEnabled == null && !f.state().canSetAutoHold, "Constructor starts unknown");
        f.controls.refresh(); f.controls.setHdcEnabled(true); Looper.getMainLooper().drainReady();
        same(VehicleControls.Status.UNAVAILABLE, f.observer.last().status, "Stopped command unavailable");
        same(0, f.transport.readCycles, "No stopped reads"); same(0, f.transport.sends, "No stopped writes");
        f.controls.start(); Looper worker = Looper.lastWorker(); f.controls.start();
        same(worker, Looper.lastWorker(), "Start idempotent"); same(1, worker.queued(), "One initial poll");
        f.worker = worker; f.drain();
        same(Boolean.FALSE, f.state().autoHoldEnabled, "Observed OFF");
        check(f.state().canSetAutoHold && f.state().canSetCreep && f.state().canSetHdc && f.state().canExtendHandles, "Baseline gates open");
        for (int n = 0; n < 3; n++) { SystemClock.advance(1000); f.drain(); }
        same(4, f.transport.readCycles, "One periodic poll per second"); same(0, f.transport.sends, "Start and periodic polls never write");
        f.controls.refresh(); f.drain(); same(1, worker.queued(), "Refresh does not create periodic chains");
        int callbacks = f.observer.states.size();
        f.controls.refresh(); worker.drainReady(); // queue a callback but do not deliver it
        f.controls.stop(); Looper.getMainLooper().drainReady();
        same(callbacks, f.observer.states.size(), "Queued old state is ignored after stop");
        same(0, worker.queued(), "Stop removes periodic chain");
        f.controls.start(); f.worker = Looper.lastWorker(); f.drain();
        check(f.worker != worker, "Restart has a new worker"); same(1, f.worker.queued(), "Restart has one chain");
        same(0, f.transport.sends, "Restart never writes"); f.controls.stop();
    }

    private static void gatesUseFreshReads() {
        Fixture f = new Fixture(); f.start();
        f.transport.power = 0; f.command(VehicleControls.Control.HDC, true);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Fresh power overrides old permitted UI"); same(0, f.transport.sends, "No stale-power write");
        f.transport.power = 2; f.transport.door = 1; f.command(VehicleControls.Control.AUTO_HOLD, true);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Open driver door blocks Auto Hold");
        check(f.state().canSetCreep && f.state().canSetHdc, "Door does not invent extra creep/HDC gate");
        f.transport.flags.put(VehicleControls.Control.AUTO_HOLD, 1); f.command(VehicleControls.Control.AUTO_HOLD, false);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Auto Hold disable has same stock gate");
        same(0, f.transport.sends, "No disable bypass");
        f.transport.door = 0; f.transport.powertrain = 1; f.refresh();
        check(!f.state().canSetAutoHold && f.state().canSetHdc, "Powertrain ready required only for Auto Hold");
        f.transport.powertrain = 2; f.transport.power = 1; f.refresh();
        check(!f.state().canSetAutoHold && !f.state().canSetHdc && !f.state().canSetCreep, "Mode1 not vehicle ON");
        check(f.state().canExtendHandles, "Stock handle action permits nonzero mode1");
        f.transport.power = 3; f.refresh(); check(f.state().canExtendHandles && !f.state().canSetHdc, "Mode3 handle rule remains nonzero");
        f.transport.power = 2; f.transport.speed = 53; f.refresh(); check(f.state().canExtendHandles, "Raw53 truncates physical speed below3");
        f.transport.speed = 54; f.command(VehicleControls.Control.HANDLES, true);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Raw54 is >=3 and blocks handle action");
        check(f.state().canSetHdc && f.state().canSetCreep, "No invented speed gate on HDC/creep");
        for (Integer bad : new Integer[]{null, -1, 65535, 6000}) {
            f.transport.speed = bad; f.command(VehicleControls.Control.HANDLES, true);
            same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Unknown/invalid speed blocks handles");
        }
        for (Integer bad : new Integer[]{null, -1, 4, 65535}) {
            f.transport.power = bad; f.transport.speed = 0; f.refresh();
            check(!f.state().canSetHdc && !f.state().canSetCreep && !f.state().canExtendHandles, "Invalid power cannot authorize");
        }
        f.transport.power = 2;
        for (Integer bad : new Integer[]{null, -1, 4, 65535}) {
            f.transport.powertrain = bad; f.refresh(); check(!f.state().canSetAutoHold, "Invalid powertrain cannot authorize Auto Hold");
        }
        f.transport.powertrain = 2;
        for (Integer bad : new Integer[]{null, -1, 1, 2, 3, 4, 65535}) {
            f.transport.door = bad; f.refresh(); check(!f.state().canSetAutoHold, "Only confirmed driver-door0 is closed");
        }
        same(0, f.transport.sends, "Every blocked path was read-only"); f.controls.stop();
    }

    private static void capabilitiesAndUnknown() {
        Fixture f = new Fixture(); f.start();
        for (Integer bad : new Integer[]{null, -1, 2, 255, 65535}) {
            for (VehicleControls.Control c : VehicleControls.Control.values()) f.transport.flags.put(c, bad);
            f.refresh();
            check(f.state().autoHoldEnabled == null && f.state().creepEnabled == null && f.state().hdcEnabled == null, "Invalid ON/OFF remains unknown");
            check(!f.state().canSetAutoHold && !f.state().canSetCreep && !f.state().canSetHdc, "Unknown current flags cannot toggle");
            check(f.state().canExtendHandles, "Action availability does not depend on unproven handle position");
            same(null, f.state().handlesRaw, "Invalid handle diagnostic rejected");
        }
        f.transport.equipment.hasAutoHold = f.transport.equipment.hasHdc = false;
        f.transport.equipment.hasCreep = f.transport.equipment.hasPowerHandles = false;
        f.transport.roofEquipped = f.transport.defogEquipped = f.transport.dieselEquipped = 0;
        f.refresh();
        check(!f.state().hasAutoHold && !f.state().hasHdc && !f.state().hasCreep && !f.state().hasPowerHandles, "Current equipment controls presence");
        same(null, f.state().handlesRaw, "Absent hardware has no diagnostic state");
        int reads = f.transport.stateReads.get(VehicleControls.Control.AUTO_HOLD);
        for (VehicleControls.Control c : VehicleControls.Control.values()) {
            if (c == VehicleControls.Control.STEERING || c == VehicleControls.Control.ESP) continue;
            f.command(c, true); same(VehicleControls.Status.UNAVAILABLE, f.observer.last().status, "Missing equipment rejects explicit command");
        }
        same(reads, f.transport.stateReads.get(VehicleControls.Control.AUTO_HOLD), "Absent options are not queried");
        same(0, f.transport.sends, "Missing hardware never writes");
        f.transport.failRead = true; f.refresh();
        check(!f.state().hasAutoHold && !f.state().hasHdc && !f.state().hasCreep && !f.state().hasPowerHandles,
                "Failed read retains last equipment rather than resurrecting saved profile options");
        check(f.state().autoHoldEnabled == null && !f.state().canSetAutoHold, "Read failure remains unknown and unavailable");
        f.controls.stop();
    }

    private static void explicitCommandsAndReadback() {
        Fixture f = new Fixture(); f.start();
        f.controls.setAutoholdEnabled(true); f.controls.setCreepEnabled(true); f.drain();
        same(1, f.transport.sends, "Queued duplicate sends only once");
        same(VehicleControls.Control.AUTO_HOLD, f.transport.sentControl, "Original control retained"); check(f.transport.sentValue, "Original true retained");
        boolean blocked = false, busy = false;
        for (VehicleControls.Result result : f.observer.results) if (result.status == VehicleControls.Status.BLOCKED) blocked = true;
        for (VehicleControls.State state : f.observer.states) if (state.pendingControl != null) {
            busy = true; check(!state.canSetAutoHold && !state.canSetCreep && !state.canSetHdc && !state.canExtendHandles, "Pending command disables all actions");
            same(Boolean.FALSE, state.autoHoldEnabled, "Busy snapshot does not optimistically flip state");
        }
        check(blocked && busy, "Duplicate result and pending state are emitted");
        same(VehicleControls.Status.SENT, f.observer.last().status, "Native accepted result is SENT");
        check(f.observer.last().commandSent, "SENT has commandSent marker");
        same(Boolean.FALSE, f.state().autoHoldEnabled, "Accepted command alone does not prove enabled");
        same(null, f.state().pendingControl, "Readback clears pending");
        SystemClock.advance(4000); f.drain(); same(1, f.transport.sends, "No automatic retry when readback unchanged");
        f.transport.flags.put(VehicleControls.Control.AUTO_HOLD, 1); f.refresh();
        f.command(VehicleControls.Control.AUTO_HOLD, true); same(VehicleControls.Status.ALREADY_SET, f.observer.last().status, "Same desired state is no-op");
        same(1, f.transport.sends, "No redundant write");
        f.transport.updateOnSend = true; f.command(VehicleControls.Control.AUTO_HOLD, false);
        same(Boolean.FALSE, f.state().autoHoldEnabled, "Actual returned readback OFF is reflected"); check(!f.transport.sentValue, "Explicit disabling writes0");
        f.command(VehicleControls.Control.CREEP, true); same(Boolean.TRUE, f.state().creepEnabled, "Creep observed ON");
        f.command(VehicleControls.Control.HDC, true); same(Boolean.TRUE, f.state().hdcEnabled, "HDC observed ON");
        f.command(VehicleControls.Control.HANDLES, true); same(VehicleControls.Control.HANDLES, f.transport.sentControl, "Handle action sent");
        check(f.transport.sentValue, "Handle can only extend"); f.controls.stop();
    }

    private static void failuresNeverBecomeSuccess() {
        Fixture f = new Fixture(); f.start();
        for (Integer reply : new Integer[]{null, -1, 0, 2, 255, 65535}) {
            f.transport.reply = reply; f.command(VehicleControls.Control.HDC, true);
            same(VehicleControls.Status.FAILED, f.observer.last().status, "Only exact native1 accepted");
            check(!f.observer.last().commandSent, "Rejected reply never claims sent");
            same(Boolean.FALSE, f.state().hdcEnabled, "Failure never invents enabled state");
        }
        f.transport.failSend = true; f.command(VehicleControls.Control.HDC, true);
        same(VehicleControls.Status.FAILED, f.observer.last().status, "Send exception reported");
        same(null, f.state().pendingControl, "Failed send releases pending");
        int sends = f.transport.sends; f.transport.failRead = true; f.command(VehicleControls.Control.CREEP, true);
        same(VehicleControls.Status.FAILED, f.observer.last().status, "Fresh read exception rejects command");
        same(sends, f.transport.sends, "No command after read failure");
        check(f.state().autoHoldEnabled == null && !f.state().canSetAutoHold, "Failed poll invalidates prior state"); f.controls.stop();
    }

    private static void roofGuardsAndFeedback() {
        VehicleControls.Control roof = VehicleControls.Control.SUNROOF;
        Fixture f = new Fixture(); f.start();
        f.transport.roofEquipped = null; f.command(roof, true);
        same(VehicleControls.Status.UNAVAILABLE, f.observer.last().status, "Saved equipment cannot authorize a roof write");
        f.transport.roofEquipped = 1;
        f.transport.power = 0; f.command(roof, true);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Roof needs the fresh READY-power gate");
        f.transport.power = 2;
        for (Integer state : new Integer[]{null, -1, 1, 2, 4, 5, 7}) {
            f.transport.flags.put(roof, state); f.command(roof, true);
            same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Unknown/intermediate/protection state blocks full opening");
        }
        f.transport.flags.put(roof, 3); f.command(roof, false);
        same(VehicleControls.Status.ALREADY_SET, f.observer.last().status, "Leaving a closed roof closed writes nothing");
        same(0, f.transport.sends, "Guarded and already-at-target cases send nothing");

        f.transport.speed = 300; // The audited OEM roof policy does not use the handle speed gate.
        f.command(roof, true);
        same(1, f.transport.sends, "One explicit roof write");
        same(roof, f.state().pendingControl, "Pending survives transport acceptance");
        f.command(roof, false);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "While pending a second roof tap sends nothing");
        f.transport.flags.put(roof, 6); f.advance(350);
        same(roof, f.state().pendingControl, "One matching read is not an acknowledgement");
        f.transport.flags.put(roof, 5); f.advance(350);
        f.transport.flags.put(roof, 6); f.advance(350); f.advance(350);
        same(roof, f.state().pendingControl, "A mismatched sample restarts the verification streak");
        f.advance(350);
        same(null, f.state().pendingControl, "Stable readback clears pending");
        same(VehicleControls.Status.CONFIRMED, f.observer.last().status, "Actual full-open status confirms the target");

        f.command(roof, false);
        f.transport.flags.put(roof, 4); f.advance(350);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Protection during travel cancels feedback wait");
        check(f.observer.last().commandSent, "Protection happened after the explicit close write");
        f.advance(20000);
        same(2, f.transport.sends, "Protection never triggers another close, an open, or a stop command");
        f.controls.stop();
    }

    private static void rearDefogTimedReadback() {
        VehicleControls.Control defog = VehicleControls.Control.REAR_DEFOG;
        Fixture f = new Fixture(); f.start();
        f.transport.flags.put(defog, null); f.command(defog, true);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Unknown rear circuit readback blocks changes");
        f.transport.flags.put(defog, 0); f.transport.reply = 0; f.command(defog, true);
        same(VehicleControls.Status.FAILED, f.observer.last().status, "Reported setter failure is immediate");
        same(null, f.state().pendingControl, "Rejected reply does not arm confirmation");
        f.transport.reply = 1; f.command(defog, true);
        f.advance(5100);
        same(VehicleControls.Status.UNCONFIRMED, f.observer.last().status, "No target observation before timeout");
        check(f.observer.last().commandSent, "Timeout distinguishes accepted request from missing feedback");
        same(2, f.transport.sends, "No retry on rear defog timeout");
        f.transport.flags.put(defog, 1); f.transport.updateOnSend = true;
        f.command(defog, false); f.advance(350); f.advance(350); f.advance(350);
        same(VehicleControls.Status.CONFIRMED, f.observer.last().status, "Read back physical switch OFF");
        f.command(defog, true);
        int results = f.observer.results.size();
        f.controls.stop(); f.advance(5000);
        same(results, f.observer.results.size(), "Stopped confirmation has no late callback");
        same(4, f.transport.sends, "Exactly one write for each explicit authorized request");
    }

    private static void dieselHeaterGuardsAndFeedback() {
        VehicleControls.Control diesel = VehicleControls.Control.DIESEL_HEATER;
        Fixture f = new Fixture();
        f.start();
        for (boolean enabled : new boolean[]{true, false}) {
            for (Integer equipment : new Integer[]{null, 0, 2}) {
                f.transport.dieselEquipped = equipment;
                f.command(diesel, enabled);
                same(VehicleControls.Status.UNAVAILABLE, f.observer.last().status, "Diesel requires live equipped status for either direction");
            }
            f.transport.dieselEquipped = 1;
            for (Integer power : new Integer[]{null, 0, 1, 3}) {
                f.transport.power = power;
                f.command(diesel, enabled);
                same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Diesel requires fresh stock power mode 2");
            }
            f.transport.power = 2;
            int previousFuelReads = f.transport.dieselFuelReads;
            for (Integer powertrain : new Integer[]{null, 0, 1, 3, 4}) {
                f.transport.powertrain = powertrain;
                f.command(diesel, enabled);
                same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Diesel requires fresh READY");
                same(previousFuelReads, f.transport.dieselFuelReads, "Fuel must not be queried outside READY");
                same(0, f.transport.sends, "No diesel command outside READY");
            }
            f.transport.powertrain = 2;
            for (Integer error : new Integer[]{null, 1, 2}) {
                f.transport.dieselError = error;
                f.command(diesel, enabled);
                same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Diesel requires a known clear error flag");
            }
            f.transport.dieselError = 0;
            for (Integer fuel : new Integer[]{null, 0, 3}) {
                f.transport.dieselFuel = fuel;
                f.command(diesel, enabled);
                same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Diesel requires a known adequate fuel flag");
            }
            f.transport.dieselFuel = 1;
            f.transport.flags.put(diesel, null);
            f.command(diesel, enabled);
            same(VehicleControls.Status.BLOCKED, f.observer.last().status, "Unknown diesel permission cannot authorize a write");
            f.transport.flags.put(diesel, enabled ? 1 : 0);
            f.command(diesel, enabled);
            same(VehicleControls.Status.ALREADY_SET, f.observer.last().status, "A matching permission is a no-op");
        }
        same(0, f.transport.sends, "No blocked or redundant diesel writes");

        f.command(diesel, true);
        same(1, f.transport.sends, "One explicit ON request");
        same(diesel, f.state().pendingControl, "Heater request remains pending after transport returns 1");
        f.command(diesel, false);
        same(VehicleControls.Status.BLOCKED, f.observer.last().status, "A second request while pending cannot write");
        f.transport.flags.put(diesel, 1);
        f.advance(350);
        f.transport.power = 0;
        f.advance(1050);
        same(diesel, f.state().pendingControl, "An old ON cache does not confirm after power loss");
        f.transport.power = 2;
        f.advance(350); f.advance(350);
        same(diesel, f.state().pendingControl, "Loss of power resets the confirmation streak");
        f.advance(350);
        same(VehicleControls.Status.CONFIRMED, f.observer.last().status, "Three current permission samples confirm ON");
        check(f.observer.last().message.contains("разрешён"), "Confirmation describes permission");

        f.command(diesel, false);
        f.advance(5100);
        same(VehicleControls.Status.UNCONFIRMED, f.observer.last().status, "OFF without matching readback times out");
        check(f.observer.last().commandSent, "Timeout retains the accepted request marker");
        same(2, f.transport.sends, "Timed-out request is never retried");
        f.controls.stop();
    }

    private static void stopDuringFreshRead() throws Exception {
        final Fixture f = new Fixture(); f.start();
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        f.transport.readEntered = entered; f.transport.readRelease = release;
        f.controls.setHdcEnabled(true);
        final Throwable[] failure = new Throwable[1];
        Thread work = new Thread(new Runnable() { public void run() { try { f.worker.runOneReady(); } catch (Throwable t) { failure[0] = t; } } });
        work.start(); check(entered.await(2, TimeUnit.SECONDS), "Fresh request read entered");
        int callbacks = f.observer.states.size(), results = f.observer.results.size();
        f.controls.stop(); release.countDown(); work.join(2000);
        check(!work.isAlive(), "Stopped read completed"); if (failure[0] != null) throw new AssertionError(failure[0]);
        Looper.getMainLooper().drainReady(); same(0, f.transport.sends, "Stop during fresh read prevents later write");
        same(callbacks, f.observer.states.size(), "Stopped worker state not published"); same(results, f.observer.results.size(), "Stopped worker result not published");
        f.transport.readEntered = f.transport.readRelease = null; f.start();
        f.command(VehicleControls.Control.HDC, true); same(1, f.transport.sends, "Restart can receive a new explicit request"); f.controls.stop();
    }

    private static void stopDuringRoofPreflight() throws Exception {
        final Fixture f = new Fixture(); f.start();
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        f.transport.readEntered = entered; f.transport.readRelease = release;
        f.controls.setSunroofOpen(true);
        final Throwable[] failure = new Throwable[1];
        Thread work = new Thread(new Runnable() { public void run() {
            try { f.worker.runOneReady(); } catch (Throwable t) { failure[0] = t; }
        } });
        work.start(); check(entered.await(2, TimeUnit.SECONDS), "Roof preflight checks fresh vehicle power");
        f.controls.stop(); release.countDown(); work.join(2000);
        check(!work.isAlive(), "Stopped roof preflight finished");
        if (failure[0] != null) throw new AssertionError(failure[0]);
        Looper.getMainLooper().drainReady();
        same(0, f.transport.sends, "Roof request canceled before setter cannot resume after stop");
        same(0, f.observer.results.size(), "Stopped roof control has no result to leak into another service generation");
    }

    private static final class RecordingBinder implements IBinder {
        final String service;
        boolean alive = true, transactResult = true, throwRemote;
        int replyWords = 1, commands;
        int lastCode, lastValue, lastFlags, roofState = 3, defogState;
        int dieselState, dieselError, dieselFuel = 2, dieselSelector;
        int powerMode = 2, speedRaw, epsMode = 1, escMode = 1;
        RecordingBinder(String service) { this.service = service; }
        public boolean isBinderAlive() { return alive; }
        public boolean transact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            same(service, data.token, "Native descriptor must match service"); same(0, flags, "Synchronous transact flag");
            if (throwRemote) throw new RemoteException("host unavailable");
            boolean command = "yfcarsetup".equals(service) && (code == 16 || code == 14 || code == 10 || code == 3 || code == 8)
                    || "yfcarcontrol".equals(service) && (code == 76 || code == 37)
                    || "yfaircondition".equals(service) && code == 19;
            int value;
            if ("yfaircondition".equals(service) && code == 34) {
                same(2, data.ints.size(), "Diesel setter has exactly two ints");
                dieselSelector = data.ints.get(0);
                same(-236, dieselSelector, "Diesel setter does not touch seat or battery heat");
                commands++;
                lastCode = code; lastValue = data.ints.get(1); lastFlags = flags; value = 1;
            } else if (command) {
                same(1, data.ints.size(), "Setter has exactly one int"); commands++;
                lastCode = code; lastValue = data.ints.get(0); lastFlags = flags; value = 1;
            } else if ("yfcarinfo".equals(service)) {
                check(code == 22 || code == 24 || code == 5 || code == 15, "Only audited operational getters");
                same(code == 5 ? 1 : 0, data.ints.size(), "Exact operational getter arity");
                if (code == 5) same(0, data.ints.get(0), "Door read is driver door only");
                value = code == 22 ? powerMode : code == 24 ? 2 : code == 15 ? speedRaw : 0;
            } else if ("yfcarsetup".equals(service) && (code == 4 || code == 9)) {
                same(0, data.ints.size(), "EPS and ESC getters have no payload");
                value = code == 4 ? epsMode : escMode;
            } else if ("yfaircondition".equals(service) && code == 35) {
                same(1, data.ints.size(), "Diesel getter has exactly one int");
                int selector = data.ints.get(0);
                check(selector == -236 || selector == -235 || selector == -231, "Diesel reads only verified selectors");
                value = selector == -236 ? dieselState : selector == -235 ? dieselError : dieselFuel;
            } else {
                check("yfcarsetup".equals(service) && (code == 17 || code == 15 || code == 11)
                        || "yfcarcontrol".equals(service) && (code == 77 || code == 46)
                        || "yfaircondition".equals(service) && code == 20, "Only audited quick-control readback getters");
                same(0, data.ints.size(), "State getter has no payload");
                value = "yfcarcontrol".equals(service) && code == 46 ? roofState
                        : "yfaircondition".equals(service) ? defogState : 0;
            }
            for (int i = 0; i < replyWords; i++) reply.writeInt(value);
            return transactResult;
        }
    }

    private static void nativeTransportContract() {
        Looper.resetQueues(); SystemClock.reset(); Parcel.reset(); ServiceManager.SERVICES.clear();
        RecordingBinder info = new RecordingBinder("yfcarinfo"), setup = new RecordingBinder("yfcarsetup"), control = new RecordingBinder("yfcarcontrol");
        ServiceManager.SERVICES.put("yfcarinfo", info); ServiceManager.SERVICES.put("yfcarsetup", setup); ServiceManager.SERVICES.put("yfcarcontrol", control);
        Observer observer = new Observer(); VehicleControls controls = new VehicleControls(new Context(), observer);
        controls.start(); Looper worker = Looper.lastWorker(); worker.drainReady(); Looper.getMainLooper().drainReady();
        same(0, setup.commands + control.commands, "Native start only reads");
        controls.setHdcEnabled(true); worker.drainReady(); Looper.getMainLooper().drainReady();
        same(1, setup.commands, "Native exact explicit setter executed"); same(10, setup.lastCode, "Native HDC transaction10"); same(1, setup.lastValue, "Native HDC payload1");
        same(VehicleControls.Status.SENT, observer.last().status, "One raw int1 accepted without Java exception header");
        setup.replyWords = 2; controls.refresh(); worker.drainReady(); Looper.getMainLooper().drainReady();
        check(controls.getState().hdcEnabled == null && !controls.getState().canSetHdc, "Two-word Java-style reply rejected");
        setup.replyWords = 0; controls.refresh(); worker.drainReady(); Looper.getMainLooper().drainReady();
        same(null, controls.getState().autoHoldEnabled, "Empty reply rejected");
        setup.replyWords = 1; setup.transactResult = false; controls.refresh(); worker.drainReady(); Looper.getMainLooper().drainReady();
        same(null, controls.getState().creepEnabled, "False transact result rejected");
        setup.transactResult = true; setup.throwRemote = true; controls.refresh(); worker.drainReady(); Looper.getMainLooper().drainReady();
        same(null, controls.getState().hdcEnabled, "Remote failure becomes unknown");
        info.alive = false; controls.extendHandles(); worker.drainReady(); Looper.getMainLooper().drainReady();
        same(VehicleControls.Status.BLOCKED, observer.last().status, "Dead native operational service blocks command");
        same(0, control.commands, "No handle command without power/speed evidence");
        controls.stop(); same(Parcel.obtained, Parcel.recycled, "All native parcels recycled on every success/failure path");
        ServiceManager.SERVICES.clear();
    }

    private static void nativeRoofAndRearDefogContract() {
        Looper.resetQueues(); SystemClock.reset(); Parcel.reset(); ServiceManager.SERVICES.clear();
        RecordingBinder info = new RecordingBinder("yfcarinfo"), setup = new RecordingBinder("yfcarsetup");
        RecordingBinder control = new RecordingBinder("yfcarcontrol"), hvac = new RecordingBinder("yfaircondition");
        ServiceManager.SERVICES.put(info.service, info); ServiceManager.SERVICES.put(setup.service, setup);
        ServiceManager.SERVICES.put(control.service, control); ServiceManager.SERVICES.put(hvac.service, hvac);
        Observer observer = new Observer(); VehicleControls controls = new VehicleControls(new Context(), observer);
        controls.start(); Looper worker = Looper.lastWorker(); worker.drainReady();
        controls.setSunroofOpen(true); worker.drainReady(); Looper.getMainLooper().drainReady();
        same(0, control.commands, "Native route validates live equipment, not the fallback profile");
        Equipment.live = new Equipment();
        controls.setSunroofOpen(true); worker.drainReady();
        same(1, control.commands, "Single audited native roof command"); same(37, control.lastCode, "Native roof setter tx37"); same(0, control.lastValue, "Open payload raw0");
        control.roofState = 6;
        for (int i = 0; i < 3; i++) { SystemClock.advance(350); worker.drainReady(); }
        controls.setRearDefogEnabled(true); worker.drainReady();
        same(1, hvac.commands, "Single shared defog command"); same(19, hvac.lastCode, "Native defog setter tx19"); same(1, hvac.lastValue, "Defog ON payload raw1");
        hvac.defogState = 1;
        for (int i = 0; i < 3; i++) { SystemClock.advance(350); worker.drainReady(); }
        Looper.getMainLooper().drainReady();
        same(VehicleControls.Status.CONFIRMED, observer.last().status, "Native GET20 readback confirms defog");
        controls.stop(); Equipment.live = null;
        same(Parcel.obtained, Parcel.recycled, "No native parcel leaks");
        ServiceManager.SERVICES.clear();
    }

    private static void nativeDieselContract() {
        Looper.resetQueues(); SystemClock.reset(); Parcel.reset(); ServiceManager.SERVICES.clear();
        RecordingBinder info = new RecordingBinder("yfcarinfo"), setup = new RecordingBinder("yfcarsetup");
        RecordingBinder control = new RecordingBinder("yfcarcontrol"), hvac = new RecordingBinder("yfaircondition");
        ServiceManager.SERVICES.put(info.service, info); ServiceManager.SERVICES.put(setup.service, setup);
        ServiceManager.SERVICES.put(control.service, control); ServiceManager.SERVICES.put(hvac.service, hvac);
        Observer observer = new Observer();
        VehicleControls controls = new VehicleControls(new Context(), observer);
        controls.start();
        Looper worker = Looper.lastWorker();
        worker.drainReady();
        controls.setDieselHeaterEnabled(true); worker.drainReady();
        same(0, hvac.commands, "Saved profile cannot authorize first diesel write");
        for (Equipment unsupported : new Equipment[]{new Equipment(0, 6), new Equipment(1, 5), new Equipment(-1, 6)}) {
            Equipment.live = unsupported;
            controls.setDieselHeaterEnabled(true); worker.drainReady();
            same(0, hvac.commands, "Unsupported or unknown live equipment cannot authorize diesel writes");
        }

        Equipment.live = new Equipment(1, 6);
        hvac.dieselFuel = 1;
        controls.setDieselHeaterEnabled(true); worker.drainReady();
        same(1, hvac.commands, "First exact native diesel write");
        same(34, hvac.lastCode, "Native utility heater setter transaction");
        same(-236, hvac.dieselSelector, "Exact cabin assistance selector");
        same(1, hvac.lastValue, "ON payload raw1");
        hvac.dieselState = 1;
        for (int i = 0; i < 3; i++) { SystemClock.advance(350); worker.drainReady(); }
        Looper.getMainLooper().drainReady();
        same(VehicleControls.Status.CONFIRMED, observer.last().status, "Getter confirms ON permission");

        Equipment.live = new Equipment(1, 7);
        controls.setDieselHeaterEnabled(false); worker.drainReady();
        same(2, hvac.commands, "Second exact native diesel write");
        same(0, hvac.lastValue, "OFF payload raw0");
        hvac.dieselState = 0;
        for (int i = 0; i < 3; i++) { SystemClock.advance(350); worker.drainReady(); }
        Looper.getMainLooper().drainReady();
        same(VehicleControls.Status.CONFIRMED, observer.last().status, "Getter confirms OFF permission");
        same(0, info.commands + setup.commands + control.commands, "Diesel toggle sends no other controls");
        controls.stop(); Equipment.live = null;
        same(Parcel.obtained, Parcel.recycled, "No native parcel leaks in diesel route");
        ServiceManager.SERVICES.clear();
    }

    private static void nativeSteeringAndEspContract() {
        Looper.resetQueues(); SystemClock.reset(); Parcel.reset(); ServiceManager.SERVICES.clear();
        RecordingBinder info = new RecordingBinder("yfcarinfo"), setup = new RecordingBinder("yfcarsetup");
        ServiceManager.SERVICES.put(info.service, info); ServiceManager.SERVICES.put(setup.service, setup);
        Observer observer = new Observer();
        VehicleControls controls = new VehicleControls(new Context(), observer, true);
        controls.start();
        Looper worker = Looper.lastWorker();
        Runnable drain = () -> { worker.drainReady(); Looper.getMainLooper().drainReady(); };
        Runnable confirm = () -> { for (int i = 0; i < 3; i++) { SystemClock.advance(350); drain.run(); } };
        drain.run();
        check(!controls.getState().hasSteering && !controls.getState().hasEsp, "No settings without vehicle capabilities");
        controls.setSteeringMode(1); drain.run();
        same(VehicleControls.Status.UNAVAILABLE, observer.last().status, "No write based on cached profile alone");

        Equipment.live = new Equipment();
        Equipment.live.hasSteeringMode = true;
        Equipment.live.hasEspMode = true;
        controls.refresh(); drain.run();
        same(0, controls.getState().steeringMode, "OEM EPS raw1 is Standard");
        same(0, controls.getState().espMode, "OEM ESC raw1 is Normal");
        same(0, setup.commands, "Reading optional modes never writes");

        controls.setSteeringMode(1); drain.run();
        same(3, setup.lastCode, "EPS uses setter tx3");
        same(3, setup.lastValue, "EPS Sport uses raw3");
        same(VehicleControls.Control.STEERING, controls.getState().pendingControl, "Wait for EPS feedback");
        same(0, controls.getState().steeringMode, "Successful transport does not optimistically change EPS");
        setup.epsMode = 3; confirm.run();
        same(1, controls.getState().steeringMode, "EPS readback publishes Sport");
        same(VehicleControls.Status.CONFIRMED, observer.last().status, "EPS confirmed by observed mode only");

        controls.setSteeringMode(0); drain.run();
        same(1, setup.lastValue, "EPS Standard uses raw1");
        SystemClock.advance(5000); drain.run();
        same(VehicleControls.Status.UNCONFIRMED, observer.last().status, "Unchanged EPS readback times out");
        same(1, controls.getState().steeringMode, "Timeout preserves real EPS state");
        same(2, setup.commands, "No automatic EPS retry");

        setup.epsMode = 2; controls.refresh(); drain.run();
        same(2, controls.getState().steeringMode, "Externally set OEM Comfort mode is decoded");
        boolean refused = false;
        try { controls.setSteeringMode(2); } catch (IllegalArgumentException expected) { refused = true; }
        check(refused, "Comfort cannot be selected in this vehicle's menu");

        info.speedRaw = 1;
        controls.setEspMode(2); drain.run();
        same(VehicleControls.Status.BLOCKED, observer.last().status, "Even small positive fresh raw speed blocks ESP Off");
        same(2, setup.commands, "Speed check precedes the ESP write");
        check(controls.getState().canSetEsp && controls.getState().espOffReason != null, "ESP modes share no unnecessary speed gate");
        info.speedRaw = -1;
        controls.setEspMode(2); drain.run();
        same(VehicleControls.Status.BLOCKED, observer.last().status, "Unknown speed blocks ESP Off");
        info.speedRaw = 0;
        info.powerMode = 0;
        controls.setEspMode(1); drain.run();
        same(VehicleControls.Status.BLOCKED, observer.last().status, "Fresh power-off overrides stale ESP UI");
        info.powerMode = 2;
        setup.escMode = 255;
        controls.setEspMode(1); drain.run();
        same(VehicleControls.Status.BLOCKED, observer.last().status, "Unknown ESC feedback cannot authorize a mode change");
        same(2, setup.commands, "No writes while ESP preconditions fail");
        setup.escMode = 1;
        controls.setEspMode(1); drain.run();
        same(8, setup.lastCode, "ESP uses setter tx8");
        same(2, setup.lastValue, "ESP Sport uses raw2");
        setup.escMode = 2; confirm.run();
        controls.setEspMode(2); drain.run();
        same(0, setup.lastValue, "ESP Off uses raw0 at confirmed standstill");
        setup.escMode = 0; confirm.run();
        same(2, controls.getState().espMode, "ESP raw0 publishes Off after readback");
        controls.setEspMode(0); drain.run();
        same(1, setup.lastValue, "ESP Normal uses raw1");
        setup.escMode = 1; confirm.run();
        same(5, setup.commands, "Exactly five requested and permitted mode writes");
        controls.stop(); Equipment.live = null;
        same(Parcel.obtained, Parcel.recycled, "No native parcel leaks in EPS/ESP routes");
        ServiceManager.SERVICES.clear();
    }

    private static void sampleComfort(ReadyComfort comfort, VehicleState vehicle) {
        vehicle.sampleElapsedMs = SystemClock.elapsedRealtime();
        comfort.sample(vehicle, vehicle.sampleElapsedMs);
    }

    private static VehicleControls.Result finishComfort(Fixture f) {
        f.drain();
        for (int i = 0; i < 3; i++) f.advance(350);
        return f.observer.last();
    }

    /**
     * One run of the rear heating as the service sees it: the switch goes on, is read every few
     * seconds, and goes off after the given time. The reading before it must be OFF.
     */
    private static void heatingRun(ReadyComfort comfort, VehicleState vehicle, Fixture f, long lastsMs) {
        vehicle.rearDefogEnabled = true;
        sampleComfort(comfort, vehicle);
        long left = lastsMs;
        while (left > 4000) { f.advance(4000); left -= 4000; sampleComfort(comfort, vehicle); }
        f.advance(left);
        vehicle.rearDefogEnabled = false;
        f.transport.flags.put(VehicleControls.Control.REAR_DEFOG, 0);
        sampleComfort(comfort, vehicle);
    }

    private static void readyComfort() {
        Fixture f = new Fixture(); f.transport.updateOnSend = true; f.start(); f.advance(1);
        SharedPreferences ui = new Context().preferences, memory = new Context().preferences;
        VehicleState vehicle = new VehicleState();
        vehicle.equipment.hasRearDefog = vehicle.equipment.hasSeatHeating = true;
        vehicle.equipment.hasReverseSound = true;
        vehicle.powerModeRaw = 2; vehicle.powertrainModeRaw = 2;
        vehicle.rearDefogEnabled = vehicle.driverSeatHeating = vehicle.passengerSeatHeating = vehicle.reverseSoundEnabled = false;
        ReadyComfort comfort = new ReadyComfort(ui, memory, "boot-A", f.controls);
        sampleComfort(comfort, vehicle); f.drain();
        same(0, f.transport.sends, "Every auto setting is off by default");
        ui.edit().putBoolean(ComfortPreferences.AUTO_REAR_DEFOG, true)
                .putBoolean(ComfortPreferences.AUTO_DRIVER_SEAT_HEAT, true)
                .putBoolean(ComfortPreferences.AUTO_PASSENGER_SEAT_HEAT, true).apply();
        vehicle.powertrainModeRaw = null;
        sampleComfort(comfort, vehicle); f.drain();
        same(0, f.transport.sends, "Power alone does not establish READY");
        vehicle.powertrainModeRaw = 2;
        for (VehicleControls.Control selected : new VehicleControls.Control[]{VehicleControls.Control.REAR_DEFOG,
                VehicleControls.Control.DRIVER_SEAT_HEAT, VehicleControls.Control.PASSENGER_SEAT_HEAT}) {
            sampleComfort(comfort, vehicle); sampleComfort(comfort, vehicle);
            VehicleControls.Result result = finishComfort(f);
            same(selected, f.transport.sentControl, "Apply one known ready control at a time");
            same(VehicleControls.Status.CONFIRMED, result.status, "Use native readback before reporting success");
            check(comfort.complete(result), "Automatic feedback stays out of UI notices");
        }
        same(3, f.transport.sends, "No duplicate in-flight comfort writes");
        ReadyComfort restarted = new ReadyComfort(ui, memory, "boot-A", f.controls);
        sampleComfort(restarted, vehicle); f.drain();
        same(3, f.transport.sends, "Same boot and READY persist consumed auto requests");
        vehicle.powertrainModeRaw = 1;
        sampleComfort(restarted, vehicle); f.drain();
        vehicle.powertrainModeRaw = 2;
        f.transport.flags.put(VehicleControls.Control.REAR_DEFOG, 0);
        sampleComfort(restarted, vehicle);
        check(restarted.complete(finishComfort(f)), "A true new READY interval rearms automatic heat");
        same(4, f.transport.sends, "First known OFF on the new READY interval may be enabled");

        ui.edit().putBoolean(ComfortPreferences.AUTO_REAR_DEFOG, false)
                .putBoolean(ComfortPreferences.AUTO_DRIVER_SEAT_HEAT, false)
                .putBoolean(ComfortPreferences.AUTO_PASSENGER_SEAT_HEAT, false)
                .putBoolean(ComfortPreferences.KEEP_REAR_DEFOG, true).apply();
        vehicle.rearDefogEnabled = true;
        sampleComfort(restarted, vehicle);
        vehicle.rearDefogEnabled = null;
        sampleComfort(restarted, vehicle);
        vehicle.rearDefogEnabled = false;
        sampleComfort(restarted, vehicle); f.drain();
        same(4, f.transport.sends, "Unknown sample prevents inferring a rear-heating OFF edge");
        vehicle.rearDefogEnabled = true;
        sampleComfort(restarted, vehicle); f.advance(5000);
        vehicle.rearDefogEnabled = false;
        sampleComfort(restarted, vehicle); f.drain();
        same(4, f.transport.sends, "Interrupted polling must not infer the heating edge across a stale gap");
        heatingRun(restarted, vehicle, f, 10 * MINUTE);
        check(restarted.complete(finishComfort(f)), "Observed ON to OFF triggers keep in READY");
        same(5, f.transport.sends, "Rear-only equipment can use keep heating");
        check(restarted.manual(VehicleControls.Control.REAR_DEFOG, false), "Manual heating OFF accepted");
        check(!restarted.complete(finishComfort(f)), "Manual result remains visible to the driver");
        vehicle.rearDefogEnabled = true;
        ReadyComfort stopped = new ReadyComfort(ui, memory, "boot-A", f.controls);
        sampleComfort(stopped, vehicle);
        vehicle.rearDefogEnabled = false;
        sampleComfort(stopped, vehicle); f.drain();
        same(6, f.transport.sends, "Manual rear OFF survives a process restart within this READY interval");

        ui.edit().putBoolean(ComfortPreferences.KEEP_REVERSE_SOUND, true).apply();
        vehicle.reverseSoundEnabled = false;
        f.transport.flags.put(VehicleControls.Control.REVERSE_SOUND, 0);
        sampleComfort(stopped, vehicle); f.drain();
        same(6, f.transport.sends, "Already muted reverse sound is captured with no write");
        // A new boot invalidates READY memory but preserves the user's explicitly enabled sound preference.
        ReadyComfort newBoot = new ReadyComfort(ui, memory, "boot-B", f.controls);
        vehicle.reverseSoundEnabled = null;
        sampleComfort(newBoot, vehicle); f.drain();
        same(6, f.transport.sends, "Missing reverse setting ignores the saved target until readback");
        vehicle.reverseSoundEnabled = true;
        f.transport.flags.put(VehicleControls.Control.REVERSE_SOUND, 1);
        sampleComfort(newBoot, vehicle); sampleComfort(newBoot, vehicle);
        check(newBoot.complete(finishComfort(f)), "Remembered reverse choice is restored once after new boot");
        same(VehicleControls.Control.REVERSE_SOUND, f.transport.sentControl, "Only reverse sound channel 5 was touched");
        check(!f.transport.sentValue, "Previous OFF stays OFF");
        same(7, f.transport.sends, "Single action for restored reverse sound");

        // Worker preflight must refuse a stale UI READY state or an unsupported seat.
        f.transport.powertrain = 1;
        check(f.controls.requestComfort(VehicleControls.Control.DRIVER_SEAT_HEAT, false, true), "Queued for worker preflight");
        same(VehicleControls.Status.BLOCKED, finishComfort(f).status, "Fresh native not-READY blocks auto writes");
        f.transport.powertrain = 2;
        f.transport.seatsEquipped = 0;
        check(f.controls.requestComfort(VehicleControls.Control.DRIVER_SEAT_HEAT, false, false), "Queued manual seat preflight");
        same(VehicleControls.Status.UNAVAILABLE, finishComfort(f).status, "Missing seat hardware suppresses writes");
        same(7, f.transport.sends, "Blocked preflights did not write");
        f.controls.stop();
    }

    private static final long MINUTE = 60 * 1000;

    /** The car tells only whether the heating is on. Who switched it off is told by how long it ran. */
    private static void rearHeatingEndedByHand() {
        Fixture f = new Fixture(); f.transport.updateOnSend = true; f.start(); f.advance(1);
        SharedPreferences ui = new Context().preferences, memory = new Context().preferences;
        ui.edit().putBoolean(ComfortPreferences.KEEP_REAR_DEFOG, true).apply();
        VehicleState vehicle = new VehicleState();
        vehicle.equipment.hasRearDefog = true;
        vehicle.powerModeRaw = 2; vehicle.powertrainModeRaw = 2;
        vehicle.rearDefogEnabled = false;
        ReadyComfort comfort = new ReadyComfort(ui, memory, "boot-A", f.controls);
        sampleComfort(comfort, vehicle);
        int sends = 0;

        heatingRun(comfort, vehicle, f, 2 * MINUTE); f.drain();
        same(sends, f.transport.sends, "No car's timer is two minutes: the first short run was ended by hand");
        same(null, memory.getString("rear_timers_ms", null), "A short run teaches nothing about the timer");

        heatingRun(comfort, vehicle, f, 10 * MINUTE);
        check(comfort.complete(finishComfort(f)), "The first long run is taken for the car's timer");
        same(++sends, f.transport.sends, "Heating switched on again after the timer");
        check(f.transport.sentValue, "Keeping only ever switches ON");
        same("600000", memory.getString("rear_timers_ms", null), "The time of the timer is remembered");

        heatingRun(comfort, vehicle, f, 10 * MINUTE);
        check(comfort.complete(finishComfort(f)), "Each run that lasts the timer's time is renewed");
        same(++sends, f.transport.sends, "Second renewal");

        // The run that keeping itself started is ended on the car's own button after four minutes.
        heatingRun(comfort, vehicle, f, 4 * MINUTE); f.drain();
        same(sends, f.transport.sends, "Off before the timer's time: the driver did it, keeping stops");
        check(ui.getBoolean(ComfortPreferences.KEEP_REAR_DEFOG, false), "The setting itself is not touched");
        for (int i = 0; i < 5; i++) { f.advance(4000); sampleComfort(comfort, vehicle); }
        f.drain();
        same(sends, f.transport.sends, "Keeping stays stopped while the heating is off");

        heatingRun(comfort, vehicle, f, 10 * MINUTE);
        check(comfort.complete(finishComfort(f)), "Switched on by hand again: keeping goes on");
        same(++sends, f.transport.sends, "Renewal after a switch-on by hand");

        heatingRun(comfort, vehicle, f, 10 * MINUTE - 10000);
        check(comfort.complete(finishComfort(f)), "A reading a few seconds off is still the timer");
        same(++sends, f.transport.sends, "Renewal within the allowance");
        heatingRun(comfort, vehicle, f, 10 * MINUTE + 10000);
        check(comfort.complete(finishComfort(f)), "A few seconds over is still the timer");
        same(++sends, f.transport.sends, "Renewal within the allowance, the other way");
        same("600000", memory.getString("rear_timers_ms", null), "A run within the allowance adds no time");
        heatingRun(comfort, vehicle, f, 10 * MINUTE - 20000); f.drain();
        same(sends, f.transport.sends, "Twenty seconds early is by hand");

        // The launcher's own button, pressed exactly when the timer would have ended the run.
        vehicle.rearDefogEnabled = true;
        sampleComfort(comfort, vehicle);
        for (int i = 0; i < 150; i++) { f.advance(4000); sampleComfort(comfort, vehicle); }
        f.transport.flags.put(VehicleControls.Control.REAR_DEFOG, 1);
        check(comfort.manual(VehicleControls.Control.REAR_DEFOG, false), "Launcher button OFF accepted");
        check(!comfort.complete(finishComfort(f)), "The driver's own command stays visible");
        same(++sends, f.transport.sends, "The OFF command itself");
        check(!f.transport.sentValue, "It was OFF");
        vehicle.rearDefogEnabled = false;
        sampleComfort(comfort, vehicle); f.drain();
        same(sends, f.transport.sends, "The launcher's button is never taken for the timer");
        heatingRun(comfort, vehicle, f, 10 * MINUTE);
        check(comfort.complete(finishComfort(f)), "Switched on at the car after the launcher's OFF: keeping goes on");
        same(++sends, f.transport.sends, "Renewal after the car's button");

        // A reading missed just before the switch-off: who switched off is not judged at all.
        vehicle.rearDefogEnabled = true;
        sampleComfort(comfort, vehicle);
        for (int i = 0; i < 149; i++) { f.advance(4000); sampleComfort(comfort, vehicle); }
        f.advance(2000);
        vehicle.rearDefogEnabled = null;
        sampleComfort(comfort, vehicle);
        f.advance(2000);
        vehicle.rearDefogEnabled = false;
        f.transport.flags.put(VehicleControls.Control.REAR_DEFOG, 0);
        sampleComfort(comfort, vehicle); f.drain();
        same(sends, f.transport.sends, "An unknown reading before the switch-off: the end of the run is not judged");
        heatingRun(comfort, vehicle, f, 10 * MINUTE);
        check(comfort.complete(finishComfort(f)), "And keeping is not stopped by it");
        same(++sends, f.transport.sends, "Renewal after the run that was not judged");

        // A car whose timer runs one time at first and another on a repeat, in either order.
        heatingRun(comfort, vehicle, f, 15 * MINUTE);
        check(comfort.complete(finishComfort(f)), "A run longer than any seen was ended by the timer too");
        same(++sends, f.transport.sends, "Renewal after the longer run");
        same("900000,600000", memory.getString("rear_timers_ms", null), "The longer time is remembered as well");
        heatingRun(comfort, vehicle, f, 10 * MINUTE);
        check(comfort.complete(finishComfort(f)), "The shorter time stays known");
        same(++sends, f.transport.sends, "Renewal after the shorter of the two times");
        heatingRun(comfort, vehicle, f, 12 * MINUTE); f.drain();
        same(sends, f.transport.sends, "Between the two times is by hand");
        heatingRun(comfort, vehicle, f, 7 * MINUTE); f.drain();
        same(sends, f.transport.sends, "A time not seen before, shorter than the longest: taken for the driver once");
        heatingRun(comfort, vehicle, f, 7 * MINUTE + 4000);
        check(comfort.complete(finishComfort(f)), "The same length twice in a row is the timer");
        same(++sends, f.transport.sends, "Renewal once the new time is recognized");
        same("424000,600000,900000", memory.getString("rear_timers_ms", null), "Two equal runs add the time");
        heatingRun(comfort, vehicle, f, 20000); f.drain();
        heatingRun(comfort, vehicle, f, 20000); f.drain();
        same(sends, f.transport.sends, "Two short runs of the same length are not a timer");
        heatingRun(comfort, vehicle, f, 5 * MINUTE); f.drain();
        heatingRun(comfort, vehicle, f, 2 * MINUTE); f.drain();
        heatingRun(comfort, vehicle, f, 5 * MINUTE); f.drain();
        same(sends, f.transport.sends, "Equal runs with another one between them are not a timer");
        same("424000,600000,900000", memory.getString("rear_timers_ms", null), "Runs ended by hand add no time");
        heatingRun(comfort, vehicle, f, 20 * MINUTE);
        check(comfort.complete(finishComfort(f)), "Longer than any known again");
        same(++sends, f.transport.sends, "Renewal after the longest run");
        same("1200000,424000,600000", memory.getString("rear_timers_ms", null), "Only a few times are kept, the newest first");

        // Readings with a hole: the run is still judged, but it teaches nothing.
        vehicle.rearDefogEnabled = true;
        sampleComfort(comfort, vehicle);
        for (int i = 0; i < 60; i++) { f.advance(4000); sampleComfort(comfort, vehicle); }
        f.advance(20000);
        sampleComfort(comfort, vehicle);
        for (int i = 0; i < 85; i++) { f.advance(4000); sampleComfort(comfort, vehicle); }
        vehicle.rearDefogEnabled = false;
        f.transport.flags.put(VehicleControls.Control.REAR_DEFOG, 0);
        sampleComfort(comfort, vehicle);
        check(comfort.complete(finishComfort(f)), "A run of a known time with a short hole in the readings is renewed");
        same(++sends, f.transport.sends, "Renewal across the hole");
        vehicle.rearDefogEnabled = true;
        sampleComfort(comfort, vehicle);
        for (int i = 0; i < 60; i++) { f.advance(4000); sampleComfort(comfort, vehicle); }
        f.advance(20000);
        sampleComfort(comfort, vehicle);
        for (int i = 0; i < 310; i++) { f.advance(4000); sampleComfort(comfort, vehicle); }
        vehicle.rearDefogEnabled = false;
        f.transport.flags.put(VehicleControls.Control.REAR_DEFOG, 0);
        sampleComfort(comfort, vehicle);
        check(comfort.complete(finishComfort(f)), "A run longer than any known with a hole is renewed as well");
        same(++sends, f.transport.sends, "Renewal of the long run with a hole");
        same("600000,1200000,424000", memory.getString("rear_timers_ms", null), "A run with a hole adds no time");

        // The heating is switched on while the readings are missing: the stop ends all the same.
        heatingRun(comfort, vehicle, f, 4 * MINUTE); f.drain();
        same(sends, f.transport.sends, "Stopped by hand once more");
        vehicle.rearDefogEnabled = null;
        f.advance(4000); sampleComfort(comfort, vehicle);
        vehicle.rearDefogEnabled = true;
        f.advance(4000); sampleComfort(comfort, vehicle);
        for (int i = 0; i < 15; i++) { f.advance(4000); sampleComfort(comfort, vehicle); }
        vehicle.rearDefogEnabled = false;
        f.transport.flags.put(VehicleControls.Control.REAR_DEFOG, 0);
        sampleComfort(comfort, vehicle);
        check(comfort.complete(finishComfort(f)), "Switched on during a hole in the readings: keeping goes on");
        same(++sends, f.transport.sends, "Renewal of the run whose start fell into the hole");

        // The launcher restarts while the heating is on: the start of that run was not seen.
        vehicle.rearDefogEnabled = true;
        sampleComfort(comfort, vehicle);
        ReadyComfort restarted = new ReadyComfort(ui, memory, "boot-A", f.controls);
        sampleComfort(restarted, vehicle);
        for (int i = 0; i < 15; i++) { f.advance(4000); sampleComfort(restarted, vehicle); }
        vehicle.rearDefogEnabled = false;
        f.transport.flags.put(VehicleControls.Control.REAR_DEFOG, 0);
        sampleComfort(restarted, vehicle);
        check(restarted.complete(finishComfort(f)), "A run whose start was not seen cannot be judged: heating goes on");
        same(++sends, f.transport.sends, "Renewal of the run with the unseen start");
        heatingRun(restarted, vehicle, f, 5 * MINUTE); f.drain();
        same(sends, f.transport.sends, "The next run is measured in full again");

        // A new start of the head unit keeps the learnt times.
        ReadyComfort newBoot = new ReadyComfort(ui, memory, "boot-B", f.controls);
        sampleComfort(newBoot, vehicle);
        heatingRun(newBoot, vehicle, f, 6 * MINUTE); f.drain();
        same(sends, f.transport.sends, "The learnt times survive a restart of the head unit");
        heatingRun(newBoot, vehicle, f, 10 * MINUTE);
        check(newBoot.complete(finishComfort(f)), "And full runs are renewed after the restart");
        same(++sends, f.transport.sends, "Renewal on the new boot");

        // The heating goes off because READY ended: nobody's decision, nothing to learn.
        vehicle.rearDefogEnabled = true;
        sampleComfort(newBoot, vehicle);
        for (int i = 0; i < 150; i++) { f.advance(4000); sampleComfort(newBoot, vehicle); }
        vehicle.powertrainModeRaw = 1;
        vehicle.rearDefogEnabled = false;
        sampleComfort(newBoot, vehicle); f.drain();
        vehicle.powertrainModeRaw = 2;
        sampleComfort(newBoot, vehicle); f.drain();
        same(sends, f.transport.sends, "Heating that ended with READY is not renewed");

        // With the setting off nothing is sent, and switching it on takes effect with the next run.
        ui.edit().putBoolean(ComfortPreferences.KEEP_REAR_DEFOG, false).apply();
        newBoot.preferencesChanged(ComfortPreferences.KEEP_REAR_DEFOG);
        heatingRun(newBoot, vehicle, f, 10 * MINUTE); f.drain();
        same(sends, f.transport.sends, "Setting off: the timer's end is left alone");
        ui.edit().putBoolean(ComfortPreferences.KEEP_REAR_DEFOG, true).apply();
        newBoot.preferencesChanged(ComfortPreferences.KEEP_REAR_DEFOG);
        heatingRun(newBoot, vehicle, f, 10 * MINUTE);
        check(newBoot.complete(finishComfort(f)), "Setting on again: the next full run is renewed");
        same(++sends, f.transport.sends, "Renewal after the setting came back");

        // Times that cannot be read are learnt again.
        memory.edit().putString("rear_timers_ms", "x,,12,900000,").apply();
        ReadyComfort damaged = new ReadyComfort(ui, memory, "boot-B", f.controls);
        sampleComfort(damaged, vehicle);
        heatingRun(damaged, vehicle, f, 10 * MINUTE); f.drain();
        same(sends, f.transport.sends, "Of a damaged record the readable time is used");
        f.controls.stop();
    }

    public static void main(String[] args) throws Exception {
        commandMapping(); readOnlyLifecycle(); gatesUseFreshReads(); capabilitiesAndUnknown();
        explicitCommandsAndReadback(); failuresNeverBecomeSuccess(); stopDuringFreshRead(); nativeTransportContract();
        roofGuardsAndFeedback(); rearDefogTimedReadback(); stopDuringRoofPreflight(); nativeRoofAndRearDefogContract();
        dieselHeaterGuardsAndFeedback(); nativeDieselContract(); nativeSteeringAndEspContract();
        readyComfort(); rearHeatingEndedByHand();
        System.out.println("VehicleControlsTest: " + checks + " checks passed; offline only");
    }
}
