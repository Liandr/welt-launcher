package com.welt.launcher.vehicle;

import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Method;
import com.welt.launcher.AlertPreferences;
import com.welt.launcher.LauncherEdition;
import com.welt.launcher.SystemControls;

/** Authenticated fixed voice operations; native acknowledgement is never final vehicle success. */
public final class VoiceVehicleControlService extends Service {
    public static final String VOICE_NAVIGATION_ACTIVITY = "com.welt.launcher.VoiceNavigationActivity";
    private static final String DESCRIPTOR = "com.welt.launcher.voice.VehicleControl";
    private static final int READ_SNAPSHOT = 1, EXECUTE_BODY = 2, SET_TEMPERATURE = 3, GET_CAPABILITIES = 4,
            SET_FAN = 5, SET_REAR_DEFOG = 6, SET_INTAKE = 7, READ_HVAC = 8, SET_CLIMATE_POWER = 9,
            EXTEND_HANDLES = 10, START_SCREENSAVER = 13, SET_SEAT_HEAT = 14, OPEN_NAVIGATION = 15,
            READ_AVERAGE_CONSUMPTION = 16, SET_SPEED_ALERT = 17, SET_SPEED_LIMIT = 18;
    private static volatile VehicleState tripState;
    private final NativeTransport vehicle = new NativeTransport();
    private SystemControls systemControls;
    private final IBinder endpoint = new Binder() {
        { attachInterface(null, DESCRIPTOR); }
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            enforceVoiceCaller(Binder.getCallingUid());
            if (reply == null || (flags & IBinder.FLAG_ONEWAY) != 0) return false;
            if (code == IBinder.INTERFACE_TRANSACTION) { reply.writeString(DESCRIPTOR); return true; }
            if (code != READ_SNAPSHOT && code != EXECUTE_BODY && code != SET_TEMPERATURE
                    && code != GET_CAPABILITIES && code != SET_FAN && code != SET_REAR_DEFOG
                    && code != SET_INTAKE && code != READ_HVAC && code != SET_CLIMATE_POWER
                    && code != EXTEND_HANDLES && code != START_SCREENSAVER && code != SET_SEAT_HEAT
                    && code != OPEN_NAVIGATION && code != READ_AVERAGE_CONSUMPTION
                    && code != SET_SPEED_ALERT && code != SET_SPEED_LIMIT) return false;
            data.enforceInterface(DESCRIPTOR);
            VoiceVehicleCommands.validatePayloadSize(code, data.dataAvail());
            int kind = 0, operation = 0, target = 0, halfDegrees = 0, fanLevel = 0, hvacValue = 0;
            if (code == EXECUTE_BODY) {
                if (data.dataAvail() != 12) throw new IllegalArgumentException("Expected kind, operation, target");
                kind = data.readInt(); operation = data.readInt(); target = data.readInt();
                VoiceVehicleCommands.validateBody(kind, operation, target);
            } else if (code == SET_TEMPERATURE) {
                if (data.dataAvail() != 8) throw new IllegalArgumentException("Expected halfDegrees, target");
                halfDegrees = data.readInt(); target = data.readInt();
                VoiceVehicleCommands.validateTemperature(halfDegrees, target);
            } else if (code == SET_FAN) {
                fanLevel = data.readInt();
                VoiceVehicleCommands.validateFan(fanLevel);
            } else if (code == SET_SEAT_HEAT) {
                target = data.readInt(); hvacValue = data.readInt();
                VoiceVehicleCommands.validateSeatHeat(target, hvacValue);
            } else if (code == SET_REAR_DEFOG || code == SET_INTAKE || code == SET_CLIMATE_POWER) {
                hvacValue = data.readInt();
                if (code == SET_REAR_DEFOG) VoiceVehicleCommands.validateRearDefog(hvacValue);
                else if (code == SET_INTAKE) VoiceVehicleCommands.validateIntake(hvacValue);
                else VoiceVehicleCommands.validateClimatePower(hvacValue);
            } else if (code == SET_SPEED_ALERT || code == SET_SPEED_LIMIT) {
                hvacValue = data.readInt();
                if (code == SET_SPEED_ALERT) VoiceVehicleCommands.validateSpeedAlert(hvacValue);
                else VoiceVehicleCommands.validateSpeedLimit(hvacValue);
            }
            if (data.dataAvail() != 0) throw new IllegalArgumentException("Unexpected trailing arguments");
            if (code == GET_CAPABILITIES) {
                // Protocol negotiation is read-only, uses no vehicle APIs, and precedes any writes.
                reply.writeNoException();
                reply.writeString("{\"status\":\"success\",\"protocolVersion\":4,"
                        + "\"temperatureMode\":\"verified_step\",\"fanVersion\":1,\"fanMode\":\"ui_set\","
                        + "\"rearDefogVersion\":1,\"rearDefogMode\":\"stock_set\","
                        + "\"intakeVersion\":1,\"intakeMode\":\"ui_set\",\"hvacSnapshotVersion\":1,\"climatePowerVersion\":1,"
                        + "\"handlesVersion\":1,\"childLockVersion\":0,\"tripResetVersion\":0,\"screensaverVersion\":1,"
                        + "\"windowsSupported\":false,\"roofSupported\":true,\"sunshadeVersion\":1,"
                        + "\"seatHeatVersion\":1,\"averageConsumptionVersion\":1,\"navigationVersion\":"
                        + (LauncherEdition.isV2(VoiceVehicleControlService.this) ? 1 : 0)
                        // Only the second edition has the sound alerts and their settings.
                        + ",\"speedAlertVersion\":"
                        + (LauncherEdition.isV2(VoiceVehicleControlService.this) ? 1 : 0) + "}");
                return true;
            }
            long identity = Binder.clearCallingIdentity();
            String json;
            try {
                synchronized (vehicle) {
                    if (code == READ_SNAPSHOT) json = snapshot();
                    else if (code == READ_HVAC) json = hvacSnapshot();
                    else if (code == READ_AVERAGE_CONSUMPTION) json = averageConsumption();
                    else if (code == OPEN_NAVIGATION) json = openNavigation();
                    else if (code == SET_SPEED_ALERT) json = speedAlert(false, hvacValue);
                    else if (code == SET_SPEED_LIMIT) json = speedAlert(true, hvacValue);
                    else if (code == EXTEND_HANDLES) json = result(VoiceVehicleCommands.extendHandles(
                            vehicle, equipment("car_auto_door_handle")));
                    else if (code == START_SCREENSAVER) json = screensaver();
                    else if (code == SET_FAN) json = result(VoiceVehicleCommands.fan(vehicle, fanLevel));
                    else if (code == SET_REAR_DEFOG) json = result(VoiceVehicleCommands.rearDefog(
                            vehicle, hvacValue, equipment("car_rwhd")));
                    else if (code == SET_INTAKE) json = result(VoiceVehicleCommands.intake(vehicle, hvacValue));
                    else if (code == SET_CLIMATE_POWER) json = result(VoiceVehicleCommands.climatePower(vehicle, hvacValue));
                    else if (code == SET_SEAT_HEAT) json = result(VoiceVehicleCommands.seatHeat(
                            vehicle, target, hvacValue, equipment("car_seatch")));
                    else json = result(code == EXECUTE_BODY
                            ? VoiceVehicleCommands.body(vehicle, kind, operation, target,
                                    kind == VoiceVehicleCommands.SUNSHADE ? equipment("car_psunfoof") : null)
                            : VoiceVehicleCommands.temperature(vehicle, halfDegrees, target));
                }
            } finally { Binder.restoreCallingIdentity(identity); }
            reply.writeNoException(); reply.writeString(json); return true;
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        systemControls = new SystemControls(getApplicationContext());
    }
    @Override public void onDestroy() {
        if (systemControls != null) systemControls.close();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return endpoint; }

    public static void publishTripState(VehicleState state) {
        tripState = state;
    }

    private String averageConsumption() {
        try {
            int storedWindow = getSharedPreferences("ui", MODE_PRIVATE).getInt("window_km", 10);
            int window = storedWindow == 50 || storedWindow == 100 ? storedWindow : 10;
            VehicleState state = tripState;
            Integer value = state == null ? null : state.averageConsumptionTenths(window, SystemClock.elapsedRealtime());
            JSONObject reply = new JSONObject().put("windowKm", window);
            if (value != null) return reply.put("status", "success").put("consumptionTenths", value.intValue()).toString();
            return reply.put("status", "fail").put("message", "Показания среднего расхода пока недоступны").toString();
        } catch (JSONException | ClassCastException unavailable) {
            return "{\"status\":\"fail\",\"message\":\"Показания среднего расхода пока недоступны\"}";
        }
    }

    /**
     * The speed alert of the dashboard: on or off, or a new speed, which also switches it on. The same
     * settings as the page of sound alerts and the tap on the speed; the service of the launcher hears
     * the change and the dashboard shows it at once.
     */
    private String speedAlert(boolean limit, int value) {
        try {
            if (!LauncherEdition.isV2(this))
                return "{\"status\":\"fail\",\"code\":\"speed_alert_unavailable\"}";
            SharedPreferences ui = getSharedPreferences("ui", MODE_PRIVATE);
            if (limit) AlertPreferences.setSpeedLimit(ui, value);
            else AlertPreferences.setSpeedEnabled(ui, value == 1);
            AlertConfig now = AlertPreferences.read(ui);
            return new JSONObject().put("status", "success").put("enabled", now.speedEnabled)
                    .put("limitKmh", now.speedKmh).toString();
        } catch (JSONException | ClassCastException unavailable) {
            return "{\"status\":\"fail\",\"code\":\"speed_alert_unavailable\"}";
        }
    }

    private String openNavigation() {
        try {
            if (!LauncherEdition.canShowNavigation(this))
                return result(new VoiceVehicleCommands.Result("fail", "navigation_tab_disabled",
                        "Вкладка навигации отключена в настройках лаунчера"));
            Intent openTab = new Intent().setComponent(new ComponentName(getPackageName(), VOICE_NAVIGATION_ACTIVITY))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(openTab);
            VoiceVehicleCommands.Result sent = new VoiceVehicleCommands.Result("sent", "sent", "Открываю вкладку навигации");
            sent.sentCount = 1;
            return result(sent);
        } catch (RuntimeException unavailable) {
            return result(new VoiceVehicleCommands.Result("fail", "navigation_unavailable", "Не удалось открыть вкладку навигации"));
        }
    }

    private String screensaver() {
        try {
            if (systemControls == null || !systemControls.screensaver())
                return result(new VoiceVehicleCommands.Result("fail", "screensaver_unavailable", "Заставка недоступна"));
            VoiceVehicleCommands.Result sent = new VoiceVehicleCommands.Result("sent", "sent",
                    "Запрос заставки отправлен; её отображение не подтверждено");
            sent.sentCount = 1;
            return result(sent);
        } catch (Exception unavailable) {
            return result(new VoiceVehicleCommands.Result("fail", "screensaver_unavailable",
                    "Не удалось подтвердить запрос заставки"));
        }
    }

    private void enforceVoiceCaller(int uid) {
        try {
            PackageManager packages = getPackageManager();
            PackageInfo info = packages.getPackageInfo(VoiceVehicleCommands.VOICE_PACKAGE, PackageManager.GET_SIGNATURES);
            Signature[] signatures = info.signatures;
            byte[][] certificates = signatures == null ? null : new byte[signatures.length][];
            if (signatures != null) for (int i = 0; i < signatures.length; i++)
                certificates[i] = signatures[i] == null ? null : signatures[i].toByteArray();
            if (info.applicationInfo == null || !VoiceVehicleCommands.authorized(uid,
                    packages.getPackagesForUid(uid), info.applicationInfo.uid, certificates))
                throw new SecurityException("Voice client is not authorized");
        } catch (PackageManager.NameNotFoundException unavailable) {
            throw new SecurityException("Voice client is unavailable", unavailable);
        }
    }

    private String snapshot() {
        long sampledAt = SystemClock.elapsedRealtime();
        try {
            JSONObject value = new JSONObject();
            JSONArray windows = new JSONArray();
            for (int i = 0; i < 4; i++) {
                Integer raw = bounded(vehicle.call("yfcarcontrol", 36, i), 0, 3);
                windows.put(raw == null ? JSONObject.NULL : raw);
            }
            Integer roof = bounded(vehicle.call("yfcarcontrol", 46), 0, 7);
            Integer speed = bounded(vehicle.call("yfcarinfo", 15), 0, 65535);
            // Window telemetry is diagnostic and must not block a usable roof snapshot.
            value.put("status", roof != null && roof < 7 ? "success" : "fail");
            value.put("windowRaw", windows).put("roofRaw", roof == null ? JSONObject.NULL : roof);
            Integer shade = vehicle.call("yfcarcontrol", 40);
            if (VoiceVehicleCommands.validShadeState(shade)) value.put("shadeRaw", shade.intValue());
            value.put("speedRaw", speed == null ? JSONObject.NULL : speed);
            putOptional(value, "driverRaw", bounded(vehicle.call("yfaircondition", 12, 0), 0, 32));
            putOptional(value, "passengerRaw", bounded(vehicle.call("yfaircondition", 12, 1), 0, 32));
            putOptional(value, "sync", bounded(vehicle.call("yfaircondition", 25), 0, 1));
            putOptional(value, "fanRaw", bounded(vehicle.call("yfaircondition", 14), 1, 8));
            putOptional(value, "acEnabled", bounded(vehicle.call("yfaircondition", 4), 0, 1));
            return value.put("elapsedRealtime", sampledAt).toString();
        } catch (JSONException unavailable) { return "{\"status\":\"fail\",\"code\":\"snapshot_unavailable\"}"; }
    }

    private static Integer bounded(Integer value, int min, int max) {
        return value == null || value < min || value > max ? null : value;
    }

    /** Independent getter snapshot; absent temperature/SYNC/roof never invalidates HVAC data. */
    private String hvacSnapshot() {
        long sampledAt = SystemClock.elapsedRealtime();
        try {
            JSONObject value = new JSONObject().put("status", "success");
            putOptional(value, "power", bounded(vehicle.call("yfcarinfo", 22), 0, 5));
            putOptional(value, "acEnabled", bounded(vehicle.call("yfaircondition", 4), 0, 1));
            putOptional(value, "fanRaw", bounded(vehicle.call("yfaircondition", 14), 1, 8));
            putOptional(value, "rearDefogEnabled", bounded(vehicle.call("yfaircondition", 20), 0, 1));
            putOptional(value, "cycleMode", bounded(vehicle.call("yfaircondition", 27), 0, 2));
            putOptional(value, "rearDefogEquipped", equipment("car_rwhd"));
            putOptional(value, "mirrorHeaterEquipped", equipment("car_ermh"));
            VoiceVehicleCommands.SeatHeatSnapshot seats = VoiceVehicleCommands.seatHeatSnapshot(vehicle, equipment("car_seatch"));
            if (seats.equipped != null) value.put("seatHeatEquipped", seats.equipped.booleanValue());
            putOptional(value, "driverSeatHeatRaw", seats.driverRaw);
            putOptional(value, "passengerSeatHeatRaw", seats.passengerRaw);
            return value.put("elapsedRealtime", sampledAt).toString();
        } catch (JSONException unavailable) {
            return "{\"status\":\"fail\",\"code\":\"hvac_snapshot_unavailable\"}";
        }
    }

    /** Declared equipment, not a physical heater measurement. Only fixed internal keys are used. */
    private Integer equipment(String column) {
        if (!"car_rwhd".equals(column) && !"car_ermh".equals(column) && !"car_auto_door_handle".equals(column)
                && !"car_psunfoof".equals(column) && !"car_seatch".equals(column))
            throw new IllegalArgumentException("Unsupported equipment key");
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(Uri.parse(
                    "content://com.yftech.mainservice.ShareDataProvider/data/table_car_config"),
                    new String[]{column}, null, null, null);
            if (cursor == null || !cursor.moveToFirst()) return null;
            int index = cursor.getColumnIndexOrThrow(column);
            if (cursor.isNull(index)) return null;
            return bounded(Integer.valueOf(cursor.getString(index)), 0, 1);
        } catch (Exception unavailable) { return null; }
        finally { if (cursor != null) try { cursor.close(); } catch (RuntimeException ignored) {} }
    }
    private static void putOptional(JSONObject value, String key, Integer raw) throws JSONException {
        if (raw != null) value.put(key, raw.intValue());
    }
    private static String result(VoiceVehicleCommands.Result result) {
        try {
            JSONObject value = new JSONObject().put("status", result.status).put("code", result.code)
                    .put("message", result.message).put("sentCount", result.sentCount)
                    .put("elapsedRealtime", SystemClock.elapsedRealtime());
            if (result.reason != null) value.put("reason", result.reason);
            putOptional(value, "requestedRaw", result.requestedRaw);
            putOptional(value, "syncBefore", result.syncBefore);
            putOptional(value, "expectedDriverRaw", result.expectedDriverRaw);
            putOptional(value, "expectedPassengerRaw", result.expectedPassengerRaw);
            putOptional(value, "requestedFanRaw", result.requestedFanRaw);
            putOptional(value, "expectedFanRaw", result.expectedFanRaw);
            putOptional(value, "requestedRearDefogEnabled", result.requestedRearDefogEnabled);
            putOptional(value, "expectedRearDefogEnabled", result.expectedRearDefogEnabled);
            putOptional(value, "requestedCycleMode", result.requestedCycleMode);
            putOptional(value, "expectedCycleMode", result.expectedCycleMode);
            putOptional(value, "requestedAcEnabled", result.requestedAcEnabled);
            putOptional(value, "expectedAcEnabled", result.expectedAcEnabled);
            putOptional(value, "requestedHandlesExtended", result.requestedHandlesExtended);
            putOptional(value, "requestedShadeRaw", result.requestedShadeRaw);
            putOptional(value, "expectedShadeRaw", result.expectedShadeRaw);
            putOptional(value, "expectedDriverSeatHeatRaw", result.expectedDriverSeatHeatRaw);
            putOptional(value, "expectedPassengerSeatHeatRaw", result.expectedPassengerSeatHeatRaw);
            return value.toString();
        } catch (JSONException unavailable) { return "{\"status\":\"fail\",\"code\":\"result_unavailable\"}"; }
    }

    /** Private transport accepts only call sites in the fixed command policy and snapshot above. */
    private static final class NativeTransport implements VoiceVehicleCommands.Transport {
        private Method checkService;
        @Override public Integer call(String service, int transaction, int... args) {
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
                return reply.readInt(); // Native reply is exactly one int, without Java exception header.
            } catch (Exception unavailable) { return null; }
            finally { if (reply != null) reply.recycle(); if (data != null) data.recycle(); }
        }
    }
}
