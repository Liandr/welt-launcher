package com.welt.launcher;

import android.app.ActivityView;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.SparseArray;
import android.view.View;

/**
 * CQ1301 framework container. The SDK stub for this class is never shipped in the APK.
 *
 * <p>Android 6 gives a container one virtual display ({@code ActivityViewVirtualDisplay}) for its
 * whole life: it is created with the first surface and survives hiding, detaching and a lost
 * surface. Android releases it with the container, on {@link #release()} or as soon as the last task
 * in the container ends. Every new display makes the stock cluster clients add windows they never
 * close, so a {@link ProjectionHoldActivity} task goes in first and stays under Open HeadUnit's
 * window: the window can close and open again in the same container and on the same display.
 */
final class Android6Projection extends ActivityView.ActivityViewCallback {
    interface Listener {
        boolean mayStart();
        void started();
        /** The projection window closed. The container and its display stay for the next window. */
        void ended();
        void failed();
        /** Android removed the container with the window (there was no hold under it). */
        void lost();
    }

    private static final String TAG = "WeltNavigation";
    /** ActivityView throws only for START_CANCELED: another refusal of the hold passes silently. */
    static final long HOLD_WAIT_MS = 3000;
    /** Hold Activities find their container here; main thread only. */
    private static final SparseArray<Android6Projection> HOLDS = new SparseArray<>();
    private static int lastToken;

    private ActivityView container;
    private final Intent launch;
    private final Intent hold;
    private final int token;
    private final Listener listener;
    private boolean active, ready, launched;
    private boolean holdRequested, holdReady, holdRefused;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable holdLate = new Runnable() {
        @Override public void run() {
            if (container == null || holdReady || holdRefused || !active || !ready) return;
            // Open the window without the hold's signal, as before 3.6.3: if the hold is missing,
            // the container closes with the window and onAllActivitiesComplete reports it.
            holdRefused = true;
            Log.w(TAG, "Projection hold did not resume; opening the window without it");
            launchWhenReady();
        }
    };

    Android6Projection(Context activity, ComponentName component, Listener listener) {
        this(activity, new Intent().setComponent(component).putExtra("expect_session", true), listener);
    }

    Android6Projection(Context activity, Intent launch, Listener listener) {
        this.launch = new Intent(launch);
        this.listener = listener;
        token = ++lastToken;
        hold = new Intent(activity, ProjectionHoldActivity.class).putExtra(ProjectionHoldActivity.EXTRA_TOKEN, token);
        container = new ActivityView(activity);
        HOLDS.put(token, this);
        container.setCallback(this);
    }

    View view() { return container; }

    /** True while the projection window is open in this container, as far as the launcher knows. */
    boolean hasWindow() { return launched; }

    void setActive(boolean value) {
        active = value;
        if (value) launchWhenReady();
    }

    private void launchWhenReady() {
        if (container == null || !active || !ready || launched) return;
        // The window follows the hold once the hold has resumed in the container.
        if (holdRequested && !holdReady && !holdRefused) return;
        try {
            if (!listener.mayStart()) return;
            if (!holdRequested) {
                holdRequested = true;
                try {
                    container.startActivity(new Intent(hold));
                    main.postDelayed(holdLate, HOLD_WAIT_MS);
                    return;
                } catch (RuntimeException refused) {
                    // Without the hold this container lasts one window, as before 3.6.3.
                    holdRefused = true;
                    Log.w(TAG, "Projection hold refused; the display will close with the window", refused);
                }
            }
            launched = true;
            container.startActivity(new Intent(launch));
        } catch (RuntimeException | LinkageError unavailable) {
            launched = false;
            Log.w(TAG, "Projection window refused", unavailable);
            listener.failed();
            return;
        }
        listener.started();
    }

    /** Called by {@link ProjectionHoldActivity#onResume()}. False when no live container owns that hold. */
    static boolean holdResumed(int token) {
        Android6Projection owner = HOLDS.get(token);
        if (owner == null) return false;
        owner.onHoldResumed();
        return true;
    }

    private void onHoldResumed() {
        if (container == null) return;
        if (!holdReady) {
            holdReady = true;
            main.removeCallbacks(holdLate);
            Log.i(TAG, "Projection hold is in place");
            launchWhenReady();
        } else if (launched) {
            // The hold resumes only when nothing covers it: the projection window above it has finished.
            launched = false;
            listener.ended();
        }
    }

    @Override public void onSurfaceAvailable(ActivityView view) {
        if (view != container) return;
        ready = true;
        launchWhenReady();
    }

    @Override public void onSurfaceDestroyed(ActivityView view) {
        if (view == container) ready = false;
        // The child task survives the temporary loss of its drawing surface, and so does the display.
    }

    @Override public void onAllActivitiesComplete(ActivityView view) {
        if (view == container) {
            // Android has already deleted this container and released its display.
            launched = false;
            listener.lost();
        }
    }

    void release() {
        ActivityView old = container;
        container = null;
        active = false;
        main.removeCallbacks(holdLate);
        if (HOLDS.get(token) == this) HOLDS.remove(token);
        if (old != null) old.release();
    }
}
