package hmgapi.mods.creta;

import java.util.ArrayList;
import java.util.List;

/** Android Auto's car compass (AaCompass): the heading convention and the per-session sender, on real threads with short timings. */
public final class AaCompassTest {
    static int fail, checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fail++;
            System.out.println("FAIL  " + what);
        }
    }

    static final List<String> lines = new ArrayList<String>();
    static final List<Integer> sent = new ArrayList<Integer>();
    static volatile int rc;
    static volatile boolean throwNext;

    static final AaCompass.Log LOG = new AaCompass.Log() {
        public void log(String l) {
            synchronized (lines) {
                lines.add(l);
            }
        }

        public void error(String w, Throwable t) {
            synchronized (lines) {
                lines.add("ERROR " + w + ": " + t);
            }
        }
    };

    static final AaCompass.Sink SINK = new AaCompass.Sink() {
        public int send(int e6) throws Exception {
            if (throwNext) {
                throwNext = false;
                throw new IllegalStateException("native gone");
            }
            synchronized (sent) {
                sent.add(e6);
            }
            return rc;
        }
    };

    static int count() {
        synchronized (sent) {
            return sent.size();
        }
    }

    static int last() {
        synchronized (sent) {
            return sent.isEmpty() ? -1 : sent.get(sent.size() - 1);
        }
    }

    static int linesWith(String s) {
        int n = 0;
        synchronized (lines) {
            for (String l : lines) if (l.contains(s)) n++;
        }
        return n;
    }

    static void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    public static void main(String[] a) throws Exception {
        // the heading convention: NAVI_GPS_CHANGED is clockwise from north, as Android Auto's bearing
        check(AaCompass.bearingOf(0) == 0f, "north is 0");
        check(AaCompass.bearingOf(90) == 90f, "east is 90 (clockwise, as sent)");
        check(AaCompass.bearingOf(270) == 270f, "west is 270, not mirrored");
        check(AaCompass.bearingOf(360) == 0f, "360 is north");
        check(Float.isNaN(AaCompass.bearingOf(-1)), "no heading extra (-1): nothing");
        check(Float.isNaN(AaCompass.bearingOf(361)), "out of range: nothing");
        check(AaCompass.toBearingE6(AaCompass.bearingOf(270)) == 270000000, "west goes to Android Auto as 270000000");
        check(CretaRhd.clusterDeg(270) == 90f, "while the cluster's compass field gets the mirror (90 for 270): two conventions, kept apart");
        check(AaCompass.toBearingE6(AaCompass.bearingOf(45)) != AaCompass.toBearingE6(CretaRhd.clusterDeg(45)), "Android Auto doesn't get the cluster's value");
        check(AaCompass.toBearingE6(0f) == 0, "0 deg");
        check(AaCompass.toBearingE6(359.9999999f) == 0, "a hair under 360 wraps to 0");
        check(AaCompass.toBearingE6(-90f) == 270000000, "negative wraps clockwise");
        check(AaCompass.toBearingE6(Float.NaN) == -1, "NaN: -1");
        check(AaCompass.toBearingE6(Float.POSITIVE_INFINITY) == -1, "infinite: -1");
        check(AaCompass.SENSOR_COMPASS == 2, "the compass is sensor type 2");

        // the sender: warm-up 20 ms, repeat 80 ms, stale after 400 ms, summaries every 250 ms
        AaCompass.Coordinator c = new AaCompass.Coordinator(LOG, 20, 80, 400, 250, null);
        c.start(SINK);
        sleep(150);
        check(count() == 0, "no heading yet: nothing sent (" + count() + ")");
        check(linesWith("no heading from the car yet") == 1, "session start says there's no heading yet");
        c.onHeading(123f);
        sleep(60);
        check(count() >= 1 && last() == 123000000, "a heading: sent at once (" + count() + ", " + last() + ")");
        check(linesWith("first heading sent: 123 deg") == 1, "the first heading is logged");
        for (int i = 0; i < 5; i++) {
            c.onHeading(123f);
            sleep(60);
        }
        int n = count();
        check(n >= 3 && n <= 8, "unchanged heading: about once per repeat (" + n + " in ~360 ms)");
        check(linesWith("first heading sent") == 1, "first heading logged once a session");
        c.onHeading(200f);
        sleep(30);
        check(last() == 200000000, "a change goes out at once (" + last() + ")");
        sleep(300);
        check(linesWith("sent in the last") >= 1, "a summary line while the session runs");

        // stale: no new heading for longer than the limit
        sleep(400);
        int before = count();
        sleep(250);
        check(count() == before, "a stale heading isn't sent (" + (count() - before) + " more)");
        check(linesWith("nothing sent until a new one") == 1, "stale is logged once");
        c.onHeading(210f);
        sleep(60);
        check(last() == 210000000, "a fresh heading after stale goes out");
        check(linesWith("sending again") == 1, "and the log says so");

        // an error, and a heading the library didn't accept
        throwNext = true;
        c.onHeading(220f);
        sleep(150);
        check(linesWith("ERROR Android Auto compass: send") == 1, "a send error is logged");
        check(last() == 220000000, "and the sender carries on");
        rc = 3;
        c.onHeading(230f);
        sleep(60);
        c.onHeading(231f);
        sleep(60);
        check(linesWith("didn't accept a heading (rc 3)") == 1, "a non-zero return is logged once");
        rc = 0;

        // the session ends: nothing more to its sensor service
        c.stop();
        int atStop = count();
        c.onHeading(240f);
        sleep(250);
        check(count() == atStop, "after stop nothing is sent (" + (count() - atStop) + " more)");
        check(linesWith("session ended") == 1, "the session's end is logged");
        check(!c.active(), "no sender left");
        c.stop();
        check(linesWith("session ended") == 1, "a second end (destroy and onDisconnected) is harmless");

        // a new session: the cached heading at once, logged again
        c.start(SINK);
        sleep(60);
        check(last() == 240000000, "a new session starts with the heading the car sent meanwhile");
        check(linesWith("car heading 240 deg") == 1, "session start names the cached heading");
        check(linesWith("first heading sent") == 2, "first heading logged for the new session");
        c.start(SINK);
        sleep(60);
        check(linesWith("session ended") == 2, "a session started over the last one ends the old sender");
        c.stop();
        sleep(50);
        check(!c.active(), "stopped");

        System.out.println((fail == 0 ? "ok    " : "FAIL  ") + "Android Auto car compass: " + (checks - fail) + "/" + checks + " checks");
        if (fail != 0) {
            synchronized (lines) {
                for (String l : lines) System.out.println("      " + l);
            }
            System.exit(1);
        }
    }
}
