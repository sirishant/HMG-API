package hmgapi.mods.wireless;

import android.os.Handler;

import java.util.ArrayList;
import java.util.List;

import hmgapi.hook.Car;
import hmgapi.hook.Cluster;
import hmgapi.mods.wireless.api.TurnDisplay;

/**
 * The Creta display through the real AaTurns: a route's callbacks in, the frames the
 * cluster would get out. Expected frames are the car's own, from its logged guidance
 * and the parked test of every display code.
 */
public final class CretaRhdTest {
    static final int RIGHT = 2, LEFT = 1, UNSPEC = 3;
    static final int DEPART = 1, SLIGHT = 3, TURN = 4, SHARP = 5, U_TURN = 6, OFF_RAMP = 8, FORK = 9, RAB = 13, DEST = 19;
    static final int METERS = 1, KM_P1 = 3;
    static int fail, checks;
    static Cluster c;
    static Handler h;
    static AaTurns t;
    static List<Integer> traps;
    /** the car's speed the display reads (NaN: none), the hold messages to the car navigation, the log */
    static float speed = Float.NaN;
    static List<Long> holds;
    static List<String> logs;
    /** the distance beside the lanes (updateRemainDis), as "distance unit decimal TG" */
    static List<String> remains;
    /** our compass frames as told to the car navigation's dead band (CarSide.compassShown) */
    static List<Float> shownCompass;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            System.out.println("FAIL  " + what);
            fail = 1;
        }
    }

    static void eq(Object got, Object want, String what) {
        check(want.equals(got), what + ": got " + got + ", want " + want);
    }

    /** protobuf pieces, to build Maps' messages */
    static String v(int n) {
        StringBuilder b = new StringBuilder();
        while (n >= 0x80) {
            b.append(String.format("%02x", (n & 0x7f) | 0x80));
            n >>>= 7;
        }
        return b.append(String.format("%02x", n)).toString();
    }

    static String ld(int f, String hex) {
        return v(f << 3 | 2) + v(hex.length() / 2) + hex;
    }

    static String vf(int f, int n) {
        return v(f << 3) + v(n);
    }

    static String text(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) b.append(String.format("%02x", (int) ch));
        return b.toString();
    }

    static String dist(int m, String shown, int unit) {
        return (m > 0 ? vf(1, m) : "") + ld(2, text(shown)) + vf(3, unit);
    }

    /** The two dumps the library hands over for one second of guidance, then the callbacks. */
    static void second(int ev, int side, int angle, String road, int m, String shown, int unit, int destM) {
        String p = ld(1, ld(1, dist(m, shown, unit)) + vf(2, 7)) + ld(2, ld(1, dist(destM, "" + destM, METERS)));
        t.nextTurn("P " + (p.length() / 2) + " " + p, 0, 33, 0, 0);
        t.nextTurn(road, side, ev, angle, 0);
        t.nextTurnDistance(m, 10, Math.round(Float.parseFloat(shown) * 1000), unit);
    }

    static void step(int mapsType) {
        String s = ld(1, ld(1, vf(1, mapsType)));
        t.nextTurn("S " + (s.length() / 2) + " " + s, 0, 33, 0, 0);
    }

    /** a step with lanes: Maps' type, its road (null: none, as step()), and one lane per entry (shape, lit) */
    static void stepLanes(int mapsType, String road, int[]... lanes) {
        StringBuilder ls = new StringBuilder();
        for (int[] l : lanes) ls.append(ld(3, ld(1, vf(1, l[0]) + vf(2, l[1]))));
        String s = ld(1, ld(1, vf(1, mapsType)) + (road == null ? "" : ld(2, text(road))) + ls);
        t.nextTurn("S " + (s.length() / 2) + " " + s, 0, 33, 0, 0);
    }

    // ---- "head this way": Maps' step as it really comes (road {1 name}, cue {1 text}), the car's heading, the arrow

    /** a step of Maps' type with this road name and cue text (null: left out), in the real message's layout */
    static void stepSaid(int mapsType, String road, String cue) {
        String s = ld(1, ld(1, vf(1, mapsType)) + (road == null ? "" : ld(2, ld(1, text(road)))) + (cue == null ? "" : ld(4, ld(1, text(cue)))));
        t.nextTurn("S " + (s.length() / 2) + " " + s, 0, 33, 0, 0);
    }

    /** one second of a DEPART step saying this (road and cue, as Maps sends them) at m metres: S, P, the callbacks */
    static void depart(String say, int m) {
        stepSaid(DEPART, say, say);
        second(DEPART, 0, 0, say, m, "" + m, METERS, 5000);
    }

    static void heading(int deg) throws Exception {
        java.lang.reflect.Method m = t.display.getClass().getDeclaredMethod("setHeading", int.class, long.class);
        m.setAccessible(true);
        m.invoke(t.display, deg, android.os.SystemClock.elapsedRealtime());
    }

    /** the test's clock forward by ms */
    static void later(long ms) {
        h.runTo(android.os.SystemClock.elapsedRealtime() + ms);
    }

    /** the arrow's angle if the last turn frame is the head-this-way arrow (the car's form), else null; clears the calls */
    static String arrow() {
        String f = tbt();
        if (f == null || !f.startsWith("tbt 2 0 ") || !f.endsWith(" 0.0 0 0 0 0 -1")) return null;
        return f.split(" ")[3];
    }

    static int arrows() {
        int n = 0;
        for (String l : c.calls) n += l.startsWith("tbt 2 0 ") && l.endsWith(" 0.0 0 0 0 0 -1") ? 1 : 0;
        return n;
    }

    static int logged(String part) {
        int n = 0;
        for (String l : logs) n += l.contains(part) ? 1 : 0;
        return n;
    }

    /** one second of guidance at 200 m: inside the lane window at any speed (1.4.3) */
    static void inWindow() {
        second(TURN, RIGHT, 0, "Main", 200, "200", METERS, 5000);
    }

    static String lastRemain() {
        return remains.isEmpty() ? null : remains.get(remains.size() - 1);
    }

    /** the last lane frame among the calls (null: none) */
    static String lastLanes() {
        String last = null;
        for (String l : c.calls) if (l.startsWith("lanes ")) last = l;
        return last;
    }

    /** lane frames with lanes among the calls */
    static int lanesWith() {
        int n = 0;
        for (String l : c.calls) n += l.startsWith("lanes ") && !l.equals("lanes f1") ? 1 : 0;
        return n;
    }

    /** the lanes on the cluster (by the last lane frame seen) and the distance beside them: always together (1.4.3) */
    static String laneState;

    static void together(String what) {
        String l = lastLanes();
        if (l != null) laneState = l;
        boolean lanes = laneState != null && !laneState.equals("lanes f1");
        String r = lastRemain();
        boolean dist = r != null && !r.equals("65535 15 15 0");
        check(lanes == dist, what + ": lanes and their distance together (lanes " + lanes + ", distance " + r + ")");
    }

    static int lanesSent() {
        int n = 0;
        for (String l : c.calls) n += l.startsWith("lanes ") ? 1 : 0;
        return n;
    }

    static String tbt() {
        String last = null;
        for (String l : c.calls) if (l.startsWith("tbt ")) last = l;
        c.calls.clear();
        return last;
    }

    static int[] frame() {
        String[] p = tbt().split(" ");
        return new int[] {Integer.parseInt(p[1]), Integer.parseInt(p[2]), Math.round(Float.parseFloat(p[3]) * 2),
                Integer.parseInt(p[8]), Integer.parseInt(p[9])};
    }

    /** type, side, angle, bar level, bar err */
    static void frame(String what, int type, int side, float angle, int bar, int err) {
        int[] f = frame();
        eq(f[0], type, what + " type");
        eq(f[1], side, what + " side");
        eq(f[2], Math.round(angle * 2), what + " angle x2");
        if (err == 0) eq(f[3], bar, what + " bar");
        eq(f[4], err, what + " bar err");
    }

    static void newRoute() throws Exception {
        c = new Cluster();
        h = new Handler();
        traps = new ArrayList<Integer>();
        holds = new ArrayList<Long>();
        logs = new ArrayList<String>();
        remains = new ArrayList<String>();
        shownCompass = new ArrayList<Float>();
        laneState = null;
        t = new AaTurns(new android.content.Context(), c, h);
        java.lang.reflect.Constructor<?> k = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredConstructors()[0];
        k.setAccessible(true);
        Class<?> sideType = Class.forName("hmgapi.mods.creta.CretaRhd$CarSide");
        Object trap = java.lang.reflect.Proxy.newProxyInstance(sideType.getClassLoader(), new Class<?>[] {sideType},
                (p, m, a) -> {
                    if ("bar".equals(m.getName())) traps.add((Integer) a[0]);
                    if ("arrivalHold".equals(m.getName())) holds.add((Long) a[0]);
                    if ("log".equals(m.getName())) logs.add((String) a[0]);
                    if ("remainDis".equals(m.getName())) remains.add(a[0] + " " + a[1] + " " + a[2] + " " + a[3]);
                    if ("compassShown".equals(m.getName())) shownCompass.add((Float) a[0]);
                    return "speedKmh".equals(m.getName()) ? (Object) speed : null;
                });
        t.display = (TurnDisplay) k.newInstance(new android.content.Context(), c, h, trap);
        t.status(1);
        c.calls.clear();
    }

    // ---- logged drives (log173: 24 Nov; log138: 20 Nov), numbers only

    /** RACE: 24 Nov 19:37:10-25, log173: a roundabout's last metres, then a slight left whose S came 10 ms before its P (speeds 0-21 km/h) */
    static final String RACE =
        "0 V 5; 180 S 33 2 270 1; 190 P 9 10 1 1 2532; 800 V 0; 1250 S 33 2 270 1; 1250 P 8 10 1 1 2531;"
        +
        "2230 S 33 2 270 1; 2230 P 8 10 1 1 2531; 3250 S 33 2 270 1; 3250 P 8 10 1 0 2531; 3760 V 5; 4270 S 33 2 270 1;"
        +
        "4280 P 6 10 1 0 2529; 4440 V 7; 5120 V 9; 5300 S 33 2 270 1; 5300 P 5 10 1 0 2528; 6120 V 11;"
        +
        "6270 S 33 2 270 1; 6270 P 1 0 1 0 2524; 7200 V 9; 7200 S 33 2 270 1; 7200 P 1 0 1 0 2521; 8300 S 5 0 -1 2;"
        +
        "8310 P 317 300 1 42 2518; 9240 S 5 0 -1 2; 9240 P 317 300 1 42 2518; 9960 V 11; 10240 S 5 0 -1 2; 10240 P 302 300 1 38 2503;"
        +
        "10440 V 12; 11240 V 14; 11290 S 5 0 -1 2; 11290 P 301 300 1 38 2502; 11720 V 15; 12280 S 5 0 -1 2;"
        +
        "12280 P 293 290 1 36 2494; 12320 V 16; 13000 V 18; 13240 S 5 0 -1 2; 13240 P 287 290 1 35 2488; 13600 V 19;"
        +
        "14230 S 5 0 -1 2; 14230 P 280 280 1 33 2481; 14280 V 21";
    /** HIGHWAY: 20 Nov, log138: keep right from 1.2 km (speeds 138-156 km/h) */
    static final String HIGHWAY =
        "0 S 4 0 -1 1; 0 P 1202 1.2 3 51 145289; 970 S 4 0 -1 1; 970 P 1161 1.2 3 50 145248; 1370 V 152; 1980 S 4 0 -1 1;"
        +
        "1980 P 1117 1.1 3 48 145204; 2980 S 4 0 -1 1; 2980 P 1074 1.1 3 46 145161; 3130 V 153; 3330 V 152; 3530 V 153;"
        +
        "3980 S 4 0 -1 1; 3990 P 1031 1.0 3 44 145118; 4750 V 155; 5160 S 4 0 -1 1; 5160 P 982 1.0 3 42 145069; 5890 V 156;"
        +
        "6140 S 4 0 -1 1; 6150 P 936 950 1 40 145023; 6290 V 155; 6490 V 156; 7190 S 4 0 -1 1; 7200 P 892 900 1 38 144979;"
        +
        "8230 S 4 0 -1 1; 8230 P 847 850 1 36 144934; 9250 S 4 0 -1 1; 9260 P 802 800 1 35 144889; 9530 V 155; 10190 S 4 0 -1 1;"
        +
        "10200 P 757 750 1 33 144844; 10330 V 153; 11010 V 152; 11350 S 4 0 -1 1; 11350 P 714 700 1 31 144801; 12190 S 4 0 -1 1;"
        +
        "12190 P 670 650 1 29 144757; 13170 S 4 0 -1 1; 13170 P 627 650 1 27 144714; 13170 V 150; 14170 S 4 0 -1 1; 14170 P 584 600 1 25 144671;"
        +
        "14850 V 149; 15050 V 150; 15190 S 4 0 -1 1; 15190 P 541 550 1 23 144628; 15450 V 149; 16150 S 4 0 -1 1;"
        +
        "16160 P 498 500 1 22 144585; 16730 V 148; 16930 V 149; 17210 S 4 0 -1 1; 17230 P 454 450 1 20 144541; 17410 V 148;"
        +
        "18150 S 4 0 -1 1; 18160 P 413 400 1 18 144500; 19170 S 4 0 -1 1; 19170 P 370 350 1 16 144457; 19490 V 146; 20170 S 4 0 -1 1;"
        +
        "20170 P 327 350 1 14 144414; 21160 S 4 0 -1 1; 21160 P 285 290 1 12 144372; 21460 V 145; 22150 S 4 0 -1 1; 22150 P 243 240 1 11 144330;"
        +
        "22540 V 143; 23170 S 4 0 -1 1; 23170 P 201 200 1 9 144288; 23420 V 142; 23620 V 143; 23820 V 142;"
        +
        "24150 S 4 0 -1 1; 24150 P 161 160 1 7 144248; 24420 V 141; 24620 V 142; 24900 V 141; 25170 S 4 0 -1 1;"
        +
        "25170 P 119 120 1 5 144206; 25900 V 139; 26200 S 4 0 -1 1; 26200 P 80 80 1 3 144167; 27210 S 4 0 -1 1; 27220 P 40 40 1 1 144127;"
        +
        "27270 V 138; 27670 V 139; 27980 V 138; 28070 V 139; 28230 S 4 0 -1 1; 28240 P 0 0 1 0 144087;"
        +
        "28470 V 138; 28540 V 139; 28740 V 138; 29260 S 4 0 -1 1; 29270 P 14615 15 2 687 144046; 30270 S 4 0 -1 1;"
        +
        "30280 P 14577 15 2 685 144008";
    /** TOWN: 24 Nov, log173: a left turn from 450 m (speeds 8-26 km/h) */
    static final String TOWN =
        "0 V 26; 600 V 25; 640 S 7 0 -1 1; 640 P 434 450 1 70 5916; 1650 S 7 0 -1 1; 1660 P 427 450 1 68 5909;"
        +
        "2660 S 7 0 -1 1; 2680 P 420 400 1 67 5902; 2750 V 23; 3630 S 7 0 -1 1; 3630 P 413 400 1 66 5895; 3630 V 22;"
        +
        "4670 S 7 0 -1 1; 4680 P 407 400 1 65 5889; 4910 V 21; 5670 S 7 0 -1 1; 5670 P 401 400 1 64 5883; 5720 V 19;"
        +
        "6190 V 18; 6650 S 7 0 -1 1; 6650 P 395 400 1 63 5877; 6800 V 16; 7270 V 15; 7700 S 7 0 -1 1;"
        +
        "7710 P 390 400 1 62 5872; 8470 V 14; 8660 S 7 0 -1 1; 8660 P 384 400 1 61 5866; 8750 V 12; 9630 S 7 0 -1 1;"
        +
        "9630 P 381 400 1 60 5863; 9750 V 11; 10030 V 9; 10710 S 7 0 -1 1; 10710 P 377 400 1 59 5859; 11110 V 11;"
        +
        "11510 V 12; 11690 S 7 0 -1 1; 11690 P 374 350 1 59 5856; 11710 V 14; 12120 V 15; 12680 S 7 0 -1 1;"
        +
        "12690 P 370 350 1 58 5852; 12800 V 16; 13190 V 18; 13600 V 19; 13690 S 7 0 -1 1; 13690 P 366 350 1 57 5848;"
        +
        "14080 V 21; 14690 S 7 0 -1 1; 14690 P 359 350 1 56 5841; 14870 V 22; 15670 S 7 0 -1 1; 15670 P 353 350 1 55 5835;"
        +
        "16630 V 23; 16680 S 7 0 -1 1; 16680 P 347 350 1 54 5829; 17620 S 7 0 -1 1; 17630 P 339 350 1 53 5821; 17710 V 25;"
        +
        "18610 S 7 0 -1 1; 18620 P 333 350 1 52 5815; 19000 V 23; 19710 S 7 0 -1 1; 19710 P 325 350 1 51 5807; 20700 S 7 0 -1 1;"
        +
        "20710 P 319 300 1 50 5801; 21550 V 25; 21740 S 7 0 -1 1; 21740 P 313 300 1 49 5795; 22690 S 7 0 -1 1; 22700 P 305 300 1 48 5787;"
        +
        "23700 S 7 0 -1 1; 23700 P 304 300 1 45 5786; 24700 S 7 0 -1 1; 24700 P 291 290 1 44 5773; 25110 V 23; 25650 S 7 0 -1 1;"
        +
        "25650 P 285 290 1 43 5767; 26710 S 7 0 -1 1; 26720 P 278 280 1 42 5760; 27650 S 7 0 -1 1; 27650 P 271 270 1 41 5753; 27670 V 22;"
        +
        "28610 S 7 0 -1 1; 28620 P 264 260 1 40 5746; 29680 S 7 0 -1 1; 29680 P 257 260 1 39 5739; 30650 S 7 0 -1 1; 30650 P 250 250 1 38 5732;"
        +
        "31680 S 7 0 -1 1; 31680 P 244 240 1 37 5726; 32690 S 7 0 -1 1; 32690 P 236 240 1 36 5718; 33470 V 21; 33680 S 7 0 -1 1;"
        +
        "33680 P 230 230 1 35 5712; 34680 S 7 0 -1 1; 34680 P 223 220 1 34 5705; 34750 V 19; 35640 V 18; 35680 S 7 0 -1 1;"
        +
        "35680 P 217 220 1 33 5699; 36440 V 16; 36650 S 7 0 -1 1; 36650 P 212 210 1 32 5694; 37110 V 15; 37660 S 7 0 -1 1;"
        +
        "37660 P 207 210 1 32 5689; 38600 V 16; 38650 S 7 0 -1 1; 38650 P 202 200 1 31 5684; 39200 V 18; 39670 S 7 0 -1 1;"
        +
        "39670 P 197 200 1 30 5679; 39670 V 19; 40680 S 7 0 -1 1; 40680 P 192 190 1 29 5674; 41170 V 18; 41630 S 7 0 -1 1;"
        +
        "41630 P 187 190 1 28 5669; 41770 V 16; 42730 S 7 0 -1 1; 42730 P 181 180 1 27 5663; 43050 V 15; 43330 V 14;"
        +
        "43640 S 7 0 -1 1; 43710 P 177 180 1 27 5659; 43930 V 12; 44330 V 11; 44590 S 7 0 -1 1; 44590 P 174 170 1 26 5656;"
        +
        "44610 V 12; 45020 V 14; 45220 V 15; 45610 V 16; 45680 S 7 0 -1 1; 45680 P 170 170 1 26 5652;"
        +
        "45890 V 18; 46290 V 19; 46630 S 7 0 -1 1; 46630 P 165 170 1 25 5647; 46690 V 21; 47170 V 22;"
        +
        "47580 S 7 0 -1 1; 47580 P 159 160 1 24 5641; 47770 V 23; 48640 S 7 0 -1 1; 48640 P 152 150 1 23 5634; 49680 S 7 0 -1 1;"
        +
        "49690 P 146 150 1 22 5628; 50710 S 7 0 -1 1; 50710 P 139 140 1 21 5621; 51690 S 7 0 -1 1; 51700 P 132 130 1 20 5614; 52680 S 7 0 -1 1;"
        +
        "52680 P 124 120 1 19 5606; 52690 V 25; 53650 S 7 0 -1 1; 53660 P 117 120 1 18 5599; 54620 S 7 0 -1 1; 54620 P 110 110 1 17 5592;"
        +
        "54850 V 23; 55650 S 7 0 -1 1; 55650 P 105 110 1 16 5587; 56130 V 22; 56610 S 7 0 -1 1; 56610 P 96 100 1 14 5578;"
        +
        "57660 S 7 0 -1 1; 57670 P 90 90 1 13 5572; 58630 S 7 0 -1 1; 58630 P 83 80 1 12 5565; 59600 S 7 0 -1 1; 59600 P 76 80 1 11 5558;"
        +
        "59970 V 21; 60690 S 7 0 -1 1; 60690 P 71 70 1 11 5553; 61650 V 19; 61670 S 7 0 -1 1; 61670 P 64 60 1 9 5546;"
        +
        "62530 V 18; 62610 S 7 0 -1 1; 62610 P 57 60 1 8 5539; 63330 V 16; 63620 S 7 0 -1 1; 63620 P 52 50 1 8 5534;"
        +
        "64410 V 15; 64640 S 7 0 -1 1; 64640 P 47 50 1 7 5529; 64890 V 16; 65630 S 7 0 -1 1; 65640 P 42 40 1 6 5524;"
        +
        "65890 V 15; 66640 S 7 0 -1 1; 66640 P 38 40 1 5 5520; 67670 S 7 0 -1 1; 67680 P 33 30 1 5 5515; 68620 S 7 0 -1 1;"
        +
        "68620 P 28 30 1 4 5510; 68730 V 14; 69620 S 7 0 -1 1; 69620 P 24 20 1 3 5506; 69930 V 11; 70420 V 9;"
        +
        "70660 S 7 0 -1 1; 70660 P 20 20 1 3 5502; 71010 V 8; 71660 S 7 0 -1 1; 71670 P 18 20 1 2 5500; 71890 V 9;"
        +
        "72650 S 7 0 -1 1; 72650 P 15 20 1 2 5497; 73170 V 11; 73650 S 7 0 -1 1; 73650 P 11 10 1 1 5493; 74670 S 7 0 -1 1;"
        +
        "74680 P 6 10 1 1 5488; 74850 V 12; 75610 S 7 0 -1 1; 75610 P 1 0 1 0 5483; 76130 V 14; 76620 S 7 0 -1 1;"
        +
        "76620 P 1 0 1 0 5477; 77660 S 7 0 -1 2; 77660 P 376 400 1 65 5473";
    /** ROUNDABOUT: 24 Nov, log173: a roundabout from 440 m (speeds 9-63 km/h) */
    static final String ROUNDABOUT =
        "0 V 59; 200 V 60; 400 V 62; 450 S 33 1 90 1; 450 P 366 350 1 50 1970; 600 V 63;"
        +
        "1460 S 33 1 90 1; 1460 P 352 350 1 48 1956; 1680 V 62; 2160 V 60; 2440 S 33 1 90 1; 2440 P 334 350 1 46 1938;"
        +
        "2570 V 59; 2970 V 57; 3170 V 56; 3240 V 54; 3450 S 33 1 90 1; 3450 P 317 300 1 43 1921;"
        +
        "3640 V 52; 3840 V 50; 4040 V 47; 4240 V 46; 4440 S 33 1 90 1; 4440 P 302 300 1 41 1906;"
        +
        "4440 V 45; 4520 V 43; 4720 V 42; 4920 V 40; 5120 V 39; 5320 V 38;"
        +
        "5480 S 33 1 90 1; 5480 P 286 290 1 39 1890; 5520 V 36; 5720 V 35; 6400 V 33; 6550 S 33 1 90 1;"
        +
        "6550 P 279 280 1 38 1883; 7470 S 33 1 90 1; 7470 P 267 270 1 36 1871; 8540 S 33 1 90 1; 8540 P 257 260 1 35 1861; 9470 S 33 1 90 1;"
        +
        "9470 P 248 250 1 34 1852; 9640 V 32; 9840 V 33; 10040 V 32; 10470 S 33 1 90 1; 10470 P 239 240 1 32 1843;"
        +
        "11320 V 31; 11470 S 33 1 90 1; 11470 P 231 230 1 31 1835; 11720 V 29; 12120 V 28; 12400 V 25;"
        +
        "12480 S 33 1 90 1; 12480 P 221 220 1 30 1825; 12800 V 23; 13200 V 22; 13400 V 21; 13490 S 33 1 90 1;"
        +
        "13490 P 216 220 1 29 1820; 13680 V 19; 13910 V 18; 14080 V 16; 14280 V 15; 14490 S 33 1 90 1;"
        +
        "14500 P 210 210 1 28 1814; 14680 V 14; 15170 V 12; 15490 S 33 1 90 1; 15490 P 205 210 1 28 1809; 15560 V 11;"
        +
        "16040 V 9; 16440 V 11; 16550 S 33 1 90 1; 16560 P 202 200 1 27 1806; 17240 V 12; 17490 S 33 1 90 1;"
        +
        "17490 P 199 200 1 27 1803; 17720 V 14; 17920 V 16; 18120 V 18; 18490 S 33 1 90 1; 18500 P 194 190 1 26 1798;"
        +
        "18520 V 19; 19000 V 21; 19540 S 33 1 90 1; 19540 P 189 190 1 25 1793; 19600 V 22; 19800 V 23;"
        +
        "20480 V 25; 20490 S 33 1 90 1; 20490 P 182 180 1 25 1786; 21370 V 23; 21530 S 33 1 90 1; 21530 P 176 180 1 24 1780;"
        +
        "21570 V 25; 22500 S 33 1 90 1; 22500 P 168 170 1 23 1772; 22640 V 23; 23510 S 33 1 90 1; 23510 P 161 160 1 22 1765;"
        +
        "24120 V 22; 24510 S 33 1 90 1; 24520 P 154 150 1 21 1758; 24520 V 21; 25510 S 33 1 90 1; 25520 P 149 150 1 20 1753;"
        +
        "25800 V 19; 26280 V 18; 26470 S 33 1 90 1; 26480 P 143 140 1 19 1747; 27080 V 16; 27480 S 33 1 90 1;"
        +
        "27480 P 138 140 1 18 1742; 27770 V 15; 28170 V 16; 28500 S 33 1 90 1; 28510 P 134 130 1 18 1738; 28840 V 18;"
        +
        "29520 S 33 1 90 1; 29520 P 129 130 1 17 1733; 29840 V 19; 30510 S 33 1 90 1; 30510 P 123 120 1 16 1727; 30520 V 21;"
        +
        "31480 S 33 1 90 1; 31490 P 117 120 1 16 1721; 31600 V 22; 32470 S 33 1 90 1; 32470 P 110 110 1 15 1714; 32690 V 23;"
        +
        "32880 V 25; 33080 V 26; 33280 V 28; 33480 V 29; 33490 S 33 1 90 1; 33490 P 102 100 1 14 1706;"
        +
        "33680 V 31; 33980 V 32; 34180 V 33; 34520 S 33 1 90 1; 34520 P 94 90 1 12 1698; 34580 V 35;"
        +
        "34780 V 36; 35180 V 38; 35460 V 39; 35510 S 33 1 90 1; 35510 P 84 80 1 11 1688; 36060 V 40;"
        +
        "36460 V 42; 36510 S 33 1 90 1; 36510 P 73 70 1 9 1677; 37510 S 33 1 90 1; 37510 P 61 60 1 8 1665; 37740 V 43;"
        +
        "37820 V 42; 38020 V 43; 38420 V 42; 38540 S 33 1 90 1; 38540 P 49 50 1 6 1653; 39020 V 40;"
        +
        "39300 V 39; 39450 S 33 1 90 1; 39450 P 37 40 1 5 1641; 39700 V 38; 39900 V 36; 40100 V 35;"
        +
        "40480 S 33 1 90 1; 40480 P 23 20 1 3 1627; 40580 V 33; 41180 V 32; 41380 V 33; 41510 S 33 1 90 1;"
        +
        "41510 P 16 20 1 2 1620; 42060 V 35; 42490 S 33 1 90 1; 42490 P 5 10 1 0 1609; 42860 V 36; 43520 S 9 0 -1 2;"
        +
        "43530 P 251 250 1 31 1597";
    // ---- replays: "ms S type side angle road" (Maps' step; the road a number, names stay out of the
    // repository), "ms P meters shown unit seconds dest" (Maps' distance), "ms V km/h" (the car's speed)

    /** one tbt frame as it went out: ms, type, distance, bar, bar err, Maps' step (counted from 1), unit */
    static List<float[]> sent;
    static int stepNo;

    static int[] evSide(int mapsType) {
        switch (mapsType) {
            case 3: case 5: return new int[] {SLIGHT, LEFT};
            case 4: case 6: return new int[] {SLIGHT, RIGHT};
            case 7: return new int[] {TURN, LEFT};
            case 8: return new int[] {TURN, RIGHT};
            case 9: return new int[] {SHARP, LEFT};
            case 10: return new int[] {SHARP, RIGHT};
            case 12: return new int[] {U_TURN, RIGHT};
            case 33: return new int[] {RAB, UNSPEC};
            default: return new int[] {12, UNSPEC};
        }
    }

    static void replay(String data) throws Exception {
        newRoute();
        sent = new ArrayList<float[]>();
        speed = Float.NaN;
        stepNo = 0;
        long base = 5000000;
        android.os.SystemClock.virtual = base;
        String lastStep = null;
        for (String ev : data.split(";")) {
            String[] f = ev.trim().split(" ");
            long ms = base + Long.parseLong(f[0]);
            for (long d = h.nextDue(); d <= ms; d = h.nextDue()) {
                h.runTo(d);
                collect(d - base);
            }
            h.runTo(ms);
            if (f[1].equals("V")) {
                speed = Float.parseFloat(f[2]);
            } else if (f[1].equals("S")) {
                int type = Integer.parseInt(f[2]), side = Integer.parseInt(f[3]), angle = Integer.parseInt(f[4]);
                String man = vf(1, type) + (side != 0 ? vf(2, side) : "") + (angle >= 0 ? vf(3, angle) : "");
                String s = ld(1, ld(1, man) + ld(2, text("R" + f[5])));
                t.nextTurn("S " + (s.length() / 2) + " " + s, 0, 33, 0, 0);
                String key = type + " " + side + " " + angle + " " + f[5];
                if (!key.equals(lastStep)) {   // the library's turn callback comes on a new step only (1 frame a second)
                    stepNo++;
                    int[] es = evSide(type);
                    t.nextTurn("R" + f[5], es[1], es[0], Math.max(angle, 0), 0);
                    lastStep = key;
                }
            } else {
                int m = Integer.parseInt(f[2]), unit = Integer.parseInt(f[4]), dest = Integer.parseInt(f[6]);
                String p = ld(1, ld(1, dist(m, f[3], unit)) + vf(2, Integer.parseInt(f[5])))
                        + (dest >= 0 ? ld(2, ld(1, dist(dest, "" + dest, METERS))) : "");
                t.nextTurn("P " + (p.length() / 2) + " " + p, 0, 33, 0, 0);
                t.nextTurnDistance(m, Integer.parseInt(f[5]), Math.round(Float.parseFloat(f[3]) * 1000), unit);
            }
            collect(ms - base);
        }
        long end = android.os.SystemClock.virtual + 2000;
        for (long d = h.nextDue(); d <= end; d = h.nextDue()) {
            h.runTo(d);
            collect(d - base);
        }
        android.os.SystemClock.virtual = -1;
    }

    static void collect(long ms) {
        for (String l : c.calls) {
            if (!l.startsWith("tbt ")) continue;
            String[] p = l.split(" ");
            sent.add(new float[] {ms, Integer.parseInt(p[1]), Float.parseFloat(p[4]), Integer.parseInt(p[8]), Integer.parseInt(p[9]), stepNo,
                    Integer.parseInt(p[7])});
        }
        c.calls.clear();
    }

    /** the frames from ms on, up to (not with) the first of another maneuver's type, or all */
    static List<float[]> from(long ms) {
        List<float[]> o = new ArrayList<float[]>();
        for (float[] f : sent) if (f[0] >= ms) o.add(f);
        return o;
    }

    /** A near scene, once on, stays on with a bar that only goes down, never 0, at most 4 frames in any second. */
    static void approach(String what, List<float[]> all, int nearType, int startM) {
        int first = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i)[1] == nearType) { first = i; break; }
        check(first >= 0, what + ": a near scene");
        if (first < 0) return;
        // its step's frames only, up to Maps' next maneuver (the same step again on a highway: km, or up by 100 m)
        List<float[]> fs = new ArrayList<float[]>();
        float prev = 1e9f;
        boolean on = false;
        for (float[] f : all) {
            if (f[5] != all.get(first)[5]) continue;
            on |= f == all.get(first);
            if (on && (f[6] != 0 || f[2] > prev + 100)) break;
            fs.add(f);
            prev = f[2];
        }
        for (int i = 0; i < fs.size(); i++) if (fs.get(i)[1] == nearType) { first = i; break; }
        eq(Math.round(fs.get(first)[2]), startM, what + ": where it starts");
        eq(Math.round(fs.get(first)[3]), 100, what + ": its bar starts full");
        float lastBar = 101, lastM = 1e9f;
        boolean stays = true, down = true, never0 = true, distDown = true;
        for (int i = first; i < fs.size(); i++) {
            float[] f = fs.get(i);
            stays &= f[1] == nearType;
            down &= f[3] <= lastBar;
            never0 &= f[3] >= 10 && f[4] == 0;
            distDown &= f[2] <= lastM && f[2] >= 0;
            lastBar = f[3];
            lastM = f[2];
        }
        check(stays, what + ": the scene stays on to the turn (no card in between)");
        check(down, what + ": the bar only goes down");
        check(never0, what + ": the bar is never off or empty");
        check(distDown, what + ": the shown distance never goes back up, never below 0");
        check(lastBar == 10, what + ": the last segment at the turn (" + lastBar + ")");
        int maxPerSecond = 0;
        for (float[] a : fs.subList(first, fs.size())) {
            int n = 0;
            for (float[] b : fs.subList(first, fs.size())) n += b[0] >= a[0] && b[0] < a[0] + 1000 ? 1 : 0;
            maxPerSecond = Math.max(maxPerSecond, n);
        }
        check(maxPerSecond <= 5, what + ": at most Maps' frame and 4 glided ones in a second (" + maxPerSecond + ")");
    }

    static void replayChecks() throws Exception {
        // the step race of 24 Nov 19:37:18 (1.3.9 sent the new step's far card at 0 m for 30 ms)
        replay(RACE);
        boolean none = true, zeroCard = false;
        for (float[] f : sent) {
            none &= !(f[0] >= 8300 && f[0] < 8310);
            zeroCard |= f[0] >= 8300 && f[1] >= 0x40 && f[2] == 0f;
        }
        check(none, "race: nothing between the new step and its distance");
        check(!zeroCard, "race: no card at 0 m");
        List<float[]> after = from(8310);
        check(!after.isEmpty() && after.get(0)[1] == 0x47 && after.get(0)[2] == 300f,
                "race: its distance, its card: slight left at 300 m (11 km/h: the scene from 150 m) " + (after.isEmpty() ? "" : after.get(0)[1] + " " + after.get(0)[2]));
        boolean rabNear = false;
        for (float[] f : sent) rabNear |= f[0] < 8300 && f[1] == 0x21;
        check(rabNear, "race: the roundabout before it in its scene to the end");
        // the highway: from 600 m at 150 km/h (1.3.9: 300 m, 7 s before)
        replay(HIGHWAY);
        approach("highway, keep right at 150 km/h", sent, 0x0d, 600);
        int frames = 0;
        for (float[] f : sent) frames += f[1] == 0x0d ? 1 : 0;
        check(frames >= 2 * 13, "highway: glided frames between Maps' 13 messages (" + frames + " scene frames)");
        // town: a left turn at 8-26 km/h, slowing and stopping on the way (unlatched it would flip)
        replay(TOWN);
        approach("town, left at 8-26 km/h", sent, 0x0d, 150);
        // a roundabout, braking from 63 to 9 km/h and on again
        replay(ROUNDABOUT);
        List<float[]> rab = new ArrayList<float[]>();
        for (float[] f : sent) if (f[1] == 0x21 || f[1] >= 0xc0) rab.add(f);
        approach("roundabout at 9-63 km/h", rab, 0x21, rabStart(ROUNDABOUT));
    }

    /** where the roundabout's scene must start in this replay: the first Maps distance within its span at the speed then */
    static int rabStart(String data) {
        float v = Float.NaN;
        for (String ev : data.split(";")) {
            String[] f = ev.trim().split(" ");
            if (f[1].equals("V")) v = Float.parseFloat(f[2]);
            if (f[1].equals("P") && f[4].equals("1")) {
                int m = Math.round(Float.parseFloat(f[3]));
                int s = Float.isNaN(v) ? 400 : Math.max(200, Math.min(800, Math.round(v / 3.6f * 20f)));
                if (m <= s) return m;
            }
        }
        return -1;
    }

    /** "Head this way" at a route's start (1.4.2): Maps' "Head <cardinal>" DEPART and the car's heading */
    static void headChecks() throws Exception {
        Class<?> k = Class.forName("hmgapi.mods.creta.CretaRhd");
        java.lang.reflect.Method hb = k.getDeclaredMethod("headBearing", String.class);
        hb.setAccessible(true);
        java.lang.reflect.Method hr = k.getDeclaredMethod("headRel", int.class, int.class);
        hr.setAccessible(true);

        // the cardinal: all eight, any case, more words after it; nothing else
        String[] eight = {"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"};
        for (int i = 0; i < 8; i++) eq(hb.invoke(null, "Head " + eight[i]), i * 45, "Head " + eight[i]);
        eq(hb.invoke(null, "HEAD WEST"), 270, "upper case");
        eq(hb.invoke(null, "head NorthWest"), 315, "mixed case");
        eq(hb.invoke(null, "  Head  south  "), 180, "spaces around");
        eq(hb.invoke(null, "Head west on Main Rd"), 270, "Head west on ...");
        eq(hb.invoke(null, "Head northeast toward Ring Rd"), 45, "Head northeast toward ...");
        eq(hb.invoke(null, "Head north toward Northeast Ave"), 0, "north, not the northeast later on");
        String[] not = {null, "", "Head", "Head ", "Head up", "Heading west", "Head westward", "Head north-east", "Head west,",
            "Go west", "Second Rd", "Turn left to head west", "First Rd toward Head west", "Headwest", "Head n"};
        for (String s : not) eq(hb.invoke(null, s), -1, "not a cardinal: [" + s + "]");

        // the angle: bearing minus heading, clockwise from the nose, on 22.5, wrapping round 360
        int[][] rels = {{90, 90, 0}, {270, 180, 900}, {90, 180, 2700}, {0, 350, 0}, {0, 349, 0}, {0, 348, 225},
            {0, 11, 0}, {0, 12, 3375}, {315, 45, 2700}, {45, 315, 900}, {0, 360, 0}, {0, 0, 0}, {270, 104, 1575},
            {90, 104, 3375}, {90, 167, 2925}, {180, 0, 1800}, {0, 191, 1800}, {0, 192, 1575}, {45, 34, 0}, {45, 33, 225}};
        for (int[] r : rels) eq(Math.round((Float) hr.invoke(null, r[0], r[1]) * 10), r[2], "rel for bearing " + r[0] + ", heading " + r[1]);
        for (int b = 0; b < 360; b += 45) {
            String bad = "";
            for (int hd = 0; hd <= 360; hd++) {
                float x = (Float) hr.invoke(null, b, hd);
                float want = Math.round(((b - hd + 360) % 360) / 22.5f) * 22.5f % 360f;   // the design's formula
                if (!(x >= 0f && x < 360f && x % 22.5f == 0f && x == want)) bad += " " + hd + ":" + x;
            }
            eq(bad, "", "rel for bearing " + b + ", every heading 0-360: on the step, within 0-360, the formula");
        }

        android.os.SystemClock.virtual = 5000000;
        speed = Float.NaN;

        // the start: "Head west" with the car facing south: 90 (west is to the right), not mirrored to 270
        newRoute();
        heading(180);
        later(500);
        depart("Head west", 450);
        eq(arrow(), "90.0", "Head west, car facing south: the arrow at 90, clockwise from the nose (never mirrored)");
        eq(logged("head-this-way arrow on, Maps says \"Head west\" (270), car heading 180, arrow 90 (from the nose, clockwise), 450 m"), 1,
                "one start line: " + logs);
        depart("Head west", 440);
        eq(arrow(), "90.0", "sent again with Maps' next second");
        eq(logged("arrow on"), 1, "still one start line");
        eq(logged("head-this-way arrow 90 "), 0, "the same angle again: no heading line");
        // the heading moves: the new angle at once, logged at most once a second, only on a change
        heading(200);
        eq(arrow(), "67.5", "heading 200: 67.5 at once");
        eq(logged("head-this-way arrow 67.5 (car heading 200)"), 1, "the change logged");
        later(300);
        heading(205);
        eq(c.calls.size(), 0, "heading 205: the same angle, nothing sent " + c.calls);
        later(300);
        heading(215);
        eq(arrow(), "45.0", "heading 215: 45");
        eq(logged("head-this-way arrow 45 "), 0, "within a second of the last line: not logged");
        later(500);
        heading(230);
        eq(c.calls.size(), 0, "heading 230: still 45, nothing");
        heading(240);
        eq(arrow(), "22.5", "heading 240: 22.5");
        eq(logged("head-this-way arrow 22.5 (car heading 240)"), 1, "a second on: logged");
        // the distance drops 100 m from where it started (450): off, back to the card, not again this step
        later(1000);
        heading(90);
        depart("Head west", 360);
        eq(arrow(), "180.0", "360 m: still on (90 m driven)");
        later(1000);
        heading(90);
        depart("Head west", 350);
        String card = tbt();
        check(card != null && !card.startsWith("tbt 2 0 "), "350 m: off, the card " + card);
        eq(logged("head-this-way arrow off: the step's distance dropped 100 m (450 -> 350 m)"), 1, "the end logged with why " + logs);
        later(1000);
        heading(90);
        depart("Head west", 340);
        check(arrow() == null, "not again for this step");
        heading(100);
        eq(c.calls.size(), 0, "nor on a heading change " + c.calls);
        // a reroute: the same DEPART again starts it again
        t.status(3);
        t.status(1);
        later(1000);
        heading(90);
        depart("Head west", 600);
        eq(arrow(), "180.0", "after a reroute: on again");
        eq(logged("arrow on"), 2, "a second start line");
        // the next step: off, its own card
        later(1000);
        stepSaid(TURN, "Second Rd", "Second Rd");
        second(TURN, LEFT, 0, "Second Rd", 500, "500", METERS, 5000);
        frame("the first turn after it: its card", 0x46, 65535, 270, 0, -1);
        eq(logged("head-this-way arrow off: the step changed"), 1, "the end logged: the step changed");
        later(1000);
        heading(180);
        second(TURN, LEFT, 0, "Second Rd", 490, "490", METERS, 5000);
        frame("and it stays the card", 0x46, 65535, 270, 0, -1);

        // pointing ahead for 3 s at 10 km/h or more: off
        newRoute();
        speed = 20f;
        heading(265);
        later(500);
        depart("Head west", 800);
        eq(arrow(), "0.0", "pointing ahead");
        later(1000);
        heading(265);
        depart("Head west", 800);
        eq(arrow(), "0.0", "1 s ahead");
        later(1000);
        heading(260);
        depart("Head west", 800);
        eq(arrow(), "0.0", "2 s ahead (260: still 0)");
        later(999);
        heading(255);   // 15: 22.5, still ahead
        eq(arrow(), "22.5", "2.999 s: within 22.5 still counts, and the arrow is still on");
        later(1);
        heading(255);
        check(tbt() != null && logged("head-this-way arrow off: on its way, pointing ahead for 3 s at 20 km/h") == 1,
                "3 s ahead at 20 km/h: off, the card at once " + logs);
        later(1000);
        heading(180);
        depart("Head west", 790);
        check(arrow() == null, "not again for this step, even turned away");
        // ahead but slow: stays on; ahead, moving, but turned away in between: the 3 s start over
        newRoute();
        speed = 5f;
        heading(270);
        later(500);
        for (int s = 0; s < 6; s++) {
            heading(270);
            depart("Head west", 800);
            later(1000);
        }
        eq(arrow(), "0.0", "ahead at 5 km/h for 6 s: still on");
        speed = 15f;
        later(600);
        heading(270);
        depart("Head west", 800);   // the speed is read at most every 500 ms
        arrow();
        later(2000);
        heading(225);   // 45 off: not ahead
        eq(arrow(), "45.0", "turned 45 off");
        later(1500);
        heading(270);
        eq(arrow(), "0.0", "ahead again: the count starts over");
        later(2000);
        heading(270);
        depart("Head west", 800);
        eq(arrow(), "0.0", "2 s since: still on");
        later(1000);
        heading(270);
        depart("Head west", 800);
        check(arrow() == null, "3 s since: off");
        speed = Float.NaN;
        // speed unknown: never "on its way" (only the distance or the step ends it)
        newRoute();
        heading(270);
        later(500);
        for (int s = 0; s < 5; s++) {
            depart("Head west", 800);
            check("0.0".equals(arrow()), "speed unknown, ahead " + s + " s: on");
            later(1000);
            heading(270);
        }

        // the heading's age: 3 s is fresh, more is not; going stale takes it off until fresh again
        newRoute();
        heading(0);
        later(3001);
        depart("Head east", 500);
        check(arrow() == null, "a heading 3.001 s old: no arrow");
        eq(logged("arrow on"), 0, "nor a start line");
        newRoute();
        heading(0);
        later(3000);
        depart("Head east", 500);
        eq(arrow(), "90.0", "3 s old: the arrow");
        later(1000);
        depart("Head east", 490);
        check(arrow() == null, "the heading 4 s old: off, the card");
        eq(logged("head-this-way arrow off: the car's heading is stale"), 1, "logged");
        heading(90);
        later(500);
        depart("Head east", 480);
        eq(arrow(), "0.0", "fresh again: on again");
        eq(logged("arrow on"), 2, "with a new start line");
        later(500);
        heading(90);
        depart("Head east", 400);
        check(arrow() == null, "100 m from the first start (500): off");
        // a heading never seen: nothing
        newRoute();
        depart("Head east", 500);
        check(arrow() == null, "no heading at all: no arrow");

        // 150 m or more to the first manoeuvre
        newRoute();
        heading(0);
        depart("Head north", 149);
        check(arrow() == null, "149 m: no arrow");
        newRoute();
        heading(0);
        depart("Head north", 150);
        eq(arrow(), "0.0", "150 m: the arrow");

        // other steps saying "Head ...", and the cue alone
        newRoute();
        heading(0);
        stepSaid(TURN, "Head west", "Head west");
        second(TURN, LEFT, 0, "Head west", 500, "500", METERS, 5000);
        frame("a turn whose road says Head west: its card", 0x46, 65535, 270, 0, -1);
        newRoute();
        heading(0);
        stepSaid(2, "Head west", "Head west");
        second(2, 0, 0, "Head west", 500, "500", METERS, 5000);
        check(arrow() == null && logged("arrow on") == 0, "a name change saying Head west: no arrow");
        newRoute();
        heading(0);
        stepSaid(DEPART, "First Rd", "Head southwest");
        second(DEPART, 0, 0, "First Rd", 500, "500", METERS, 5000);
        eq(arrow(), "225.0", "DEPART with the cue saying Head southwest: the arrow");
        newRoute();
        heading(0);
        stepSaid(DEPART, "Head south", null);
        second(DEPART, 0, 0, "Head south", 500, "500", METERS, 5000);
        eq(arrow(), "180.0", "the road alone: the arrow");

        // road-name starts: exactly as before (the frames of a route with no heading at all)
        String[] roadStart = new String[2];
        for (int run = 0; run < 2; run++) {
            newRoute();
            if (run == 1) heading(123);
            later(500);
            for (int m = 600; m >= 400; m -= 50) {
                stepSaid(DEPART, "Second Rd", "Second Rd");
                second(DEPART, 0, 0, "Second Rd", m, "" + m, METERS, 5000);
                later(1000);
                if (run == 1) heading(123 + m / 50);
            }
            roadStart[run] = c.calls.toString();
        }
        eq(roadStart[1], roadStart[0], "a road-name start with a fresh heading: the same frames as without one");
        check(arrows() == 0 && logged("head-this-way") == 0, "and no arrow, no line");
        check(roadStart[0].contains("tbt "), "it sent its frames: " + roadStart[0]);

        // a near scene: never starts it, and ends it
        newRoute();
        heading(0);
        later(500);
        depart("Head east", 200);
        eq(arrow(), "90.0", "200 m: on");
        t.display.send(0x46, 270f, 200f, 0, 32, 0);   // a left turn's frame at 200 m: its near scene
        frame("a turn frame at 200 m: its near scene", 0x0d, 0, 270, 50, 0);
        eq(logged("head-this-way arrow off: a near scene"), 1, "the end logged");
        depart("Head east", 200);
        check(arrow() == null, "not again for this step");
        newRoute();
        heading(0);
        second(TURN, LEFT, 0, "Main", 200, "200", METERS, 5000);
        c.calls.clear();
        stepSaid(DEPART, "Head east", "Head east");
        second(DEPART, 0, 0, "Head east", 200, "200", METERS, 5000);   // AaTurns keeps the last turn's type for a DEPART
        check(tbt().startsWith("tbt 13 "), "a DEPART step whose frame is a near scene: the scene, no arrow");
        eq(logged("arrow on"), 0, "never started");
        // toward the destination: off
        newRoute();
        heading(0);
        depart("Head east", 500);
        eq(arrow(), "90.0", "on");
        t.display.send(0x70, 0f, 500f, 0, 32, 0);
        check(arrow() == null, "a destination frame: not the arrow");
        eq(logged("head-this-way arrow off: toward the destination"), 1, "logged");
        // guidance ends while it is on: off (the compass or arrival takes over), a new route starts afresh
        newRoute();
        heading(0);
        depart("Head east", 500);
        eq(arrow(), "90.0", "on");
        t.status(2);
        eq(logged("head-this-way arrow off: guidance ended"), 1, "guidance end logged");
        check(arrows() == 0, "no arrow after the end: " + c.calls);
        t.status(1);
        later(1000);
        heading(0);
        depart("Head east", 500);
        eq(arrow(), "90.0", "the next route's same start: on again");
        // the session ends
        java.lang.reflect.Method ended = k.getDeclaredMethod("ended");
        ended.setAccessible(true);
        ended.invoke(t.display);
        eq(logged("head-this-way arrow off: the Android Auto session ended"), 1, "session end logged");
        heading(45);
        eq(arrows(), 0, "and no arrow on a heading after it");

        // the bar's trap frame goes to 0 under the arrow (a near scene's bar doesn't stay)
        newRoute();
        heading(0);
        second(TURN, LEFT, 0, "Main", 150, "150", METERS, 5000);
        eq(traps.get(traps.size() - 1), 40, "near: bar 40");
        later(1000);
        heading(0);
        depart("Head east", 500);
        eq(arrow(), "90.0", "a reroute's DEPART: on");
        eq(traps.get(traps.size() - 1), 0, "the bar cleared under it");

        android.os.SystemClock.virtual = -1;
        speed = Float.NaN;
    }

    public static void main(String[] a) throws Exception {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        Car.unit = Car.DISTANCE_KM;

        // far: the plain code, bar off; near: the scene and bar
        newRoute();
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        frame("left, far", 0x46, 65535, 270, 0, -1);
        second(TURN, LEFT, 0, "Main", 350, "350", METERS, 5000);
        frame("left at 350: still the card (the car's scene starts at 300)", 0x46, 65535, 270, 0, -1);
        second(TURN, LEFT, 0, "Main", 300, "300", METERS, 5000);
        frame("left at 300: the scene", 0x0d, 0, 270, 80, 0);
        second(RAB, UNSPEC, 90, "Main", 400, "400", METERS, 5000);
        frame("roundabout at 400: the scene (the car's from 400)", 0x21, 0, 270, 100, 0);
        second(RAB, UNSPEC, 90, "Main", 500, "500", METERS, 5000);
        frame("roundabout at 500: the card", 0xc9, 0, 270, 0, -1);
        second(TURN, RIGHT, 0, "Main", 120, "120", METERS, 5000);
        frame("right at 120", 0x0d, 0, 90, 30, 0);
        second(TURN, RIGHT, 0, "Main", 1500, "1.5", KM_P1, 5000);
        frame("km is far", 0x43, 65535, 90, 0, -1);

        // Maps' rounded value, not the exact one the library reports: the cluster steps like Maps
        String p = ld(1, ld(1, dist(848, "850", METERS)) + vf(2, 7)) + ld(2, ld(1, dist(5000, "5000", METERS)));
        t.nextTurn("P " + (p.length() / 2) + " " + p, 0, 33, 0, 0);
        t.nextTurnDistance(848, 10, 850000, METERS);
        eq(tbt().split(" ")[4], "850.0", "shows Maps' 850, not the exact 848");

        // the bar table, the car's own (a roundabout's scene starts at 400 m, a turn's at 300)
        int[][] rbars = {{390, 100}, {340, 90}};
        for (int[] b : rbars) {
            second(RAB, UNSPEC, 90, "Main", b[0], "" + b[0], METERS, 5000);
            eq(frame()[3], b[1], "roundabout bar at " + b[0] + " m");
        }
        int[][] bars = {{300, 80}, {270, 70}, {240, 60}, {200, 50}, {170, 40}, {130, 30}, {100, 20}, {60, 10}, {5, 10}};
        for (int[] b : bars) {
            second(TURN, LEFT, 0, "Main", b[0], "" + b[0], METERS, 5000);
            eq(frame()[3], b[1], "bar at " + b[0] + " m");
        }

        // slight and sharp: only exact 22.5 steps draw, and every one sent is on them
        second(SLIGHT, RIGHT, 0, "Main", 200, "200", METERS, 5000);
        frame("slight right", 0x0d, 0, 45, 50, 0);
        second(SLIGHT, LEFT, 0, "Main", 200, "200", METERS, 5000);
        frame("slight left", 0x0d, 0, 315, 50, 0);
        second(SHARP, RIGHT, 0, "Main", 200, "200", METERS, 5000);
        frame("sharp right", 0x0d, 0, 135, 50, 0);
        second(SHARP, LEFT, 0, "Main", 200, "200", METERS, 5000);
        frame("sharp left", 0x0d, 0, 225, 50, 0);
        second(SLIGHT, RIGHT, 0, "Main", 900, "900", METERS, 5000);
        frame("slight right far keeps its own", 0x42, 65535, 30, 0, -1);

        // U-turn, ramp, fork
        second(U_TURN, RIGHT, 0, "Main", 200, "200", METERS, 5000);
        frame("U-turn scene", 0x1f, 0, 90, 50, 0);
        second(OFF_RAMP, RIGHT, 0, "Main", 200, "200", METERS, 5000);
        frame("off-ramp right: straight, side road right", 0x11, 0, 0, 50, 0);
        second(OFF_RAMP, LEFT, 0, "Main", 200, "200", METERS, 5000);
        frame("off-ramp left: straight, side road left", 0x12, 0, 0, 50, 0);
        second(FORK, RIGHT, 0, "Main", 200, "200", METERS, 5000);
        frame("fork right", 0x13, 0, 0, 50, 0);
        second(FORK, LEFT, 0, "Main", 200, "200", METERS, 5000);
        frame("fork left", 0x14, 0, 0, 50, 0);

        // roundabouts: clockwise family, mirrored angle, checked on the road by heading
        second(RAB, UNSPEC, 90, "Main", 900, "900", METERS, 5000);
        frame("left exit, far", 0xc9, 0, 270, 0, -1);
        // slight-left exit: the car's own navigation sends 0xcb (0xca drew the loader)
        second(RAB, UNSPEC, 160, "Main", 900, "900", METERS, 5000);
        frame("slight left exit, far: the car's 0xcb", 0xcb, 0, 315, 0, -1);
        second(RAB, UNSPEC, 160, "Main", 200, "200", METERS, 5000);
        frame("slight left exit, near: the scene at 315", 0x21, 0, 315, 50, 0);
        second(RAB, UNSPEC, 90, "Main", 200, "200", METERS, 5000);
        frame("left exit, near", 0x21, 0, 270, 50, 0);
        second(RAB, UNSPEC, 225, "Main", 200, "200", METERS, 5000);
        frame("right exit, near", 0x21, 0, 45, 50, 0);
        second(RAB, UNSPEC, 180, "Main", 900, "900", METERS, 5000);
        frame("straight on", 0xc0, 0, 0, 0, -1);

        // the far list keeps Maps' code under a near scene
        newRoute();
        second(TURN, LEFT, 0, "Main", 200, "200", METERS, 5000);
        boolean list = false;
        for (String l : c.calls) list |= l.startsWith("hud f201" + "46");
        check(list, "turn list keeps code 0x46 near: " + c.calls);
        c.calls.clear();

        // a roundabout's exit with no side (Maps' 64, the cluster's loader): straight, in the list too
        newRoute();
        second(12, UNSPEC, 0, "NH748", 100, "100", METERS, 5000);
        boolean straight = false, loader = false;
        for (String l : c.calls) {
            straight |= l.startsWith("hud f201" + "41");
            loader |= l.startsWith("hud f201" + "40");
        }
        check(straight && !loader, "turn list has straight (0x41), not 0x40: " + c.calls);
        frame("roundabout exit, no side: straight", 0x41, 65535, 0, 0, -1);

        // in the roundabout (Maps' exit step, no side, no angle): the exit its roundabout step gave
        // stays on, mapped as that was (upstream wireless 2.2.0-beta.1)
        newRoute();
        second(RAB, UNSPEC, 90, "Main", 900, "900", METERS, 5000);
        frame("roundabout, left exit, far", 0xc9, 0, 270, 0, -1);
        second(12, UNSPEC, -1, "Main", 900, "900", METERS, 5000);
        boolean loader2 = false;
        for (String l : c.calls) loader2 |= l.startsWith("hud f201" + "40") || l.startsWith("hud f201" + "41");
        check(!loader2 && t.hudType == 0xc9, "in the roundabout: turn list keeps 0xc9: " + t.hudType + " " + c.calls);
        frame("in the roundabout, far: its exit kept", 0xc9, 0, 270, 0, -1);
        second(12, UNSPEC, -1, "Main", 100, "100", METERS, 5000);
        frame("in the roundabout, near: its exit's scene", 0x21, 0, 270, 20, 0);
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        second(12, UNSPEC, -1, "Main", 900, "900", METERS, 5000);
        frame("exit step after another maneuver: straight", 0x41, 65535, 0, 0, -1);
        second(12, UNSPEC, 0, "Main", 900, "900", METERS, 5000);
        frame("exit step with angle 0 and nothing kept: straight, not a turn-around exit", 0x41, 65535, 0, 0, -1);

        // an exit at 60 (mirrored 300): the car navigation's set of icons has 0xc8 there, not 0xc7
        // (upstream: the car uses 104, not 103; 0xc8 not yet seen from the Creta, a guess)
        second(RAB, UNSPEC, 60, "Main", 900, "900", METERS, 5000);
        frame("exit at 60: 0xc8 at 225", 0xc8, 0, 225, 0, -1);

        // the turns ahead: a roundabout gets the Creta's icon and mirrored direction, not 64 and the raw angle
        newRoute();
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        c.calls.clear();
        t.nextTurn("Ring", UNSPEC, 64, 90, RAB | 2 << 8);
        t.nextTurn("Exit", UNSPEC, 65, 0, 12 | 255 << 8);
        t.nextTurnDistance(800, 0, 800, METERS | 0x200);
        t.nextTurnDistance(1200, 0, 1200, METERS | 0x200 | 1 << 10);
        t.nextTurn(null, 0, 67, 0, 2);
        String lst = "";
        for (String l : c.calls) if (l.startsWith("list")) lst = l;
        check(lst.startsWith("list {1 201 270 [Ring] [2] ") && lst.contains("{2 65 0 [Exit] [] "),
                "turns ahead: roundabout 0xc9 at 270, an exit step with no angle straight: " + lst);

        // the trap frame: on a change, repeated on the approach, never far
        newRoute();
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        eq(traps.toString(), "[0]", "far: one clear");
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        eq(traps.size(), 1, "far: no repeat");
        second(TURN, LEFT, 0, "Main", 150, "150", METERS, 5000);
        second(TURN, LEFT, 0, "Main", 150, "150", METERS, 5000);
        eq(traps.toString(), "[0, 40]", "near: on change");
        Thread.sleep(2050);
        second(TURN, LEFT, 0, "Main", 150, "150", METERS, 5000);
        eq(traps.toString(), "[0, 40, 40]", "near: repeated after 2 s");
        c.calls.clear();

        // destination: side, then arrived only below 20 m
        newRoute();
        step(41);
        second(DEST, UNSPEC, 0, "", 50, "50", METERS, 50);
        frame("destination left", 0x72, 0, 0, 0, -1);
        step(42);
        second(DEST, UNSPEC, 0, "", 30, "30", METERS, 30);
        frame("destination right", 0x71, 0, 0, 0, -1);
        step(39);
        second(DEST, UNSPEC, 0, "", 20, "20", METERS, 20);
        frame("destination centre, 20 m is not yet", 0x70, 0, 0, 0, -1);
        second(DEST, UNSPEC, 0, "", 19, "19", METERS, 19);
        eq(frame()[0], 3, "arrived below 20 m");

        // road names: on change, like the car
        newRoute();
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        int n = 0;
        for (String l : c.calls) n += l.equals("road [Main]") ? 1 : 0;
        eq(n, 1, "road once");
        c.calls.clear();
        second(TURN, LEFT, 0, "Main", 800, "800", METERS, 5000);
        check(c.calls.toString().indexOf("road [") < 0, "same road held back");
        c.calls.clear();
        second(TURN, LEFT, 0, "Second", 700, "700", METERS, 5000);
        check(c.calls.contains("road [Second]"), "new road goes out");

        // a reroute: nothing unless it takes more than a second
        newRoute();
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        c.calls.clear();
        t.status(3);
        Runnable later = h.delayed;
        check(later != null, "reroute timer set");
        t.status(1);
        later.run();
        check(c.calls.isEmpty(), "fast reroute: no screen " + c.calls);
        t.status(3);
        h.delayed.run();
        eq(tbt(), "tbt 10 65535 0.0 0.0 -3 0 15 0 -1", "slow reroute: Recalculating, the car's frame shape");

        // the compass: the car's heading, on its step, once the route ends
        newRoute();
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        // CarPlay gives meters directly
        t.display.position(200, 900);
        t.display.send(0x43, 90f, 200f, 0, 32, 0);
        frame("CarPlay: right turn near", 0x0d, 0, 90, 50, 0);
        t.display.position(200, 900);
        t.display.send(0xc9, 270f, 200f, 0, 32, 0);
        frame("CarPlay: left exit roundabout near", 0x21, 0, 270, 50, 0);
        t.display.position(900, 2000);
        t.display.send(0xc9, 270f, 900f, 0, 32, 0);
        frame("CarPlay: left exit roundabout far", 0xc9, 0, 270, 0, -1);
        t.display.position(1500, 2000);
        t.display.send(0x43, 90f, 1.5f, 1, 32, 0);
        frame("CarPlay: 1.5 km stays the card", 0x43, 65535, 90, 0, -1);
        // a step with no direction (type 64) is the straight card, not the cluster's loader
        t.display.position(20, 2000);
        t.display.send(0x40, 0f, 20f, 0, 32, 0);
        frame("no direction: straight card, not the loader", 0x41, 65535, 0, 0, -1);
        // Maps' roundabout instruction as the road line: shortened so the exit fits
        check("At the roundabout, take the 2nd exit".equals(t.display.roadText("At the roundabout, take the 2nd exit")) == false
                && "Take the 2nd exit".equals(t.display.roadText("At the roundabout, take the 2nd exit")), "roundabout road line shortened");
        check("Main Rd".equals(t.display.roadText("Main Rd")) && t.display.roadText(null) == null
                && "At the roundabout, ".equals(t.display.roadText("At the roundabout, ")), "other road lines stay");
        // the bar's frame keeps the car navigation's speed limit; only the bar changes
        java.lang.reflect.Method tw = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredMethod("trapWith", int[].class, int.class);
        tw.setAccessible(true);
        int[] navi = {-1, -1, 3, -1, 0, 0, 0, 0, 15, 0xffff, 3, 0, 60, 15, 1, 1, 15};
        int[] got = (int[]) tw.invoke(null, navi, 50);
        check(got[11] == 50 && got[12] == 60 && got[14] == 1 && navi[11] == 0, "trap frame: the navigation's speed limit stays, only the bar changes");
        got = (int[]) tw.invoke(null, null, 30);
        check(got[11] == 30 && got[12] == 255 && got[9] == 0xffff, "trap frame: stock clear before the navigation sent one");
        got = (int[]) tw.invoke(null, new int[3], 30);
        check(got.length == 17 && got[12] == 255, "trap frame: a short frame is ignored");
        Object d = t.display;
        java.lang.reflect.Method heading = d.getClass().getDeclaredMethod("setHeading", int.class, long.class);
        heading.setAccessible(true);
        heading.invoke(d, 120, System.nanoTime() / 1000000L);
        c.calls.clear();
        t.status(2);
        boolean tbtGood = false, blank = false;
        int subs = 0;
        for (String l : c.calls) {
            tbtGood |= l.startsWith("tbt 8 0 247.5 ");
            blank |= l.startsWith("tbt 0 ");
            subs += l.startsWith("sub ") ? 1 : 0;
        }
        check(tbtGood, "compass on the 22.5 step, mirrored: " + c.calls);
        check(!blank, "never the blank frame that shows the loader");
        eq(subs, 1, "sub frame once");
        c.calls.clear();
        h.delayed.run();
        check(c.calls.toString().contains("tbt 8 0 247.5"), "second compass frame");
        check(!c.calls.toString().contains("sub "), "no second sub frame");
        eq(shownCompass.toString(), "[247.5, 247.5]", "each compass frame told to the car navigation's dead band");

        // 1.4.2: the frames after the first keep its direction while the heading is within 4 degrees past the boundary
        newRoute();
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        heading.invoke(t.display, 237, System.nanoTime() / 1000000L);   // cluster 123: 112.5, 0.75 before the boundary
        c.calls.clear();
        t.status(2);
        check(c.calls.contains("tbt 8 0 112.5 0.0 0 0 0 0 -1"), "first compass frame: the heading's 112.5 " + c.calls);
        heading.invoke(t.display, 235, System.nanoTime() / 1000000L);   // cluster 125: 1.25 past
        c.calls.clear();
        h.delayed.run();
        eq(tbt(), "tbt 8 0 112.5 0.0 0 0 0 0 -1", "second: 1.25 past the boundary, 112.5 kept (no flick to 135 and back)");
        check(logs.toString().contains("Creta compass: 112.5 kept after the route, car heading 235"), "logged " + logs);
        heading.invoke(t.display, 231, System.nanoTime() / 1000000L);   // cluster 129: 5.25 past
        h.delayed.run();
        eq(tbt(), "tbt 8 0 135.0 0.0 0 0 0 0 -1", "third: past the band, 135");
        eq(shownCompass.toString(), "[112.5, 112.5, 135.0]", "each told to the car navigation");
        // two sectors on: at once
        newRoute();
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        heading.invoke(t.display, 237, System.nanoTime() / 1000000L);
        t.status(2);
        heading.invoke(t.display, 200, System.nanoTime() / 1000000L);   // cluster 160
        c.calls.clear();
        h.delayed.run();
        eq(tbt(), "tbt 8 0 157.5 0.0 0 0 0 0 -1", "a jump of two sectors: at once");

        // a new step arrives before its distance (Maps sends S, then P): the last turn's 0 m
        // must not make the new turn's near scene ("turn now"); seen 4 times on 20-23 Nov, 20-30 ms each
        newRoute();
        step(7);
        second(TURN, LEFT, 0, "Main", 10, "10", METERS, 5000);
        step(7);
        second(TURN, LEFT, 0, "Main", 0, "0", METERS, 5000);
        check(tbt().startsWith("tbt 13 "), "at the turn: near scene at 0 m");
        step(8);
        t.nextTurn("Next", RIGHT, TURN, 0, 0);
        String f0 = tbt();
        // 1.4.0: no frame at all until its distance (1.3.9 sent the far card, at 0 m once: 24 Nov 19:37:18)
        check(f0 == null, "new step, its distance not here yet: no frame, neither near scene nor 0 m card (" + f0 + ")");
        second(TURN, RIGHT, 0, "Next", 250, "250", METERS, 5000);
        check(tbt().startsWith("tbt 13 "), "its distance arrives (250 m): near scene");
        step(8);
        second(TURN, RIGHT, 0, "Next", 240, "240", METERS, 5000);
        check(tbt().startsWith("tbt 13 "), "the same step again (lanes, name): still near");

        // lanes: Maps' own, as the parked lane test showed the cluster draws them (18 Nov)
        newRoute();
        String s0807 = "0a3c0a020808120c0a0a5475726e2072696768741a0c0a04080410000a04080110001a0c0a04080510010a0408011000220c0a0a5475726e207269676874";
        c.calls.clear();
        t.nextTurn("S 62 " + s0807, 0, 33, 0, 0);
        inWindow();   // 1.4.3: the lanes wait for the step's distance, within the window
        check(c.calls.contains("lanes f102000f0b0000000000000000000000000000090c001012"),
                "17 Nov 08:07 [left+straight] [right lit + straight]: the frame the second test drew right: [09+0c grey] [10 straight grey + 12 right blue] " + c.calls);
        c.calls.clear();
        t.nextTurn("S 62 " + s0807, 0, 33, 0, 0);
        check(c.calls.toString().indexOf("lanes") < 0, "same lanes again: not resent");
        t.nextTurn("0207000000", 0, 34, 0, 0);
        check(c.calls.toString().indexOf("lanes") < 0, "AaTurns's own EV6-layout lanes never go out " + c.calls);
        newRoute();
        c.calls.clear();
        t.nextTurn("S 70 0a440a02080712100a0e48657361726768617474612052641a0c0a04080410010a04080310001a0c0a04080310000a040805100022100a0e4865736172676861747461205264", 0, 33, 0, 0);
        inWindow();
        check(c.calls.contains("lanes f102000b0f0000000000000000000000000000211f002118"),
                "17 Nov 00:51 [left lit + slight right] [slight right + right]: the tested frame [21 grey + 1f blue] [21+18 grey] " + c.calls);
        newRoute();
        c.calls.clear();
        t.nextTurn("S 14 0a0c0a02080c1a060a0408011000", 0, 33, 0, 0);   // one lane, straight only, nothing lit
        inWindow();
        check(c.calls.contains("lanes f101000100000000000000000000000000000001"), "nothing lit: white " + c.calls);
        newRoute();
        c.calls.clear();
        t.nextTurn("S 28 0a1a0a02080c1a060a04080110001a0c0a04080910010a0408011000", 0, 33, 0, 0);
        inWindow();
        check(c.calls.contains("lanes f10200030b00000000000000000000000000000100001624"),
                "16 Nov 21:06 [straight] [U-turn right lit + straight]: straight grey; 16 stem grey + 24 U-turn right hook blue (third test) " + c.calls);
        newRoute();
        c.calls.clear();
        t.nextTurn("S 38 0a240a0208041a060a04080110011a060a04080110011a060a04080110011a060a0408011001", 0, 33, 0, 0);
        inWindow();
        check(c.calls.contains("lanes f104000101010100000000000000000000000001000001000001000001"),
                "four lit straights (several lanes to follow): white, as the owner chose " + c.calls);
        c.calls.clear();
        t.nextTurn("S 6 0a040a020801", 0, 33, 0, 0);
        check(c.calls.contains("lanes f1"), "a step without lanes clears them " + c.calls);
        // the lane builder on its own
        java.lang.reflect.Method fr = Class.forName("hmgapi.mods.creta.CretaLanes").getDeclaredMethod("frame", int[][].class, boolean[][].class);
        fr.setAccessible(true);
        byte[] two = (byte[]) fr.invoke(null, new int[][] {{1}, {1}, {5}}, new boolean[][] {{true}, {true}, {false}});
        check(two[3] == 1 && two[4] == 1 && two[5] == 3, "two lanes to follow: both white, the right-turn lane grey");
        byte[] one = (byte[]) fr.invoke(null, new int[][] {{1}, {1}, {5}}, new boolean[][] {{false}, {true}, {false}});
        check(one[3] == 3 && one[4] == 2 && one[5] == 3, "one lane to follow: blue, the others grey");
        byte[] lf = (byte[]) fr.invoke(null, new int[][] {{1, 4}, {5}}, new boolean[][] {{true, false}, {false}});
        check(lf[3] == (0x3 << 2 | 0x2) && lf[19] == 0x09 && lf[20] == 0x0c && lf[22] == 3 && lf[4] == 3,
                "left+straight, straight lit: stem blue (slot 1), branch grey (slot 2); right lane grey");
        lf = (byte[]) fr.invoke(null, new int[][] {null, {1}}, new boolean[][] {null, {false}});
        check(lf[1] == 2 && lf[3] == 0 && lf[4] == 1 && lf[22] == 1, "an unreadable lane keeps its place, empty");
        int[][] nine = new int[9][];
        boolean[][] nineLit = new boolean[9][];
        for (int k = 0; k < 9; k++) { nine[k] = new int[] {1}; nineLit[k] = new boolean[] {false}; }
        lf = (byte[]) fr.invoke(null, nine, nineLit);
        check(lf[1] == 8, "nine lanes: the cluster's eight");
        // shapes: 1 S, 2 sL, 3 sR, 4 L, 5 R, 6 shL, 7 shR, 8 UL, 9 UR
        lf = (byte[]) fr.invoke(null, new int[][] {{4, 1}, {9, 5, 1}}, new boolean[][] {{false, false}, {true, false, false}});
        check(lf[3] == 0x0f && lf[4] == (3 | 2 << 2 | 3 << 4) && lf[19] == 0x09 && lf[20] == 0x0c
                && lf[22] == 0x2f && lf[23] == 0x37 && lf[24] == 0x35,
                "India's [left+straight] [U-turn right lit + right + straight]: three-way set, straight first, U-turn hook blue");
        lf = (byte[]) fr.invoke(null, new int[][] {{5, 9}}, new boolean[][] {{false, true}});
        check(lf[19] == 0x14 && lf[20] == 0x23 && lf[3] == (3 | 2 << 2), "right + U-turn right: 14 + 23 as the third test drew it, hook blue");
        lf = (byte[]) fr.invoke(null, new int[][] {{9}}, new boolean[][] {{true}});
        check(lf[19] == 0x22 && lf[3] == 2, "U-turn right alone: its whole arrow 0x22, blue");
        lf = (byte[]) fr.invoke(null, new int[][] {{5, 7}}, new boolean[][] {{false, true}});
        check(lf[19] == 4 && lf[20] == 0 && lf[3] == 2, "right + sharp right (drew badly in the test): the lit sharp right whole");
        lf = (byte[]) fr.invoke(null, new int[][] {{1, 3}, {2, 1}, {5, 1, 4}}, new boolean[][] {{false, false}, {false, true}, {false, false, false}});
        check(lf[19] == 0x16 && lf[20] == 0x17 && lf[22] == 0x16 && lf[23] == 0x1e && lf[4] == (2 | 3 << 2)
                && lf[25] == 0x2f && lf[26] == 0x35 && lf[27] == 0x31,
                "pairs in Maps' order map to their pieces; S+R+L three-way as tested");
        lf = (byte[]) fr.invoke(null, new int[][] {{4, 5, 9}}, new boolean[][] {{false, false, true}});
        check(lf[19] == 0x22 && lf[20] == 0, "three without straight (untested): the lit direction whole");

        // Maps ends guidance itself ~50 m out: the car's arrival screen for 8 s, then the compass
        newRoute();
        step(41);
        second(DEST, UNSPEC, 0, "", 50, "50", METERS, 50);
        heading.invoke(t.display, 120, System.nanoTime() / 1000000L);
        c.calls.clear();
        t.status(2);
        String arrivedFrame = "tbt 3 65535 0.0 0.0 -3 0 15 0 -1";
        check(c.calls.contains(arrivedFrame), "route end 50 m from the destination: arrival screen, the car's frame " + c.calls);
        check(!c.calls.toString().contains("tbt 8 "), "no compass while arrived shows");
        int arrivedN = 0;
        boolean compassAfter = false;
        for (int k = 0; k < 20 && h.delayed != null && !compassAfter; k++) {
            arrivedN = 0;
            for (String l : c.calls) arrivedN += l.equals(arrivedFrame) ? 1 : 0;
            Runnable r = h.delayed;
            h.delayed = null;
            r.run();
            compassAfter = c.calls.toString().contains("tbt 8 0 247.5");
        }
        eq(arrivedN, 8, "arrival screen held 8 s, resent each second");
        check(compassAfter, "then the compass");
        // farther out (a route cancelled 300 m away): straight to the compass
        newRoute();
        step(41);
        second(DEST, UNSPEC, 0, "", 300, "300", METERS, 300);
        heading.invoke(t.display, 120, System.nanoTime() / 1000000L);
        c.calls.clear();
        t.status(2);
        check(!c.calls.contains(arrivedFrame) && c.calls.toString().contains("tbt 8 "), "ended 300 m out: compass, no arrival " + c.calls);
        // not on the way to the destination (a turn 80 m ahead, destination far): compass
        newRoute();
        second(TURN, LEFT, 0, "Main", 80, "80", METERS, 5000);
        c.calls.clear();
        t.status(2);
        check(!c.calls.contains(arrivedFrame), "ended before a turn: no arrival");
        java.lang.reflect.Method ae = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredMethod("arrivedAtEnd", boolean.class, int.class, long.class);
        ae.setAccessible(true);
        check((Boolean) ae.invoke(null, true, 100, 0L) && !(Boolean) ae.invoke(null, true, 101, 0L), "100 m is the limit");
        check(!(Boolean) ae.invoke(null, true, 50, 10001L), "a stale distance doesn't count");
        check(!(Boolean) ae.invoke(null, false, 50, 0L) && !(Boolean) ae.invoke(null, true, -1, 0L), "not to the destination, or no distance: no");


        // ---- 1.4.0: where the near scene starts follows the car's speed
        java.lang.reflect.Method span = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredMethod("nearSpan", boolean.class, float.class);
        span.setAccessible(true);
        int[][] spans = {
            // km/h x10, turn, roundabout: 15 s / 20 s ahead, 150-600 m / 200-800 m; the car's own 300/400 at 72 km/h
            {0, 150, 200}, {200, 150, 200}, {360, 150, 200}, {500, 208, 278}, {720, 300, 400}, {1000, 417, 556},
            {1440, 600, 800}, {2000, 600, 800}};
        for (int[] s : spans) {
            eq(span.invoke(null, false, s[0] / 10f), s[1], "turn's near scene at " + s[0] / 10 + " km/h");
            eq(span.invoke(null, true, s[0] / 10f), s[2], "roundabout's near scene at " + s[0] / 10 + " km/h");
        }
        eq(span.invoke(null, false, Float.NaN), 300, "no speed: the car's own 300 m");
        eq(span.invoke(null, true, Float.NaN), 400, "no speed: the car's own 400 m for a roundabout");
        eq(span.invoke(null, false, -1f), 300, "a negative speed is no speed");
        eq(span.invoke(null, false, 300f), 300, "an impossible speed is no speed");
        java.lang.reflect.Method shownM = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredMethod("mapsShown", int.class);
        shownM.setAccessible(true);
        int[][] rounding = {{0, 0}, {4, 0}, {5, 10}, {294, 290}, {295, 300}, {324, 300}, {325, 350}, {627, 650}, {974, 950}};
        for (int[] r : rounding) eq(shownM.invoke(null, r[0]), r[1], "Maps' rounding of " + r[0] + " m");

        // on the highway it starts earlier, its bar over the distance it started at
        newRoute();
        speed = 100f;   // 417 m
        second(TURN, LEFT, 0, "Main", 450, "450", METERS, 5000);
        frame("left at 450, 100 km/h: still the card", 0x46, 65535, 270, 0, -1);
        second(TURN, LEFT, 0, "Main", 400, "400", METERS, 5000);
        frame("left at 400, 100 km/h: the scene (1.3.9: the card until 300)", 0x0d, 0, 270, 100, 0);
        check(logs.toString().contains("near scene from 400 m (100 km/h: starts at 417 m)"), "the start is logged with the speed " + logs);
        second(TURN, LEFT, 0, "Main", 210, "210", METERS, 5000);
        frame("left at 210 of 417: the table's 201 m, bar 60", 0x0d, 0, 270, 60, 0);
        // the car slows down for the turn: the scene stays (a 20 km/h start would be 150 m)
        speed = 20f;
        Thread.sleep(510);
        second(TURN, LEFT, 0, "Main", 200, "200", METERS, 5000);
        frame("slowed to 20 km/h at 200 m: the scene stays on", 0x0d, 0, 270, 50, 0);
        second(TURN, LEFT, 0, "Main", 10, "10", METERS, 5000);
        frame("at the turn: the last segment", 0x0d, 0, 270, 10, 0);
        // Maps' distance jumps up (the next maneuver of the same step, a missed turn): card again
        second(TURN, LEFT, 0, "Main", 450, "450", METERS, 5000);
        frame("same step, up to 450 (within 50 m of 417): the scene stays", 0x0d, 0, 270, 100, 0);
        second(TURN, LEFT, 0, "Main", 500, "500", METERS, 5000);
        frame("same step, distance up to 500 at 20 km/h: the card", 0x46, 65535, 270, 0, -1);
        // in town it starts later
        newRoute();
        speed = 30f;   // 150 m
        second(TURN, RIGHT, 0, "Main", 300, "300", METERS, 5000);
        frame("right at 300, 30 km/h: the card (1.3.9: the scene)", 0x43, 65535, 90, 0, -1);
        second(TURN, RIGHT, 0, "Main", 160, "160", METERS, 5000);
        frame("right at 160, 30 km/h: still the card", 0x43, 65535, 90, 0, -1);
        second(TURN, RIGHT, 0, "Main", 150, "150", METERS, 5000);
        frame("right at 150, 30 km/h: the scene, full bar", 0x0d, 0, 90, 100, 0);
        second(TURN, RIGHT, 0, "Main", 30, "30", METERS, 5000);
        frame("right at 30 of 150: the table's 80 m, bar 20", 0x0d, 0, 90, 20, 0);
        second(RAB, UNSPEC, 90, "Main", 200, "200", METERS, 5000);
        frame("roundabout at 200, 30 km/h: the scene (20 s ahead, at least 200 m)", 0x21, 0, 270, 100, 0);
        newRoute();
        speed = 144f;
        second(RAB, UNSPEC, 90, "Main", 850, "850", METERS, 5000);
        frame("roundabout at 850, 144 km/h: the card", 0xc9, 0, 270, 0, -1);
        second(RAB, UNSPEC, 90, "Main", 800, "800", METERS, 5000);
        frame("roundabout at 800, 144 km/h: the scene, at most 800 m", 0x21, 0, 270, 100, 0);
        newRoute();
        speed = Float.NaN;
        second(TURN, LEFT, 0, "Main", 300, "300", METERS, 5000);
        frame("no speed: the car's own 300 m and bar", 0x0d, 0, 270, 80, 0);
        check(logs.toString().contains("no speed: the car's own 300 m") && logs.toString().contains("no car speed"), "no speed is logged " + logs);

        // ---- between Maps' messages the distance glides with the speed (test clock)
        android.os.SystemClock.virtual = 1000000;
        newRoute();
        speed = 36f;   // 10 m/s
        step(7);
        second(TURN, LEFT, 0, "Main", 140, "140", METERS, 5000);
        c.calls.clear();
        h.runTo(1000250);
        h.runTo(1000500);
        check(tbt() == null, "140 m, 10 m/s: 138 and 135 still show 140, nothing sent");
        h.runTo(1000750);
        List<String> glide = new ArrayList<String>(c.calls);
        String g = tbt();
        check(g != null && g.startsWith("tbt 13 0 270.0 130.0 0 0 0 90 0"), "after 0.75 s: 130 m, bar 90, the scene's frame (" + g + ")");
        check(glide.contains("2c 0 0 130 0 0 0 0 0 0"), "with the HUD distance beside it, as the car sends them " + glide);
        check(traps.get(traps.size() - 1) == 90, "and the bar's trap frame " + traps);
        h.runTo(1001500);
        check(tbt() == null, "1.0-1.5 s: 130 still");
        h.runTo(1003000);
        eq(h.pending(), 0, "1.5 s after Maps' last distance: no more glide");
        check(tbt() == null, "no frame past 1.5 s");
        // Maps' next distance resets it; one step back up is held
        android.os.SystemClock.virtual = 1003100;
        step(7);
        second(TURN, LEFT, 0, "Main", 138, "140", METERS, 5000);
        check(tbt().startsWith("tbt 13 0 270.0 130.0 "), "Maps says 140 after 130 was shown: 130 held");
        android.os.SystemClock.virtual = 1004100;
        step(7);
        second(TURN, LEFT, 0, "Main", 121, "120", METERS, 5000);
        check(tbt().startsWith("tbt 13 0 270.0 120.0 "), "Maps' next distance is shown as it is");
        // never below 0 (20 m/s, 4 m to go)
        speed = 72f;
        android.os.SystemClock.virtual = 1005100;
        step(7);
        second(TURN, LEFT, 0, "Main", 4, "0", METERS, 5000);
        c.calls.clear();
        h.runTo(1006600);
        int zeroes = 0;
        for (String l : c.calls) {
            if (!l.startsWith("tbt ")) continue;
            check(Float.parseFloat(l.split(" ")[4]) >= 0f, "never below 0: " + l);
            zeroes++;
        }
        check(zeroes == 0, "at 0 m nothing more to glide (" + zeroes + ")");
        // a new step stops it at once: no frame until its distance, none glided
        android.os.SystemClock.virtual = 1007000;
        step(7);
        second(TURN, LEFT, 0, "Main", 200, "200", METERS, 5000);
        c.calls.clear();
        step(8);
        h.runTo(1007900);
        check(tbt() == null, "new step: nothing glided across it");
        second(TURN, RIGHT, 0, "Next", 140, "140", METERS, 5000);
        check(tbt().startsWith("tbt 13 0 90.0 140.0 "), "its distance: its scene");
        // the step's distance never comes: after 1 s its card goes out anyway
        step(9);
        t.nextTurn("Third", LEFT, TURN, 0, 0);
        check(tbt() == null, "a step without its distance: held");
        h.runTo(1009500);
        String late = tbt();
        check(late != null && late.startsWith("tbt 70 "), "after 1 s: its card (" + late + ")");
        check(logs.toString().contains("didn't come within 1000 ms"), "and the log says so");
        // a route's first step waits for its distance as well
        newRoute();
        step(7);
        t.nextTurn("First", LEFT, TURN, 0, 0);
        check(tbt() == null, "first step, no distance yet: nothing (the library's 0 m)");
        second(TURN, LEFT, 0, "First", 900, "900", METERS, 5000);
        check(tbt().startsWith("tbt 70 65535 270.0 900.0 "), "its distance: its card at 900 m");
        // no speed, no glide; far, no glide
        newRoute();
        speed = Float.NaN;
        second(TURN, LEFT, 0, "Main", 250, "250", METERS, 5000);
        eq(h.pending(), 0, "no speed: no glide");
        speed = 50f;
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        eq(h.pending(), 0, "far: no glide");
        // CarPlay gives no exact meters: no glide
        t.display.position(200, 900);
        t.display.send(0x43, 90f, 200f, 0, 32, 0);
        eq(h.pending(), 0, "CarPlay: no glide");
        android.os.SystemClock.virtual = -1;

        // ---- the arrival screen: the car navigation's compass is held back for its 8 s
        newRoute();
        step(41);
        second(DEST, UNSPEC, 0, "", 50, "50", METERS, 50);
        c.calls.clear();
        t.status(2);
        eq(holds.toString(), "[9000]", "arrival screen: the car navigation holds its compass 8 s (and 1 s to spare)");
        for (int k = 0; k < 8; k++) {
            Runnable r = h.delayed;
            h.delayed = null;
            r.run();
        }
        eq(holds.toString(), "[9000, 8000, 7000, 6000, 5000, 4000, 3000, 2000, 0]", "renewed each second, ended with the screen");
        check(logs.toString().contains("arrival screen for 8 s"), "logged");
        newRoute();
        step(41);
        second(DEST, UNSPEC, 0, "", 50, "50", METERS, 50);
        t.status(2);
        t.status(1);
        second(TURN, LEFT, 0, "Main", 900, "900", METERS, 5000);
        eq(holds.toString(), "[9000, 0]", "a new route during the screen ends the hold at once");
        newRoute();
        second(TURN, LEFT, 0, "Main", 80, "80", METERS, 5000);
        t.status(2);
        eq(holds.size(), 0, "no arrival screen: no hold");
        java.lang.reflect.Method hc = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredMethod("holdCompass", Object[].class, long.class, long.class);
        hc.setAccessible(true);
        Object[] compassArgs = {8, 0, 247.5f, 0f, 0, 0, 0, 0, -1};
        check((Boolean) hc.invoke(null, compassArgs, 100L, 200L), "the navigation's compass during the hold: changed");
        eq(java.util.Arrays.toString(compassArgs), "[3, 65535, 0.0, 0.0, -3, 0, 15, 0, -1]", "into the car's arrival frame");
        Object[] afterHold = {8, 0, 247.5f, 0f, 0, 0, 0, 0, -1};
        check(!(Boolean) hc.invoke(null, afterHold, 200L, 200L) && afterHold[0].equals(8), "after the hold: its compass goes through");
        Object[] turnArgs = {13, 0, 90f, 120f, 0, 0, 0, 30, 0};
        check(!(Boolean) hc.invoke(null, turnArgs, 100L, 200L) && turnArgs[0].equals(13), "its other frames go through (its own route)");
        check(!(Boolean) hc.invoke(null, new Object[] {8, 0}, 100L, 200L) && !(Boolean) hc.invoke(null, null, 100L, 200L), "odd calls go through");


        // ---- 1.4.2: the distance beside the lane strip (IClusterService 0x49, lane test 4 of 29 Nov)
        java.lang.reflect.Method ro = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredMethod("remainOf", float.class, int.class);
        ro.setAccessible(true);
        Object[][] enc = {
            // card distance, its unit -> distance unit decimal TG (metres: decimal 0, as tested; from 1000 as km)
            {0f, 0, "0 0 0 0"}, {280f, 0, "280 0 0 0"}, {999f, 0, "999 0 0 0"}, {999.4f, 0, "999 0 0 0"},
            {999.6f, 0, "1 1 0 0"}, {1000f, 0, "1 1 0 0"}, {1049f, 0, "1 1 0 0"}, {1050f, 0, "1 1 1 0"},
            {1500f, 0, "1 1 5 0"}, {9949f, 0, "9 1 9 0"}, {9950f, 0, "10 1 15 0"}, {15000f, 0, "15 1 15 0"},
            {1.2f, 1, "1 1 2 0"}, {1.04f, 1, "1 1 0 0"}, {1.06f, 1, "1 1 1 0"}, {3.0f, 1, "3 1 0 0"},
            {0.8f, 1, "0 1 8 0"}, {9.94f, 1, "9 1 9 0"}, {9.96f, 1, "10 1 15 0"}, {12f, 1, "12 1 15 0"},
            {0.8f, 2, "0 2 8 0"}, {900f, 3, "900 3 0 0"}, {500f, 4, "500 4 0 0"}, {99999f, 3, "65533 3 0 0"}};
        for (Object[] e : enc) {
            int[] r = (int[]) ro.invoke(null, e[0], e[1]);
            String enc1 = r == null ? "null" : r[0] + " " + r[1] + " " + r[2] + " " + r[3];
            eq(enc1, e[2], "beside the lanes: " + e[0] + " in unit " + e[1]);
        }
        check(ro.invoke(null, -1f, 0) == null && ro.invoke(null, Float.NaN, 0) == null && ro.invoke(null, 5f, 15) == null,
                "no distance or no unit: nothing (clear)");
        String clear = "65535 15 15 0";

        // with a lane frame: the card's distance, the step's own; it follows the card; cleared with the lanes
        // (1.4.3: inside the lane window, here with no speed: from 500 m)
        android.os.SystemClock.virtual = 3000000;
        newRoute();
        speed = Float.NaN;
        stepLanes(8, "Main", new int[] {1, 0}, new int[] {5, 1});
        eq(lanesWith(), 0, "a new step's lanes wait for its distance");
        eq(remains.size(), 0, "its distance isn't here yet: nothing beside them (nor the last step's)");
        second(TURN, RIGHT, 0, "Main", 450, "450", METERS, 5000);
        eq(lanesWith(), 1, "its distance comes, 450 m (no speed: the window from 500 m): the step's lanes go out");
        eq(lastRemain(), "450 0 0 0", "its distance: beside the lanes, as on the card");
        int said = 0;
        for (String l : logs) said += l.contains("distance beside the lanes, ") && l.contains("(cluster 0x49 ") ? 1 : 0;
        eq(said, 1, "the first one is logged, once a route");
        int n0 = remains.size();
        later(1000);
        c.calls.clear();
        stepLanes(8, "Main", new int[] {1, 0}, new int[] {5, 1});
        second(TURN, RIGHT, 0, "Main", 445, "450", METERS, 5000);
        eq(remains.size(), n0, "the same step, lanes and distance again: nothing resent");
        eq(lanesSent(), 0, "nor the lanes");
        later(1000);
        second(TURN, RIGHT, 0, "Main", 400, "400", METERS, 5000);
        eq(lastRemain(), "400 0 0 0", "the card's distance changes: so does the one beside the lanes");
        c.calls.clear();
        stepLanes(8, "Main", new int[] {1, 1}, new int[] {5, 1});
        eq(lanesSent(), 1, "the same step's lanes change: a new lane frame");
        eq(remains.size(), n0 + 2, "and the distance with it, even unchanged");
        eq(lastRemain(), "400 0 0 0", "the card's distance");
        later(1000);
        second(TURN, RIGHT, 0, "Main", 300, "300", METERS, 5000);
        check(tbt().startsWith("tbt 13 ") && "300 0 0 0".equals(lastRemain()), "near scene at 300 m: 300 beside the lanes " + lastRemain());
        // a new step with lanes: the old lanes and distance go at once; the new one's wait for their window
        int n1 = remains.size();
        later(1000);
        c.calls.clear();
        stepLanes(7, "Next", new int[] {4, 1}, new int[] {1, 0});
        eq(lanesSent(), 1, "new step: one lane frame");
        eq(lastLanes(), "lanes f1", "the last step's lanes off (the new one's aren't in their window yet)");
        eq(remains.size(), n1 + 1, "and one call beside them");
        eq(lastRemain(), clear, "the last step's distance cleared with its lanes");
        second(TURN, LEFT, 0, "Next", 1200, "1.2", KM_P1, 5000);
        eq(lanesWith(), 0, "1.2 km: its lanes held back (never with a km distance)");
        eq(lastRemain(), clear, "and nothing beside them");
        later(1000);
        second(TURN, LEFT, 0, "Next", 960, "950", METERS, 5000);
        eq(lanesWith(), 0, "950 m with no speed: still held back");
        later(1000);
        second(TURN, LEFT, 0, "Next", 500, "500", METERS, 5000);
        eq(lanesWith(), 1, "500 m with no speed: the lanes");
        eq(lastRemain(), "500 0 0 0", "with their distance, in metres");
        // a step without lanes clears them, and the distance
        later(1000);
        c.calls.clear();
        step(9);
        eq(lanesSent(), 1, "a step without lanes: the lanes cleared");
        eq(lastRemain(), clear, "and the distance beside them");
        second(SHARP, LEFT, 0, "Main", 400, "400", METERS, 5000);
        eq(lastRemain(), clear, "no lanes: no distance sent (the cluster draws none)");
        // lanes Maps adds later for the same step, inside its window: at once, without waiting for Maps' next distance
        c.calls.clear();
        stepLanes(9, null, new int[] {6, 1});
        eq(lanesWith(), 1, "lanes added for the same step inside its window: at once");
        eq(lastRemain(), "400 0 0 0", "with its distance");
        check(logged("lanes on at 400 m (no speed; window from 500 m, inside it as Maps sent them)") == 1, "logged as on, inside the window " + logs);
        int n2 = remains.size();
        t.status(2);
        eq(remains.size(), n2 + 1, "guidance ends: one clear");
        eq(lastRemain(), clear, "the distance beside the lanes cleared at the route's end");
        check(lastLanes() != null && lastLanes().equals("lanes f1"), "and the lanes (AaTurns) " + lastLanes());
        t.status(2);
        eq(remains.size(), n2 + 1, "nothing more to clear");
        // a new route on the same step: its window starts closed (540 m, no speed: from 500 m; the old one was open to 550)
        t.status(1);
        c.calls.clear();
        stepLanes(9, null, new int[] {6, 1});
        second(SHARP, LEFT, 0, "Main", 540, "550", METERS, 5000);
        eq(lanesWith(), 0, "a new route, the same step at 540 m: the old route's window doesn't carry over");
        eq(lastRemain(), clear, "nothing beside them");
        // the session ends (or the mod is turned off) with lanes on: both cleared
        newRoute();
        stepLanes(8, "Main", new int[] {3, 1});
        second(TURN, RIGHT, 0, "Main", 250, "250", METERS, 5000);
        eq(lastRemain(), "250 0 0 0", "lanes and distance");
        java.lang.reflect.Method ended = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredMethod("ended");
        ended.setAccessible(true);
        c.calls.clear();
        ended.invoke(t.display);
        eq(lastRemain(), clear, "session end / mod off: the distance cleared");
        eq(lastLanes(), "lanes f1", "and the lanes with it");
        check(c.calls.indexOf("lanes f1") >= 0 && remains.get(remains.size() - 1).equals(clear), "lanes, then the distance");
        int n3 = remains.size();
        c.calls.clear();
        ended.invoke(t.display);
        eq(remains.size(), n3, "a second end: nothing more");
        eq(lanesSent(), 0, "nor lanes");
        // the glide: the distance beside the lanes follows the card's glided distance
        android.os.SystemClock.virtual = 2000000;
        newRoute();
        speed = 36f;
        stepLanes(7, "Main", new int[] {4, 1}, new int[] {1, 0});
        second(TURN, LEFT, 0, "Main", 140, "140", METERS, 5000);
        eq(lastRemain(), "140 0 0 0", "near scene at 140 m");
        h.runTo(2000750);
        eq(lastRemain(), "130 0 0 0", "glided to 130 with the card");
        int n4 = remains.size();
        h.runTo(2003000);
        eq(remains.size(), n4, "the glide's unchanged frames send nothing beside the lanes either");
        // the step's distance never comes: its card goes out after 1 s, nothing beside its lanes, no lanes
        c.calls.clear();
        stepLanes(8, "Third", new int[] {5, 1});
        t.nextTurn("Third", RIGHT, TURN, 0, 0);
        eq(lastRemain(), clear, "new step's lanes: the last distance cleared");
        int n5 = remains.size();
        h.runTo(2004500);
        check(tbt() != null, "its card after 1 s");
        eq(remains.size(), n5, "without its distance: still nothing beside its lanes");
        eq(lanesWith(), 0, "nor its lanes");
        speed = Float.NaN;

        // ---- 1.4.3: when the lanes show: 25 s ahead at the car's speed, within 200-1000 m, latched for the step
        java.lang.reflect.Method ls = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredMethod("lanesSpan", float.class);
        ls.setAccessible(true);
        float[][] laneSpans = {{Float.NaN, 500}, {-1f, 500}, {300f, 500}, {0f, 200}, {20f, 200}, {28.8f, 200}, {36f, 250},
                {72f, 500}, {100f, 694}, {144f, 1000}, {200f, 1000}};
        for (float[] e : laneSpans) eq(ls.invoke(null, e[0]), (int) e[1], "lanes from (m) at " + e[0] + " km/h");
        // a highway keep right at 100 km/h: Maps' lanes from 1.4 km, shown from 694 m (25 s)
        android.os.SystemClock.virtual = 4000000;
        newRoute();
        speed = 100f;
        stepLanes(4, "Hwy", new int[] {1, 0}, new int[] {1, 1});
        second(SLIGHT, RIGHT, 0, "Hwy", 1400, "1.4", KM_P1, 5000);
        together("1.4 km at 100 km/h");
        eq(lanesWith(), 0, "1.4 km at 100 km/h: held back");
        eq(remains.size(), 0, "nothing beside them");
        eq(logged("lanes held back at km to the manoeuvre (100 km/h"), 1, "logged once: held back " + logs);
        for (int m : new int[] {950, 800, 700}) {
            later(1000);
            second(SLIGHT, RIGHT, 0, "Hwy", m, "" + m, METERS, 5000);
            together(m + " m at 100 km/h");
            eq(lanesWith(), 0, m + " m at 100 km/h (" + m * 36 / 1000 + " s): still held back");
        }
        eq(logged("lanes held back"), 1, "the held-back line once a step");
        later(1000);
        second(SLIGHT, RIGHT, 0, "Hwy", 650, "650", METERS, 5000);
        together("650 m at 100 km/h");
        eq(lanesWith(), 1, "650 m at 100 km/h (23 s): the lanes");
        eq(lastRemain(), "650 0 0 0", "with their distance");
        eq(logged("lanes on at 650 m (100 km/h, 23 s; window from 694 m, held back till now)"), 1, "logged once: on " + logs);
        // the car slows down: the lanes stay (latched)
        speed = 20f;
        for (int m : new int[] {600, 500, 400, 300, 200}) {
            later(1000);
            c.calls.clear();
            second(SLIGHT, RIGHT, 0, "Hwy", m, "" + m, METERS, 5000);
            together(m + " m, slowed to 20 km/h");
            check(c.calls.indexOf("lanes f1") < 0 && (m + " 0 0 0").equals(lastRemain()), m + " m at 20 km/h (window from 200 m now): still on " + c.calls + " " + lastRemain());
        }
        eq(logged("lanes on at"), 1, "the on line once a step");
        // its near scene (20 km/h: 150 m): the lanes stay with it
        later(1000);
        c.calls.clear();
        second(SLIGHT, RIGHT, 0, "Hwy", 150, "150", METERS, 5000);
        check(c.calls.indexOf("lanes f1") < 0, "near scene: the lanes stay");
        String near150 = tbt();
        check(near150 != null && near150.startsWith("tbt 13 0 45.0 150.0 "), "the near scene as before (slight right, 150 m at 20 km/h, full bar) " + near150);
        eq(lastRemain(), "150 0 0 0", "150 beside the lanes");
        // Maps' distance jumps up past the window (a missed exit, the same step's next one): it lets go
        later(1000);
        c.calls.clear();
        second(SLIGHT, RIGHT, 0, "Hwy", 900, "900", METERS, 5000);
        together("a jump to 900 m");
        eq(lastLanes(), "lanes f1", "a jump to 900 m: the lanes off");
        eq(lastRemain(), clear, "with their distance");
        eq(logged("lanes window let go"), 1, "logged: let go");
        later(1000);
        second(SLIGHT, RIGHT, 0, "Hwy", 210, "210", METERS, 5000);
        eq(lanesWith(), 0, "210 m at 20 km/h: decided afresh, held");
        later(1000);
        second(SLIGHT, RIGHT, 0, "Hwy", 200, "200", METERS, 5000);
        together("200 m at 20 km/h");
        eq(lanesWith(), 1, "200 m at 20 km/h: on again");
        eq(logged("lanes on at"), 1, "the on line still once a step");
        // a gap in Maps' distances (4 s, the step sent again): the lanes stay
        later(4000);
        c.calls.clear();
        stepLanes(4, "Hwy", new int[] {1, 0}, new int[] {1, 1});
        check(c.calls.indexOf("lanes f1") < 0, "4 s without Maps' distance, the step again: the lanes stay " + c.calls);
        later(500);
        second(SLIGHT, RIGHT, 0, "Hwy", 150, "150", METERS, 5000);
        together("after the gap");
        // the step changes (the turn is done): lanes and distance go together, the near scene too
        later(1000);
        c.calls.clear();
        step(14);
        together("the next step");
        eq(lastLanes(), "lanes f1", "the step changed: the lanes off");
        eq(lastRemain(), clear, "with their distance");
        // the next step's window starts closed: a keep right on at 100 km/h from 694 m, then the next step at 600 m at 20 km/h
        newRoute();
        speed = 100f;
        stepLanes(4, "Hwy", new int[] {1, 0}, new int[] {1, 1});
        second(SLIGHT, RIGHT, 0, "Hwy", 650, "650", METERS, 5000);
        eq(lanesWith(), 1, "650 m at 100 km/h: on");
        speed = 20f;
        later(1000);
        c.calls.clear();
        stepLanes(8, "Exit", new int[] {1, 0}, new int[] {5, 1});
        second(TURN, RIGHT, 0, "Exit", 600, "600", METERS, 5000);
        eq(lanesWith(), 0, "the next step at 600 m at 20 km/h: held back (the last step's window doesn't carry over)");
        together("the next step held back");
        // the town floor: 10 km/h is 69 m in 25 s, but the lanes come from 200 m
        newRoute();
        speed = 10f;
        stepLanes(8, "Town", new int[] {1, 0}, new int[] {5, 1});
        second(TURN, RIGHT, 0, "Town", 250, "250", METERS, 5000);
        eq(lanesWith(), 0, "250 m at 10 km/h: held back");
        later(1000);
        second(TURN, RIGHT, 0, "Town", 200, "200", METERS, 5000);
        together("200 m at 10 km/h");
        eq(lanesWith(), 1, "200 m at 10 km/h: the floor, on");
        // the highway ceiling: 160 km/h is 1111 m in 25 s, but the lanes need metres (Maps' 1.0 km is 975-1049 m)
        newRoute();
        speed = 160f;
        stepLanes(4, "Hwy", new int[] {1, 0}, new int[] {1, 1});
        second(SLIGHT, RIGHT, 0, "Hwy", 990, "1.0", KM_P1, 5000);
        eq(lanesWith(), 0, "990 m shown as 1.0 km at 160 km/h: held back");
        later(1000);
        second(SLIGHT, RIGHT, 0, "Hwy", 950, "950", METERS, 5000);
        eq(lanesWith(), 1, "950 m at 160 km/h: on");
        eq(lastRemain(), "950 0 0 0", "metres beside them");
        // no speed: from 500 m
        newRoute();
        speed = Float.NaN;
        stepLanes(7, "X", new int[] {4, 1}, new int[] {1, 0});
        second(TURN, LEFT, 0, "X", 550, "550", METERS, 5000);
        eq(lanesWith(), 0, "550 m with no speed: held back");
        eq(logged("lanes held back at 550 m to the manoeuvre (no speed), shown from 500 m"), 1, "logged with no speed " + logs);
        later(1000);
        second(TURN, LEFT, 0, "X", 500, "500", METERS, 5000);
        eq(lanesWith(), 1, "500 m with no speed: on");
        // lanes Maps adds after the window opened (72 km/h: from 500 m): at once, between Maps' distances
        newRoute();
        speed = 72f;
        step(8);
        second(TURN, RIGHT, 0, "Main", 450, "450", METERS, 5000);
        eq(lanesWith(), 0, "no lanes yet");
        later(300);
        c.calls.clear();
        stepLanes(8, null, new int[] {1, 0}, new int[] {5, 1});
        together("lanes added at 450 m");
        eq(lanesWith(), 1, "Maps adds lanes at 450 m (window open from 500 m): at once");
        eq(lastRemain(), "450 0 0 0", "with the distance");
        eq(logged("lanes held back"), 0, "never held back");
        // the near scene keeps the lanes even when their own window would let go: opened at 10 km/h (200 m), the near
        // scene at 100 km/h (417 m), then Maps' distance up 110 m at 10 km/h
        newRoute();
        speed = 10f;
        stepLanes(8, "Main", new int[] {1, 0}, new int[] {5, 1});
        second(TURN, RIGHT, 0, "Main", 200, "200", METERS, 5000);
        eq(lanesWith(), 1, "200 m at 10 km/h: on");
        later(1000);
        speed = 100f;
        second(TURN, RIGHT, 0, "Main", 190, "190", METERS, 5000);
        String n190 = tbt();
        check(n190 != null && n190.startsWith("tbt 13 "), "190 m at 100 km/h: near scene " + n190);
        speed = 10f;
        later(1000);
        second(TURN, RIGHT, 0, "Main", 300, "300", METERS, 5000);
        String n300 = null;
        for (String l : c.calls) if (l.startsWith("tbt ")) n300 = l;
        check(n300 != null && n300.startsWith("tbt 13 "), "300 m: still the near scene (its own latch) " + n300);
        check(c.calls.indexOf("lanes f1") < 0 && "300 0 0 0".equals(lastRemain()), "and the lanes with it " + c.calls + " " + lastRemain());
        // a route's first frame has no distance yet (DEPART): its lanes wait for it, never an empty box beside them
        newRoute();
        speed = 72f;
        stepLanes(DEPART, "Start", new int[] {1, 1}, new int[] {5, 0});
        String p0 = ld(1, ld(1, dist(300, "300", METERS)) + vf(2, 15)) + ld(2, ld(1, dist(5000, "5000", METERS)));
        t.nextTurn("P " + (p0.length() / 2) + " " + p0, 0, 33, 0, 0);
        t.nextTurn("Start", 0, DEPART, 0, 0);
        eq(lanesWith(), 0, "the route's first frame, no distance on it: no lanes yet");
        eq(remains.size(), 0, "nothing beside them");
        t.nextTurnDistance(300, 15, 300000, METERS);
        eq(lanesWith(), 1, "its distance (300 m at 72 km/h): the lanes");
        eq(lastRemain(), "300 0 0 0", "with their distance");
        android.os.SystemClock.virtual = -1;
        speed = Float.NaN;
        // CarPlay: no lanes from this display, never a distance beside them
        newRoute();
        t.display.position(200, 900);
        t.display.send(0x43, 90f, 200f, 0, 32, 0);
        eq(remains.size(), 0, "CarPlay: nothing beside the lanes");

        headChecks();

        // ---- replays of logged drives: Maps' messages and the car's speed, as they came
        replayChecks();
        speed = Float.NaN;

        System.out.println(fail == 0 ? "ok    Creta display: " + checks + " checks" : "FAILED");
        if (fail != 0) throw new AssertionError("failed");
    }
}
