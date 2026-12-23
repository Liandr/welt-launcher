package com.welt.launcher.vehicle;

import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** Firmware-specific getter allowlist. No setter, shell, root or MCU write transport. */
final class ReadOnlyVehicleBinder {
    private final Map<String, IBinder> binders = new HashMap<String, IBinder>();
    private final Map<String, Long> retryAfter = new HashMap<String, Long>();
    private Method checkService;
    String lastError;
    int successes;

    void beginPoll() { successes = 0; lastError = null; }

    private IBinder binder(String service) throws Exception {
        Long next = retryAfter.get(service);
        if (next != null && SystemClock.elapsedRealtime() < next) return null;
        IBinder value = binders.get(service);
        if (value != null && value.isBinderAlive()) return value;
        binders.remove(service);
        if (checkService == null) {
            checkService = Class.forName("android.os.ServiceManager").getMethod("checkService", String.class);
        }
        value = (IBinder) checkService.invoke(null, service);
        if (value != null && value.isBinderAlive()) binders.put(service, value);
        else retryAfter.put(service, SystemClock.elapsedRealtime() + 3000);
        return value;
    }

    private void failed(String service, Exception failure) {
        binders.remove(service);
        retryAfter.put(service, SystemClock.elapsedRealtime() + 3000);
        lastError = service + ": " + failure.getClass().getSimpleName();
    }

    Integer readNative(String service, int transaction, int... args) {
        if (!allowed(service, transaction, args)) throw new IllegalArgumentException("Getter outside firmware allowlist");
        Parcel data = null, reply = null;
        try {
            IBinder serviceBinder = binder(service);
            if (serviceBinder == null) return null;
            data = Parcel.obtain(); reply = Parcel.obtain();
            data.writeInterfaceToken(service);
            for (int arg : args) data.writeInt(arg);
            if (!serviceBinder.transact(transaction, data, reply, 0)) throw new IllegalStateException("Rejected transaction");
            // Native vendor services return exactly one int, with NO Java exception header.
            if (reply.dataSize() != 4) throw new IllegalStateException("Invalid native reply");
            reply.setDataPosition(0);
            int result = reply.readInt();
            successes++;
            return result;
        } catch (Exception unavailable) {
            failed(service, unavailable);
            return null;
        } finally {
            if (reply != null) reply.recycle();
            if (data != null) data.recycle();
        }
    }

    int[] readConsumptionHistory(int step) {
        if (step != 2 && step != 10 && step != 20) throw new IllegalArgumentException("History window");
        String service = "com.yftech.CarInfoService";
        Parcel data = null, reply = null;
        try {
            IBinder serviceBinder = binder(service);
            if (serviceBinder == null) return null;
            data = Parcel.obtain(); reply = Parcel.obtain();
            data.writeInterfaceToken("com.yftech.carmanager.ICarInfo");
            data.writeInt(step);
            if (!serviceBinder.transact(13, data, reply, 0)) throw new IllegalStateException("History transaction rejected");
            reply.setDataPosition(0);
            // Java history service DOES include the exception header.
            reply.readException();
            if (reply.dataAvail() < 4) throw new IllegalStateException("Missing array length");
            int length = reply.readInt();
            if (length == -1) return null;
            if (length != 51 || reply.dataAvail() < length * 4) throw new IllegalStateException("Unexpected history shape");
            int[] values = new int[length];
            for (int i = 0; i < length; i++) values[i] = reply.readInt();
            successes++;
            return values;
        } catch (Exception unavailable) {
            failed(service, unavailable);
            return null;
        } finally {
            if (reply != null) reply.recycle();
            if (data != null) data.recycle();
        }
    }

    private static boolean allowed(String service, int transaction, int[] args) {
        if ("yfcarinfo".equals(service)) {
            switch (transaction) {
                case 3: return args.length == 2 && args[0] >= 0 && args[0] < 4 &&
                        (args[1] == 0 || args[1] == 1 || args[1] == 4);
                case 4: return args.length == 2 && args[0] >= 0 && args[0] < 4 && args[1] == 1;
                case 5: return args.length == 1 && args[0] >= 0 && args[0] < 4;
                case 7: return args.length == 1 && args[0] >= 0 && args[0] <= 2;
                case 13: return args.length == 1 && args[0] >= 0 && args[0] <= 8;
                case 8: case 9: case 11: case 15: case 16: case 17: case 22: case 24: case 34:
                    return args.length == 0;
                default: return false;
            }
        }
        if ("yfcarcontrol".equals(service)) {
            // VehicleCenter reads the reversing-sound setting with getOutSpeakers(5).
            if (transaction == 26) return args.length == 1 && args[0] == 5;
            // CarControl.getAjarStaTrunk(): getter extension what3/data0=0 only.
            if (transaction == 72) return args.length == 1 && args[0] == 0x80000003;
            if (transaction == 46) return args.length == 0; // getSunRoofState, never action/setter.
            if (transaction == 43) return args.length == 1 && (args[0] == 0 || args[0] == 1);
            return transaction == 60 && args.length == 1 &&
                    (args[0] == 2 || args[0] == 3 || args[0] == 6 || args[0] == 7 || args[0] == 10 || args[0] == 11);
        }
        if ("yfaircondition".equals(service)) {
            if (transaction == 4 || transaction == 14) return args.length == 0;
            if (transaction == 20) return args.length == 0; // getRearDefog, no setter.
            if (transaction == 12) return args.length == 1 && (args[0] == 0 || args[0] == 1);
            if (transaction == 25) return args.length == 0;
            return transaction == 35 && args.length == 1
                    && (args[0] == 0 || args[0] == 1 || (args[0] >= -236 && args[0] <= -231));
        }
        return false;
    }
}
