package hmgapi.mods.wireless.dipo;

import com.tcc.iap2.Iap2NotiMsg;

import java.util.Calendar;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import hmgapi.hook.Car;
import hmgapi.hook.Cluster;

/**
 * Host test of CpTurns: a drive through iAP2 route guidance messages, checking every
 * cluster call against what the turn-by-turn build's DiPO manager (e/u, e/c, e/v)
 * sends for the same input (worked out from its smali).
 */
public final class CpTurnsTest {
    static int fail;
    static Cluster c;

    static void expect(String what, String... want) {
        List<String> got = c.calls;
        String w = String.join("\n", want), g = String.join("\n", got);
        if (w.equals(g)) {
            System.out.println("ok    " + what);
        } else {
            System.out.println("FAIL  " + what + "\n  wanted:\n    " + w.replace("\n", "\n    ") + "\n  got:\n    " + g.replace("\n", "\n    "));
            fail = 1;
        }
        got.clear();
    }

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) fail = 1;
    }

    static String utf16(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) b.append(String.format("%02x%02x", ch & 0xff, ch >> 8));
        String r = b.toString();
        while (r.endsWith("00")) r = r.substring(0, r.length() - 2);
        return r;
    }

    /** iAP2 types: 1/5 small ints, 6 uint32, 7 uint64, 8 enum, 10 string, 13 groups */
    static final int U8 = 1, U16 = 5, U32 = 6, U64 = 7, ENUM = 8, STR = 10, GROUPS = 13;

    static Iap2NotiMsg msg(Object... items) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        for (int i = 0; i < items.length; i += 3) m.getItemGroup().add((Integer) items[i], (Integer) items[i + 1], items[i + 2]);
        return m;
    }

    static int[] i(int... v) {
        return v;
    }

    static long[] l(long... v) {
        return v;
    }

    static String[] s(String v) {
        return new String[] { v };
    }

    /** a RouteGuidanceManeuverUpdate for component 1 */
    static Iap2NotiMsg maneuver(int index, int type, int side, int junction, int exit, String after, int distance) {
        return msg(0, U16, i(1), 1, U16, i(index), 3, ENUM, i(type), 4, STR, s(after), 5, U32, i(distance),
                8, ENUM, i(side), 9, ENUM, i(junction), 11, U8, i(exit));
    }

    /** Public, synthetic fixtures for the ordinary turns observed on India 260430.
     * No car dumps or private route strings are needed for this regression. */
    static void indiaTurns() {
        check("India Apple Maps left/right and straight", CpTurns.icon(1, 1, 0, -90, 1) == 70
                && CpTurns.icon(2, 1, 0, 90, 1) == 67 && CpTurns.icon(3, 1, 0, 0, 1) == 65);
        for (int side = 0; side <= 1; side++) {
            check("explicit ordinary turns without optional angle, side " + side,
                    CpTurns.icon(1, side, 0, 0, 1) == 70 && CpTurns.icon(2, side, 0, 0, 1) == 67);
            check("departure is the head-for-route scene, not a straight arrow, side " + side,
                    CpTurns.icon(11, side, 0, 0, 1) == 2);
        }
        check("invalid traffic sides do not gain ordinary turn/departure fallbacks",
                CpTurns.icon(1, 2, 0, 0, 1) == 0 && CpTurns.icon(2, -1, 0, 0, 1) == 0
                        && CpTurns.icon(3, 2, 0, 0, 1) == 0 && CpTurns.icon(11, 2, 0, 0, 1) == 0);
        check("left-hand traffic: an unlisted angle shows its direction at the nearest; right-hand traffic stays exact",
                CpTurns.icon(1, 1, 0, -91, 1) == 70 && CpTurns.icon(2, 1, 0, 91, 1) == 67
                        && CpTurns.icon(1, 0, 0, -91, 1) == 0 && CpTurns.icon(2, 0, 0, 91, 1) == 0);
        check("start route at a roundabout stays unsupported", CpTurns.icon(11, 1, 1, 0, 1) == 0);
        c = new Cluster();
        CpTurns t = new CpTurns(new android.content.Context(), c, null);
        t.maneuver(maneuver(0, 2, 1, 0, 90, "Test Road", 100));
        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(1), 11, STR, s("100"),
                12, ENUM, i(2), 13, U16, i(0)));
        expect("India Apple right turn reaches cluster and HUD",
                "road [Test Road]", "tbt 67 0 0.0 100.0 0 0 0 0 0",
                "hud f201430000" + utf16("Test Road"), "2c 0 0 100 0 0 0 0 0 0");
        t.maneuver(msg(0, U16, i(1), 1, U16, i(0), 3, ENUM, i(11)));
        expect("Google departure for the current turn is sent at once: clears prior HUD turn, head-for-route scene",
                "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2",
                "road [Test Road]", "tbt 2 0 0.0 100.0 0 0 0 0 0", "2c 0 0 100 0 0 0 0 0 0");
        t.routeGuidance(msg(0, U16, i(1)));
        expect("departure again with the next update (start route clears the HUD arrow each time)",
                "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2",
                "road [Test Road]", "tbt 2 0 0.0 100.0 0 0 0 0 0", "2c 0 0 100 0 0 0 0 0 0");
        t.maneuver(msg(0, U16, i(1), 1, U16, i(0), 3, ENUM, i(2)));
        expect("Google right without angle reaches cluster and HUD after departure, at once",
                "road [Test Road]", "tbt 67 0 0.0 100.0 0 0 0 0 0",
                "hud f201430000" + utf16("Test Road"), "2c 0 0 100 0 0 0 0 0 0");
        t.routeGuidance(msg(0, U16, i(1)));
        expect("and with the next update, the same HUD list not resent",
                "road [Test Road]", "tbt 67 0 0.0 100.0 0 0 0 0 0", "2c 0 0 100 0 0 0 0 0 0");
        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(0)));
        expect("India route stop still clears HUD", "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2");
    }

    /** a maneuver update re-sends the turn only when it's the current one (after EPP 1.23's DiPO repush) */
    static void repushes() {
        c = new Cluster();
        CpTurns t = new CpTurns(new android.content.Context(), c, null);
        check("repush: nothing known, nothing sent", t.repush(0) == 0 && c.calls.isEmpty());
        t.maneuver(maneuver(0, 2, 0, 0, 90, "First Rd", 300));
        t.maneuver(maneuver(1, 1, 0, 0, -90, "Second Rd", 900));
        expect("repush: maneuvers before any route guidance update: nothing sent");
        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(1), 11, STR, s("300"), 12, ENUM, i(2), 13, U16, i(0, 1)));
        c.calls.clear();
        t.maneuver(maneuver(1, 1, 0, 0, -90, "Second Rd", 850));
        expect("repush: an upcoming turn's update waits for the next route guidance update");
        t.maneuver(maneuver(0, 1, 0, 0, -90, "First Rd", 280));
        expect("repush: the current turn changed (right to left): the cluster has it at once",
                "road [First Rd]", "tbt 70 0 0.0 300.0 0 0 0 0 0", "hud f202464600" + utf16("First Rd"), "2c 0 0 300 0 0 0 0 0 0",
                "list {1 70 0 [Second Rd] [] " + (850 / 1609f) + " 2}");
        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(0)));
        c.calls.clear();
        t.maneuver(maneuver(0, 2, 0, 0, 90, "First Rd", 200));
        expect("repush: route guidance stopped (state 0): nothing sent, the HUD not blanked again");
        check("repush: a negative index is ignored", t.repush(-1) == 0);
    }

    public static void main(String[] a) throws Exception {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        Car.unit = Car.DISTANCE_MILES;
        c = new Cluster();
        final CountDownLatch restarted = new CountDownLatch(1);
        CpTurns t = new CpTurns(new android.content.Context(), c, new Runnable() {
            @Override
            public void run() {
                restarted.countDown();
            }
        });
        final int RIGHT = 2, LEFT = 1, STRAIGHT = 3, UTURN = 4, ARRIVE = 12, MILES = 1, KM = 0, FEET = 4;

        t.maneuver(maneuver(0, RIGHT, 0, 0, 90, "Main St", 300));
        t.maneuver(maneuver(1, LEFT, 0, 0, -90, "Oak Ave", 800));
        t.maneuver(maneuver(2, STRAIGHT, 0, 0, 0, "Elm St", 0));
        t.maneuver(maneuver(3, UTURN, 0, 0, 0, "Pine St", 2000));
        expect("maneuvers alone: nothing sent");

        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(1), 7, U32, i(5000), 9, ENUM, i(MILES), 11, STR, s("0.2"),
                12, ENUM, i(MILES), 13, U16, i(0, 1, 2, 3), 5, U64, l(1700000000L), 19, STR, s("Maps")));
        expect("right turn in 0.2 mi: crossroad, turn, HUD list with the next turn, HUD distance, trip, turns ahead",
                "road [Main St]", "tbt 67 0 0.0 0.2 0 0 2 0 0", "hud f202434600" + utf16("Main St"), "2c 2 2 0 0 0 0 0 0 0",
                "sub 3.1 0 2 22 13 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");

        t.routeGuidance(msg(0, U16, i(1), 11, STR, s("0.1")));
        expect("partial update (distance only): same HUD list not resent",
                "road [Main St]", "tbt 67 0 0.0 0.1 0 0 2 0 0", "2c 2 1 0 0 0 0 0 0 0", "sub 3.1 0 2 22 13 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");
        t.hudAt -= CpTurns.HUD_REFRESH_MS;
        t.routeGuidance(msg(0, U16, i(1), 11, STR, s("0.1")));
        expect("unchanged for 2 s: the same HUD list sent again (a cluster that lost it gets it back)",
                "road [Main St]", "tbt 67 0 0.0 0.1 0 0 2 0 0", "hud f202434600" + utf16("Main St"), "2c 2 1 0 0 0 0 0 0 0",
                "sub 3.1 0 2 22 13 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");

        Iap2NotiMsg lanes = new Iap2NotiMsg();
        Iap2NotiMsg.Iap2ObjGroup l1 = lanes.new Iap2ObjGroup(), l2 = lanes.new Iap2ObjGroup();
        l1.add(1, U16, i(1)).add(2, U16, i(0));
        l2.add(2, U16, i(90, 45)).add(3, U16, i(90));
        lanes.getItemGroup().add(0, U16, i(1)).add(2, GROUPS, new Iap2NotiMsg.Iap2ObjGroup[] { l1, l2 });
        t.lanes(lanes);
        StringBuilder z = new StringBuilder();
        for (int k = 0; k < 14; k++) z.append("00");
        expect("lanes: straight; right + slight right highlighted", "lanes f102000102" + z + "0100000302");

        Car.unit = Car.DISTANCE_KM;
        t.routeGuidance(msg(0, U16, i(1), 7, U32, i(800), 11, STR, s("1.5"), 12, ENUM, i(KM)));
        expect("km: turn in the phone's km, trip in m (owner's km, under 1 km), turns ahead in m/km",
                "road [Main St]", "tbt 67 0 0.0 1.5 0 0 1 0 0", "2c 1 5 1 0 0 0 0 0 0", "sub 800.0 0 0 22 13 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] 800.0 0} {2 72 0 [Pine St] [] 2.0 1}");
        Car.unit = Car.DISTANCE_MILES;

        t.maneuver(msg(0, U16, i(1), 1, U16, i(0), 5, U32, i(250)));
        expect("maneuver update for the current turn: sent at once with the latest update's distance",
                "road [Main St]", "tbt 67 0 0.0 1.5 0 0 1 0 0", "2c 1 5 1 0 0 0 0 0 0", "sub 0.4 0 2 22 13 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");
        t.routeGuidance(msg(0, U16, i(1), 11, STR, s("0.1"), 12, ENUM, i(MILES)));
        expect("maneuver update without optional angle retains its explicit right-turn direction",
                "road [Main St]", "tbt 67 0 0.0 0.1 0 0 2 0 0", "2c 2 1 0 0 0 0 0 0 0", "sub 0.4 0 2 22 13 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");
        t.maneuver(maneuver(0, RIGHT, 0, 0, 90, "Main St", 250));
        expect("whole maneuver for the current turn: sent at once",
                "road [Main St]", "tbt 67 0 0.0 0.1 0 0 2 0 0", "2c 2 1 0 0 0 0 0 0 0", "sub 0.4 0 2 22 13 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");

        t.routeGuidance(msg(0, U16, i(1), 7, U32, i(100), 6, U64, l(0), 5, U64, l(0)));
        expect("trip under 161 m with miles: feet; no arrival time",
                "road [Main St]", "tbt 67 0 0.0 0.1 0 0 2 0 0", "2c 2 1 0 0 0 0 0 0 0", "sub 328.0 0 3 -1 -1 -1 -1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");

        t.routeGuidance(msg(0, U16, i(1), 7, U32, i(0), 6, U64, l(600)));
        Calendar in10 = Calendar.getInstance();
        in10.add(Calendar.SECOND, 600);
        expect("arrival from the time remaining (no distance)",
                "road [Main St]", "tbt 67 0 0.0 0.1 0 0 2 0 0", "2c 2 1 0 0 0 0 0 0 0",
                "sub 0.0 -1 0 " + in10.get(Calendar.HOUR_OF_DAY) + " " + in10.get(Calendar.MINUTE) + " 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");

        t.routeGuidance(msg(0, U16, i(1), 6, U64, l(0), 5, U64, l(600000000L)));
        expect("arrival as seconds since 2001 (Apple's epoch): 2020-01-06 10:40",
                "road [Main St]", "tbt 67 0 0.0 0.1 0 0 2 0 0", "2c 2 1 0 0 0 0 0 0 0", "sub 0.0 -1 0 10 40 1 1 0.0 -1 0",
                "list {1 70 0 [Oak Ave] [] " + (800 / 1609f) + " 2} {2 72 0 [Pine St] [] " + (2000 / 1609f) + " 2}");

        t.routeGuidance(msg(0, U16, i(1), 19, STR, s("Waze"), 5, U64, l(0)));
        check("source change: route guidance restarted", restarted.await(2, TimeUnit.SECONDS));
        expect("source change (Maps to Waze): HUD cleared; the reset state is 0 until the phone resends it, so cleared again",
                "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2", "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2");

        t.maneuver(maneuver(5, ARRIVE, 0, 0, 0, "Home Rd", 100));
        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(6), 4, STR, s("Home"), 11, STR, s("300"), 12, ENUM, i(FEET), 13, U16, i(5)));
        expect("state 6 with destination, arrival maneuver in 300 ft",
                "dest 0 [Home]", "road [Home Rd]", "tbt 112 0 0.0 300.0 0 0 3 0 0", "hud f201700000" + utf16("Home Rd"),
                "2c 3 0 300 0 0 0 0 0 0");

        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(2)));
        expect("arrived (state 2): icon 3, no HUD list for it", "road [Home Rd]", "tbt 3 0 0.0 300.0 0 0 3 0 0", "2c 3 0 300 0 0 0 0 0 0");

        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(0)));
        expect("state 0: HUD cleared", "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2");

        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(1)));
        t.stop();
        c.calls.clear();
        t.stop();
        expect("route guidance stopped (car took turn-by-turn back): HUD cleared", "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2");

        t.disconnected();
        expect("iAP2 session ended: HUD cleared", "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2");
        t.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(1), 11, STR, s("0.5"), 12, ENUM, i(MILES), 13, U16, i(5), 19, STR, s("Maps")));
        expect("after the session ended: maneuvers gone, a new source isn't a change", "");
        c.calls.clear();

        t.maneuver(msg(0, U16, i(7), 1, U16, i(0), 3, ENUM, i(LEFT), 4, STR, s("Comp 7 Rd"), 8, ENUM, i(0), 9, ENUM, i(0), 11, U8, i(-60)));
        t.routeGuidance(msg(0, U16, i(7), 1, ENUM, i(1), 11, STR, s("0.3"), 12, ENUM, i(MILES), 13, U16, i(0)));
        expect("a second component keeps its own state", "road [Comp 7 Rd]", "tbt 71 0 0.0 0.3 0 0 2 0 0",
                "hud f201470000" + utf16("Comp 7 Rd"), "2c 2 3 0 0 0 0 0 0 0");

        t.maneuver(msg(1, U16, i(0), 3, ENUM, i(STRAIGHT), 4, STR, s("Any Rd"), 8, ENUM, i(0), 9, ENUM, i(0)));
        expect("maneuver with no component ids: sent at once for the component it's current on (7), not 1 (on index 5)",
                "road [Any Rd]", "tbt 65 0 0.0 0.3 0 0 2 0 0", "hud f201410000" + utf16("Any Rd"), "2c 2 3 0 0 0 0 0 0 0");
        t.routeGuidance(msg(1, ENUM, i(1), 11, STR, s("0.4"), 13, U16, i(0)));
        expect("no component ids: every known component gets it",
                "road [Any Rd]", "tbt 65 0 0.0 0.4 0 0 2 0 0", "2c 2 4 0 0 0 0 0 0 0",
                "road [Any Rd]", "tbt 65 0 0.0 0.4 0 0 2 0 0", "2c 2 4 0 0 0 0 0 0 0");

        t.routeGuidance(msg(0, U16, i(0), 1, ENUM, i(1), 11, STR, s("0.4"), 13, U16, i(0)));
        expect("component 0's first update: DiPO starts it empty (state 0), so the HUD is cleared",
                "2c 0 0 0 0 0 0 0 0 0", "lanes f1", "hud f2", "hud f2");

        // with a car's display: a roundabout from a real iPhone route, and the next turn by index
        final java.util.List<String> sent = new java.util.ArrayList<String>();
        hmgapi.mods.wireless.api.TurnDisplay.Registry reg = new hmgapi.mods.wireless.api.TurnDisplay.Registry();
        reg.set(new hmgapi.mods.wireless.api.TurnDisplay.Factory() {
            public hmgapi.mods.wireless.api.TurnDisplay create(android.content.Context x, Cluster y, android.os.Handler h) {
                return new hmgapi.mods.wireless.api.TurnDisplay() {
                    public byte[] lanes(byte[] f) { return f; }
                    public void dump(String d) {}
                    public void position(int m, int dest) { sent.add("position " + m + " " + dest); }
                    public int meters(int f) { return f; }
                    public int e3(int f) { return f; }
                    public int unit(int f) { return f; }
                    public int roundaboutAngle(int r) { return r; }
                    public int roundaboutType(int r) { return (r & 0xf0) == 0x60 ? 0xc0 | (r & 15) : r; }
                    public int destType(int r) { return r; }
                    public void send(int type, float dir, float dist, int unit, int bar, int err) { sent.add("send " + type + " " + dir + " " + dist); }
                    public boolean roadUnchanged(String r) { return false; }
                    public String roadText(String r) { return r; }
                    public void status(int st) { sent.add("status " + st); }
                    public void guidanceEnded() { sent.add("ended"); }
                };
            }
        });
        CpTurns d = new CpTurns(new android.content.Context(), c, null);
        d.displays(reg, null);
        d.maneuver(maneuver(0, 30, 1, 1, 90, "Ring Rd", 200));
        d.maneuver(maneuver(1, 1, 1, 0, -90, "Next Rd", 100));
        d.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(1), 11, STR, s("200"), 12, ENUM, i(2), 13, U16, i(0)));
        check("display: a left-hand roundabout goes through the car's display", sent.contains("send 195 90.0 200.0"));
        check("display: gets meters and status", sent.contains("position 200 -1") && sent.contains("status 2"));
        check("display: the next turn comes from the next index", d.hudNext == 70);
        d.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(0)));
        check("display: route over hands the cluster back", sent.contains("ended"));
        int was = sent.size();
        d.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(0)));
        check("display: only once", sent.size() == was);
        d.maneuver(maneuver(0, 11, 1, 0, 0, "Home St", 0));
        d.routeGuidance(msg(0, U16, i(1), 1, ENUM, i(6), 11, STR, s("0"), 12, ENUM, i(2), 13, U16, i(0)));
        check("display: start route is the head-for-route scene, as Android Auto's depart", sent.contains("send 2 0.0 0.0"));

        check("icons: sharp left 69, slight right 66, roundabout exit 96/97, U-turn left-hand traffic 73",
                CpTurns.icon(1, 0, 0, -120, 1) == 69 && CpTurns.icon(2, 0, 0, 60, 1) == 66 && CpTurns.icon(2, 0, 1, 0, 1) == 96
                        && CpTurns.icon(31, 1, 1, 0, 1) == 96 && CpTurns.icon(4, 1, 0, 0, 1) == 73 && CpTurns.icon(47, 0, 0, -140, 1) == 69
                        && CpTurns.icon(99, 0, 0, 0, 1) == 0);
        check("left-hand traffic: plain turns and straight",
                CpTurns.icon(1, 1, 0, -90, 1) == 70 && CpTurns.icon(2, 1, 0, 90, 1) == 67 && CpTurns.icon(3, 1, 0, 0, 1) == 65
                        && CpTurns.icon(1, 1, 0, 0, 1) == 70 && CpTurns.icon(2, 1, 0, 0, 1) == 67);
        check("left-hand traffic: other angles go to the nearest",
                CpTurns.icon(1, 1, 0, -80, 1) == 70 && CpTurns.icon(2, 1, 0, 110, 1) == 68 && CpTurns.icon(2, 1, 0, 40, 1) == 144
                        && CpTurns.icon(1, 1, 0, -65, 1) == 71 && CpTurns.icon(3, 1, 0, 7, 1) == 65);
        check("left-hand traffic: arrival, ramps, U-turn",
                CpTurns.icon(12, 1, 0, 0, 1) == 112 && CpTurns.icon(12, 1, 0, 0, 2) == 3 && CpTurns.icon(22, 1, 0, 0, 1) == 82
                        && CpTurns.icon(4, 1, 0, 0, 1) == 73 && CpTurns.icon(48, 1, 0, 30, 1) == 66);
        check("left-hand traffic: start route, as an iPhone sends it, is the head-for-route scene",
                CpTurns.icon(11, 1, 0, 0, 6) == 2 && CpTurns.icon(11, 1, 0, 0, 1) == 2);
        check("left-hand traffic: keep, end of road, end of directions",
                CpTurns.icon(13, 1, 0, 0, 1) == 174 && CpTurns.icon(14, 1, 0, 0, 1) == 173 && CpTurns.icon(20, 1, 0, 0, 1) == 70
                        && CpTurns.icon(21, 1, 0, 0, 1) == 67 && CpTurns.icon(27, 1, 0, 0, 2) == 3 && CpTurns.icon(26, 1, 0, 0, 1) == 73);
        check("left-hand traffic: slight and sharp with any angle",
                CpTurns.icon(49, 1, 0, 0, 1) == 71 && CpTurns.icon(50, 1, 0, 0, 1) == 66 && CpTurns.icon(47, 1, 0, 0, 1) == 69
                        && CpTurns.icon(48, 1, 0, 0, 1) == 68);
        check("left-hand traffic: roundabout exits stay blank",
                CpTurns.icon(29, 1, 1, 90, 1) == 0 && CpTurns.icon(33, 1, 1, -90, 1) == 0);
        check("roundabout exit angles as an iPhone sends them, to eighths of a turn",
                CpTurns.ringStep(-90) == 6 && CpTurns.ringStep(90) == 2 && CpTurns.ringStep(-37) == 7 && CpTurns.ringStep(-25) == 7
                        && CpTurns.ringStep(122) == 3 && CpTurns.ringStep(0) == 0 && CpTurns.ringStep(180) == 4);
        check("meters from the phone's units",
                CpTurns.meters(0.3f, Cluster.UNIT_KM) == 300 && CpTurns.meters(150f, Cluster.UNIT_M) == 150);
        check("right-hand traffic still needs the exact angle",
                CpTurns.icon(1, 0, 0, -80, 1) == 0 && CpTurns.icon(3, 0, 0, 7, 1) == 0);
        check("lane angles: 0 straight, 90 right, -45 slight left, 180 back",
                CpTurns.laneIcon(0) == 1 && CpTurns.laneIcon(90) == 3 && CpTurns.laneIcon(-45) == 8 && CpTurns.laneIcon(180) == 5
                        && CpTurns.laneIcon(270) == 7);
        indiaTurns();
        repushes();
        System.exit(fail);
    }
}
