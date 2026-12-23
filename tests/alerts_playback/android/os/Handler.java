package android.os;

public final class Handler {
    private final Looper queue = Looper.getMainLooper();
    public boolean post(Runnable runnable) { return queue.post(runnable, 0); }
    public boolean postDelayed(Runnable runnable, long delay) { return queue.post(runnable, delay); }
    public void removeCallbacks(Runnable runnable) { queue.remove(runnable); }
}
