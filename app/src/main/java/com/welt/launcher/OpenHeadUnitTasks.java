package com.welt.launcher;

import android.Manifest;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;
import java.util.List;

/** Check the task that Android 6 might bring forward during a singleTask launch. */
final class OpenHeadUnitTasks {
    enum State { CLEAR, EMBEDDED, SEPARATE, UNAVAILABLE }

    private OpenHeadUnitTasks() {}

    @SuppressWarnings("deprecation")
    static State inspect(Context context, OpenHeadUnitSession.Target target) {
        if (!target.singleTask && !target.supportsHandoff()) return State.CLEAR;
        try {
            // The privileged launcher requests GET_TASKS for the full task list on the CQ1301.
            if (context.checkSelfPermission(Manifest.permission.GET_TASKS) != PackageManager.PERMISSION_GRANTED) {
                return State.UNAVAILABLE;
            }
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningTaskInfo> tasks = am == null ? null : am.getRunningTasks(100);
            if (tasks == null) return State.UNAVAILABLE;
            return findMatchingTask(context.getPackageManager(), target, tasks);
        } catch (RuntimeException unavailable) {
            Log.w("WeltNavigation", "Unable to verify Open HeadUnit tasks", unavailable);
            return State.UNAVAILABLE;
        }
    }

    private static State findMatchingTask(PackageManager pm, OpenHeadUnitSession.Target target,
                                          List<ActivityManager.RunningTaskInfo> tasks) {
        ComponentName settings = new ComponentName(target.packageName, "com.andrerinas.openheadunit.main.MainActivity");
        boolean embedded = false;
        for (ActivityManager.RunningTaskInfo task : tasks) {
            if (task.numActivities == 0) continue;
            if (target.supportsHandoff()) {
                // A history entry with no live Activity cannot own the video output.
                if (task.numRunning == 0) continue;
                if (target.projection.equals(task.baseActivity) || target.projection.equals(task.topActivity)) embedded = true;
            }
            if (target.standalone.equals(task.topActivity) || target.standalone.equals(task.baseActivity)
                    || settings.equals(task.baseActivity)) return State.SEPARATE;
            if (target.supportsHandoff()) continue; // Its dedicated affinity cannot reuse a settings/wizard task.
            if (task.baseActivity != null && target.packageName.equals(task.baseActivity.getPackageName())) {
                try {
                    String affinity = pm.getActivityInfo(task.baseActivity, 0).taskAffinity;
                    if (affinity != null && affinity.equals(pm.getActivityInfo(target.projection, 0).taskAffinity)) {
                        return State.SEPARATE;
                    }
                } catch (PackageManager.NameNotFoundException gone) { /* Stale task from a removed Activity. */ }
            }
        }
        return embedded ? State.EMBEDDED : State.CLEAR;
    }
}
