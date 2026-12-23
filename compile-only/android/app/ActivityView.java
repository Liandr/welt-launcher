package android.app;

import android.content.Context;
import android.content.Intent;
import android.view.ViewGroup;

/** Compile-time signatures from CQ1301 boot.oat.6.dex. Android supplies the implementation. */
public class ActivityView extends ViewGroup {
    public ActivityView(Context context) { super(context); throw new AssertionError(); }

    public abstract static class ActivityViewCallback {
        public abstract void onSurfaceAvailable(ActivityView view);
        public abstract void onSurfaceDestroyed(ActivityView view);
        public abstract void onAllActivitiesComplete(ActivityView view);
    }

    public void setCallback(ActivityViewCallback callback) { throw new AssertionError(); }
    public void startActivity(Intent intent) { throw new AssertionError(); }
    public void release() { throw new AssertionError(); }
    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        throw new AssertionError();
    }
}
