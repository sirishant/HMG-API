package android.os;
/** host stand-in: the real clock, or the test's own once it sets one */
public final class SystemClock {
    /** the test's clock in ms; -1: the real one */
    public static long virtual = -1;

    public static long elapsedRealtime() {
        return virtual >= 0 ? virtual : System.nanoTime() / 1000000L;
    }
}
