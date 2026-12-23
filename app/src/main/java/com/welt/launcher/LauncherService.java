package com.welt.launcher;
import android.app.Service;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import com.welt.launcher.media.BluetoothController;
import com.welt.launcher.media.MediaState;
import com.welt.launcher.vehicle.VehicleRepository;
import com.welt.launcher.vehicle.VehicleState;
import com.welt.launcher.vehicle.VoiceVehicleControlService;
import com.welt.launcher.vehicle.VehicleControls;
import com.welt.launcher.vehicle.AlertConfig;
import com.welt.launcher.vehicle.ComfortPreferences;
import com.welt.launcher.vehicle.ReadyComfort;
import com.welt.launcher.vehicle.VehicleAlertPolicy;
import java.util.ArrayList;

/** Keeps ignition trip and reconnection alive when another application is on screen. */
public final class LauncherService extends Service {
    public interface Observer { void vehicle(VehicleState state); void media(MediaState state); void controls(QuickControlsState state); void controlMessage(String message); }
    public final class LocalBinder extends Binder { LauncherService service() { return LauncherService.this; } }
    private final ArrayList<Observer> observers = new ArrayList<Observer>();
    private final LocalBinder binder = new LocalBinder();
    public VehicleRepository vehicle;
    public BluetoothController bluetooth;
    public VehicleControls controls;
    private NetworkClockMonitor networkClock;
    private GpsClockMonitor gpsClock;
    private PhoneClockSync phoneClock;
    private BluetoothClockClient phoneClockClient;
    private QuickControlsState lastControls;
    private VehicleState lastVehicle;
    private MediaState lastMedia;
    private VehicleAlertPolicy alertPolicy;
    private VehicleAlertPlayer alertPlayer;
    private AlertJournal alertJournal;
    private AlertConfig alertConfig;
    private SharedPreferences uiPreferences;
    private ReadyComfort readyComfort;
    private ClusterMapSwitch clusterMap;
    // The repository polls about once per second. A stalled poll must not keep announcing cached speed.
    private static final long ALERT_SAMPLE_MAX_AGE_MS = 5000;
    private final Handler alertHandler = new Handler();
    private final Runnable nextSpeedCheck = new Runnable() {
        @Override public void run() { if (lastVehicle != null) publishVehicle(lastVehicle); }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener uiSettingsChanged =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
            if (readyComfort != null && (key == null || ComfortPreferences.isKey(key))) {
                readyComfort.preferencesChanged(key);
                readyComfort.sample(lastVehicle, SystemClock.elapsedRealtime());
            }
            if (alertPlayer == null || (key != null && !AlertPreferences.isAlertKey(key))) return;
            alertConfig = AlertPreferences.read(prefs);
            if (lastVehicle != null) publishVehicle(lastVehicle);
        }
    };
    private Notification notification() {
        PendingIntent home = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(Lang.t("Поездка и Bluetooth"))
                .setContentIntent(home).setOngoing(true).setPriority(Notification.PRIORITY_MIN).build();
    }

    /** Words the service has already handed out are made again in the language chosen in the settings. */
    void languageChanged() {
        startForeground(1, notification());
        if (controls != null) controls.refresh();
        if (lastVehicle != null) publishVehicle(lastVehicle);
    }

    @Override public void onCreate() {
        super.onCreate();
        startForeground(1, notification());
        if (LauncherEdition.isV2(this)) {
            networkClock = new NetworkClockMonitor(this);
            networkClock.start();
            gpsClock = new GpsClockMonitor(this);
            gpsClock.start();
            phoneClock = new PhoneClockSync(this);
            phoneClockClient = new BluetoothClockClient(new BluetoothClockClient.Listener() {
                @Override public String currentPhone() {
                    return bluetooth == null ? "" : bluetooth.getConnectedPhoneAddress();
                }
                @Override public boolean apply(long utcAtReceipt, long receivedElapsed, String zone) {
                    return phoneClock.apply(utcAtReceipt, receivedElapsed, zone);
                }
                @Override public void message(String text) {
                    for (Observer o : new ArrayList<Observer>(observers)) o.controlMessage(text);
                }
            });
            uiPreferences = getSharedPreferences("ui", MODE_PRIVATE);
            alertConfig = AlertPreferences.read(uiPreferences);
            alertPolicy = new VehicleAlertPolicy();
            alertJournal = new AlertJournal(getFilesDir());
            alertPlayer = new VehicleAlertPlayer(this, alertJournal);
            clusterMap = new ClusterMapSwitch(this, uiPreferences);
            clusterMap.start();
        }
        vehicle = new VehicleRepository(this, new VehicleRepository.Listener() {
            public void onVehicleState(VehicleState state) {
                if (bluetooth != null && state.powerModeRaw != null) {
                    if (state.powerModeRaw == 2) bluetooth.onIgnitionChanged(true);
                    else if (state.powerModeRaw == 0) bluetooth.onIgnitionChanged(false);
                }
                if (readyComfort != null) readyComfort.sample(state, SystemClock.elapsedRealtime());
                publishVehicle(state);
            }
        }, LauncherEdition.isV2(this));
        bluetooth = new BluetoothController(this, new BluetoothController.Listener() {
            public void onMediaState(MediaState state) {
                lastMedia = state;
                if (phoneClockClient != null) phoneClockClient.updatePhone();
                for (Observer o : new ArrayList<Observer>(observers)) o.media(state);
            }
        });
        controls = new VehicleControls(this,new VehicleControls.Listener(){
            public void onControlsState(VehicleControls.State state){
                QuickControlsState display=new QuickControlsState();
                display.autoHoldEnabled=state.autoHoldEnabled;display.creepEnabled=state.creepEnabled;display.hdcEnabled=state.hdcEnabled;
                display.canSetAutoHold=state.canSetAutoHold;display.canSetCreep=state.canSetCreep;display.canSetHdc=state.canSetHdc;display.canExtendHandles=state.canExtendHandles;
                display.autoHoldReason=state.autoHoldReason;display.creepReason=state.creepReason;display.hdcReason=state.hdcReason;display.handlesReason=state.handlesReason;
                display.hasSteering=state.hasSteering; display.hasEsp=state.hasEsp;
                display.steeringMode=state.steeringMode; display.espMode=state.espMode;
                display.canSetSteering=state.canSetSteering; display.canSetEsp=state.canSetEsp;
                display.steeringReason=state.steeringReason; display.espReason=state.espReason;
                display.espOffReason=state.espOffReason;
                if(state.pendingControl!=null)switch(state.pendingControl){
                    case AUTO_HOLD: display.pendingAction="auto-hold"; break;
                    case CREEP: display.pendingAction="creep"; break;
                    case HDC: display.pendingAction="hdc"; break;
                    case HANDLES: display.pendingAction="handles"; break;
                    case SUNROOF: display.pendingAction="sunroof"; break;
                    case REAR_DEFOG: display.pendingAction="rear-defog"; break;
                    case DIESEL_HEATER: display.pendingAction="diesel-heater"; break;
                    case STEERING: display.pendingAction="steering-assist"; break;
                    case ESP: display.pendingAction="esp"; break;
                    case DRIVER_SEAT_HEAT: display.pendingAction="driver-seat-heat"; break;
                    case PASSENGER_SEAT_HEAT: display.pendingAction="passenger-seat-heat"; break;
                    case REVERSE_SOUND: display.pendingAction="reverse-sound"; break;
                }
                lastControls=display;
                for(Observer o:new ArrayList<Observer>(observers))o.controls(display);
            }
            public void onControlResult(VehicleControls.Result result){
                if (readyComfort == null || !readyComfort.complete(result)) publishControlMessage(result.message);
            }
        },LauncherEdition.isV2(this));
        if (uiPreferences != null) {
            readyComfort = new ReadyComfort(uiPreferences, getSharedPreferences("comfort", MODE_PRIVATE),
                    BootClockReference.bootId(), controls);
            uiPreferences.registerOnSharedPreferenceChangeListener(uiSettingsChanged);
        }
        vehicle.start(); bluetooth.start();controls.start();
    }
    /** The readings an alert was raised on, for the journal. */
    private static String alertReadings(VehicleState state) {
        if (state == null) return "no fresh data";
        StringBuilder tires = new StringBuilder();
        for (int i = 0; i < state.tirePressureKpa.length; i++) {
            if (i > 0) tires.append('/');
            Double kpa = state.tirePressureKpa[i];
            tires.append(kpa == null ? "-" : String.valueOf(Math.round(kpa)));
        }
        return "power=" + state.powerModeRaw + " ready=" + state.powertrainModeRaw + " speed=" + state.speedKmh
                + " soc=" + state.socPercent + " charging=" + state.charging + " fuel=" + state.fuelLevel
                + " tires=" + tires;
    }
    private void publishVehicle(VehicleState state) {
        if (alertPlayer != null) {
            long now = SystemClock.elapsedRealtime();
            long age = now - state.sampleElapsedMs;
            VehicleState fresh = state.sampleElapsedMs > 0 && age >= 0 && age < ALERT_SAMPLE_MAX_AGE_MS ? state : null;
            VehicleAlertPolicy.Result result = alertPolicy.update(fresh, alertConfig, now);
            for (String note : result.notes) alertJournal.note(note);
            // The speed chimes repeat every few seconds; the journal keeps the rare voice alerts.
            java.util.EnumSet<VehicleAlertPolicy.Cue> voices = java.util.EnumSet.copyOf(result.cues);
            voices.remove(VehicleAlertPolicy.Cue.SPEED);
            if (!voices.isEmpty()) alertJournal.note("alert " + voices + ": " + alertReadings(fresh));
            alertPlayer.update(fresh, alertConfig, result, now);
            // The dashboard shows the speed of the alert above the reading while the alert is switched on.
            Integer limit = alertConfig.speedEnabled ? Integer.valueOf(alertConfig.speedKmh) : null;
            if (state.speedAlert != result.speeding
                    || (limit == null ? state.speedLimitKmh != null : !limit.equals(state.speedLimitKmh))) {
                state = new VehicleState(state);
                state.speedAlert = result.speeding;
                state.speedLimitKmh = limit;
            }
            alertHandler.removeCallbacks(nextSpeedCheck);
            if (result.speeding) {
                long expires = state.sampleElapsedMs + ALERT_SAMPLE_MAX_AGE_MS;
                long next = Math.min(expires, alertPolicy.nextSpeedCueMs(alertConfig));
                alertHandler.postDelayed(nextSpeedCheck, Math.max(1, next - now));
            }
        }
        lastVehicle = state;
        VoiceVehicleControlService.publishTripState(state);
        for (Observer o : new ArrayList<Observer>(observers)) o.vehicle(state);
    }
    public void observe(Observer o) { if (!observers.contains(o)) observers.add(o); if (lastVehicle != null) o.vehicle(lastVehicle); if (lastMedia != null) o.media(lastMedia);if(lastControls!=null)o.controls(lastControls); }
    public void remove(Observer o) { observers.remove(o); }
    /** Plays a sound alert for the settings page. False when it cannot sound now. */
    public boolean previewAlert(VehicleAlertPolicy.Cue cue) { return alertPlayer != null && alertPlayer.preview(cue); }
    public void setRearDefogEnabled(boolean enabled) { manualComfort(VehicleControls.Control.REAR_DEFOG, enabled); }
    public void setDriverSeatHeatingEnabled(boolean enabled) { manualComfort(VehicleControls.Control.DRIVER_SEAT_HEAT, enabled); }
    public void setPassengerSeatHeatingEnabled(boolean enabled) { manualComfort(VehicleControls.Control.PASSENGER_SEAT_HEAT, enabled); }
    public void setReverseSoundEnabled(boolean enabled) { manualComfort(VehicleControls.Control.REVERSE_SOUND, enabled); }

    private void manualComfort(VehicleControls.Control control, boolean enabled) {
        if (readyComfort == null) publishControlMessage(Lang.t("Управление недоступно"));
        else if (!readyComfort.manual(control, enabled)) publishControlMessage(Lang.t("Выполняется команда"));
    }

    private void publishControlMessage(String message) {
        for (Observer o : new ArrayList<Observer>(observers)) o.controlMessage(message);
    }
    @Override public IBinder onBind(Intent intent) { return binder; }
    @Override public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }
    boolean networkTimeConfirmed(long wallMillis, long elapsedMillis) {
        return networkClock != null && networkClock.confirmed(wallMillis, elapsedMillis);
    }
    boolean gpsTimeConfirmed(long wallMillis, long elapsedMillis) {
        return gpsClock != null && gpsClock.confirmed(wallMillis, elapsedMillis);
    }
    void refreshGpsTime() { if (gpsClock != null) gpsClock.refresh(); }
    boolean phoneTimeConfirmed(long wallMillis, long elapsedMillis) {
        return phoneClock != null && phoneClock.confirmed(wallMillis, elapsedMillis);
    }
    @Override public void onDestroy() {
        alertHandler.removeCallbacks(nextSpeedCheck);
        if (uiPreferences != null) uiPreferences.unregisterOnSharedPreferenceChangeListener(uiSettingsChanged);
        if (alertPlayer != null) alertPlayer.close();
        if (clusterMap != null) clusterMap.stop();
        if (networkClock != null) networkClock.stop();
        if (gpsClock != null) gpsClock.stop();
        if (phoneClockClient != null) phoneClockClient.close();
        vehicle.stop(); bluetooth.stop(); controls.stop(); observers.clear();
        VoiceVehicleControlService.publishTripState(null);
        super.onDestroy();
    }
}
