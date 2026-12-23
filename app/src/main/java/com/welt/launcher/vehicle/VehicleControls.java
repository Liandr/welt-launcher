package com.welt.launcher.vehicle;

import com.welt.launcher.Lang;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;

import java.lang.reflect.Method;

/** Stock controls. Polling is read-only; commands require an explicit method call. */
public final class VehicleControls {
    public enum Control { AUTO_HOLD, CREEP, HDC, HANDLES, SUNROOF, REAR_DEFOG, DIESEL_HEATER, STEERING, ESP,
        DRIVER_SEAT_HEAT, PASSENGER_SEAT_HEAT, REVERSE_SOUND }
    public enum Status { SENT, ALREADY_SET, BLOCKED, UNAVAILABLE, FAILED, CONFIRMED, UNCONFIRMED }

    private static final long FEEDBACK_INTERVAL_MS = 350;
    private static final long ROOF_TIMEOUT_MS = 18000;
    private static final long SETTING_TIMEOUT_MS = 5000;
    private static final int CONFIRMING_SAMPLES = 3;
    private static final String SETUP_SERVICE = "yfcarsetup";
    private static final String BODY_SERVICE = "yfcarcontrol";
    private static final int SET_OUT_SPEAKERS = 25, GET_OUT_SPEAKERS = 26, REVERSE_SOUND_TYPE = 5;
    private static final int SET_EPS_MODE = 3, GET_EPS_MODE = 4, SET_ESC_MODE = 8, GET_ESC_MODE = 9;
    // VehicleCenter offers EPS Standard=1 and Sport=3; Comfort=2 is readback only.
    private static final int[] EPS_CHOICES = {1, 3}, ESC_CHOICES = {1, 2, 0};

    public interface Listener {
        void onControlsState(State state);
        void onControlResult(Result result);
    }

    public static final class Result {
        public final Control control;
        public final Status status;
        public final String message;
        /** Transport accepted a command; this is not an acknowledgement from the vehicle. */
        public final boolean commandSent;
        Result(Control control, Status status, String message) {
            this(control, status, message, status == Status.SENT);
        }
        Result(Control control, Status status, String message, boolean commandSent) {
            this.control = control; this.status = status; this.message = message;
            this.commandSent = commandSent;
        }
    }

    public static final class State {
        public final long sampleElapsedMs;
        public final Boolean autoHoldEnabled, creepEnabled, hdcEnabled;
        /** Diagnostic cached flag only; it is not proof of handle position. */
        public final Integer handlesRaw;
        public final boolean hasAutoHold, hasCreep, hasHdc, hasPowerHandles;
        public final boolean canSetAutoHold, canSetCreep, canSetHdc, canExtendHandles;
        public final String autoHoldReason, creepReason, hdcReason, handlesReason;
        public final Integer steeringMode, espMode;
        public final boolean hasSteering, hasEsp, canSetSteering, canSetEsp;
        public final String steeringReason, espReason, espOffReason;
        public final Control pendingControl;

        private State(Equipment equipment, Boolean autoHold, Boolean creep, Boolean hdc,
                      Integer handles, Integer power, Integer powertrain, Integer driverDoor,
                      Integer rawSpeed, boolean hasSteering, boolean hasEsp, Integer eps, Integer esc,
                      Control pending, long sampled) {
            sampleElapsedMs = sampled;
            autoHoldEnabled = equipment.hasAutoHold ? autoHold : null;
            creepEnabled = equipment.hasCreep ? creep : null;
            hdcEnabled = equipment.hasHdc ? hdc : null;
            handlesRaw = equipment.hasPowerHandles ? handles : null;
            hasAutoHold = equipment.hasAutoHold; hasCreep = equipment.hasCreep;
            hasHdc = equipment.hasHdc; hasPowerHandles = equipment.hasPowerHandles;
            this.hasSteering = hasSteering; this.hasEsp = hasEsp;
            steeringMode = modeIndex(Control.STEERING, eps); espMode = modeIndex(Control.ESP, esc);
            pendingControl = pending;
            String powered = vehicleOnReason(power);
            String autoReason = powered;
            if (autoReason == null) autoReason = powertrain == null ? Lang.t("Нет данных о силовой установке")
                    : powertrain != 2 ? Lang.t("Силовая установка не готова") : null;
            if (autoReason == null) autoReason = driverDoor == null ? Lang.t("Нет данных о двери водителя")
                    : driverDoor != 0 ? Lang.t("Закройте дверь водителя") : null;
            String handleReason = power == null ? Lang.t("Нет данных о питании автомобиля")
                    : power == 0 ? Lang.t("Включите питание автомобиля") : null;
            if (handleReason == null) handleReason = rawSpeed == null ? Lang.t("Нет данных о скорости")
                    // Stock gate uses the uncorrected, truncated physical speed, not the dashboard correction.
                    : (int) (rawSpeed * 0.05625f) >= 3 ? Lang.t("Скорость должна быть ниже 3 км/ч") : null;
            autoHoldReason = reason(hasAutoHold, autoHold, autoReason, pending);
            creepReason = reason(hasCreep, creep, powered, pending);
            hdcReason = reason(hasHdc, hdc, powered, pending);
            handlesReason = !hasPowerHandles ? Lang.t("Нет в комплектации") : pending != null
                    ? Lang.t("Выполняется команда") : handleReason;
            canSetAutoHold = autoHoldReason == null; canSetCreep = creepReason == null;
            canSetHdc = hdcReason == null; canExtendHandles = handlesReason == null;
            steeringReason = reason(hasSteering, steeringMode, powered, pending);
            espReason = reason(hasEsp, espMode, powered, pending);
            canSetSteering = steeringReason == null; canSetEsp = espReason == null;
            espOffReason = espReason == null ? stationaryReason(rawSpeed) : espReason;
        }

        private static String reason(boolean fitted, Object value, String gate, Control pending) {
            if (!fitted) return Lang.t("Нет в комплектации");
            if (pending != null) return Lang.t("Выполняется команда");
            if (gate != null) return gate;
            return value == null ? Lang.t("Нет данных о состоянии") : null;
        }

        private State(State observed, Control pending) {
            sampleElapsedMs = observed.sampleElapsedMs;
            autoHoldEnabled = observed.autoHoldEnabled; creepEnabled = observed.creepEnabled;
            hdcEnabled = observed.hdcEnabled; handlesRaw = observed.handlesRaw;
            hasAutoHold = observed.hasAutoHold; hasCreep = observed.hasCreep;
            hasHdc = observed.hasHdc; hasPowerHandles = observed.hasPowerHandles;
            hasSteering = observed.hasSteering; hasEsp = observed.hasEsp;
            steeringMode = observed.steeringMode; espMode = observed.espMode;
            pendingControl = pending;
            canSetAutoHold = false; canSetCreep = false; canSetHdc = false; canExtendHandles = false;
            canSetSteering = false; canSetEsp = false;
            autoHoldReason = creepReason = hdcReason = handlesReason = Lang.t("Выполняется команда");
            steeringReason = espReason = espOffReason = handlesReason;
        }

        private String reason(Control control) {
            switch (control) {
                case AUTO_HOLD: return autoHoldReason;
                case CREEP: return creepReason;
                case HDC: return hdcReason;
                case HANDLES: return handlesReason;
                default: throw new IllegalArgumentException("Control requires an independent gate");
            }
        }

        private boolean fitted(Control control) {
            switch (control) {
                case AUTO_HOLD: return hasAutoHold;
                case CREEP: return hasCreep;
                case HDC: return hasHdc;
                case HANDLES: return hasPowerHandles;
                default: throw new IllegalArgumentException("Control requires an independent gate");
            }
        }

        private Boolean value(Control control) {
            switch (control) {
                case AUTO_HOLD: return autoHoldEnabled;
                case CREEP: return creepEnabled;
                case HDC: return hdcEnabled;
                default: return null;
            }
        }
    }

    // Test seam is package-private. No caller can submit an arbitrary service, transaction or payload.
    interface Transport extends VoiceVehicleCommands.Transport {
        Equipment readEquipment();
        Integer readControlEquipment(Control control);
        Integer readState(Control control);
        Integer readPowerMode();
        Integer readPowertrain();
        Integer readDriverDoor();
        Integer readSpeedRaw();
        Integer send(Control control, boolean enabled);
    }

    static final class Command {
        final String service;
        final int transaction, value;
        Command(String service, int transaction, int value) {
            this.service = service; this.transaction = transaction; this.value = value;
        }
    }

    static Command commandFor(Control control, boolean enabled) {
        if (control == null || control == Control.HANDLES && !enabled)
            throw new IllegalArgumentException("Only the documented handle extension action is supported");
        switch (control) {
            case AUTO_HOLD: return new Command("yfcarsetup", 16, enabled ? 1 : 0);
            case CREEP: return new Command("yfcarsetup", 14, enabled ? 1 : 0);
            case HDC: return new Command("yfcarsetup", 10, enabled ? 1 : 0);
            case HANDLES: return new Command("yfcarcontrol", 76, 1);
            default: throw new IllegalArgumentException("Control requires the OEM feedback policy");
        }
    }

    private static final class Confirmation {
        final Control control;
        final int target;
        final long deadline;
        int consecutiveMatches;

        Confirmation(Control control, int target) {
            this.control = control;
            this.target = target;
            deadline = SystemClock.elapsedRealtime() + (control == Control.SUNROOF ? ROOF_TIMEOUT_MS : SETTING_TIMEOUT_MS);
        }
    }

    private final Object lifecycle = new Object();
    private final Listener listener;
    private final Transport transport;
    private final boolean driveModesEnabled;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler worker;
    private boolean running, requestQueued;
    private int generation;
    private Confirmation confirmation;
    private Equipment lastEquipment = Equipment.projectProfile();
    private volatile State state;

    public VehicleControls(Context context, Listener listener) {
        this(context, listener, false);
    }

    public VehicleControls(Context context, Listener listener, boolean driveModesEnabled) {
        this(listener, new NativeTransport(context.getApplicationContext()), driveModesEnabled);
    }

    VehicleControls(Context context, Listener listener, Transport transport) {
        this(listener, transport, true);
    }

    private VehicleControls(Listener listener, Transport transport, boolean driveModesEnabled) {
        if (listener == null || transport == null) throw new IllegalArgumentException("Listener/transport required");
        this.listener = listener; this.transport = transport;
        this.driveModesEnabled = driveModesEnabled;
        state = new State(Equipment.projectProfile(), null, null, null, null,
                null, null, null, null, false, false, null, null, null, 0);
    }

    public State getState() { return state; }

    public void start() {
        synchronized (lifecycle) {
            if (running) return;
            running = true; generation++;
            thread = new HandlerThread("WeltVehicleControls"); thread.start();
            worker = new Handler(thread.getLooper()); worker.post(poller);
        }
    }

    public void stop() {
        synchronized (lifecycle) {
            running = false; generation++; requestQueued = false;
            confirmation = null;
            if (worker != null) worker.removeCallbacks(poller);
            if (thread != null) thread.quitSafely();
            worker = null; thread = null;
        }
    }

    public void refresh() {
        final int token;
        synchronized (lifecycle) {
            if (!running) return;
            token = generation;
            worker.post(new Runnable() { @Override public void run() { poll(token); } });
        }
    }

    public void setAutoholdEnabled(boolean enabled) { request(Control.AUTO_HOLD, enabled); }
    public void setCreepEnabled(boolean enabled) { request(Control.CREEP, enabled); }
    public void setHdcEnabled(boolean enabled) { request(Control.HDC, enabled); }
    public void extendHandles() { request(Control.HANDLES, true); }
    public void setSunroofOpen(boolean open) { request(Control.SUNROOF, open); }
    public void setRearDefogEnabled(boolean enabled) { request(Control.REAR_DEFOG, enabled); }
    public void setDieselHeaterEnabled(boolean enabled) { request(Control.DIESEL_HEATER, enabled); }
    public void setSteeringMode(int index) { requestMode(Control.STEERING, index, EPS_CHOICES); }
    public void setEspMode(int index) { requestMode(Control.ESP, index, ESC_CHOICES); }

    /** Queues one addressed comfort control. False means it never entered the control lane. */
    public boolean requestComfort(Control control, boolean enabled, boolean readyOnly) {
        if (!isComfort(control)) throw new IllegalArgumentException("Unsupported comfort control");
        int target = enabled ? (isSeatHeat(control) ? 3 : 1) : 0;
        return queueRequest(control, target, readyOnly, false);
    }

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            final int token;
            synchronized (lifecycle) { if (!running) return; token = generation; }
            poll(token);
            synchronized (lifecycle) {
                if (current(token)) worker.postDelayed(this, 1000);
            }
        }
    };

    private boolean current(int token) { return running && generation == token; }

    private State read(Control pendingControl) {
        Equipment equipment = transport.readEquipment();
        if (equipment == null) equipment = lastEquipment;
        else lastEquipment = equipment;
        Integer power = bounded(transport.readPowerMode(), 0, 3);
        Integer powertrain = bounded(transport.readPowertrain(), 0, 3);
        Integer door = bounded(transport.readDriverDoor(), 0, 3);
        Integer speed = validSpeed(transport.readSpeedRaw());
        boolean steering = driveModesEnabled && equipment.hasSteeringMode;
        boolean esp = driveModesEnabled && equipment.hasEspMode;
        return new State(equipment,
                equipment.hasAutoHold ? bool(transport.readState(Control.AUTO_HOLD)) : null,
                equipment.hasCreep ? bool(transport.readState(Control.CREEP)) : null,
                equipment.hasHdc ? bool(transport.readState(Control.HDC)) : null,
                equipment.hasPowerHandles ? bounded(transport.readState(Control.HANDLES), 0, 1) : null,
                power, powertrain, door, speed, steering, esp,
                steering ? transport.readState(Control.STEERING) : null,
                esp ? transport.readState(Control.ESP) : null, pendingControl, SystemClock.elapsedRealtime());
    }

    private void poll(int token) {
        final Control pending;
        synchronized (lifecycle) {
            if (!current(token)) return;
            pending = confirmation == null ? null : confirmation.control;
        }
        try {
            final State observed = read(pending);
            synchronized (lifecycle) { if (!current(token)) return; state = observed; }
            publish(token, observed);
        } catch (RuntimeException unavailable) {
            // A failed poll must never turn stale values into an apparent fresh ON/OFF state.
            State unknown = new State(lastEquipment, null, null, null, null,
                    null, null, null, null, state.hasSteering, state.hasEsp,
                    null, null, pending, SystemClock.elapsedRealtime());
            synchronized (lifecycle) { if (!current(token)) return; state = unknown; }
            publish(token, unknown);
        }
    }

    private void request(Control control, boolean enabled) {
        int target = control == Control.SUNROOF ? (enabled ? 6 : 3) : (enabled ? 1 : 0);
        request(control, target);
    }

    private void requestMode(Control control, int index, int[] choices) {
        if (index < 0 || index >= choices.length) throw new IllegalArgumentException("Unsupported mode");
        request(control, choices[index]);
    }

    private void request(final Control control, final int target) {
        queueRequest(control, target, false, true);
    }

    private boolean queueRequest(final Control control, final int target, final boolean readyOnly,
                                 boolean notifyBusy) {
        final int token;
        synchronized (lifecycle) {
            token = generation;
            if (!running || requestQueued) {
                if (notifyBusy) result(token, new Result(control, running ? Status.BLOCKED : Status.UNAVAILABLE,
                        running ? Lang.t("Выполняется команда") : Lang.t("Управление недоступно")));
                return false;
            }
            requestQueued = true;
            if (worker.post(new Runnable() { @Override public void run() { execute(token, control, target, readyOnly); } }))
                return true;
            requestQueued = false;
            if (notifyBusy) result(token, new Result(control, Status.UNAVAILABLE, Lang.t("Управление недоступно")));
            return false;
        }
    }

    private void execute(int token, Control control, int target, boolean readyOnly) {
        synchronized (lifecycle) { if (!current(token)) return; }
        if (control == Control.SUNROOF || isComfort(control) || control == Control.DIESEL_HEATER
                || isDriveMode(control)) {
            executeFeedbackControl(token, control, target, readyOnly);
            return;
        }
        boolean enabled = target == 1;
        Result outcome;
        try {
            // Fresh reads on this same worker: never authorize using a UI snapshot from an earlier poll.
            State fresh = read(null);
            synchronized (lifecycle) { if (!current(token)) return; state = fresh; }
            if (!fresh.fitted(control)) outcome = new Result(control, Status.UNAVAILABLE, Lang.t("Нет в комплектации"));
            else if (fresh.reason(control) != null) outcome = new Result(control, Status.BLOCKED, fresh.reason(control));
            else if (control != Control.HANDLES && Boolean.valueOf(enabled).equals(fresh.value(control)))
                outcome = new Result(control, Status.ALREADY_SET, Lang.t("Состояние уже установлено"));
            else {
                State busy = readPending(fresh, control);
                synchronized (lifecycle) { if (!current(token)) return; state = busy; }
                publish(token, busy);
                synchronized (lifecycle) { if (!current(token)) return; }
                Integer reply = transport.send(control, enabled);
                outcome = reply != null && reply == 1
                        ? new Result(control, Status.SENT, Lang.t("Команда отправлена; ожидается состояние автомобиля"))
                        : new Result(control, Status.FAILED, Lang.t("Команда не принята сервисом автомобиля"));
            }
        } catch (RuntimeException failure) {
            outcome = new Result(control, Status.FAILED, Lang.t("Связь с сервисом автомобиля недоступна"));
        } finally {
            synchronized (lifecycle) {
                if (current(token)) requestQueued = false;
            }
        }
        synchronized (lifecycle) { if (!current(token)) return; }
        result(token, outcome);
        poll(token); // Readback only; never repeat a command or infer success from the requested value.
    }

    /** Read live equipment and queue one audited setter before polling for confirmation. */
    private void executeFeedbackControl(final int token, Control control, int target, boolean readyOnly) {
        final State busy;
        synchronized (lifecycle) {
            if (!current(token)) return;
            busy = readPending(state, control);
            state = busy;
        }
        publish(token, busy);
        try {
            if (isDriveMode(control) && !driveModesEnabled) {
                finishFeedback(token, new Result(control, Status.UNAVAILABLE, Lang.t("Управление недоступно")));
                return;
            }
            if (readyOnly && !Integer.valueOf(2).equals(transport.readPowertrain())) {
                finishFeedback(token, new Result(control, Status.BLOCKED, Lang.t("Требуется режим READY")));
                return;
            }
            Integer equipped = transport.readControlEquipment(control);
            if (equipped == null || equipped < 0 || equipped > 1) {
                finishFeedback(token, new Result(control, Status.UNAVAILABLE, Lang.t("Нет свежих данных о комплектации")));
                return;
            }
            if (equipped == 0) {
                finishFeedback(token, new Result(control, Status.UNAVAILABLE, Lang.t("Нет в комплектации")));
                return;
            }

            VoiceVehicleCommands.Transport currentRequest = new VoiceVehicleCommands.Transport() {
                @Override public Integer call(String service, int transaction, int... args) {
                    synchronized (lifecycle) { if (!current(token)) return null; }
                    return transport.call(service, transaction, args);
                }
            };
            Result outcome;
            switch (control) {
                case STEERING: case ESP: outcome = sendDriveMode(currentRequest, control, target); break;
                case DIESEL_HEATER: outcome = sendDieselHeater(currentRequest, target == 1); break;
                case DRIVER_SEAT_HEAT: case PASSENGER_SEAT_HEAT:
                    int position = control == Control.DRIVER_SEAT_HEAT ? VoiceVehicleCommands.DRIVER : VoiceVehicleCommands.PASSENGER;
                    outcome = stockResult(control, VoiceVehicleCommands.seatHeat(currentRequest, position,
                            target == 3 ? 1 : 0, equipped));
                    break;
                case REVERSE_SOUND: outcome = sendReverseSound(currentRequest, target); break;
                default:
                    outcome = sendRoofOrRearDefog(currentRequest, control, target == (control == Control.SUNROOF ? 6 : 1), equipped);
            }
            if (outcome.commandSent) {
                Confirmation expected = new Confirmation(control, target);
                synchronized (lifecycle) {
                    if (!current(token)) return;
                    confirmation = expected;
                }
                scheduleFeedback(token, expected);
                return;
            }
            finishFeedback(token, outcome);
        } catch (RuntimeException failure) {
            finishFeedback(token, new Result(control, Status.FAILED, Lang.t("Связь с сервисом автомобиля недоступна")));
        }
    }

    private static Result sendRoofOrRearDefog(VoiceVehicleCommands.Transport request, Control control,
                                               boolean enabled, Integer equipped) {
        VoiceVehicleCommands.Result stock = control == Control.SUNROOF
                ? VoiceVehicleCommands.body(request, VoiceVehicleCommands.SUNROOF,
                        enabled ? VoiceVehicleCommands.OPEN : VoiceVehicleCommands.CLOSE, VoiceVehicleCommands.ALL)
                : VoiceVehicleCommands.rearDefog(request, enabled ? 1 : 0, equipped);
        return stockResult(control, stock);
    }

    private static Result stockResult(Control control, VoiceVehicleCommands.Result stock) {
        Status status = stock.sentCount == 1 ? Status.SENT
                : "already_at_target".equals(stock.code) ? Status.ALREADY_SET
                : "blocked".equals(stock.status) ? Status.BLOCKED : Status.FAILED;
        return new Result(control, status, stock.message);
    }

    private static Result sendReverseSound(VoiceVehicleCommands.Transport request, int target) {
        Control control = Control.REVERSE_SOUND;
        String powerReason = vehicleOnReason(bounded(request.call("yfcarinfo", 22), 0, 3));
        if (powerReason != null) return new Result(control, Status.BLOCKED, powerReason);
        Integer observed = bounded(request.call(BODY_SERVICE, GET_OUT_SPEAKERS, REVERSE_SOUND_TYPE), 0, 1);
        if (observed == null) return new Result(control, Status.BLOCKED, Lang.t("Нет данных о звуке заднего хода"));
        if (observed == target) return new Result(control, Status.ALREADY_SET, Lang.t("Настройка звука уже установлена"));
        // VehicleCenter LightFragment configures its separate ReversingSound switch on type 5.
        Integer accepted = request.call(BODY_SERVICE, SET_OUT_SPEAKERS, REVERSE_SOUND_TYPE, target);
        return Integer.valueOf(1).equals(accepted)
                ? new Result(control, Status.SENT, Lang.t("Запрошено изменение звука заднего хода"))
                : new Result(control, Status.FAILED, Lang.t("Команда не принята сервисом автомобиля"));
    }

    private static Result sendDriveMode(VoiceVehicleCommands.Transport request, Control control, int target) {
        Integer power = bounded(request.call("yfcarinfo", 22), 0, 3);
        String powerReason = vehicleOnReason(power);
        if (powerReason != null) return new Result(control, Status.BLOCKED, powerReason);

        boolean steering = control == Control.STEERING;
        // VehicleCenter reports the EPS setting-enable flag but does not gate mode selection on it.
        Integer observed = request.call(SETUP_SERVICE, steering ? GET_EPS_MODE : GET_ESC_MODE);
        if (modeIndex(control, observed) == null)
            return new Result(control, Status.BLOCKED, Lang.t("Нет данных о состоянии"));
        if (observed == target)
            return new Result(control, Status.ALREADY_SET, Lang.t("Режим уже установлен"));
        if (!steering && target == 0) {
            String reason = stationaryReason(validSpeed(request.call("yfcarinfo", 15)));
            if (reason != null) return new Result(control, Status.BLOCKED, reason);
        }

        Integer accepted = request.call(SETUP_SERVICE, steering ? SET_EPS_MODE : SET_ESC_MODE, target);
        return Integer.valueOf(1).equals(accepted)
                ? new Result(control, Status.SENT, Lang.t("Запрошено изменение режима"))
                : new Result(control, Status.FAILED, Lang.t("Команда не принята сервисом автомобиля"));
    }

    private static Result sendDieselHeater(VoiceVehicleCommands.Transport request, boolean enabled) {
        Control control = Control.DIESEL_HEATER;
        Integer power = bounded(request.call("yfcarinfo", 22), 0, 3);
        if (power == null)
            return new Result(control, Status.BLOCKED, Lang.t("Нет данных о питании автомобиля"));
        if (power != 2)
            return new Result(control, Status.BLOCKED, Lang.t("Включите автомобиль"));

        // ComfortFragment disables its one switch on both ON and OFF paths.
        Boolean error = bool(request.call("yfaircondition", 35, -235));
        if (error == null)
            return new Result(control, Status.BLOCKED, Lang.t("Нет данных об ошибках подогревателя"));
        if (error)
            return new Result(control, Status.BLOCKED, Lang.t("Ошибка подогревателя"));
        if (!Integer.valueOf(2).equals(request.call("yfcarinfo", 24)))
            return new Result(control, Status.BLOCKED, Lang.t("Требуется режим READY"));
        Integer fuel = bounded(request.call("yfaircondition", 35, -231), 0, 2);
        if (fuel == null)
            return new Result(control, Status.BLOCKED, Lang.t("Нет данных о топливе подогревателя"));
        if (fuel == 0)
            return new Result(control, Status.BLOCKED, Lang.t("Топлива недостаточно"));
        Boolean current = bool(request.call("yfaircondition", 35, -236));
        if (current == null)
            return new Result(control, Status.BLOCKED, Lang.t("Нет данных о разрешении дизельного догрева"));
        if (current == enabled)
            return new Result(control, Status.ALREADY_SET, Lang.t("Настройка дизельного догрева уже установлена"));

        // SDK setFuelHeatState: one write to the cabin assistance switch.
        Integer accepted = request.call("yfaircondition", 34, -236, enabled ? 1 : 0);
        return accepted != null && accepted == 1
                ? new Result(control, Status.SENT, Lang.t("Команда догрева отправлена"))
                : new Result(control, Status.FAILED, Lang.t("Команда догрева не принята сервисом автомобиля"));
    }

    private void scheduleFeedback(final int token, final Confirmation expected) {
        synchronized (lifecycle) {
            if (!current(token)) return;
            worker.postDelayed(new Runnable() {
                @Override public void run() { verifyFeedback(token, expected); }
            }, FEEDBACK_INTERVAL_MS);
        }
    }

    private void verifyFeedback(int token, Confirmation expected) {
        synchronized (lifecycle) { if (!current(token) || confirmation != expected) return; }
        Control control = expected.control;
        boolean roof = control == Control.SUNROOF;
        boolean diesel = control == Control.DIESEL_HEATER;
        boolean driveMode = isDriveMode(control);
        if (SystemClock.elapsedRealtime() >= expected.deadline) {
            String message = driveMode ? Lang.t("Режим не подтверждён")
                    : roof ? Lang.t("Положение люка не подтверждено")
                    : diesel ? Lang.t("Разрешение дизельного догрева не подтверждено")
                    : control == Control.REVERSE_SOUND ? Lang.t("Настройка звука заднего хода не подтверждена")
                    : Lang.t("Состояние обогрева не подтверждено");
            finishFeedback(token, new Result(control, Status.UNCONFIRMED,
                    message, true));
            return;
        }
        Integer observed;
        try {
            observed = (diesel || driveMode || isComfort(control)) && !Integer.valueOf(2).equals(transport.readPowerMode())
                    ? null : transport.readState(control);
        }
        catch (RuntimeException unavailable) { observed = null; }
        if (roof && observed != null && (observed == 2 || observed == 4)) {
            finishFeedback(token, new Result(control, Status.BLOCKED, Lang.t("Сработала защита люка от защемления"), true));
            return;
        }
        expected.consecutiveMatches = observed != null && observed == expected.target
                ? expected.consecutiveMatches + 1 : 0;
        if (expected.consecutiveMatches >= CONFIRMING_SAMPLES) {
            String message = driveMode ? (control == Control.STEERING ? Lang.t("Режим усиления руля изменён") : Lang.t("Режим ESP изменён"))
                    : roof ? (expected.target == 6 ? Lang.t("Люк открыт полностью") : Lang.t("Люк закрыт"))
                    : diesel ? (expected.target == 1 ? Lang.t("Дизельный догрев разрешён") : Lang.t("Разрешение дизельного догрева снято"))
                    : control == Control.REVERSE_SOUND ? (expected.target == 1 ? Lang.t("Звук заднего хода включён") : Lang.t("Звук заднего хода выключен"))
                    : (expected.target != 0 ? Lang.t("Обогрев включён") : Lang.t("Обогрев выключен"));
            finishFeedback(token, new Result(control, Status.CONFIRMED, message, true));
        } else scheduleFeedback(token, expected);
    }

    private void finishFeedback(int token, Result outcome) {
        synchronized (lifecycle) {
            if (!current(token)) return;
            confirmation = null;
            requestQueued = false;
        }
        poll(token);
        result(token, outcome);
    }

    private static State readPending(State observed, Control control) {
        return new State(observed, control);
    }

    private void publish(final int token, final State snapshot) {
        main.post(new Runnable() { @Override public void run() {
            synchronized (lifecycle) { if (!current(token)) return; }
            listener.onControlsState(snapshot);
        } });
    }

    private void result(final int token, final Result result) {
        main.post(new Runnable() { @Override public void run() {
            synchronized (lifecycle) { if (generation != token) return; }
            listener.onControlResult(result);
        } });
    }

    private static Integer bounded(Integer value, int min, int max) {
        return value == null || value < min || value > max ? null : value;
    }
    private static Boolean bool(Integer value) {
        return value == null || value < 0 || value > 1 ? null : value == 1;
    }

    private static boolean isDriveMode(Control control) {
        return control == Control.STEERING || control == Control.ESP;
    }

    private static boolean isSeatHeat(Control control) {
        return control == Control.DRIVER_SEAT_HEAT || control == Control.PASSENGER_SEAT_HEAT;
    }

    private static boolean isComfort(Control control) {
        return control == Control.REAR_DEFOG || isSeatHeat(control) || control == Control.REVERSE_SOUND;
    }

    private static Integer modeIndex(Control control, Integer raw) {
        if (raw == null) return null;
        int[] choices = control == Control.STEERING ? EPS_CHOICES : ESC_CHOICES;
        for (int i = 0; i < choices.length; i++) if (raw == choices[i]) return i;
        return control == Control.STEERING && raw == 2 ? Integer.valueOf(2) : null;
    }

    private static String vehicleOnReason(Integer power) {
        return power == null ? Lang.t("Нет данных о питании автомобиля") : power != 2 ? Lang.t("Включите автомобиль") : null;
    }

    private static Integer validSpeed(Integer raw) {
        // Reject sentinels and implausible physical speed before checking a safety gate.
        return raw == null || raw < 0 || raw * 0.05625 > 300 ? null : raw;
    }

    private static String stationaryReason(Integer speed) {
        return speed == null ? Lang.t("Нет данных о скорости")
                : speed != 0 ? Lang.t("Остановите автомобиль, чтобы отключить ESP") : null;
    }

    private static final class NativeTransport implements Transport {
        private final Context context;
        private Equipment equipment = Equipment.projectProfile();
        private Method checkService;
        NativeTransport(Context context) { this.context = context; }
        @Override public Equipment readEquipment() { equipment = Equipment.read(context, equipment); return equipment; }
        @Override public Integer readControlEquipment(Control control) {
            Equipment live = Equipment.read(context, null);
            if (live == null) return null;
            if (control == Control.SUNROOF) return live.get("car_psunfoof", -1);
            if (control == Control.REAR_DEFOG) return live.get("car_rwhd", -1);
            if (isSeatHeat(control)) return live.get("car_seatch", -1);
            if (control == Control.REVERSE_SOUND) return live.hasReverseSound ? 1 : live.get("car_avas", -1);
            if (control == Control.STEERING) return live.get("car_eps", -1);
            if (control == Control.ESP) return live.get("car_esc", -1);
            if (control == Control.DIESEL_HEATER) {
                Integer heat = bounded(live.get("car_heating_function", -1), 0, 1);
                Integer battery = bounded(live.get("car_battery_heat", -1), 0, 7);
                return heat == null || battery == null ? null : live.hasDieselHeaterSwitch ? 1 : 0;
            }
            throw new IllegalArgumentException("Unexpected control equipment query");
        }
        @Override public Integer readPowerMode() { return nativeCall("yfcarinfo", 22); }
        @Override public Integer readPowertrain() { return nativeCall("yfcarinfo", 24); }
        @Override public Integer readDriverDoor() { return nativeCall("yfcarinfo", 5, 0); }
        @Override public Integer readSpeedRaw() { return nativeCall("yfcarinfo", 15); }
        @Override public Integer readState(Control control) {
            switch (control) {
                case AUTO_HOLD: return nativeCall("yfcarsetup", 17);
                case CREEP: return nativeCall("yfcarsetup", 15);
                case HDC: return nativeCall("yfcarsetup", 11);
                case HANDLES: return nativeCall("yfcarcontrol", 77);
                case SUNROOF: return nativeCall("yfcarcontrol", 46);
                case REAR_DEFOG: return nativeCall("yfaircondition", 20);
                case DRIVER_SEAT_HEAT: return nativeCall("yfaircondition", 35, VoiceVehicleCommands.DRIVER);
                case PASSENGER_SEAT_HEAT: return nativeCall("yfaircondition", 35, VoiceVehicleCommands.PASSENGER);
                case REVERSE_SOUND: return nativeCall(BODY_SERVICE, GET_OUT_SPEAKERS, REVERSE_SOUND_TYPE);
                case DIESEL_HEATER: return nativeCall("yfaircondition", 35, -236);
                case STEERING: return nativeCall(SETUP_SERVICE, GET_EPS_MODE);
                case ESP: return nativeCall(SETUP_SERVICE, GET_ESC_MODE);
                default: throw new IllegalArgumentException("Unexpected control feedback query");
            }
        }
        @Override public Integer send(Control control, boolean enabled) {
            Command command = commandFor(control, enabled);
            return nativeCall(command.service, command.transaction, command.value);
        }
        @Override public Integer call(String service, int transaction, int... args) {
            return nativeCall(service, transaction, args);
        }
        private Integer nativeCall(String service, int transaction, int... args) {
            Parcel data = null, reply = null;
            try {
                if (checkService == null) checkService = Class.forName("android.os.ServiceManager")
                        .getMethod("checkService", String.class);
                IBinder binder = (IBinder) checkService.invoke(null, service);
                if (binder == null || !binder.isBinderAlive()) return null;
                data = Parcel.obtain(); reply = Parcel.obtain();
                data.writeInterfaceToken(service);
                for (int arg : args) data.writeInt(arg);
                if (!binder.transact(transaction, data, reply, 0) || reply.dataSize() != 4) return null;
                reply.setDataPosition(0);
                return reply.readInt(); // Native service: one int, no Java exception header.
            } catch (Exception unavailable) { return null; }
            finally { if (data != null) data.recycle(); if (reply != null) reply.recycle(); }
        }
    }
}
