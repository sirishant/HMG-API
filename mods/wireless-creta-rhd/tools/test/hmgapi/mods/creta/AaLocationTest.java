package hmgapi.mods.creta;

import java.util.ArrayList;
import java.util.List;

/**
 * The GPS location's bearing for Android Auto (AaLocation, 1.4.6): when the car's heading replaces
 * stock's bearing (slow with hysteresis, fresh heading, known speed), what goes in with the rear
 * camera on (stock adds 180 itself), no mirroring, stock's method missing, and the log's limits.
 */
public final class AaLocationTest {
    static int fail, checks;
    static final List<String> lines = new ArrayList<String>();
    static AaLocation l;
    static long t;
    static int rear;
    static int rearAsked;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fail++;
            System.out.println("FAIL  " + what);
        }
    }

    static void eq(Object got, Object want, String what) {
        check(want.equals(got), what + ": got " + got + ", want " + want);
    }

    static final AaLocation.Rear REAR = new AaLocation.Rear() {
        public int state() {
            rearAsked++;
            return rear;
        }
    };

    static void fresh() {
        l = new AaLocation(new AaLocation.Log() {
            public void log(String line) {
                lines.add(line);
            }
        });
        lines.clear();
        t = 5000000;
        rear = 0;
        rearAsked = 0;
        l.start();
    }

    /** a location from stock with this bearing at this speed: what it should carry (NaN: stock's own) */
    static float at(float stock, float kmh) {
        return l.bearing(true, stock, kmh, REAR, t);
    }

    static void head(int h) {
        l.onHeading(h, t);
    }

    static void later(long ms) {
        t += ms;
    }

    static int logged(String part) {
        int n = 0;
        for (String s : lines) n += s.contains(part) ? 1 : 0;
        return n;
    }

    static boolean stock(float f) {
        return Float.isNaN(f);
    }

    // ---- stand-ins for stock's classes (only the shapes the lookups need)
    static class Loc {}

    static class OtherLoc {}

    static class Source {
        Object mUtils;

        public void reportLocation(Loc l) {}
    }

    static class SubSource extends Source {}

    static class NoMethod {
        public void reportLocation(OtherLoc l) {}

        public void reportCompass(Loc l) {}
    }

    static class Returns {
        public int reportLocation(Loc l) {
            return 0;
        }
    }

    static class Mode {
        boolean on;

        public boolean isRearViewOn() {
            return on;
        }
    }

    static class Pgs {
        boolean on;

        public boolean isFrontViewOn() {
            return on;
        }
    }

    static class Utils {
        Object a;   // obfuscated names: found by their methods
        Object b;
        String tag = "x";
    }

    public static void main(String[] x) {
        // ---- slow, fresh heading: the car's heading, as it is (clockwise, never mirrored)
        fresh();
        head(90);
        later(500);
        eq(at(275.4f, 0f), 90f, "parked: the heading, not stock's course");
        eq(at(275.4f, 10f), 90f, "10 km/h: still slow");
        head(270);
        eq(at(10f, 3f), 270f, "270 stays 270 (no 360 - h)");
        head(360);
        eq(at(10f, 3f), 0f, "360 is north");
        head(0);
        eq(at(10f, 3f), 0f, "0 is north");

        // ---- hysteresis: off above 15, back at 10 or less, in between as it was
        fresh();
        head(120);
        eq(at(50f, 12f), 120f, "session starts slow (as AaCompass): 12 km/h replaced");
        eq(at(50f, 15f), 120f, "15 km/h: not over 15, still replaced");
        check(stock(at(50f, 15.5f)), "over 15: stock's");
        check(stock(at(50f, 12f)), "back to 12: still stock's (hysteresis)");
        check(stock(at(50f, 10.5f)), "10.5: still stock's");
        eq(at(50f, 10f), 120f, "10 km/h: the heading again");
        eq(at(50f, 14f), 120f, "14 after slow: still the heading");

        // ---- unknown speed: stock's, and it doesn't change the state
        fresh();
        head(120);
        check(stock(at(50f, Float.NaN)), "speed unknown: stock's");
        check(stock(at(50f, -1f)), "negative speed: stock's");
        check(stock(at(50f, 400f)), "nonsense speed: stock's");
        eq(at(50f, 5f), 120f, "known again and slow: the heading");
        check(stock(at(50f, 20f)), "fast");
        check(stock(at(50f, Float.NaN)), "unknown");
        check(stock(at(50f, 12f)), "unknown didn't count as slow");
        check(rearAsked <= 1, "the rear camera asked only when the heading would go in (" + rearAsked + ")");

        // ---- freshness: 3 s
        fresh();
        check(stock(at(50f, 0f)), "no heading yet: stock's");
        head(200);
        later(3000);
        eq(at(50f, 0f), 200f, "3 s old: fresh");
        later(1);
        check(stock(at(50f, 0f)), "3.001 s old: stock's");
        head(201);
        eq(at(50f, 0f), 201f, "a new heading: again");
        l.onHeading(-1, t);
        l.onHeading(361, t);
        eq(at(50f, 0f), 201f, "a bad heading changes nothing");

        // ---- rear camera on (stock adds 180 itself): heading - 180 goes in, so the phone gets the heading
        fresh();
        head(30);
        rear = 1;
        float in = at(100f, 2f);
        eq(in, 210f, "rear camera, heading 30: 210 goes in");
        eq(AaLocation.stockSends(in, true), 30f, "and stock's flip sends 30");
        head(200);
        in = at(100f, 2f);
        eq(in, 20f, "heading 200: 20 goes in");
        eq(AaLocation.stockSends(in, true), 200f, "stock sends 200");
        head(180);
        eq(AaLocation.stockSends(at(100f, 2f), true), 180f, "heading 180: stock sends 180");
        head(0);
        eq(AaLocation.stockSends(at(100f, 2f), true), 0f, "heading 0: stock sends 0");
        rear = 0;
        eq(at(100f, 2f), 0f, "rear camera off: the heading itself");
        rear = -1;
        check(stock(at(100f, 2f)), "rear camera state unknown: stock's");
        check(stock(at(100f, 2f)), "still stock's");
        eq(logged("rear camera's state can't be read"), 1, "said once");
        eq(AaLocation.stockSends(359.7f, true), 179f, "stock's flip: int degrees + 180, % 360");
        eq(AaLocation.stockSends(359.7f, false), 359.7f, "no flip without the rear camera");

        // ---- stock's method: found or nothing to hook
        check(AaLocation.find(Source.class, Loc.class) != null, "found");
        check(AaLocation.find(SubSource.class, Loc.class) != null, "found on the superclass");
        check(AaLocation.find(NoMethod.class, Loc.class) == null, "missing (other parameter, other name): null, nothing hooked");
        check(AaLocation.find(Returns.class, Loc.class) == null, "not void: not stock's, null");
        check(AaLocation.find(Source.class, OtherLoc.class) == null, "another location class: null");

        // ---- the rear camera read as stock reads it
        Source src = new Source();
        Utils u = new Utils();
        Mode mode = new Mode();
        Pgs pgs = new Pgs();
        u.a = pgs;
        u.b = mode;
        src.mUtils = u;
        AaLocation.RearView rv = new AaLocation.RearView();
        eq(rv.state(src), 0, "rear off");
        mode.on = true;
        eq(rv.state(src), 1, "rear on, front off: stock flips");
        pgs.on = true;
        eq(rv.state(src), 0, "rear on with the front view: stock doesn't flip");
        Source bare = new Source();
        eq(rv.state(bare), -1, "no mUtils: can't tell");
        check(rv.error != null, "and why");
        Utils half = new Utils();
        half.a = mode;
        Source s2 = new Source();
        s2.mUtils = half;
        eq(rv.state(s2), -1, "no front view check: can't tell");
        eq(rv.state(src), 0, "the first source again: bound again");
        eq(new AaLocation.RearView().state(new Object()), -1, "not a SensorSource: can't tell");

        // ---- log: the first replacement each session, then lines only when more than 20 apart, at most one a second
        fresh();
        head(90);
        at(95f, 0f);
        eq(logged("first bearing replaced this session: stock 95 deg -> car heading 90 deg (5 deg apart, 0 km/h"), 1, "first: " + lines);
        later(100);
        at(95f, 0f);
        eq(lines.size(), 1, "5 apart: no line");
        later(1000);
        head(90);
        at(110f, 0f);
        eq(logged("stock 110"), 0, "exactly 20 apart: no line");
        later(100);
        at(115f, 0f);
        eq(logged("stock 115 deg -> car heading 90 deg (25 deg apart, 0 km/h, heading 0.1 s old)"), 1, "25 apart: a line: " + lines);
        later(200);
        at(300f, 0f);
        eq(logged("stock 300"), 0, "within the second after a line: not logged");
        later(800);
        head(90);
        at(300f, 0f);
        eq(logged("stock 300 deg -> car heading 90 deg (150 deg apart"), 1, "a second later: logged");
        rear = 1;
        later(1000);
        head(90);
        at(90f, 0f);
        eq(logged("stock 270 deg (90 + 180, rear camera) -> car heading 90 deg (180 deg apart"), 1, "rear camera: stock's flipped value compared: " + lines);
        rear = 0;
        later(1000);
        head(90);
        l.bearing(false, 0f, 0f, REAR, t);
        eq(logged("stock had no bearing"), 0, "no stock bearing: not a difference, no line");
        int before = lines.size();
        l.end(t);
        eq(lines.size(), before + 2, "session end: the summary so far and a line");
        eq(logged("Android Auto location, last 4 s (session end): 8 of 8 bearings replaced by the car's heading, 4 more than 20 deg from stock's (largest 180 deg), 1 with no stock bearing; left stock: 0 moving, 0 speed unknown, 0 no fresh heading, 0 rear camera unknown; 1 lines not logged"), 1, "the summary so far: " + lines.get(lines.size() - 2));
        eq(logged("session ended, 8 bearings replaced (largest difference from stock's 180 deg)"), 1, "with its numbers: " + lines.get(lines.size() - 1));
        l.end(t);
        eq(lines.size(), before + 2, "nothing since: no line");
        l.start();
        later(1000);
        head(90);
        at(90f, 0f);
        eq(logged("first bearing replaced this session"), 2, "a new session: its first line");

        // ---- summary every 5 minutes, only with something to say
        fresh();
        head(90);
        at(95f, 0f);
        later(500);
        at(200f, 0f);
        at(200f, 20f);
        at(200f, Float.NaN);
        later(5000);
        at(200f, 5f);   // heading 5.5 s old
        head(90);
        rear = -1;
        at(200f, 5f);
        rear = 0;
        l.bearing(false, 0f, 3f, REAR, t);
        later(5 * 60 * 1000L);
        at(95f, 0f);
        eq(logged("Android Auto location, last 5 min: 3 of 7 bearings replaced by the car's heading, 1 more than 20 deg from stock's (largest 110 deg), 1 with no stock bearing; left stock: 1 moving, 1 speed unknown, 1 no fresh heading, 1 rear camera unknown"),
                1, "the summary: " + lines);
        later(5 * 60 * 1000L);
        head(90);
        l.bearing(true, 95f, 0f, REAR, t);
        eq(logged("last 5 min"), 2, "the next summary (one report since)");
        later(5 * 60 * 1000L);
        l.bearing(true, 95f, 0f, REAR, t);
        later(5 * 60 * 1000L);
        l.bearing(true, 95f, 0f, REAR, t);
        eq(logged("last 5 min"), 4, "one each 5 minutes with reports");
        // a new session hours later: its first summary counts only its own reports
        l.end(t);
        int had = logged("last 5 min: 1 of 1 bearings");
        later(3 * 3600 * 1000L);
        l.start();
        head(90);
        l.bearing(true, 95f, 0f, REAR, t);
        later(5 * 60 * 1000L);
        l.bearing(true, 95f, 0f, REAR, t);
        eq(logged("last 5 min: 1 of 1 bearings"), had + 1, "the new session's first summary: " + lines.get(lines.size() - 1));

        System.out.println(fail == 0 ? "ok    location bearing: " + checks + " checks" : "FAILED");
        if (fail != 0) throw new AssertionError("failed");
    }
}
