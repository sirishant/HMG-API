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

    static void clearAll() {
        synchronized (lines) {
            lines.clear();
        }
        synchronized (sent) {
            sent.clear();
        }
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


        // ---- 1.4.2: sent only while slow (paused above 15 km/h, again at 10 or less), the car's heading logged
        check(AaCompass.apartE6(350000000, 5000000) == 15000000 && AaCompass.apartE6(5000000, 350000000) == 15000000, "350 and 5 deg are 15 apart");
        check(AaCompass.apartE6(90000000, 270000000) == 180000000, "opposite: 180 apart");
        final float[] kmh = {Float.NaN};
        AaCompass.Coordinator s = new AaCompass.Coordinator(LOG, 20, 80, 2000, 0, null);
        s.speedReadMs = 0;
        s.logMs = 150;
        s.frozenMs = 300;
        s.setSpeed(() -> kmh[0]);
        clearAll();
        s.onHeading(100f, 0, 6);
        kmh[0] = 5f;
        s.start(SINK);
        sleep(120);
        check(count() >= 1 && last() == 100000000, "slow (5 km/h): sent (" + count() + ")");
        check(linesWith("car heading 100 deg (") == 1 && linesWith("type 0, hdop 6)") == 1, "session start: the heading with its type and HDOP");
        check(linesWith("paused above 15 km/h") == 1, "session start says it pauses when moving");
        kmh[0] = 16f;
        sleep(150);
        int c0 = count();
        s.onHeading(110f, 0, 6);
        sleep(200);
        check(count() == c0, "16 km/h: paused, even a change isn't sent (" + (count() - c0) + ")");
        check(linesWith("moving (16 km/h), paused") == 1, "the pause is logged");
        check(linesWith("car heading 100 -> 110 deg (type 0, hdop 6, 16 km/h)") == 1, "a 10 deg change is logged with type, HDOP and speed");
        kmh[0] = 12f;
        s.onHeading(112f, 0, 6);
        sleep(200);
        check(count() == c0, "12 km/h: still paused (resumes at 10) (" + (count() - c0) + ")");
        check(linesWith("-> 112 deg") == 0, "a 2 deg change isn't logged");
        kmh[0] = 10f;
        sleep(60);
        check(count() > c0 && last() == 112000000, "10 km/h: sending again, at once (" + (count() - c0) + ")");
        check(linesWith("slow again (10 km/h), sending") == 1, "the resume is logged");
        kmh[0] = 14f;
        int c1 = count();
        sleep(250);
        check(count() > c1, "14 km/h, slowing down came first: still sending (pauses only above 15)");
        check(linesWith("paused:") == 1, "no pause at 14");
        kmh[0] = 30f;
        sleep(150);
        int c2 = count();
        kmh[0] = Float.NaN;
        sleep(150);
        check(count() > c2, "speed unknown while paused: sent as in 1.4.1 (" + (count() - c2) + ")");
        check(linesWith("car speed unknown, sending") == 1, "and logged");
        // the heading log: at most once per logMs, a TYPE change too
        sleep(200);
        s.onHeading(120f, 0, 6);
        s.onHeading(130f, 0, 6);
        sleep(30);
        check(linesWith("-> 120 deg") == 1 && linesWith("-> 130 deg") == 0, "two changes within the limit: one line");
        sleep(200);
        s.onHeading(131f, 0, 6);
        check(linesWith("120 -> 131 deg") == 1, "the next broadcast after it: logged from the last logged heading");
        sleep(200);
        s.onHeading(131f, 1, 9);
        check(linesWith("131 -> 131 deg (type 1, hdop 9") == 1, "a new TYPE is logged");
        sleep(200);
        s.onHeading(133f, 1, 9);
        check(linesWith("-> 133 deg") == 0, "small change, same type: not logged");
        s.stop();
        sleep(60);
        check(linesWith("paused 2 times while moving") == 1, "session end counts the pauses");
        s.onHeading(160f, 0, 6);
        check(linesWith("-> 160 deg") == 0, "no session: the heading isn't logged");

        // does the car's heading stop changing while moving? once a session, only at 20 km/h or more
        clearAll();
        kmh[0] = 25f;
        s.onHeading(200f, 0, 6);
        s.start(SINK);
        for (int i = 0; i < 10; i++) {
            s.onHeading(200f, 0, 6);
            sleep(50);
        }
        check(linesWith("car heading 200 deg unchanged for") == 1, "25 km/h, the same heading for longer than the limit: logged");
        check(linesWith("(25 km/h, type 0, hdop 6") == 1, "with speed, type and HDOP");
        for (int i = 0; i < 8; i++) {
            s.onHeading(200f, 0, 6);
            sleep(50);
        }
        check(linesWith("unchanged for") == 1, "once a session");
        s.stop();
        sleep(60);
        clearAll();
        kmh[0] = 15f;
        s.start(SINK);
        for (int i = 0; i < 10; i++) {
            s.onHeading(200f, 0, 6);
            sleep(50);
        }
        check(linesWith("unchanged for") == 0, "15 km/h: not counted as moving");
        s.stop();
        sleep(60);
        clearAll();
        kmh[0] = 40f;
        s.start(SINK);
        for (int i = 0; i < 10; i++) {
            s.onHeading(200f + 2 * i, 0, 6);
            sleep(50);
        }
        check(linesWith("unchanged for") == 0, "a heading that keeps changing: nothing");
        kmh[0] = 0f;
        sleep(150);
        kmh[0] = 40f;
        for (int i = 0; i < 4; i++) {
            s.onHeading(218f, 0, 6);
            sleep(50);
        }
        check(linesWith("unchanged for") == 0, "the limit counts only time at speed (a stop starts it over)");
        s.stop();
        sleep(60);
        System.out.println((fail == 0 ? "ok    " : "FAIL  ") + "Android Auto car compass: " + (checks - fail) + "/" + checks + " checks");
        if (fail != 0) {
            synchronized (lines) {
                for (String l : lines) System.out.println("      " + l);
            }
            System.exit(1);
        }
    }
}
