package com.welt.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

public final class LauncherEdition {
    private static final String V1_PACKAGE = "com.welt.launcher";
    private static final String V2_PACKAGE = "com.welt.launcher.v2";
    private static final int COEXISTENCE_AWARE_V1 = 15;
    static final String NAVIGATION_TAB_ENABLED = "navigation_tab_enabled";

    private LauncherEdition() {}

    public static boolean isV2(Context context) {
        return V2_PACKAGE.equals(context.getPackageName());
    }

    public static boolean canShowNavigation(Context context) {
        return isV2(context) && navigationTabEnabled(context.getSharedPreferences("ui", Context.MODE_PRIVATE));
    }

    static boolean navigationTabEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(NAVIGATION_TAB_ENABLED, true);
    }

    /** Resolve Android's current HOME even if the service outlived an edition switch. */
    public static boolean ownsAutomation(Context context) {
        PackageManager packages = context.getPackageManager();
        ResolveInfo home = packages.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY);
        boolean v2IsHome = home != null && home.activityInfo != null
                && V2_PACKAGE.equals(home.activityInfo.packageName);
        if (!isV2(context)) return !v2IsHome;

        try {
            PackageInfo legacy = packages.getPackageInfo(V1_PACKAGE, 0);
            if (legacy.applicationInfo == null || !legacy.applicationInfo.enabled) return true;
            // An older first edition can run in the background regardless of HOME.
            return v2IsHome && legacy.versionCode >= COEXISTENCE_AWARE_V1;
        } catch (PackageManager.NameNotFoundException absent) {
            return true;
        }
    }
}
