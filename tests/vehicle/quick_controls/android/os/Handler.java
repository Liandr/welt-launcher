package android.os;

public final class Handler {
    private final Looper looper;
    public Handler(Looper looper) { this.looper = looper; }
    public boolean post(Runnable run) { return looper.post(run, 0); }
    public boolean postDelayed(Runnable run, long delay) { return looper.post(run, delay); }
    public void removeCallbacks(Runnable run) { looper.remove(run); }
    public Looper getLooper() { return looper; }
}
