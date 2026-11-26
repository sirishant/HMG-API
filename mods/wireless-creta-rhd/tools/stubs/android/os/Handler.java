package android.os;

import java.util.ArrayList;
import java.util.List;

/**
 * host stand-in: records the last delayed runnable (the older tests run it by hand), and
 * keeps every pending one with its time, which runTo runs on the test's clock.
 */
public class Handler {
    public Runnable delayed;
    final List<Object[]> queue = new ArrayList<Object[]>();

    public boolean post(Runnable r) { r.run(); return true; }

    public boolean postDelayed(Runnable r, long ms) {
        delayed = r;
        queue.add(new Object[] {SystemClock.elapsedRealtime() + ms, r});
        return true;
    }

    public void removeCallbacks(Runnable r) {
        if (delayed == r) delayed = null;
        for (int i = queue.size() - 1; i >= 0; i--) if (queue.get(i)[1] == r) queue.remove(i);
    }

    /** when the next pending one falls due (Long.MAX_VALUE: none) */
    public long nextDue() {
        long d = Long.MAX_VALUE;
        for (Object[] e : queue) d = Math.min(d, (Long) e[0]);
        return d;
    }

    /** pending runnables, for checks */
    public int pending() { return queue.size(); }

    /** Moves the test's clock to t, running what falls due on the way, in time order. */
    public void runTo(long t) {
        while (true) {
            int k = -1;
            for (int i = 0; i < queue.size(); i++) {
                long due = (Long) queue.get(i)[0];
                if (due <= t && (k < 0 || due < (Long) queue.get(k)[0])) k = i;
            }
            if (k < 0) break;
            Object[] e = queue.remove(k);
            SystemClock.virtual = Math.max(SystemClock.virtual, (Long) e[0]);
            ((Runnable) e[1]).run();
        }
        SystemClock.virtual = t;
    }
}
