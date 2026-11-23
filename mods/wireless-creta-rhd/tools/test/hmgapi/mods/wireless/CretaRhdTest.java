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
        t = new AaTurns(new android.content.Context(), c, h);
        java.lang.reflect.Constructor<?> k = Class.forName("hmgapi.mods.creta.CretaRhd").getDeclaredConstructors()[0];
        k.setAccessible(true);
        Class<?> trapType = Class.forName("hmgapi.mods.creta.CretaRhd$TrapFrame");
        Object trap = java.lang.reflect.Proxy.newProxyInstance(trapType.getClassLoader(), new Class<?>[] {trapType},
                (p, m, a) -> {
                    if ("bar".equals(m.getName())) traps.add((Integer) a[0]);
                    return null;
                });
        t.display = (TurnDisplay) k.newInstance(new android.content.Context(), c, h, trap);
        t.status(1);
        c.calls.clear();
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
        check(f0 != null && !f0.startsWith("tbt 13 "), "new step, its distance not here yet: no near scene (" + f0 + ")");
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
        check(c.calls.contains("lanes f102000b0f0000000000000000000000000000211f002118"),
                "17 Nov 00:51 [left lit + slight right] [slight right + right]: the tested frame [21 grey + 1f blue] [21+18 grey] " + c.calls);
        newRoute();
        c.calls.clear();
        t.nextTurn("S 14 0a0c0a02080c1a060a0408011000", 0, 33, 0, 0);   // one lane, straight only, nothing lit
        check(c.calls.contains("lanes f101000100000000000000000000000000000001"), "nothing lit: white " + c.calls);
        newRoute();
        c.calls.clear();
        t.nextTurn("S 28 0a1a0a02080c1a060a04080110001a0c0a04080910010a0408011000", 0, 33, 0, 0);
        check(c.calls.contains("lanes f10200030b00000000000000000000000000000100001624"),
                "16 Nov 21:06 [straight] [U-turn right lit + straight]: straight grey; 16 stem grey + 24 U-turn right hook blue (third test) " + c.calls);
        newRoute();
        c.calls.clear();
        t.nextTurn("S 38 0a240a0208041a060a04080110011a060a04080110011a060a04080110011a060a0408011001", 0, 33, 0, 0);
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

        System.out.println(fail == 0 ? "ok    Creta display: " + checks + " checks" : "FAILED");
        if (fail != 0) throw new AssertionError("failed");
    }
}
