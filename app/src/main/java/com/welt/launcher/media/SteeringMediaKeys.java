package com.welt.launcher.media;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import android.view.KeyEvent;
import java.lang.reflect.Method;

/**
 * Listens to the media keys of the steering wheel the way the stock programs do: as an IInputListener of the
 * vendor input service (binder "Service.Input"). The service only informs its listeners, it does not let one
 * of them consume a key, so listening changes nothing for the stock handlers.
 *
 * Wire format verified against IInputManager$Stub and IInputListener$Stub of InputService in the supplied
 * firmware: requestListener(listener, keyCode) is transaction 1, removeListener is 2, and the service calls
 * dispatchKeyEvent(KeyEvent) one-way as transaction 1 of the listener. A repeated request replaces the earlier one.
 */
final class SteeringMediaKeys {
    interface Listener { void onMediaKey(int keyCode); }

    private static final String SERVICE = "Service.Input";
    private static final String MANAGER = "com.yftech.inputmanager.IInputManager";
    private static final String LISTENER = "com.yftech.inputmanager.IInputListener";
    private static final int[] KEYS = {KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE};

    private final Listener listener;
    private final Binder callback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                if (reply != null) reply.writeString(LISTENER);
                return true;
            }
            if (code != 1) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(LISTENER);
            KeyEvent event = data.readInt() != 0 ? KeyEvent.CREATOR.createFromParcel(data) : null;
            // The service reports the release of a key; anything else is not a press of the driver.
            if (event != null && event.getAction() == KeyEvent.ACTION_UP && registered)
                listener.onMediaKey(event.getKeyCode());
            return true;
        }
    };
    private IBinder remote;
    private volatile boolean registered;

    SteeringMediaKeys(Listener listener) { this.listener = listener; }

    /** Registers again after the input service was restarted. Cheap enough for every poll of the caller. */
    synchronized void ensure() {
        if (registered && remote != null && remote.isBinderAlive()) return;
        registered = false;
        try {
            Method getter = Class.forName("android.os.ServiceManager").getDeclaredMethod("getService", String.class);
            IBinder service = (IBinder) getter.invoke(null, SERVICE);
            if (service == null || !service.isBinderAlive()) return;
            for (int key : KEYS) if (!call(service, 1, key)) return;
            remote = service;
            registered = true;
        } catch (Exception unavailable) {
            Log.w("WeltMedia", "Steering-wheel media keys unavailable: " + unavailable.getClass().getSimpleName());
        }
    }

    synchronized void release() {
        IBinder service = remote;
        boolean wasRegistered = registered;
        registered = false;
        remote = null;
        if (!wasRegistered || service == null || !service.isBinderAlive()) return;
        try {
            for (int key : KEYS) call(service, 2, key);
        } catch (Exception gone) {
            Log.d("WeltMedia", "Input service left before the key listener was removed");
        }
    }

    private boolean call(IBinder service, int code, int key) throws RemoteException {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(MANAGER);
            data.writeStrongBinder(callback);
            data.writeInt(key);
            if (!service.transact(code, data, reply, 0)) return false;
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }
}
