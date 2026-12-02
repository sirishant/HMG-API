package hmgapi.mods.creta;

/**
 * The cluster's compass with no route (1.4.2): a dead band against flicker at a sector boundary.
 * CRETA-SPECIFIC.
 *
 * With no route, the car's own navigation draws the cluster's compass with its turn frame, type 8
 * (updateTBTInfo, MICOM 0d 04, the direction in 7.5 degree units). It uses 16 positions, 22.5 degrees
 * apart and mirrored (the cluster gets 360 - heading), checks every 0.67 s and sends a frame only when
 * the heading enters another sector, with no hysteresis. The cluster shows it as letters (N, NNE, ...).
 * In the drives of 15-29 Nov, 362 of 1830 compass changes went straight back within 30 s (A, B, A):
 * the heading sat on a boundary. Its sub frame (0d 03) carries the same 16 positions 7.5 degrees lower;
 * the parked test of 10 Nov moved nothing with it, so it is left alone.
 *
 * Here: a change to the next sector (exactly one 22.5 step) waits while the car's heading (the
 * NAVI_GPS_CHANGED broadcast, whole degrees, about 1 Hz, about 1 s behind the navigation's own) is
 * still within HOLD_DEG of the boundary. The frame still goes out, with the direction already shown,
 * so nothing blanks. Once the heading is HOLD_DEG past the boundary (RELEASE_DEG from the shown
 * sector's centre) the new sector goes out in our own frame, in the navigation's form, since it
 * sends none until the next sector. At once, with no wait: a jump of 2 sectors or more, a heading
 * older than HEADING_FRESH_MS or none, a turn (the heading moving TURN_DEG_S or faster, or the
 * navigation's last change the same way within TURN_PAIR_MS), the first frame after the cluster
 * showed something else, and nothing at all while a phone guides or the arrival screen holds (the
 * caller says so). A held change whose heading goes stale is let through, and so is one held
 * HOLD_MAX_MS with the heading across the boundary (stopped right on it: the cluster then settles on
 * the heading's own sector, with the band around that). One log line per held change and per release
 * (at most one a second, the rest counted), and every 5 minutes a summary.
 *
 * Guesses [G], from CLUSTER-COMPASS.md section 5 and the drive1 replay (tools/compass-replay.sh): the
 * 4 degree band, the 10 deg/s turn, the 3 s pair and the 10 s longest hold. Pure logic with no Android: CretaMod runs it in
 * the car navigation's process, CretaRhd uses keep() for its own frames at guidance end, and the
 * replay feeds it logged frames and headings.
 */
final class CompassBand {
    /** what the band needs from its process */
    interface Out {
        /** our own compass frame (type 8) with this direction, in the navigation's form */
        void send(float direction);

        /**
         * May our own frame go to the cluster now (no phone guiding, no arrival screen, the mod on)?
         * Asked only while a change is held, before it is let through: if not, the held change is
         * dropped without a line (1.4.6; the navigation sends no frames while a phone guides, so
         * nothing else would clear it, and a release then logged a hold that never showed).
         */
        boolean shows();

        void log(String line);
    }

    static final int TYPE_COMPASS = 8;
    static final float STEP = 22.5f, HALF = STEP / 2f;
    /** how far past the boundary the heading must be before the next sector shows [G] */
    static final float HOLD_DEG = 4f;
    /** from the shown sector's centre: the boundary plus HOLD_DEG (15.25) */
    static final float RELEASE_DEG = HALF + HOLD_DEG;
    static final long HEADING_FRESH_MS = 3000;
    /** turning: the heading moving this fast, or two changes the same way this close [G] */
    static final float TURN_DEG_S = 10f;
    static final long TURN_PAIR_MS = 3000;
    /** a heading rate over less than this time counts as over this time (whole degrees, irregular gaps) */
    static final long RATE_MIN_MS = 1000;
    /** a change held this long with the heading across the boundary (but not HOLD_DEG past) shows anyway [G] */
    static final long HOLD_MAX_MS = 10000;
    static final long LOG_MS = 1000, SUMMARY_MS = 5 * 60 * 1000L;

    private final Out out;
    final float holdDeg, releaseDeg, turnDegS;
    final long turnPairMs, holdMaxMs;

    /** what the cluster got last (-1: not known, or not the compass) */
    private float shown = -1f;
    /** the navigation's own latest direction (-1: none yet), its last change: when and which way */
    private float navi = -1f;
    private long naviChangeAt = Long.MIN_VALUE / 2;
    private int naviChangeWay;
    /** a change held back: since when, for the log */
    private boolean pending;
    private long pendingAt;
    /** the car's heading (-1: none), when, how fast it moved (deg/s) */
    private int heading = -1;
    private long headingAt;
    private float rate;
    /** for the summary: since summaryAt */
    private long summaryAt = Long.MIN_VALUE;
    private int held, released, back, passed, jumps, turning, stale, ahead, skipped, dropped;
    private long lateMs, lateMaxMs;
    private long logAt = Long.MIN_VALUE / 2;

    CompassBand(Out out) {
        this(out, HOLD_DEG, TURN_DEG_S, TURN_PAIR_MS, HOLD_MAX_MS);
    }

    /** for the replay's tuning: the band, the turn rate (0: off), the same-way pair (0: off), the longest hold (0: none) */
    CompassBand(Out out, float holdDeg, float turnDegS, long turnPairMs, long holdMaxMs) {
        this.out = out;
        this.holdDeg = holdDeg;
        this.releaseDeg = HALF + holdDeg;
        this.turnDegS = turnDegS;
        this.turnPairMs = turnPairMs;
        this.holdMaxMs = holdMaxMs;
    }

    // ---- angles: the cluster's (mirrored) degrees

    static float norm(float d) {
        float x = d % 360f;
        return x < 0 ? x + 360f : x;
    }

    /** a - b, in (-180, 180] */
    static float diff(float a, float b) {
        float d = norm(a - b);
        return d > 180f ? d - 360f : d;
    }

    /** how many 22.5 steps apart */
    static int apart(float a, float b) {
        return Math.round(Math.abs(diff(a, b)) / STEP);
    }

    /** the car's heading as the cluster's angle (the car sends 90 for a heading of 270) */
    static float mirror(int heading) {
        return norm(360f - heading);
    }

    /** the heading on the navigation's grid: as CretaRhd.clusterDeg */
    static float sector(int heading) {
        return norm(Math.round(mirror(heading) / STEP) * STEP);
    }

    /**
     * Our own frames at guidance end (CretaRhd), with no history but the frame before: what to
     * send for this heading while `shown` is on the cluster (-1: nothing yet). The next sector waits
     * while the heading is within the band; anything else is the heading's sector.
     */
    static float keep(float shown, int heading) {
        float want = sector(heading);
        if (shown < 0) return want;
        return Math.abs(diff(mirror(heading), shown)) < RELEASE_DEG ? shown : want;   // within it, want is shown or next to it
    }

    /** the navigation's compass frame: updateTBTInfo(8, 0, direction, ...) with 9 arguments */
    static boolean isCompass(Object[] args) {
        return args != null && args.length == 9 && args[0] instanceof Integer && (Integer) args[0] == TYPE_COMPASS
                && args[2] instanceof Float;
    }

    // ---- the navigation's frames

    /**
     * The navigation's compass frame, in its process (not ours: CretaMod skips those). With a phone
     * guiding or the arrival screen on (`shows` false) it is only noted. Otherwise the direction may
     * become the shown one: args[2] is rewritten. True if it was.
     */
    boolean frame(Object[] args, long now, boolean shows) {
        if (!isCompass(args)) return false;
        float d = (Float) args[2];
        float o = frame(d, now, shows);
        if (o == d) return false;
        args[2] = Float.valueOf(o);
        return true;
    }

    /** as frame(args): the direction the cluster gets */
    synchronized float frame(float direction, long now, boolean shows) {
        float d = norm(direction);
        if (navi >= 0 && d != navi) {
            int way = diff(d, navi) > 0 ? 1 : -1;
            boolean pair = now - naviChangeAt <= turnPairMs && way == naviChangeWay;
            naviChangeAt = now;
            naviChangeWay = way;
            navi = d;
            if (shows) return decide(d, now, pair);
        } else {
            navi = d;
        }
        if (!shows) {
            off();
            return direction;
        }
        return decide(d, now, false);
    }

    private float decide(float d, long now, boolean pair) {
        summary(now);
        if (shown < 0) {
            shown = d;
            return d;
        }
        if (d == shown) {
            if (pending) {
                back++;
                say(now, "Creta compass: the navigation went back to " + deg(d) + " after " + secs(now - pendingAt)
                        + " s, the held change never shown");
            }
            pending = false;
            return d;
        }
        String why = null;
        int steps = apart(d, shown);
        boolean fresh = heading >= 0 && now - headingAt <= HEADING_FRESH_MS;
        if (steps != 1) {
            why = "jump";
            jumps++;
        } else if (!fresh) {
            why = "stale";
            stale++;
        } else if ((turnDegS > 0 && rate >= turnDegS) || pair) {
            why = "turning";
            turning++;
        } else if (Math.abs(diff(mirror(heading), shown)) >= releaseDeg) {
            why = "heading";
        } else if (diff(mirror(heading), shown) * (diff(d, shown) > 0 ? 1 : -1) <= HALF - holdDeg) {
            // our heading more than HOLD_DEG before the boundary towards the new sector (also anywhere on the
            // far side of the shown sector's centre, 1.4.5): no boundary dither, the navigation (about
            // 1 s ahead of the broadcast heading) has moved on first (Creta 30 Nov: held 1.2-7.6 s with
            // the heading 8-12 degrees before the boundary)
            why = "ahead";
            ahead++;
        }
        if (why != null) {
            pending = false;
            shown = d;
            passed++;
            return d;
        }
        if (!pending) {
            pending = true;
            pendingAt = now;
            held++;
            say(now, "Creta compass: " + deg(shown) + " kept, the navigation's " + deg(d) + " held: car heading " + heading
                    + " (cluster " + deg(mirror(heading)) + ", " + boundary(mirror(heading)) + ")");
        }
        return shown;
    }

    /** the cluster shows something else (a phone's route, the arrival screen): no compass on it now */
    synchronized void off() {
        shown = -1f;
        pending = false;
    }

    /** our own frame went out from another process (CretaRhd at guidance end): now on the cluster */
    synchronized void ours(float direction, long now) {
        shown = norm(direction);
        pending = navi >= 0 && navi != shown && apart(navi, shown) == 1;
        if (pending) pendingAt = now;
    }

    /** the car's heading, as it comes (whole degrees, clockwise from north); may send the held change */
    void heading(int degrees, long now) {
        boolean shows = !pending() || out.shows();   // asked outside the lock (binder calls)
        float send = headingAt(degrees, now, shows);
        if (send >= 0) out.send(send);
    }

    private synchronized float headingAt(int degrees, long now, boolean shows) {
        if (degrees < 0 || degrees > 360) return -1f;
        if (heading >= 0 && now > headingAt && now - headingAt <= HEADING_FRESH_MS) {
            rate = Math.abs(diff(degrees, heading)) * 1000f / Math.max(RATE_MIN_MS, now - headingAt);
        } else {
            rate = 0f;
        }
        heading = degrees;
        headingAt = now;
        summary(now);
        if (!pending) return -1f;
        if (!shows) return drop();
        if (turnDegS > 0 && rate >= turnDegS) return release(now, "turning, " + Math.round(rate) + " deg/s");
        float past = toward(mirror(degrees));
        if (past >= releaseDeg) return release(now, boundary(mirror(degrees)));
        return held(now);
    }

    /** how far the cluster angle m is from the shown centre toward the held change (negative: the other way) */
    private float toward(float m) {
        return diff(m, shown) * Math.signum(diff(navi, shown));
    }

    /** for the log: where m is against the boundary between the shown direction and the held change */
    private String boundary(float m) {
        float p = toward(m) - HALF;
        return p >= 0 ? deg(p) + " past the boundary" : deg(-p) + " before the boundary";
    }

    /** held HOLD_MAX_MS with the (fresh) heading across the boundary: it shows */
    private float held(long now) {
        if (holdMaxMs <= 0 || now - pendingAt < holdMaxMs || toward(mirror(heading)) <= HALF) return -1f;
        return release(now, "held " + holdMaxMs / 1000 + " s, " + boundary(mirror(heading)));
    }

    /** a timer while a change is held (CretaMod, each second): a heading gone stale lets it through */
    void tick(long now) {
        boolean shows = !pending() || out.shows();
        float send = tickAt(now, shows);
        if (send >= 0) out.send(send);
    }

    private synchronized float tickAt(long now, boolean shows) {
        summary(now);
        if (!pending) return -1f;
        if (!shows) return drop();
        if (now - headingAt > HEADING_FRESH_MS) return release(now, "the car's heading is stale");
        return held(now);
    }

    private float release(long now, String why) {
        pending = false;
        shown = navi;
        released++;
        long ms = now - pendingAt;
        lateMs += ms;
        lateMaxMs = Math.max(lateMaxMs, ms);
        say(now, "Creta compass: " + deg(navi) + " after " + secs(ms) + " s held (car heading " + heading + ", " + why + ")");
        return navi;
    }

    /** the cluster shows something else now (a phone guiding): the held change goes, with no line (counted in the summary) */
    private float drop() {
        off();
        dropped++;
        return -1f;
    }

    synchronized boolean pending() {
        return pending;
    }

    /** what the cluster got last, -1 if not the compass (for checks) */
    synchronized float shown() {
        return shown;
    }

    private void say(long now, String line) {
        if (now - logAt < LOG_MS) {
            skipped++;
            return;
        }
        logAt = now;
        out.log(line);
    }

    private void summary(long now) {
        if (summaryAt == Long.MIN_VALUE) summaryAt = now;
        if (now - summaryAt < SUMMARY_MS) return;
        summaryAt = now;
        if (held + passed + back + released == 0) return;
        out.log("Creta compass, last 5 min: " + held + " changes held (" + released + " shown late, "
                + (released > 0 ? "average " + secs(lateMs / released) + " s, longest " + secs(lateMaxMs) + " s; " : "")
                + back + " went back unshown), " + passed + " at once (" + jumps + " jumps, " + turning + " turning, "
                + stale + " with no fresh heading, " + ahead + " navigation ahead)"
                + (dropped > 0 ? ", " + dropped + " dropped (the cluster showed something else)" : "")
                + (skipped > 0 ? ", " + skipped + " lines not logged" : ""));
        held = released = back = passed = jumps = turning = stale = ahead = skipped = dropped = 0;
        lateMs = lateMaxMs = 0;
    }

    static String deg(float d) {
        float r = Math.round(d * 10f) / 10f;
        return r == (int) r ? String.valueOf((int) r) : String.valueOf(r);
    }

    static String secs(long ms) {
        return String.valueOf(Math.round(ms / 100.0) / 10.0);
    }
}
