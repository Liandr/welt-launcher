package com.welt.launcher.media;

import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.lang.reflect.Method;

/**
 * Read-only view of the head unit's audio source arbiter (MainService, binder "yf.sourceswitch").
 * Wire format verified against ISourceManager$Stub$Proxy in the supplied firmware; both calls only read.
 */
final class VendorAudioSource {
    static final String SERVICE = "yf.sourceswitch";
    static final String DESCRIPTOR = "com.yftech.mainmanager.ISourceManager";
    private IBinder remote;

    private boolean available() throws Exception {
        if (remote != null && remote.isBinderAlive()) return true;
        Method getter = Class.forName("android.os.ServiceManager").getDeclaredMethod("getService", String.class);
        remote = (IBinder) getter.invoke(null, SERVICE);
        return remote != null && remote.isBinderAlive();
    }

    /** Source id such as BTAUDIO, THIRD_MUSIC or RADIO; null when the arbiter cannot be asked. */
    String source() { return read(5); }

    /** BTAUDIO, or the package of the program that plays as THIRD_MUSIC or RADIO; null when nothing does. */
    String sourcePackage() { return read(17); }

    private String read(int code) {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            if (!available()) return null;
            data.writeInterfaceToken(DESCRIPTOR);
            if (!remote.transact(code, data, reply, 0)) throw new RemoteException("Unknown transaction");
            reply.readException();
            return reply.readString();
        } catch (Exception unavailable) {
            remote = null;
            return null;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }
}
