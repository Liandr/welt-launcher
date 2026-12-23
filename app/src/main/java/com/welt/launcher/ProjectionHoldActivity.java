package com.welt.launcher;

import android.app.Activity;
import android.os.Bundle;
import android.view.Window;
import android.view.WindowManager;

/**
 * The first task in the navigation tab's Android 6 activity container. Android 6 deletes a container,
 * and with it its virtual display, as soon as the last task in it ends. Each new display makes the
 * stock instrument-cluster clients add a full set of windows that they never close, so this empty
 * task stays under Open HeadUnit's window and keeps the one display alive between AA sessions.
 * It resumes only when the projection window above it has closed, which is the signal for the panel.
 */
public final class ProjectionHoldActivity extends Activity {
    static final String EXTRA_TOKEN = "com.welt.launcher.extra.PROJECTION_HOLD";

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Nothing to draw: a 1×1 transparent window costs no graphic memory worth naming.
        Window window = getWindow();
        window.setLayout(1, 1);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
    }

    @Override protected void onResume() {
        super.onResume();
        // A hold whose panel has gone keeps nobody's display; let its container close.
        if (!Android6Projection.holdResumed(getIntent().getIntExtra(EXTRA_TOKEN, 0))) finish();
    }
}
