package android.os;

import java.util.ArrayList;
import java.util.List;

/** Hilo principal simulado: nada corre hasta que la prueba llama a advance(). */
public class Handler {
    private static final class Task { Runnable r; long at; }
    private static final List<Task> QUEUE = new ArrayList<>();

    public Handler(Looper l) { }
    public final boolean post(Runnable r) { return postDelayed(r, 0); }
    public final boolean postDelayed(Runnable r, long ms) {
        Task t = new Task();
        t.r = r;
        t.at = SystemClock.now + ms;
        synchronized (QUEUE) { QUEUE.add(t); }
        return true;
    }
    public final void removeCallbacks(Runnable r) { synchronized (QUEUE) { QUEUE.removeIf(t -> t.r == r); } }

    public static void advance(long ms) {
        long end = SystemClock.now + ms;
        while (true) {
            Task next = null;
            synchronized (QUEUE) {
                for (Task t : QUEUE) if (t.at <= end && (next == null || t.at < next.at)) next = t;
                QUEUE.remove(next);
            }
            if (next == null) break;
            SystemClock.now = Math.max(SystemClock.now, next.at);
            next.r.run();
        }
        SystemClock.now = end;
    }
}
