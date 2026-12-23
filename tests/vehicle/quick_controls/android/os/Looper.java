package android.os;

import java.util.ArrayList;
import java.util.List;

/** Deterministic queues. Only the explicit blocked-poll test uses a Java thread. */
public final class Looper {
    private static final Thread MAIN_THREAD = Thread.currentThread();
    private static final ThreadLocal<Looper> CURRENT = new ThreadLocal<Looper>();
    private static final Looper MAIN = new Looper("main");
    private static final List<Looper> WORKERS = new ArrayList<Looper>();
    private static long sequence;
    private final List<Entry> queue = new ArrayList<Entry>();
    public final String name;
    private boolean quit;
    private static final class Entry {
        final Runnable run;
        final long due, sequence;
        Entry(Runnable run, long due) { this.run = run; this.due = due; this.sequence = Looper.sequence++; }
    }
    public Looper(String name) { this.name = name; }
    public static Looper getMainLooper() { return MAIN; }
    public static Looper myLooper() {
        Looper current = CURRENT.get();
        return current != null ? current : Thread.currentThread() == MAIN_THREAD ? MAIN : null;
    }
    public static synchronized Looper worker(String name) {
        Looper result = new Looper(name);
        WORKERS.add(result);
        return result;
    }
    public static synchronized Looper lastWorker() { return WORKERS.get(WORKERS.size() - 1); }
    synchronized boolean post(Runnable run, long delay) {
        if (quit) return false;
        queue.add(new Entry(run, SystemClock.elapsedRealtime() + Math.max(0, delay)));
        return true;
    }
    synchronized void remove(Runnable run) {
        for (int i = queue.size() - 1; i >= 0; i--) if (queue.get(i).run == run) queue.remove(i);
    }
    public boolean runOneReady() {
        Entry next = null;
        synchronized (this) {
            for (Entry candidate : queue) {
                if (candidate.due > SystemClock.elapsedRealtime()) continue;
                if (next == null || candidate.due < next.due ||
                        (candidate.due == next.due && candidate.sequence < next.sequence)) next = candidate;
            }
            if (next == null) return false;
            queue.remove(next);
        }
        Looper old = CURRENT.get();
        CURRENT.set(this);
        try { next.run.run(); } finally { if (old == null) CURRENT.remove(); else CURRENT.set(old); }
        return true;
    }
    public int drainReady() {
        int count = 0;
        while (runOneReady()) if (++count > 100) throw new AssertionError("Unbounded immediate queue: " + name);
        return count;
    }
    public synchronized int queued() { return queue.size(); }
    public synchronized void quit() { quit = true; queue.clear(); }
    public static void resetQueues() {
        synchronized (MAIN) { MAIN.queue.clear(); MAIN.quit = false; }
        synchronized (Looper.class) { WORKERS.clear(); sequence = 0; }
    }
}
