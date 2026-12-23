package com.welt.launcher.vehicle;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.security.MessageDigest;

/** Authenticated read-only climate snapshots for the separately signed voice client. */
public final class VoiceClimateReadService extends Service {
    private static final String DESCRIPTOR = "com.welt.launcher.voice.ClimateRead";
    private static final int READ_SNAPSHOT = IBinder.FIRST_CALL_TRANSACTION;
    private static final String VOICE_PACKAGE = "com.welt.wake";
    private static final String VOICE_CERTIFICATE_SHA256 =
            "2e606126b253071890aff7865389038e997115fc5e71b4f7dd9240dba595e5fb";
    private final ReadOnlyVehicleBinder vehicle = new ReadOnlyVehicleBinder();
    private final ReadOnlyVehicleBinder optionalVehicle = new ReadOnlyVehicleBinder();
    private final IBinder endpoint = new Binder() {
        { attachInterface(null, DESCRIPTOR); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            // Authenticate each transaction before clearing the caller's Binder identity.
            enforceVoiceCaller(Binder.getCallingUid());
            if (reply == null || (flags & IBinder.FLAG_ONEWAY) != 0) return false;
            if (code == IBinder.INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            if (code != READ_SNAPSHOT) return false;
            data.enforceInterface(DESCRIPTOR);
            if (data.dataAvail() != 0) throw new IllegalArgumentException("Snapshot takes no arguments");
            String snapshot = readSnapshot();
            reply.writeNoException();
            reply.writeString(snapshot);
            return true;
        }
    };

    @Override public IBinder onBind(Intent intent) { return endpoint; }

    private void enforceVoiceCaller(int uid) {
        PackageManager packages = getPackageManager();
        String[] names = packages.getPackagesForUid(uid);
        boolean ownsVoicePackage = false;
        if (names != null) {
            for (String name : names) {
                if (VOICE_PACKAGE.equals(name)) { ownsVoicePackage = true; break; }
            }
        }
        if (!ownsVoicePackage) throw new SecurityException("Voice client is not authorized");
        try {
            PackageInfo info = packages.getPackageInfo(VOICE_PACKAGE, PackageManager.GET_SIGNATURES);
            if (info.applicationInfo == null || info.applicationInfo.uid != uid)
                throw new SecurityException("Voice client UID does not match");
            Signature[] signatures = info.signatures;
            if (signatures == null || signatures.length != 1)
                throw new SecurityException("Voice client signature is unavailable");
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray());
            StringBuilder hex = new StringBuilder(64);
            char[] alphabet = "0123456789abcdef".toCharArray();
            for (byte value : digest) {
                hex.append(alphabet[(value & 255) >>> 4]);
                hex.append(alphabet[value & 15]);
            }
            if (!VOICE_CERTIFICATE_SHA256.equals(hex.toString()))
                throw new SecurityException("Voice client certificate does not match");
        } catch (PackageManager.NameNotFoundException unavailable) {
            throw new SecurityException("Voice client is unavailable", unavailable);
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new SecurityException("Voice client certificate cannot be verified", unavailable);
        }
    }

    private String readSnapshot() {
        long identity = Binder.clearCallingIdentity();
        long sampledAt = SystemClock.elapsedRealtime();
        try {
            synchronized (vehicle) {
                vehicle.beginPoll();
                Integer driver = vehicle.readNative("yfaircondition", 12, 0);
                Integer passenger = vehicle.readNative("yfaircondition", 12, 1);
                Integer sync = vehicle.readNative("yfaircondition", 25);
                if (driver == null || passenger == null || sync == null)
                    throw new JSONException("Climate data is unavailable");
                if (driver < 0 || driver > 32 || passenger < 0 || passenger > 32
                        || (sync != 0 && sync != 1))
                    throw new JSONException("Climate data is invalid");
                JSONObject snapshot = new JSONObject().put("status", "success")
                        .put("driverRaw", driver.intValue()).put("passengerRaw", passenger.intValue())
                        .put("sync", sync.intValue()).put("elapsedRealtime", sampledAt);
                // Optional new getters use a separate connection cache. Unsupported optional
                // data must never poison the older temperature-only snapshot/getter path.
                optionalVehicle.beginPoll();
                Integer fan = optionalVehicle.readNative("yfaircondition", 14);
                Integer enabled = optionalVehicle.readNative("yfaircondition", 4);
                if (fan != null && fan >= 1 && fan <= 8) snapshot.put("fanRaw", fan.intValue());
                if (enabled != null && enabled >= 0 && enabled <= 1) snapshot.put("acEnabled", enabled.intValue());
                return snapshot.toString();
            }
        } catch (JSONException unavailable) {
            return "{\"status\":\"fail\",\"message\":\"Нет подтверждённых данных климата\","
                    + "\"elapsedRealtime\":" + sampledAt + "}";
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
