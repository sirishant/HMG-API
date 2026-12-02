package hmgapi.mods.creta;

import java.util.ArrayList;
import java.util.List;

/**
 * The cluster compass's dead band (CompassBand, 1.4.2): the navigation's compass frames and the car's
 * heading in, the frames the cluster gets and our own frames out. Angles are the cluster's (mirrored):
 * a heading h is 360 - h on the cluster, so heading 240 is 120, inside 112.5's sector (boundary with
 * 135 at 123.75; held up to 127.75, released from 15.25 past 112.5).
 */
public final class CompassBandTest {
    static int fail, checks;
    static final List<Float> sent = new ArrayList<Float>();
    static final List<String> lines = new ArrayList<String>();
    static CompassBand b;
    static long t;
    /** what Out.shows answers (a phone guiding: false), and how often it was asked */
    static boolean showing = true;
    static int asked;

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

    static final CompassBand.Out OUT = new CompassBand.Out() {
        public void send(float d) {
            sent.add(d);
        }

        public boolean shows() {
            asked++;
            return showing;
        }

        public void log(String l) {
            lines.add(l);
        }
    };

    static void fresh() {
        b = new CompassBand(OUT);
        showing = true;
        asked = 0;
        sent.clear();
        lines.clear();
        t = 1000000;
    }

    /** the navigation's compass frame (the car's form), shown on the cluster; what direction goes out */
    static float nav(float d) {
        return nav(d, true);
    }

    static float nav(float d, boolean shows) {
        Object[] a = {8, 0, d, 0f, 0, 0, 0, 0, -1};
        Object[] before = a.clone();
        b.frame(a, t, shows);
        for (int i = 0; i < a.length; i++) {
            if (i != 2) check(a[i].equals(before[i]), "only the direction ever changes (arg " + i + ")");
        }
        check(a[0].equals(8) && a[2] instanceof Float, "still the compass frame, never a blank one");
        return (Float) a[2];
    }

    static void head(int h) {
        b.heading(h, t);
    }

    static void later(long ms) {
        t += ms;
    }

    static int logged(String part) {
        int n = 0;
        for (String l : lines) n += l.contains(part) ? 1 : 0;
        return n;
    }

    /** the cluster on 112.5 with a fresh, steady heading of 240 (cluster 120) */
    static void on112() {
        fresh();
        head(240);
        later(1000);
        head(240);
        eq(nav(112.5f), 112.5f, "first frame goes through");
        later(1000);
        head(240);
    }

    public static void main(String[] a) {
        // ---- angles
        eq(CompassBand.mirror(240), 120f, "mirrored");
        eq(CompassBand.mirror(0), 0f, "north");
        eq(CompassBand.mirror(360), 0f, "360 is north");
        eq(CompassBand.sector(237), 112.5f, "sector of 123 (cluster)");
        eq(CompassBand.sector(236), 135f, "sector of 124 (cluster)");
        eq(CompassBand.sector(5), 0f, "sector 355 wraps to 0");
        eq(CompassBand.apart(0f, 337.5f), 1, "0 and 337.5 are neighbours");
        eq(CompassBand.apart(337.5f, 22.5f), 2, "across north: 2 apart");
        check(Math.abs(CompassBand.diff(350f, 10f) + 20f) < 1e-4, "diff across north");
        check(CompassBand.isCompass(new Object[] {8, 0, 90f, 0f, 0, 0, 0, 0, -1}), "the compass frame");
        check(!CompassBand.isCompass(new Object[] {13, 0, 90f, 120f, 0, 0, 0, 30, 0}) && !CompassBand.isCompass(null)
                && !CompassBand.isCompass(new Object[] {8, 0}), "anything else isn't");

        // ---- the navigation ahead of the broadcast heading (Creta 30 Nov): our heading well inside the shown sector
        on112();
        head(244);   // cluster 116: 3.5 from 112.5's centre, 7.75 before the boundary
        eq(nav(135f), 135f, "heading well inside the shown sector: the navigation is ahead, at once");
        check(!b.pending() && b.shown() == 135f, "shown, nothing held");
        on112();
        head(241);   // cluster 119: 6.5 from the centre, 4.75 before the boundary
        eq(nav(135f), 135f, "4.75 before the boundary: at once");
        on112();
        head(252);   // cluster 108: the other side of the centre
        eq(nav(135f), 135f, "heading on the far side of the centre: at once");
        on112();
        head(255);   // cluster 105: 7.5 on the far side of the centre, 18.75 before the boundary (Creta 30 Nov 20:23)
        eq(nav(135f), 135f, "7.5 on the far side of the centre: the navigation is ahead, at once");
        on112();
        head(255);   // the change the other way (to 90): cluster 105 is 3.75 from that boundary, in the band
        eq(nav(90f), 112.5f, "towards 90, 3.75 before that boundary: held");
        on112();     // cluster 120: 7.5 from the centre, 3.75 before the boundary: inside the band
        eq(nav(135f), 112.5f, "3.75 before the boundary: held as before");
        on112();
        head(244);
        eq(nav(135f), 135f, "ahead once");
        later(5000);
        head(226);   // cluster 134: 1 from 135's centre (3.6 deg/s: not a turn)
        later(1000);
        head(226);
        eq(nav(157.5f), 157.5f, "ahead twice");
        later(CompassBand.SUMMARY_MS);
        head(226);
        nav(157.5f);
        eq(logged("0 turning, 0 with no fresh heading, 2 navigation ahead)"), 1, "the summary counts them as navigation ahead");

        // ---- hold and release
        on112();
        head(238);   // cluster 122: 1.75 before the boundary (the broadcast lags the navigation)
        eq(nav(135f), 112.5f, "next sector, heading near the boundary: the frame keeps 112.5");
        check(b.pending(), "held");
        eq(logged("112.5 kept, the navigation's 135 held: car heading 238"), 1, "the hold logged with the heading");
        later(1000);
        head(234);   // cluster 126: 2.25 past, inside the band
        check(sent.isEmpty() && b.pending(), "2.25 past the boundary: still held");
        later(1000);
        head(233);   // cluster 127: 3.25 past
        check(sent.isEmpty(), "3.25 past: still held");
        later(1000);
        head(232);   // cluster 128: 4.25 past
        eq(sent.toString(), "[135.0]", "4 past the boundary: our own frame with the navigation's 135");
        check(!b.pending() && b.shown() == 135f, "shown now");
        eq(logged("135 after 3.0 s held"), 1, "the release logged with the time held");
        later(1000);
        head(236);   // back to cluster 124, inside 135's band now
        eq(sent.size(), 1, "no frame back: the band is around the new direction");

        // the navigation goes back before the band lets go: nothing more to send
        on112();
        head(238);
        eq(nav(135f), 112.5f, "held");
        later(1500);
        head(241);
        eq(nav(112.5f), 112.5f, "the navigation back to 112.5");
        check(!b.pending() && sent.isEmpty(), "nothing held, nothing sent");
        later(1000);
        head(228);   // cluster 132: would have released
        check(sent.isEmpty(), "and nothing later");
        check(logged("went back to 112.5") == 1, "the way back logged");

        // the heading moves the other way while held: no release of the held change
        on112();
        head(238);
        nav(135f);
        later(1000);
        head(246);
        later(1000);
        head(254);   // 8 deg/s: not a turn
        later(1000);
        head(262);   // cluster 98: 14.5 the other way from 112.5
        later(1000);
        head(270);   // cluster 90
        check(sent.isEmpty(), "heading on the other side: 135 never sent");

        // across north
        fresh();
        head(10);
        later(1000);
        head(10);
        eq(nav(0f), 0f, "0 shown");
        later(1000);
        head(12);    // cluster 348: 0.75 past the boundary at 348.75
        eq(nav(337.5f), 0f, "337.5 held across north");
        later(1000);
        head(16);    // cluster 344: 4.75 past
        eq(sent.toString(), "[337.5]", "released across north");

        // ---- straight through
        on112();
        eq(nav(157.5f), 157.5f, "a jump of 2 sectors: at once");
        check(!b.pending() && sent.isEmpty(), "nothing held");

        on112();
        head(233);   // cluster 127: inside the band
        later(3000);
        eq(nav(135f), 112.5f, "a heading 3 s old is fresh: held");
        on112();
        head(233);
        later(3001);
        eq(nav(135f), 135f, "older than 3 s: at once");
        fresh();
        eq(nav(112.5f), 112.5f, "no heading yet: first frame");
        later(700);
        eq(nav(135f), 135f, "no heading at all: at once");

        fresh();
        head(247);   // cluster 113
        later(1000);
        head(247);
        nav(112.5f);
        later(1000);
        head(235);   // 12 deg in 1 s, cluster 125: inside the band
        eq(nav(135f), 135f, "turning (12 deg/s): at once");
        fresh();
        head(244);
        later(1000);
        head(244);
        nav(112.5f);
        later(1000);
        head(235);   // 9 deg in 1 s
        eq(nav(135f), 112.5f, "9 deg/s isn't a turn: held");
        on112();
        later(300);
        head(237);   // 3 deg in 0.3 s counts as over 1 s: 3 deg/s
        eq(nav(135f), 112.5f, "a quick broadcast doesn't make a turn of 3 degrees");

        // the navigation's last change the same way within 3 s: a turn
        fresh();
        head(262);   // cluster 98
        later(500);
        eq(nav(90f), 90f, "90");
        later(500);
        head(254);   // cluster 106: past the band (8 deg/s: not a turn)
        eq(nav(112.5f), 112.5f, "112.5, the heading past the band: through");
        later(2000);
        head(238);   // cluster 122, inside 112.5's sector, in the band (8 deg/s: not a turn)
        eq(nav(135f), 135f, "the second change the same way within 3 s: at once");
        fresh();
        head(262);
        later(500);
        nav(90f);
        later(500);
        head(254);
        nav(112.5f);
        later(3100);
        head(238);   // cluster 122, in the band (5 deg/s)
        eq(nav(135f), 112.5f, "after 3 s: held again");

        // a turn while held lets it go
        on112();
        head(238);
        nav(135f);
        later(1000);
        head(226);
        eq(sent.toString(), "[135.0]", "turning while held: sent at once");
        eq(logged("turning, 12 deg/s"), 1, "logged as a turn");

        // a phone guiding, or the arrival screen: untouched, and the band starts again after it
        on112();
        head(238);
        eq(nav(135f, false), 135f, "a phone guiding: the navigation's frame as it is");
        check(!b.pending() && b.shown() < 0, "nothing held, nothing shown");
        later(1000);
        head(228);
        check(sent.isEmpty(), "no frame of ours during a phone's route");
        later(500);
        eq(nav(112.5f), 112.5f, "after it: the first frame goes through");
        on112();
        head(238);
        nav(135f);
        b.off();
        later(1000);
        head(228);
        check(sent.isEmpty() && b.shown() < 0, "off (the arrival screen, a route): the held change dropped");

        // a held change whose heading goes stale: the tick lets it through
        on112();
        head(238);
        nav(135f);
        later(2000);
        b.tick(t);
        check(sent.isEmpty(), "2 s: still held");
        later(1500);
        b.tick(t);
        eq(sent.toString(), "[135.0]", "heading 3.5 s old: sent");
        eq(logged("the car's heading is stale"), 1, "logged");

        // held 10 s with the heading past the boundary (inside the band): it shows anyway
        on112();
        head(235);   // cluster 125: 1.25 past
        nav(135f);
        for (int k = 0; k < 9; k++) {
            later(1000);
            head(235);
            b.tick(t);
        }
        check(sent.isEmpty(), "9 s held");
        later(1000);
        head(235);
        eq(sent.toString(), "[135.0]", "10 s held, past the boundary: sent");
        eq(logged("held 10 s, 1.3 past the boundary"), 1, "logged");
        // but not with the heading still before it
        on112();
        head(238);   // cluster 122
        nav(135f);
        for (int k = 0; k < 15; k++) {
            later(1000);
            head(238);
            b.tick(t);
        }
        check(sent.isEmpty() && b.pending(), "heading before the boundary: held past 10 s");

        // our own frames at a phone route's end (CretaRhd) tell the band what shows
        fresh();
        head(238);
        nav(135f, false);   // the navigation during the phone's route: 135
        b.ours(112.5f, t);   // our first compass frame at guidance end: 112.5
        check(b.pending(), "the navigation's 135 waits on ours");
        later(1000);
        head(231);   // cluster 129
        eq(sent.toString(), "[135.0]", "and goes out once the heading is past the band");
        fresh();
        head(238);
        nav(112.5f, false);
        b.ours(112.5f, t);
        check(!b.pending(), "the same as ours: nothing waits");
        later(700);
        eq(nav(135f), 112.5f, "the navigation's next one goes through the band");

        // ---- 1.4.6: a held change when a phone starts guiding (the navigation's frames stop): dropped, no release line
        fresh();
        head(238);   // cluster 122
        nav(112.5f);
        later(700);
        eq(nav(135f), 112.5f, "held");
        check(b.pending(), "pending");
        showing = false;   // a phone guides from now: no more frames from the navigation
        later(1000);
        head(231);   // cluster 129: past the band, would release
        check(sent.isEmpty(), "a phone guiding: nothing sent");
        check(!b.pending(), "and the held change is gone");
        eq(b.shown(), -1f, "the band knows nothing shows");
        eq(logged("held ("), 0, "no release line");
        eq(logged("s held"), 0, "no 'after .. s held' line");
        later(25000);
        showing = true;
        head(231);
        check(sent.isEmpty(), "the phone's route over, a heading later: nothing stale goes out");
        eq(logged(" s held"), 0, "and no line about a hold from before the route");
        // the timer: a stale heading while a phone guides
        fresh();
        head(238);
        nav(112.5f);
        later(700);
        nav(135f);
        showing = false;
        later(4000);
        b.tick(t);
        check(sent.isEmpty() && !b.pending(), "timer: dropped, not released");
        eq(logged("stale"), 0, "no stale release line");
        // nothing held: not asked (no binder calls on every heading)
        fresh();
        head(238);
        nav(112.5f);
        for (int k = 0; k < 5; k++) {
            later(1000);
            head(238);
            b.tick(t);
        }
        eq(asked, 0, "nothing held: shows() never asked");
        // counted in the summary
        fresh();
        head(238);
        nav(112.5f);
        later(700);
        nav(135f);
        showing = false;
        later(1000);
        head(231);
        showing = true;
        later(5 * 60 * 1000L);
        head(231);
        eq(logged("1 dropped (the cluster showed something else)"), 1, "the summary counts it: " + lines);

        // ---- our frames at guidance end: the first is the heading's, the next keep it within the band
        eq(CompassBand.keep(-1f, 238), 112.5f, "nothing shown: the heading's sector");
        eq(CompassBand.keep(-1f, 5), 0f, "nothing shown, heading near north: north");
        eq(CompassBand.keep(112.5f, 235), 112.5f, "1.25 past: kept");
        eq(CompassBand.keep(112.5f, 233), 112.5f, "3.25 past: kept");
        eq(CompassBand.keep(112.5f, 232), 135f, "4.25 past: the new sector");
        eq(CompassBand.keep(112.5f, 200), 157.5f, "2 sectors: the heading's");
        eq(CompassBand.keep(0f, 12), 0f, "across north: kept");

        // ---- logging: at most a line a second, the rest counted; a summary every 5 minutes
        on112();
        for (int k = 0; k < 10; k++) {
            later(100);
            head(238);
            nav(k % 2 == 0 ? 135f : 112.5f);
        }
        eq(lines.size(), 1, "10 holds and returns in 1 s: one line");
        later(1000);
        head(238);
        nav(135f);
        eq(lines.size(), 2, "a second later: the next line");
        later(5 * 60 * 1000L);
        head(238);
        eq(logged("Creta compass, last 5 min: 6 changes held (0 shown late, 5 went back unshown), 0 at once (0 jumps, 0 turning, 0 with no fresh heading, 0 navigation ahead), 9 lines not logged"),
                1, "the summary: " + lines.get(lines.size() - 1));
        later(5 * 60 * 1000L);
        head(238);
        eq(logged("last 5 min"), 1, "nothing happened: no summary");

        System.out.println(fail == 0 ? "ok    compass dead band: " + checks + " checks" : "FAILED");
        if (fail != 0) throw new AssertionError("failed");
    }
}
