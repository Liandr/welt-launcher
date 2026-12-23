package com.welt.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** Unpin uninstalled packages even when HOME was stopped to show the uninstaller. */
public final class ShortcutRemovalReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        removeIfUninstalled(context.getSharedPreferences("ui", Context.MODE_PRIVATE), intent);
    }

    static boolean removeIfUninstalled(SharedPreferences prefs, Intent intent) {
        if (!Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction()) || intent.getData() == null
                || intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return false;
        ShortcutArtworkCache.removePackage(prefs, intent.getData().getSchemeSpecificPart());
        return true;
    }
}
