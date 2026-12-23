package com.welt.launcher.vehicle;

import android.content.SharedPreferences;
import com.welt.launcher.vehicle.VehicleControls.Control;
import java.util.Arrays;

/** Main-thread comfort automation for one observed READY interval. */
public final class ReadyComfort {
    private static final String BOOT = "boot", READY = "ready", ATTEMPTED = "attempted";
    private static final String REAR_STOPPED = "rear_stopped", REVERSE_CHOICE = "reverse_choice";
    private static final String REAR_TIMERS = "rear_timers_ms", REAR_EARLY = "rear_early_ms";
    private static final int REAR = 1, DRIVER = 2, PASSENGER = 4, REVERSE = 8;
    private static final long SAMPLE_MAX_AGE_MS = 5000;
    /** A heating run shorter than this was ended by hand: no car switches the heating off that soon. */
    static final long REAR_TIMER_MIN_MS = 3 * 60 * 1000;
    /** Polling shows each change of the switch a few seconds late. */
    static final long REAR_TIMER_SLACK_MS = 15 * 1000;
    /** Readings missing for longer than this may hide a switch-off and a new start. */
    private static final long REAR_BRIDGE_MS = 60 * 1000;
    /** A car may run its timer for one time at first and for another on a repeat; a few are remembered. */
    private static final int REAR_TIMERS_MAX = 3;

    private static final class Pending {
        final Control control;
        final boolean enabled, manual;

        Pending(Control control, boolean enabled, boolean manual) {
            this.control = control;
            this.enabled = enabled;
            this.manual = manual;
        }
    }

    private final SharedPreferences preferences, memory;
    private final String bootId;
    private final VehicleControls controls;
    /** rearStopped: the heating was switched off by hand; keeping waits until it is switched on by hand. */
    private boolean ready, rearStopped, rearKeepDue;
    private int attempted;
    private Boolean reverseChoice;
    private Pending pending;
    // The heating switch as last read; rearGap: a reading was missed since then.
    private Boolean lastRear;
    private boolean lastRearReady, rearGap;
    private long lastRearAt;
    // The run of heating that is on now: when it began, whether its beginning was seen, and whether
    // it has been read without a gap ever since.
    private long rearOnSince;
    private boolean rearStartSeen, rearUnbroken;
    // How long the car's own timer keeps the heating on, the time seen last first; empty until a run
    // is seen in full. And the length of the last run that ended at another time.
    private long[] rearTimers;
    private long rearEarlyMs;

    public ReadyComfort(SharedPreferences preferences, SharedPreferences memory, String bootId,
                        VehicleControls controls) {
        this.preferences = preferences;
        this.memory = memory;
        this.bootId = bootId;
        this.controls = controls;
        if (bootId != null && bootId.equals(memory.getString(BOOT, null)) && memory.getBoolean(READY, false)) {
            ready = true;
            attempted = memory.getInt(ATTEMPTED, 0);
            rearStopped = memory.getBoolean(REAR_STOPPED, false);
        }
        if (enabled(ComfortPreferences.KEEP_REVERSE_SOUND) && memory.contains(REVERSE_CHOICE)) {
            reverseChoice = memory.getBoolean(REVERSE_CHOICE, false);
        }
        rearTimers = times(memory.getString(REAR_TIMERS, null));
        rearEarlyMs = memory.getLong(REAR_EARLY, 0);
    }

    public void preferencesChanged(String key) {
        if ((key == null || ComfortPreferences.KEEP_REAR_DEFOG.equals(key))
                && !enabled(ComfortPreferences.KEEP_REAR_DEFOG)) {
            rearKeepDue = false;
        }
        if ((key == null || ComfortPreferences.KEEP_REVERSE_SOUND.equals(key))
                && !enabled(ComfortPreferences.KEEP_REVERSE_SOUND)) {
            reverseChoice = null;
            memory.edit().remove(REVERSE_CHOICE).apply();
            if ((attempted & REVERSE) != 0) {
                attempted &= ~REVERSE;
                saveInterval();
            }
        }
    }

    public void sample(VehicleState state, long now) {
        if (state == null || state.sampleElapsedMs <= 0 || state.sampleElapsedMs > now
                || now - state.sampleElapsedMs >= SAMPLE_MAX_AGE_MS) {
            forgetRearEdge();
            return;
        }
        if (enabled(ComfortPreferences.KEEP_REVERSE_SOUND) && reverseChoice == null
                && state.equipment.hasReverseSound && state.reverseSoundEnabled != null
                && Integer.valueOf(2).equals(state.powerModeRaw)
                && (pending == null || pending.control != Control.REVERSE_SOUND)) {
            rememberReverse(state.reverseSoundEnabled);
        }
        Boolean rear = state.equipment.hasRearDefog ? state.rearDefogEnabled : null;
        if (notReady(state.powerModeRaw) || notReady(state.powertrainModeRaw)) {
            if (ready) {
                ready = false;
                rearStopped = false;
                attempted = 0;
                saveInterval();
            }
            watchRear(rear, state.sampleElapsedMs, false);
            return;
        }
        if (!Integer.valueOf(2).equals(state.powerModeRaw) || !Integer.valueOf(2).equals(state.powertrainModeRaw)) {
            watchRear(rear, state.sampleElapsedMs, false);
            return;
        }
        if (!ready) {
            ready = true;
            saveInterval();
        }
        watchRear(rear, state.sampleElapsedMs, true);
        if (pending != null) return;

        if (!rearStopped && runOnce(REAR, ComfortPreferences.AUTO_REAR_DEFOG, Control.REAR_DEFOG, rear, true)) return;
        if (!rearStopped && rearKeepDue && Boolean.FALSE.equals(rear)) {
            if (queue(Control.REAR_DEFOG, true, false)) rearKeepDue = false;
            return;
        }
        if (state.equipment.hasSeatHeating) {
            if (runOnce(DRIVER, ComfortPreferences.AUTO_DRIVER_SEAT_HEAT,
                    Control.DRIVER_SEAT_HEAT, state.driverSeatHeating, true)) return;
            if (runOnce(PASSENGER, ComfortPreferences.AUTO_PASSENGER_SEAT_HEAT,
                    Control.PASSENGER_SEAT_HEAT, state.passengerSeatHeating, true)) return;
        }
        if (state.equipment.hasReverseSound && reverseChoice != null) {
            runOnce(REVERSE, ComfortPreferences.KEEP_REVERSE_SOUND,
                    Control.REVERSE_SOUND, state.reverseSoundEnabled, reverseChoice);
        }
    }

    public boolean manual(Control control, boolean on) {
        if (!queue(control, on, true)) return false;
        if (ready) {
            switch (control) {
                case REAR_DEFOG:
                    rearStopped = !on;
                    rearKeepDue = false;
                    attempted |= REAR;
                    break;
                case DRIVER_SEAT_HEAT: attempted |= DRIVER; break;
                case PASSENGER_SEAT_HEAT: attempted |= PASSENGER; break;
                default: break;
            }
            saveInterval();
        }
        return true;
    }

    /** Returns true only for the result of a command initiated by the background policy. */
    public boolean complete(VehicleControls.Result result) {
        if (pending == null || result.control != pending.control) return false;
        Pending completed = pending;
        pending = null;
        if (completed.manual && completed.control == Control.REVERSE_SOUND
                && enabled(ComfortPreferences.KEEP_REVERSE_SOUND)
                && (result.status == VehicleControls.Status.CONFIRMED || result.status == VehicleControls.Status.ALREADY_SET)) {
            rememberReverse(completed.enabled);
        }
        return !completed.manual;
    }

    private boolean runOnce(int bit, String key, Control control, Boolean observed, boolean desired) {
        if ((attempted & bit) != 0 || !enabled(key) || observed == null) return false;
        boolean needsWrite = observed != desired;
        if (needsWrite && !queue(control, desired, false)) return true;
        // Consume one attempt, even if the car later rejects it. A timeout must not reissue writes each poll.
        attempted |= bit;
        saveInterval();
        return needsWrite;
    }

    private boolean queue(Control control, boolean on, boolean manual) {
        if (pending != null || !controls.requestComfort(control, on, !manual)) return false;
        pending = new Pending(control, on, manual);
        return true;
    }

    /**
     * Follows the heating switch from one reading to the next. When the heating goes off in READY
     * between two readings that follow each other, decides who switched it off.
     */
    private void watchRear(Boolean rear, long at, boolean inReady) {
        if (!inReady) rearKeepDue = false;
        if (rear == null) {
            forgetRearEdge();
            return;
        }
        long gap = at - lastRearAt;
        boolean adjacent = lastRear != null && !rearGap && gap >= 0 && gap < SAMPLE_MAX_AGE_MS;
        if (!adjacent) rearUnbroken = false;
        if (rear) {
            rearKeepDue = false;
            if (Boolean.FALSE.equals(lastRear)) {
                // Switched on since the last reading; when exactly is known only if nothing was missed.
                rearOnSince = at;
                rearStartSeen = rearUnbroken = adjacent;
                // The policy never switches on while stopped, so this was the driver.
                if (rearStopped) {
                    rearStopped = false;
                    saveInterval();
                }
            } else if (lastRear == null || rearOnSince == 0 || gap < 0 || gap >= REAR_BRIDGE_MS) {
                rearOnSince = at;
                rearStartSeen = rearUnbroken = false;
            }
        } else {
            if (adjacent && lastRear && inReady && lastRearReady && rearOnSince != 0 && !rearStopped) {
                if (endedByTimer(at - rearOnSince)) {
                    rearKeepDue = enabled(ComfortPreferences.KEEP_REAR_DEFOG);
                } else {
                    rearStopped = true;
                    saveInterval();
                }
            }
            rearOnSince = 0;
        }
        lastRear = rear;
        lastRearAt = at;
        lastRearReady = inReady;
        rearGap = false;
    }

    /**
     * The car reports the state of the heating switch and nothing about who changed it. Its own timer
     * runs a fixed time, so a run that ended at another time was ended by the driver. The times of the
     * timer are not known in advance; they are taken from the runs seen in full.
     */
    private boolean endedByTimer(long lasted) {
        // The start was missed, so the run was longer than measured by an unknown time. Who ended it
        // cannot be told; the heating is kept, and the next run is measured in full.
        if (!rearStartSeen) return true;
        if (lasted < REAR_TIMER_MIN_MS) {
            rearTimes(rearTimers, 0);
            return false;
        }
        long longest = 0;
        for (long known : rearTimers) {
            if (Math.abs(lasted - known) <= REAR_TIMER_SLACK_MS) {
                rearTimes(first(known), 0);
                return true;
            }
            longest = Math.max(longest, known);
        }
        // Nothing keeps the heating on longer than the timer does, so a run longer than any seen was
        // ended by the timer too. So was a run as long as the one before it: a hand does not end two
        // runs in a row after the same time.
        if (lasted > longest || rearEarlyMs != 0 && Math.abs(lasted - rearEarlyMs) <= REAR_TIMER_SLACK_MS) {
            rearTimes(rearUnbroken ? first(lasted) : rearTimers, 0);
            return true;
        }
        rearTimes(rearTimers, rearUnbroken ? lasted : 0);
        return false;
    }

    /** The known times with the given one put first. */
    private long[] first(long time) {
        long[] times = new long[Math.min(rearTimers.length + 1, REAR_TIMERS_MAX)];
        int count = 0;
        times[count++] = time;
        for (long known : rearTimers) if (known != time && count < times.length) times[count++] = known;
        return Arrays.copyOf(times, count);
    }

    private void rearTimes(long[] timers, long early) {
        if (Arrays.equals(timers, rearTimers) && early == rearEarlyMs) return;
        rearTimers = timers;
        rearEarlyMs = early;
        StringBuilder text = new StringBuilder();
        for (long time : timers) text.append(text.length() == 0 ? "" : ",").append(time);
        memory.edit().putString(REAR_TIMERS, text.toString()).putLong(REAR_EARLY, early).apply();
    }

    private static long[] times(String text) {
        long[] times = new long[REAR_TIMERS_MAX];
        int count = 0;
        if (text != null) for (String part : text.split(",")) {
            try {
                long time = Long.parseLong(part.trim());
                if (time >= REAR_TIMER_MIN_MS && count < times.length) times[count++] = time;
            } catch (NumberFormatException damaged) {
                // A value that cannot be read is learnt again.
            }
        }
        return Arrays.copyOf(times, count);
    }

    /** A reading was missed: what happens around the gap is not judged. */
    private void forgetRearEdge() {
        rearGap = true;
        rearUnbroken = false;
        rearKeepDue = false;
    }

    private void rememberReverse(boolean choice) {
        reverseChoice = choice;
        memory.edit().putBoolean(REVERSE_CHOICE, choice).apply();
    }

    private void saveInterval() {
        if (bootId != null) memory.edit().putString(BOOT, bootId).putBoolean(READY, ready)
                .putInt(ATTEMPTED, attempted).putBoolean(REAR_STOPPED, rearStopped).apply();
    }

    private boolean enabled(String key) { return preferences.getBoolean(key, false); }

    private static boolean notReady(Integer raw) { return raw != null && raw >= 0 && raw <= 3 && raw != 2; }
}
