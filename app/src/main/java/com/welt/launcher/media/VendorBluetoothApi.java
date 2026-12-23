package com.welt.launcher.media;

import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.lang.reflect.Method;

/** Wire format verified against IBtManager$Stub$Proxy in the supplied firmware. */
final class VendorBluetoothApi {
    static final String SERVICE = "com.yftech.btservice.Bluetooth";
    static final String DESCRIPTOR = "com.yftech.btmanager.IBtManager";
    private IBinder remote;

    boolean available() throws Exception {
        if (remote != null && remote.isBinderAlive()) return true;
        // ServiceManager is present on Android 6 and framework-31. No shell/root process is used.
        Method getter = Class.forName("android.os.ServiceManager")
                .getDeclaredMethod("getService", String.class);
        remote = (IBinder) getter.invoke(null, SERVICE);
        return remote != null && remote.isBinderAlive();
    }

    void clear() { remote = null; }

    private void transact(int code, Parcel data, Parcel reply) throws RemoteException {
        if (remote == null || !remote.transact(code, data, reply, 0))
            throw new RemoteException("Bluetooth vendor service unavailable");
        reply.readException();
    }

    int state(int key) throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR); data.writeInt(key);
            transact(7, data, reply); return reply.readInt();
        } finally { reply.recycle(); data.recycle(); }
    }

    String info(int key) throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR); data.writeInt(key);
            transact(9, data, reply); return reply.readString();
        } finally { reply.recycle(); data.recycle(); }
    }

    int bondState(String address) throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR); data.writeString(address);
            transact(14, data, reply); return reply.readInt();
        } finally { reply.recycle(); data.recycle(); }
    }

    String name(String address) throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR); data.writeString(address);
            transact(12, data, reply); return reply.readString();
        } finally { reply.recycle(); data.recycle(); }
    }

    boolean enable() throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR); data.writeInt(1); data.writeInt(1);
            transact(8, data, reply); return reply.readInt() != 0;
        } finally { reply.recycle(); data.recycle(); }
    }

    boolean action(int action, String argument) throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt(action); data.writeString(argument);
            transact(11, data, reply); return reply.readInt() != 0;
        } finally { reply.recycle(); data.recycle(); }
    }

    Bundle metadata() throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR); transact(16, data, reply);
            return reply.readInt() != 0 ? Bundle.CREATOR.createFromParcel(reply) : null;
        } finally { reply.recycle(); data.recycle(); }
    }

    boolean callActive() throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR); transact(17, data, reply);
            Bundle[] calls = reply.createTypedArray(Bundle.CREATOR);
            if (calls != null) for (Bundle call : calls) {
                // Unknown entries also block automatic music. 7 is CALL_STATE_TERMINATED.
                if (call == null || !call.containsKey("CallState")
                        || call.getInt("CallState") != 7) return true;
            }
            return false;
        } finally { reply.recycle(); data.recycle(); }
    }
}
