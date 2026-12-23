package com.welt.launcher.vehicle;

import java.util.Collections;
import java.util.EnumSet;
import static com.welt.launcher.vehicle.VehicleAlertPolicy.Cue.*;

public final class VehicleAlertPolicyTest {
    private static final AlertConfig ALL = config(true, true, true, true, true, true);
    private static int checks;

    private static AlertConfig config(boolean speed, boolean ten, boolean twenty,
                                      boolean tpms, boolean low, boolean empty) {
        return new AlertConfig(speed, 90, 5, ten, twenty, tpms, low, empty);
    }

    private static VehicleState state() {
        VehicleState s = new VehicleState();
        s.powerModeRaw = 2;
        s.powertrainModeRaw = 2;
        s.speedKmh = 0.0;
        return s;
    }

    private static void check(boolean condition, String reason) {
        checks++;
        if (!condition) throw new AssertionError(reason);
    }

    /** The fifth argument is 1 while the car is faster than the speed alert allows, otherwise 0. */
    private static void expect(VehicleAlertPolicy p, VehicleState s, AlertConfig c, long now, int speeding,
                               VehicleAlertPolicy.Cue... cues) {
        s.sampleElapsedMs = now;
        VehicleAlertPolicy.Result r = p.update(s, c, now);
        EnumSet<VehicleAlertPolicy.Cue> wanted = EnumSet.noneOf(VehicleAlertPolicy.Cue.class);
        Collections.addAll(wanted, cues);
        check(r.speeding == (speeding == 1) && r.cues.equals(wanted),
                now + ": expected " + speeding + " " + wanted + ", got " + r.speeding + " " + r.cues);
    }

    private static void speed() {
        VehicleState s = state();
        VehicleAlertPolicy p = new VehicleAlertPolicy();
        s.physicalSpeedKmh = 86.0;
        s.speedKmh = 90.4;
        expect(p,s,ALL,1000,0); // dashboard still shows 90
        check(p.nextSpeedCueMs(ALL) == -1, "no timer below the speed of the alert");
        s.speedKmh = TelemetryCodec.displaySpeed(s.physicalSpeedKmh, TelemetryCodec.V2_DEFAULT_SPEED_DISPLAY_FACTOR);
        expect(p,s,ALL,2000,1,SPEED); // the dashboard shows 91
        check(p.nextSpeedCueMs(ALL) == 7000, "the repeat has its deadline");
        expect(p,s,ALL,6999,1);
        expect(p,s,ALL,7000,1,SPEED);
        s.speedKmh = 130.0;
        expect(p,s,ALL,7500,1); // going still faster is the same alert, not a new crossing
        check(p.nextSpeedCueMs(ALL) == 12000, "a faster reading keeps the timer");
        expect(p,s,ALL,11999,1);
        expect(p,s,ALL,12000,1,SPEED);
        s.speedKmh = null;
        expect(p,s,ALL,12500,0);
        s.speedKmh = 95.0;
        expect(p,s,ALL,13500,1); // a transient gap did not create a new crossing
        check(p.nextSpeedCueMs(ALL) == 17000, "a gap in the readings keeps the timer");
        expect(p,s,ALL,17000,1,SPEED);
        s.speedKmh = 90.0;
        expect(p,s,ALL,18000,0);
        check(p.nextSpeedCueMs(ALL) == -1, "no timer once the car is back under the speed");
        check(!VehicleAlertPolicy.relevant(SPEED,s,ALL,false), "a queued chime is dropped once the car is back under the speed");
        s.speedKmh = 110.0;
        expect(p,s,ALL,19000,1,SPEED); // a new crossing sounds at once, whatever is left of the old repeat
        check(VehicleAlertPolicy.relevant(SPEED,s,ALL,true), "the chime applies while the car is too fast");
        // Switched off, as by a tap on the speed or a spoken command, and on again above the speed.
        AlertConfig off = config(false,true,true,true,true,true);
        expect(p,s,off,20000,0);
        check(!VehicleAlertPolicy.relevant(SPEED,s,off,true), "a queued chime is dropped once the alert is switched off");
        expect(p,s,AlertConfig.defaults(),20500,0); // a new installation has the alert switched off
        expect(p,s,ALL,21000,1,SPEED);
        // A new speed of the alert, as set by voice: above the car's speed it ends the alert, below it begins one.
        AlertConfig higher = new AlertConfig(true, 120, 5, true, true, true, true, true);
        expect(p,s,higher,22000,0);
        s.speedKmh = 121.0;
        expect(p,s,higher,23000,1,SPEED);
        AlertConfig slower = new AlertConfig(true, 120, 30, true, true, true, true, true);
        expect(p,s,slower,28000,1); // a longer repeat applies to the wait under way
        check(p.nextSpeedCueMs(slower) == 53000, "the repeat follows the settings");
        expect(p,s,higher,28000,1,SPEED);
        s.powerModeRaw = 0;
        expect(p,s,higher,29000,0);
        s.powerModeRaw = 2;
        s.speedKmh = Double.NaN;
        expect(p,s,ALL,30000,0);
        check(AlertConfig.validSpeed(1) && AlertConfig.validSpeed(300) && !AlertConfig.validSpeed(0)
                && !AlertConfig.validSpeed(301) && !AlertConfig.validSpeed(-90), "the speed of the alert has its range");
        check(!AlertConfig.defaults().speedEnabled && AlertConfig.defaults().speedKmh == 90
                && AlertConfig.defaults().speedRepeatSeconds == 5, "a new installation: off, 90 km/h, every 5 s");
    }

    private static void battery() {
        VehicleState s = state();
        VehicleAlertPolicy p = new VehicleAlertPolicy();
        s.socPercent = 22.3;
        expect(p,s,ALL,0,0);
        s.socPercent = null;
        expect(p,s,ALL,1000,0);
        s.socPercent = 20.0;
        expect(p,s,ALL,2000,0,BATTERY_20);
        s.socPercent = 20.1;
        expect(p,s,ALL,3000,0);
        s.socPercent = 19.8;
        expect(p,s,ALL,4000,0);
        s.socPercent = 10.0;
        expect(p,s,ALL,5000,0,BATTERY_10);
        check(!VehicleAlertPolicy.relevant(BATTERY_20,s,ALL,false), "stale 20% superseded by 10%");
        s.socPercent = 55.0;
        expect(p,s,ALL,6000,0);
        s.socPercent = 8.1;
        expect(p,s,ALL,7000,0,BATTERY_10);
        AlertConfig twentyOnly = config(false,false,true,true,true,true);
        s.socPercent = 75.0;
        expect(p,s,twentyOnly,8000,0);
        s.socPercent = 7.0;
        expect(p,s,twentyOnly,9000,0,BATTERY_20);
        check(VehicleAlertPolicy.relevant(BATTERY_20,s,twentyOnly,false), "disabled 10% does not obscure 20%");
        expect(new VehicleAlertPolicy(),s,ALL,10000,0); // no fabricated crossing at service start
        s.socPercent = 75.0;
        expect(p,s,ALL,11000,0);
        s.charging = true;
        s.socPercent = 8.0;
        expect(p,s,ALL,12000,0);
        check(!VehicleAlertPolicy.relevant(BATTERY_10,s,ALL,false), "plugged-in warning discarded");
    }

    private static void tires() {
        VehicleAlertPolicy p = new VehicleAlertPolicy();
        VehicleState s = state();
        s.powertrainModeRaw = 1;
        s.tirePressureKpa[0] = 197.0;
        s.tirePressureKpa[1] = 200.0;
        expect(p,s,ALL,0,0);
        s.powertrainModeRaw = 2;
        expect(p,s,ALL,1000,0,TIRES);
        s.powertrainModeRaw = null;
        s.tirePressureKpa[0] = null;
        expect(p,s,ALL,2000,0);
        s.powertrainModeRaw = 2;
        s.tirePressureKpa[0] = 190.0;
        expect(p,s,ALL,3000,0);
        s.tirePressureKpa[0] = 200.0;
        s.tirePressureKpa[1] = 0.0;
        expect(p,s,ALL,4000,0);
        s.tirePressureKpa[0] = 195.0;
        s.tireCommunicationFault[0] = true;
        expect(p,s,ALL,5000,0);
        check(!VehicleAlertPolicy.relevant(TIRES,s,ALL,false), "faulty TPMS sample discarded");
        s.tireCommunicationFault[0] = false;
        expect(p,s,ALL,6000,0,TIRES);
        s.powertrainModeRaw = 0;
        expect(p,s,ALL,7000,0);
        s.powertrainModeRaw = 2;
        expect(p,s,ALL,8000,0,TIRES);
        s.tirePressureKpa[2] = 193.0;
        s.tirePressureKpa[3] = 193.0;
        expect(p,s,ALL,9000,0,TIRES); // two more wheels enter low pressure in the same poll
        expect(p,s,ALL,10000,0);
    }

    private static final long HOLD = VehicleAlertPolicy.FUEL_SETTLE_MS;

    private static boolean noted(VehicleAlertPolicy.Result r, String... parts) {
        for (String line : r.notes) {
            boolean all = true;
            for (String part : parts) all &= line.contains(part);
            if (all) return true;
        }
        return false;
    }

    private static void fuelAndControls() {
        VehicleState s = state();
        VehicleAlertPolicy p = new VehicleAlertPolicy();
        s.fuelLevel = 1;
        expect(p,s,ALL,0,0);
        s.fuelLevel = null;
        expect(p,s,ALL,1000,0);
        s.fuelLevel = 1;
        expect(p,s,ALL,2000,0);
        s.fuelLevel = 0;
        expect(p,s,ALL,3000,0); // a changed level waits until it has held
        expect(p,s,ALL,3000+HOLD,0,FUEL_EMPTY);
        s.fuelLevel = 2;
        expect(p,s,ALL,14000,0);
        check(!VehicleAlertPolicy.relevant(FUEL_EMPTY,s,ALL,false), "refueled while notice queued");
        AlertConfig silent = config(false,false,false,false,false,false);
        s.socPercent = 45.0;
        expect(p,s,silent,25000,0);
        s.socPercent = 9.0;
        s.tirePressureKpa[0] = 198.0;
        s.fuelLevel = 1;
        expect(p,s,silent,26000,0);
        expect(p,s,silent,26000+HOLD,0); // the level held while its warning was muted
        expect(p,s,ALL,37000,0); // toggling a warning does not invent an event previously muted
        expect(p,s,ALL,37000+2*HOLD,0);
        s.socPercent = 80.0;
        s.tirePressureKpa[0] = 210.0;
        s.fuelLevel = 2;
        expect(p,s,ALL,60000,0);
        expect(p,s,ALL,60000+HOLD,0);
        s.fuelLevel = 1;
        expect(p,s,ALL,80000,0); // the fuel level starts its wait one poll ahead of the rest
        s.speedKmh = 99.0;
        s.socPercent = 19.0;
        s.tirePressureKpa[0] = 189.0;
        expect(p,s,ALL,80000+HOLD,1,SPEED,BATTERY_20,TIRES,FUEL_LOW);
        expect(p,new VehicleState(s),ALL,80100+HOLD,1); // a republished trip/preferences snapshot
    }

    private static void fuelAcrossReadySessions() {
        VehicleState s = state();
        VehicleAlertPolicy p = new VehicleAlertPolicy();
        long t = 0;
        for (Integer mode : new Integer[]{0, 1, 3, null}) {
            t += 100000;
            s.powertrainModeRaw = 2;
            s.fuelLevel = 2;
            expect(p,s,ALL,t,0);
            s.powertrainModeRaw = mode;
            s.fuelLevel = 1;
            expect(p,s,ALL,t+100,0);
            check(!VehicleAlertPolicy.relevant(FUEL_LOW,s,ALL,false), "low fuel while mode is " + mode);
            s.fuelLevel = 0;
            expect(p,s,ALL,t+200,0);
            expect(p,s,ALL,t+200+2*HOLD,0); // outside READY no level is ever announced, however long it stays
            check(!VehicleAlertPolicy.relevant(FUEL_EMPTY,s,ALL,false), "empty tank while mode is " + mode);
            s.powertrainModeRaw = 2;
            s.fuelLevel = 1;
            expect(p,s,ALL,t+30000,0); // First valid sample of this READY session.
            expect(p,s,ALL,t+30000+2*HOLD,0); // ...and it stays the starting point, not an event
            s.fuelLevel = 0;
            expect(p,s,ALL,t+60000,0);
            expect(p,s,ALL,t+60000+HOLD,0,FUEL_EMPTY);
        }
        t += 100000;
        p.update(null,ALL,t); // Telemetry timed out while the service was running.
        s.fuelLevel = 1;
        expect(p,s,ALL,t+100,0);
        s.powerModeRaw = 0;
        s.fuelLevel = 2;
        expect(p,s,ALL,t+200,0);
        s.powerModeRaw = 2;
        s.fuelLevel = 0;
        expect(p,s,ALL,t+300,0);
        expect(p,s,ALL,t+300+2*HOLD,0);
    }

    /** A changed fuel level is announced once it has held; whatever interrupts it takes it back. */
    private static void fuelLevelMustHold() {
        VehicleState s = state();
        VehicleAlertPolicy p = new VehicleAlertPolicy();
        s.fuelLevel = 2;
        expect(p,s,ALL,0,0);

        // Switching off: "empty" one poll before READY goes, then the ignition.
        s.fuelLevel = 0;
        s.sampleElapsedMs = 1000;
        VehicleAlertPolicy.Result r = p.update(s,ALL,1000);
        check(r.cues.isEmpty() && noted(r,"fuel level 2 -> 0","waiting " + HOLD), "the jump waits: " + r.notes);
        s.powertrainModeRaw = 1;
        s.sampleElapsedMs = 2000;
        r = p.update(s,ALL,2000);
        check(r.cues.isEmpty() && noted(r,"fuel level 0 not announced","READY left (1)"), "READY left: " + r.notes);
        s.powerModeRaw = 0;
        expect(p,s,ALL,3000,0);
        expect(p,s,ALL,3000+2*HOLD,0);

        // Next start with the tank really empty: the first reading is the starting point.
        s.powerModeRaw = 2;
        s.powertrainModeRaw = 2;
        expect(p,s,ALL,100000,0);
        expect(p,s,ALL,100000+2*HOLD,0);
        s.fuelLevel = 2;
        expect(p,s,ALL,130000,0); // refuelled: nothing to say
        expect(p,s,ALL,130000+HOLD,0);

        // A dip that comes back.
        s.fuelLevel = 1;
        expect(p,s,ALL,200000,0);
        expect(p,s,ALL,200000+HOLD-1,0);
        s.fuelLevel = 2;
        s.sampleElapsedMs = 200000+HOLD;
        r = p.update(s,ALL,200000+HOLD);
        check(r.cues.isEmpty() && noted(r,"fuel level 1 not announced","back to 2"), "came back: " + r.notes);
        expect(p,s,ALL,200000+3*HOLD,0);

        // Low, then empty before low has held: one announcement, of the level that stayed.
        s.fuelLevel = 1;
        expect(p,s,ALL,300000,0);
        s.fuelLevel = 0;
        expect(p,s,ALL,300000+HOLD-1,0);
        expect(p,s,ALL,300000+HOLD,0);
        expect(p,s,ALL,300000+2*HOLD-2,0);
        expect(p,s,ALL,300000+2*HOLD-1,0,FUEL_EMPTY);
        expect(p,s,ALL,300000+4*HOLD,0); // said once
        s.fuelLevel = 1;
        expect(p,s,ALL,400000,0);
        expect(p,s,ALL,400000+HOLD,0,FUEL_LOW); // a little fuel was added: the tank is no longer empty, still low
        s.fuelLevel = 2;
        expect(p,s,ALL,450000,0);
        expect(p,s,ALL,450000+HOLD,0);

        // A missing reading neither confirms the change nor takes it back.
        s.fuelLevel = 1;
        expect(p,s,ALL,500000,0);
        s.fuelLevel = null;
        expect(p,s,ALL,500000+HOLD,0);
        expect(p,s,ALL,500000+2*HOLD,0);
        s.fuelLevel = 1;
        expect(p,s,ALL,500000+2*HOLD+1000,0,FUEL_LOW);
        s.fuelLevel = 2;
        expect(p,s,ALL,550000,0);
        expect(p,s,ALL,550000+HOLD,0);

        // The same old sample published again (a trip or settings update) is not a second reading.
        s.fuelLevel = 0;
        expect(p,s,ALL,600000,0);
        r = p.update(new VehicleState(s),ALL,600000+2*HOLD);
        check(r.cues.isEmpty(), "a repeated sample confirmed the change");
        expect(p,s,ALL,600000+HOLD,0,FUEL_EMPTY);
        s.fuelLevel = 2;
        expect(p,s,ALL,650000,0);
        expect(p,s,ALL,650000+HOLD,0);

        // The ignition and a stalled poll each take a waiting change back.
        s.fuelLevel = 1;
        expect(p,s,ALL,700000,0);
        s.powerModeRaw = 0;
        s.sampleElapsedMs = 701000;
        r = p.update(s,ALL,701000);
        check(r.cues.isEmpty() && noted(r,"fuel level 1 not announced","ignition off"), "ignition: " + r.notes);
        s.powerModeRaw = 2;
        s.fuelLevel = 2;
        expect(p,s,ALL,710000,0);
        s.fuelLevel = 1;
        expect(p,s,ALL,720000,0);
        r = p.update(null,ALL,721000);
        check(r.cues.isEmpty() && noted(r,"fuel level 1 not announced","no fresh data"), "stalled poll: " + r.notes);
        expect(p,s,ALL,722000,0); // the starting point of what follows
        expect(p,s,ALL,722000+2*HOLD,0);

        // With no wait, as the player's own tests use it, a level is heard on the poll that brings it.
        VehicleAlertPolicy at_once = new VehicleAlertPolicy(0);
        s.fuelLevel = 2;
        expect(at_once,s,ALL,800000,0);
        s.fuelLevel = 1;
        s.sampleElapsedMs = 801000;
        r = at_once.update(s,ALL,801000);
        check(r.cues.equals(EnumSet.of(FUEL_LOW)) && r.notes.isEmpty(), "no wait, no notes: " + r.cues + " " + r.notes);
        s.fuelLevel = 0;
        expect(at_once,s,ALL,802000,0,FUEL_EMPTY);
    }

    public static void main(String[] args) {
        speed();
        battery();
        tires();
        fuelAndControls();
        fuelAcrossReadySessions();
        fuelLevelMustHold();
        System.out.println("Vehicle alert policy: " + checks + " checks passed");
    }
}
