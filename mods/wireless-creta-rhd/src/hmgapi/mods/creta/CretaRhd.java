package hmgapi.mods.creta;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.SystemClock;

import hmgapi.hook.Cluster;
import hmgapi.mods.wireless.api.TurnDisplay;

/**
 * Android Auto on the cluster for the Hyundai Creta Electric, India (SU2IEV.IND, 260430):
 * right-hand drive, left-hand traffic. CRETA-SPECIFIC. Nothing here is checked on any
 * other car, and this mod's "system" in mod.json keeps it off every other car.
 *
 * Everything comes from this car's own navigation, logged on the road and in a parked
 * test of every display code. What the cluster does on this car:
 *
 *   - Far from a turn it draws its card from the turn list, whatever type the turn frame
 *     says. A type under 0x40 replaces the card with a scene, and only scenes have a bar.
 *   - The near arrow (0x0d) and near roundabout (0x21) draw only on exact 22.5 degree
 *     steps. 0x0d doesn't draw at 180.
 *   - The bar moves with the trap frame, not the turn frame's bar field.
 *   - The car's own traffic is clockwise round a roundabout, so roundabouts use the
 *     0xcx family and the mirrored angle.
 *
 * Where the near scene starts follows the car's speed (1.4.0): about 15 s ahead of a turn and
 * 20 s ahead of a roundabout, within 150-600 m and 200-800 m; the car's own fixed 300 m / 400 m
 * when the speed can't be read. Once on, a turn's scene stays on until its step changes or Maps'
 * distance jumps up. Its bar runs over the distance the scene started at, and between Maps'
 * distance messages (one a second) the distance glides with the car's speed. The idea of a
 * speed-dependent start and a bar relative to it comes from ch0iiih/HMG_Phone_Projection_TBT
 * (AGPL-3.0: JunctionHints.threshold, PhoneJunction.barLevel), the bounded glide (at most
 * 1.5 s ahead of the last distance, never below 0, reset on a new maneuver, no step back up)
 * from KSubedi/ultimate-wireless-projection (GPL-3.0: ArHudDistance, ArHudMotion); no code
 * was copied from either. The numbers are this car's, from its drive logs.
 *
 * Maps' lanes, and the distance beside them, show the same way (1.4.3): from about 25 s ahead at the
 * car's speed, within 200-1000 m (500 m with no speed), held for the step until it changes.
 *
 * Runs on AaTurns's thread (the handler's). Maps' distance messages arrive as the "P"
 * and step messages as the "S" dumps from the AA library.
 */
final class CretaRhd implements TurnDisplay {
    /** What the display needs from the car's side (CretaMod). */
    interface CarSide {
        /** the trap frame with this bar level */
        void bar(int level);

        /** the car's speed in km/h, NaN when it can't be read */
        float speedKmh();

        /** the car navigation keeps its compass off our arrival screen for this long (0: no longer) */
        void arrivalHold(long ms);

        /** our compass frame went out (guidance end): the car navigation's dead band (CompassBand) starts from it */
        void compassShown(float direction);

        /** NavigationCluster.updateRemainDis (IClusterService 0x49): the distance beside the lane strip */
        void remainDis(int distance, int unit, int decimal, int junction);

        void log(String line);
    }

    /** stock GPM's clear of the trap frame: what goes out before the navigation has sent one */
    static final int[] TRAP_CLEAR = {-1, -1, 3, -1, 0, 0, 0, 0, 15, 0xffff, 3, 0, 255, 15, 3, 3, 15};
    /** the trap frame's countdown bar and speed limit (255: none) */
    static final int TRAP_BAR = 11, TRAP_LIMIT = 12;

    /** the frame the bar goes out in: the car navigation's latest (its speed limit, cameras, tolls), else the clear */
    static int[] trapWith(int[] navi, int level) {
        int[] f = (navi != null && navi.length == TRAP_CLEAR.length ? navi : TRAP_CLEAR).clone();
        f[TRAP_BAR] = level;
        return f;
    }

    private static final String ROUNDABOUT_PREFIX = "At the roundabout, ";
    // Maps' step with no direction (a roundabout's exit with no side, or an unknown one): type 64,
    // which this cluster draws as its loader. A straight card shows instead (seen on a short step
    // just after a roundabout; an educated guess at what fits best), in the turn frame and in the
    // turn list the far card is drawn from (the list had kept 64: drives of 6 and 7 Nov 2026).
    private static final int TYPE_NO_DIRECTION = 0x40, TYPE_STRAIGHT = 0x41;
    private static final long FRESH_MS = 3000;
    // The car sends road names only when they change; Leafia's path repeated the same
    // name about once a second. A slow refresh covers a cluster that missed one.
    private static final long ROAD_REFRESH_MS = 10000;
    private static final int TYPE_ARRIVED = 3;
    private static final int TYPE_COMPASS = 8;
    // Only if Maps is really taking time: the two logged on the road took 0.42 and 0.53 s.
    private static final int TYPE_RECALCULATING = 0x0a;
    private static final int STATUS_REROUTING = 3;
    private static final long REROUTE_SHOW_MS = 1000;
    private static final int TYPE_DEST = 0x70;
    private static final int TYPE_DEST_RIGHT = 0x71;
    private static final int TYPE_DEST_LEFT = 0x72;
    private static final int STEP_DEST_LEFT = 41;
    private static final int STEP_DEST_RIGHT = 42;
    private static final int UNIT_METERS = 1;
    // The car keeps the distance on the destination screen down to 20 m.
    private static final int ARRIVED_M = 20;
    // Maps ends guidance itself 20 to 60 m before the destination (10 of 10 arrivals, 15-17
    // Nov), so "reached" never came. Guidance ending this close, on the way to the
    // destination, shows the car's own arrival screen (its frame, 03 ff ff 00 ff ff f0 ff)
    // for ARRIVED_HOLD_MS, resent each second, then the compass. A route cancelled by hand
    // this close shows it too.
    private static final int ROUTE_END_ARRIVED_M = 100;
    private static final long ROUTE_END_FRESH_MS = 10000;
    private static final long ARRIVED_HOLD_MS = 8000, ARRIVED_PERIOD_MS = 1000;
    // The car navigation's own compass frames (type 8, sent when the heading changes) cut into
    // that hold in 3 of 5 arrivals (24-25 Nov: the car still turning into its spot): once Maps'
    // guidance has ended, the Wireless mod no longer holds them back. During the hold the car
    // navigation is told to send the arrival frame in place of its compass (CretaMod). The
    // margin only covers a late message: the hold's end is sent too.
    private static final long ARRIVED_HOLD_MARGIN_MS = 1000;
    /** the car's arrival frame, as updateTBTInfo's arguments */
    private static final Object[] ARRIVED_FRAME = {TYPE_ARRIVED, 0xffff, 0f, 0f, -3, 0, 15, 0, -1};

    private static final int TYPE_RIGHT = 0x43;
    private static final int TYPE_LEFT = 0x46;
    private static final int TYPE_NEAR_TURN = 0x0d;
    private static final int TYPE_SLIGHT_RIGHT = 0x42;
    private static final int TYPE_SHARP_RIGHT = 0x44;
    private static final int TYPE_SHARP_LEFT = 0x45;
    private static final int TYPE_SLIGHT_LEFT = 0x47;
    private static final float SLIGHT_RIGHT_NEAR_DEG = 45f;
    private static final float SLIGHT_LEFT_NEAR_DEG = 315f;
    private static final int TYPE_UTURN_LEFT = 0x48;
    private static final int TYPE_UTURN_RIGHT = 0x49;
    private static final int TYPE_RAMP_RIGHT = 0x51;
    private static final int TYPE_RAMP_LEFT = 0x52;
    private static final int TYPE_FORK_RIGHT = 0xad;
    private static final int TYPE_FORK_LEFT = 0xae;
    // Scenes: take the right or left branch, and the car's own near U-turn, which it
    // sent at 90 degrees for list code 0x49.
    private static final int TYPE_NEAR_BRANCH_RIGHT = 0x13;
    private static final int TYPE_NEAR_BRANCH_LEFT = 0x14;
    // Scenes: straight on, a side road leaving to the right or left. The car's own
    // navigation drew 0x12 on its own highway exit (NH-748, 4 Nov 14:53), and the car
    // navigation's cluster code on the EV6/Ioniq 5 sends 17/18 for an exit
    // (SetCaseExpExit, Open-HMG wireless mod): Maps' off-ramps get these, forks and
    // on-ramps (one code from the wireless mod) keep the branch.
    private static final int TYPE_NEAR_EXIT_RIGHT = 0x11;
    private static final int TYPE_NEAR_EXIT_LEFT = 0x12;
    private static final int TYPE_NEAR_UTURN = 0x1f;
    private static final float NEAR_UTURN_DEG = 90f;
    private static final int TYPE_NEAR_ROUNDABOUT = 0x21;
    private static final int FAMILY_MASK = 0xf0;
    private static final int FAMILY_ROUNDABOUT = 0xc0;
    private static final int ROUNDABOUT_RIGHT_FAMILY = 0x60;
    private static final int TABLE_SLIGHT_LEFT = 0xca, ROUNDABOUT_SLIGHT_LEFT = 0xcb;

    // Where the near scene starts. The car's own navigation switches from the card to its scene
    // at a fixed 300 m for a turn and 400 m for a roundabout (and some turns), whatever the
    // speed: 23-120 s ahead in town, 10 s at 100 km/h. Here it is a time ahead at the car's
    // speed: 15 s for a turn, 20 s for a roundabout (the car's 400/300), which gives the car's
    // own 300 m and 400 m at 72 km/h. Floors keep a slow approach in town from starting too
    // late, ceilings keep a highway approach under Maps' 1 km. Ramps, forks and U-turns go with
    // the turns (a guess, as before). Speed unknown: the car's own distances.
    static final float NEAR_TURN_S = 15f, NEAR_ROUNDABOUT_S = 20f;
    static final int NEAR_TURN_MIN_M = 150, NEAR_TURN_MAX_M = 600, NEAR_ROUNDABOUT_MIN_M = 200, NEAR_ROUNDABOUT_MAX_M = 800;
    static final int NEAR_TURN_M = 300, NEAR_ROUNDABOUT_M = 400;
    // Once on, the scene stays on for its step (the car slows down for the turn, which would
    // otherwise shrink the distance and flip back to the card: 74 of 230 logged approaches).
    // It goes off when Maps' distance jumps up past where it started by more than one of
    // Maps' 50 m steps (the same step's next maneuver on a highway, a missed turn).
    static final int NEAR_REARM_M = 50;
    // the car's speed: read at most this often, good for this long
    private static final long SPEED_READ_MS = 500, SPEED_FRESH_MS = 3000;
    private static final float SPEED_MAX_KMH = 250f;
    // Between Maps' distance messages (one a second) the near scene's distance glides with the
    // car's speed: a frame at most every GLIDE_TICK_MS, only when the shown distance or the bar
    // changes, never more than GLIDE_MAX_MS past Maps' last distance, never below 0, and Maps'
    // next message always resets it. Over 21-26 Nov, Maps' next distance was within 2 m of the
    // glided one 9 times in 10 (Maps itself goes by the speed the car gives Android Auto).
    // A shown distance doesn't step back up by Maps' next value within BACKSTEP_M (one of
    // Maps' steps; 2% of messages).
    static final long GLIDE_TICK_MS = 250, GLIDE_MAX_MS = 1500;
    static final int BACKSTEP_M = 50;
    // The car's own trap frames still reach the cluster and carry level 0, which empties
    // the bar. Repeating ours restores it within this time.
    private static final long TRAP_RESEND_MS = 2000;
    private static final int BAR_OFF = -1;
    // upper bound in m of each 10% step, read from the car's frames: the car's bar runs over 400 m
    private static final int[] BAR_M = {60, 100, 130, 170, 200, 240, 270, 300, 350, 400};
    private static final int BAR_SPAN_M = 400;
    // A new step comes just before its distance (S, then P 10 ms later): its frame waits for
    // the distance, at most this long, then goes out without it (the far card).
    static final long STALE_WAIT_MS = 1000;
    // The distance beside the lane strip (1.4.2): IClusterService 0x49, updateNavigationRemainDis(distance,
    // unit, decimal, TG), filmed in the parked lane test of 29 Nov 2026 (pass 4). The cluster draws it right of
    // the lanes, and only while a lane strip shows. Units as the turn frame's (0 m, 1 km, 2 mi, 3 ft, 4 yd); for km
    // and mi the decimal is the tenths digit, 15 none; for m it's ignored (0 and 5 drew the same, 0 is sent).
    // Metres from 1000 aren't drawn: those go as km. 65535 15 15 0 clears it; 65534 drew nothing. TG 1 swaps the
    // turn card for a junction picture, so it's always 0. The car's own navigation sends it with its lanes (it
    // skips it during a phone's route). Here it is the turn card's own distance (Maps' or the glided one, in the
    // car's unit), sent with each lane frame and whenever the card's distance changes; cleared with the lanes.
    static final int REMAIN_CLEAR = 0xffff, REMAIN_NO_DECIMAL = 15, REMAIN_MAX = 65533, REMAIN_TG = 0;
    // When the lanes show (1.4.3). Maps adds a step's lanes about 30 s ahead (195-1,413 m out in the logged drives, 6 of
    // 40 lane steps from 1 km, so in km beside them) and keeps them to the manoeuvre; up to 1.4.2 they went out as they
    // came. The car's own navigation shows its strip only for the last few hundred metres (from 700 m in its one guided
    // case). Here it's timed like the near scene: from LANES_S ahead at the car's speed (5-10 s before the near scene),
    // never nearer than LANES_MIN_M nor farther than LANES_MAX_M, and only once Maps' distance is in metres (from 975 m
    // down), so the distance beside them is never in km. Speed unknown: LANES_M, the 25 s at 72 km/h, as the near scene's
    // own 300 m is its 15 s at 72 km/h (a guess). Once open, the window stays open for the step (the car slows for the
    // turn), through the near scene, until the step changes or Maps' distance jumps up past where it opened by more than
    // NEAR_REARM_M (as the near scene: decided afresh then). Lanes Maps adds after it opened show at once. The lanes and
    // the distance beside them always go together (without it the cluster draws an empty box beside the lanes).
    static final float LANES_S = 25f;
    static final int LANES_MIN_M = 200, LANES_MAX_M = 1000, LANES_M = 500;
    /** the lane frame with no lanes, and its key */
    private static final byte[] NO_LANES = CretaLanes.frame(null, null);
    private static final String NO_LANES_KEY = java.util.Arrays.toString(NO_LANES);

    // the car's heading: whole degrees, about once a second, also during Android Auto
    private static final String NAVI_GPS_ACTION = "com.hkmc.telematics.gis.action.NAVI_GPS_CHANGED";
    private static final String NAVI_HEADING_EXTRA = "com.hkmc.telematics.gis.extra.HEADING";
    private static final long HEADING_FRESH_MS = 30000;
    private static final long COMPASS_PERIOD_MS = 1000;
    private static final int COMPASS_FRAMES = 3;
    private static final int COMPASS_WAIT_TICKS = 10;
    private static final int UNIT_NONE = 0x0f;
    private static final float COMPASS_STEP = 22.5f;

    // "Head this way" at a route's start (1.4.2). Maps' first step is DEPART (1) and in about a quarter of the
    // logged starts its road and cue text are "Head <cardinal>" (all eight seen, only that exact form, in the
    // drive logs up to 29 Nov); there is no bearing anywhere else. The car's own navigation starts a route with type 0x02 (its
    // head-for-the-route arrow), distance 0 and a direction relative to the car's nose, clockwise, on the 22.5
    // step, sent when it changes (drive1, 31 Oct, heading against direction; which way 90 points on 0x02 is a
    // guess the drive1 numbers support, until a parked test). Here: the cardinal's bearing minus the car's
    // heading, while the heading is fresh, from 150 m or more to the first manoeuvre, never during a near scene
    // or toward the destination. Not mirrored: it's a direction from the nose, not a traffic-side picture. It
    // ends when the step changes, when the arrow has pointed ahead (within 22.5) for 3 s at 10 km/h or more,
    // or once the step's distance has dropped 100 m since it started (the guesses of CLUSTER-IDEAS Idea 2);
    // then the far card as before. A reroute lets it start again. A stale heading takes it off until fresh.
    static final int TYPE_HEAD = 0x02, MANEUVER_DEPART = 1;
    static final long HEAD_HEADING_FRESH_MS = 3000, HEAD_AHEAD_MS = 3000, HEAD_LOG_MS = 1000;
    static final int HEAD_MIN_M = 150, HEAD_DRIVEN_M = 100;
    static final float HEAD_AHEAD_DEG = 22.5f, HEAD_MOVING_KMH = 10f;
    private static final String[] CARDINALS = {"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"};

    private final Cluster cluster;
    private final Handler handler;
    private final CarSide car;
    private final Context context;

    private int e3Value = -1, unitValue = -1;
    /** Maps' exact meters to the turn with e3Value (Android Auto), -1 without (CarPlay) */
    private int exactM = -1;
    private long at;
    private int destMeters = -1, destType = TYPE_DEST;
    /** the lane frame last sent (AaTurns clears the cluster's lanes at guidance end) */
    private String laneKey;
    private long destAt;
    private boolean toDest;
    private String road;
    private long roadAt;
    private int trapLevel = -1;
    private long trapAt;
    private boolean rerouting;
    private int rerouteId, compassId;
    private int headingDeg = -1;
    private long headingAt;
    private BroadcastReceiver headingReceiver;
    /** the car's speed */
    private float speedValue = Float.NaN;
    private long speedReadAt = Long.MIN_VALUE / 2, speedOkAt = Long.MIN_VALUE / 2;
    private boolean speedSeen, speedMissed;
    /** the near scene on now: its step (or type), the distance it started at, whether by speed */
    private String latchKey;
    private int latchSpan;
    private boolean latchBySpeed;
    /** the last near distance shown, for the hold against a step back up (-1: none) */
    private int shownM = -1;
    /** the last frame AaTurns asked for, which the glide sends again with its own distance */
    private int lastType = -1, lastUnit, lastBar, lastBarErr;
    private float lastDirection, lastDistance;
    /** what went out last: near or not, for which step, the distance and the bar */
    private boolean sentNear;
    private String sentStep;
    private float sentDistance = -1f;
    private int sentLevel = -1;
    private boolean gliding, staleWaiting, holding;
    /** the unit the last frame went out in */
    private int sentUnit;
    /** a lane strip on the cluster now (the last lane frame had lanes) */
    private boolean lanesOn;
    /** Maps' lanes for the step as the Creta draws them, and their key (null: no step yet) */
    private byte[] laneWant;
    private String laneWantKey;
    /** the lane window: open for this step (null: not open), up to this distance (plus NEAR_REARM_M) */
    private String laneOpenKey;
    private int laneOpenSpan;
    /** the step whose lanes were logged as held back, and as shown */
    private String laneHeldSaid, laneOnSaid;
    /** the distance beside the lanes as last sent (null: cleared, or nothing sent) */
    private int[] remainSent;
    private boolean remainSaid;
    /** "head this way": this step's cardinal bearing (-1: not a "Head <cardinal>" start) and its text */
    private int headBearing = -1;
    private String headText;
    /** the arrow on now; done for this step (it ended); the step's distance when it first started (-1: not yet) */
    private boolean headOn, headDone;
    private int headFirstM = -1;
    /** the angle last sent (-1: none), since when it has pointed ahead while moving (-1: not), the last heading log */
    private float headRel = -1f;
    private long headAheadAt = -1, headLogAt = Long.MIN_VALUE / 2;

    CretaRhd(Context context, Cluster cluster, Handler handler, CarSide car) {
        this.context = context;
        this.cluster = cluster;
        this.handler = handler;
        this.car = car;
    }

    long now() {
        return SystemClock.elapsedRealtime();
    }

    // ---- what Maps says

    /** "P <len> <hex>" is the distance message, "S <len> <hex>" the step. */
    @Override
    public void dump(String dump) {
        try {
            watchHeading();
            if (dump == null || dump.length() < 2) return;
            boolean distance = dump.startsWith("P ");
            if (!distance && !dump.startsWith("S ")) return;
            int sp = dump.indexOf(' ', 2);
            if (sp < 0) return;
            byte[] b = hex(dump.substring(sp + 1).trim());
            if (distance) parse(b, now());
            else parseStep(b);
        } catch (RuntimeException t) {
            e3Value = -1;
            exactM = -1;
            destMeters = -1;
        }
    }

    /** CarPlay gives plain meters where Android Auto gives its messages. */
    @Override
    public void position(int meters, int destination) {
        watchHeading();
        long n = now();
        e3Value = Math.max(0, meters) * 1000;
        unitValue = meters < 1000 ? UNIT_METERS : UNIT_METERS + 1;
        exactM = -1;
        at = n;
        staleDistance = false;
        if (destination >= 0) {
            destMeters = destination;
            destAt = n;
        }
    }

    /** 0x8007: field 1 the next turn, field 2 the destination; each {1 meters, 2 text, 3 unit}. */
    void parse(byte[] b, long nowMs) {
        byte[] step = field(b, 0, b.length, 1);
        byte[] dist = step == null ? null : field(step, 0, step.length, 1);
        byte[] dest = field(b, 0, b.length, 2);
        byte[] left = dest == null ? null : field(dest, 0, dest.length, 1);
        if (left != null) {
            destMeters = Math.max(0, varintField(left, 1));
            destAt = nowMs;
        }
        if (dist == null) return;
        byte[] text = field(dist, 0, dist.length, 2);
        int unit = varintField(dist, 3);
        if (text == null || unit <= 0) return;
        e3Value = Math.round(Float.parseFloat(new String(text)) * 1000f);
        unitValue = unit;
        exactM = Math.max(0, varintField(dist, 1));
        at = nowMs;
        staleDistance = false;
    }

    /** 0x8006: field 1 the step, its field 1 the manoeuvre, whose field 1 is the type. */
    void parseStep(byte[] b) {
        byte[] step = field(b, 0, b.length, 1);
        if (step != null) {
            laneWant = lanesOf(step);
            laneWantKey = java.util.Arrays.toString(laneWant);
        }
        byte[] man = step == null ? null : field(step, 0, step.length, 1);
        if (man != null) newStep(step, man);
        // the lanes as the window allows (at a new step the last step's go at once, the new one's wait for its distance);
        // with every lane frame the card's distance if it's this step's, else cleared
        if (step != null && showLanes(now())) remain(true);
    }

    private void newStep(byte[] step, byte[] man) {
        // A new step (another manoeuvre or road) comes before its distance: the last step's
        // distance (often 0 m, at the turn just taken) is stale until Maps' next "P", or the
        // new turn would get its near scene ("turn now") for a moment (4 times on 20-23 Nov),
        // or its far card at 0 m (twice on 24 Nov, 19:29:57 and 19:37:18; 30 ms each). The
        // same step sent again (lanes, the cue) keeps its distance. A route's first step waits
        // for its distance too. No glide across a step.
        byte[] road = field(step, 0, step.length, 2);
        String key = java.util.Arrays.toString(man) + "|" + (road == null ? "" : java.util.Arrays.toString(road));
        int t = varintField(man, 1);
        if (!key.equals(stepKey)) {
            headEnd("the step changed", false);
            headDone = false;
            headFirstM = -1;
        }
        headStep(t, step);
        if (!key.equals(stepKey) || e3Value < 0) {
            if (stepKey != null || e3Value < 0) {
                staleDistance = true;
                stopGlide();
            }
            stepKey = key;
        }
        destType = t == STEP_DEST_LEFT ? TYPE_DEST_LEFT : t == STEP_DEST_RIGHT ? TYPE_DEST_RIGHT : TYPE_DEST;
    }

    /**
     * The step's lanes (field 3, one per lane, left first; in each, field 1 per direction:
     * {1 shape, 2 recommended}) as the Creta draws them (CretaLanes).
     */
    static byte[] lanesOf(byte[] step) {
        java.util.List<byte[]> ls = fields(step, 3);
        int[][] shapes = new int[ls.size()][];
        boolean[][] lit = new boolean[ls.size()][];
        for (int k = 0; k < ls.size(); k++) {
            java.util.List<byte[]> ds = fields(ls.get(k), 1);
            shapes[k] = new int[ds.size()];
            lit[k] = new boolean[ds.size()];
            for (int j = 0; j < ds.size(); j++) {
                shapes[k][j] = varintField(ds.get(j), 1);
                lit[k][j] = varintField(ds.get(j), 2) != 0;
            }
        }
        return CretaLanes.frame(shapes, lit);
    }

    /** Where the lanes may start at this speed (km/h, NaN: unknown): LANES_S ahead, within LANES_MIN_M..LANES_MAX_M. */
    static int lanesSpan(float kmh) {
        if (Float.isNaN(kmh) || kmh < 0f || kmh > SPEED_MAX_KMH) return LANES_M;
        return Math.max(LANES_MIN_M, Math.min(LANES_MAX_M, Math.round(kmh / 3.6f * LANES_S)));
    }

    /** Maps' distance to the step's manoeuvre for the lane window, as the near scene goes by it: in metres only, else -1. */
    private int laneM(long n) {
        return unitValue == UNIT_METERS ? glided(n) : -1;
    }

    /**
     * Whether the step's lanes may show now: its window, opened once Maps' distance (metres) is within lanesSpan at the
     * car's speed, or by the step's near scene, and then latched for the step. A jump up past where it opened by more than
     * NEAR_REARM_M, or to km, lets it go and it's decided afresh.
     */
    private boolean laneWindow(long n) {
        String key = stepKey;
        if (key == null) return false;
        boolean nearOn = key.equals(latchKey);
        if (key.equals(laneOpenKey)) {
            if (nearOn) return true;
            int m = laneM(n);
            if (m >= 0 && m <= laneOpenSpan + NEAR_REARM_M) return true;
            laneOpenKey = null;
            if (car != null && laneWant != null && laneWant[1] != 0) {
                car.log("Creta cluster display: lanes window let go, Maps' distance jumped to " + (m >= 0 ? m + " m" : "km")
                        + " (open up to " + laneOpenSpan + " m)");
            }
        }
        if (!fresh()) return false;
        int m = laneM(n);
        int span = lanesSpan(speedKmh(n));
        if (!nearOn && !(m >= 0 && m <= span)) return false;
        laneOpenKey = key;
        laneOpenSpan = Math.max(span, m);
        return true;
    }

    /**
     * The lane frame the window allows now, Maps' lanes or none, sent when it changes (the cluster keeps the last one).
     * Never without the distance beside them: the card that went out must carry this step's own distance (a route's
     * first frame, before its distance, has none). True if a frame went out: the distance beside them goes with it.
     */
    private boolean showLanes(long n) {
        if (laneWant == null) return false;
        boolean open = laneWindow(n);
        boolean has = laneWant[1] != 0;
        if (has && !open) lanesHeld(n);
        boolean show = open && cardIsStep() && remainOf(sentDistance, sentUnit) != null;
        byte[] f = show ? laneWant : NO_LANES;
        String key = show ? laneWantKey : NO_LANES_KEY;
        if (key.equals(laneKey)) return false;
        laneKey = key;
        cluster.laneInfo(f);
        lanesOn = f[1] != 0;
        if (lanesOn) lanesShown(n);
        return true;
    }

    /** km/h and seconds to go at m metres, for the log */
    private String ahead(int m, float v) {
        if (!(v >= 0f)) return "no speed";
        return Math.round(v) + " km/h, " + (v > 0f && m >= 0 ? Math.round(m / (v / 3.6f)) + " s" : "stopped");
    }

    /** once a step: Maps has lanes for it, held back until the window opens */
    private void lanesHeld(long n) {
        String key = stepKey;
        if (key == null || key.equals(laneHeldSaid) || !fresh() || car == null) return;
        laneHeldSaid = key;
        int m = laneM(n);
        float v = speedKmh(n);
        car.log("Creta cluster display: lanes held back at " + (m >= 0 ? m + " m" : "km") + " to the manoeuvre (" + ahead(m, v)
                + "), shown from " + lanesSpan(v) + " m");
    }

    /** once a step: its lanes are on */
    private void lanesShown(long n) {
        String key = stepKey;
        if (key == null || key.equals(laneOnSaid) || car == null) return;
        laneOnSaid = key;
        int m = laneM(n);
        car.log("Creta cluster display: lanes on at " + (m >= 0 ? m + " m" : "?") + " (" + ahead(m, speedKmh(n)) + "; window from "
                + laneOpenSpan + " m" + (key.equals(latchKey) ? ", near scene on" : "") + (key.equals(laneHeldSaid) ? ", held back till now" : ", inside it as Maps sent them") + ")");
    }

    // ---- the distance beside the lanes

    /**
     * updateRemainDis's values for the turn card's distance in its unit, or null (nothing known: clear).
     * Metres from 1000 go as km; km and mi carry their tenths below 10, none from 10 (as Maps shows them).
     */
    static int[] remainOf(float distance, int unit) {
        if (!(distance >= 0f) || Float.isInfinite(distance)) return null;
        if (unit == Cluster.UNIT_M) {
            int m = Math.round(distance);
            if (m < 1000) return new int[] {m, Cluster.UNIT_M, 0, REMAIN_TG};
            return tenths((m + 50) / 100, Cluster.UNIT_KM);
        }
        if (unit == Cluster.UNIT_KM || unit == Cluster.UNIT_MI) return tenths(Math.round(distance * 10f), unit);
        if (unit == Cluster.UNIT_FT || unit == Cluster.UNIT_YD) return new int[] {Math.min(REMAIN_MAX, Math.round(distance)), unit, 0, REMAIN_TG};
        return null;
    }

    private static int[] tenths(int t, int unit) {
        if (t < 100) return new int[] {t / 10, unit, t % 10, REMAIN_TG};
        return new int[] {Math.min(REMAIN_MAX, (t + 5) / 10), unit, REMAIN_NO_DECIMAL, REMAIN_TG};
    }

    /** the card that went out last carries this step's own distance (not the last step's, nor before its distance came) */
    private boolean cardIsStep() {
        return !staleDistance && sentDistance >= 0f && same(sentStep, stepKey);
    }

    /** The card's distance beside the lanes while they show: with a lane frame always (force), else when it changed. Never without the lanes. */
    private void remain(boolean force) {
        int[] r = lanesOn && cardIsStep() ? remainOf(sentDistance, sentUnit) : null;
        if (r == null) {
            clearRemain();
            return;
        }
        if (!force && java.util.Arrays.equals(r, remainSent)) return;
        remainSent = r;
        if (car == null) return;
        car.remainDis(r[0], r[1], r[2], r[3]);
        if (!remainSaid) {
            remainSaid = true;
            car.log("Creta cluster display: distance beside the lanes, " + r[0] + (r[1] == Cluster.UNIT_M ? "" : r[2] == REMAIN_NO_DECIMAL ? "" : "." + r[2])
                    + " " + (r[1] == Cluster.UNIT_M ? "m" : r[1] == Cluster.UNIT_KM ? "km" : r[1] == Cluster.UNIT_MI ? "mi" : r[1] == Cluster.UNIT_FT ? "ft" : "yd")
                    + " (cluster 0x49 " + r[0] + " " + r[1] + " " + r[2] + " " + r[3] + "); logged once a route");
        }
    }

    /** a route's or session's end: no step's lanes, no window, nothing logged yet */
    private void lanesForget() {
        laneWant = null;
        laneWantKey = null;
        laneOpenKey = null;
        laneHeldSaid = null;
        laneOnSaid = null;
    }

    /** the distance beside the lanes off, if one was sent */
    private void clearRemain() {
        if (remainSent == null) return;
        remainSent = null;
        if (car != null) car.remainDis(REMAIN_CLEAR, REMAIN_NO_DECIMAL, REMAIN_NO_DECIMAL, REMAIN_TG);
    }

    /**
     * The Android Auto session ended, or the mod was turned off: the lanes and the distance beside them go
     * (AaTurns clears the lanes at guidance end, which may not have come). On the display's thread.
     */
    void ended() {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (lanesOn) cluster.laneInfo(NO_LANES);   // the lanes go with the distance beside them
                laneKey = NO_LANES_KEY;
                lanesForget();
                lanesOn = false;
                clearRemain();
                headEnd("the Android Auto session ended", false);
            }
        });
    }

    // ---- "head this way" at a route's start

    private static final java.nio.charset.Charset UTF8 = java.nio.charset.Charset.forName("UTF-8");

    /**
     * The bearing (0, 45 .. 315, clockwise from north) of Maps' "Head <cardinal>", any case, English, the eight
     * cardinals only; more words may follow ("Head west on ...", "Head west toward ..."). Anything else: -1.
     */
    static int headBearing(String text) {
        if (text == null) return -1;
        String s = text.trim().toLowerCase(java.util.Locale.ROOT);
        if (!s.startsWith("head ")) return -1;
        s = s.substring(5).trim();
        int end = 0;
        while (end < s.length() && !Character.isWhitespace(s.charAt(end))) end++;
        String w = s.substring(0, end);
        for (int i = 0; i < CARDINALS.length; i++) {
            if (CARDINALS[i].equals(w)) return i * 45;
        }
        return -1;
    }

    /** The arrow's angle: the bearing from the car's nose, clockwise, on the cluster's 22.5 step (0 <= rel < 360). */
    static float headRel(int bearing, int heading) {
        int d = ((bearing - heading) % 360 + 360) % 360;
        return Math.round(d / COMPASS_STEP) * COMPASS_STEP % 360f;
    }

    private static String deg(float d) {
        return d == (int) d ? String.valueOf((int) d) : String.valueOf(d);
    }

    /** A step came: whether it is a DEPART whose road (field 2, its field 1) or cue (field 4, its field 1) says "Head <cardinal>". */
    private void headStep(int maneuver, byte[] step) {
        int b = -1;
        String said = null;
        if (maneuver == MANEUVER_DEPART) {
            for (int f = 2; f <= 4 && b < 0; f += 2) {
                byte[] o = field(step, 0, step.length, f);
                byte[] tx = o == null ? null : field(o, 0, o.length, 1);
                String s = tx == null ? null : new String(tx, UTF8);
                b = headBearing(s);
                if (b >= 0) said = s.trim();
            }
        }
        if (b < 0) headEnd("the step changed", false);
        headBearing = b;
        headText = said;
    }

    /**
     * In render: starts or ends the arrow, and sends it in place of the card while it is on (true). The start
     * needs a "Head <cardinal>" step, a fresh heading, this step's own distance at HEAD_MIN_M or more, and no
     * near scene or destination.
     */
    private boolean head(int type, boolean nr, long n) {
        if (headBearing < 0 || headDone) return false;
        boolean headingOk = headingDeg >= 0 && n - headingAt <= HEAD_HEADING_FRESH_MS;
        boolean dest = dest(type) || type == TYPE_ARRIVED || toDest;
        if (!headOn) {
            if (nr || dest || !headingOk || !fresh() || exactM < HEAD_MIN_M) return false;
            if (headFirstM >= 0 && exactM <= headFirstM - HEAD_DRIVEN_M) {
                headDone = true;   // back after a stale heading, but already 100 m on
                return false;
            }
            headOn = true;
            if (headFirstM < 0) headFirstM = exactM;
            headRel = -1f;
            headAheadAt = -1;
            if (car != null) car.log("Creta cluster display: head-this-way arrow on, Maps says \"" + headText + "\" (" + headBearing
                    + "), car heading " + headingDeg + ", arrow " + deg(headRel(headBearing, headingDeg)) + " (from the nose, clockwise), "
                    + exactM + " m to the first manoeuvre");
        } else {
            if (nr) {
                headEnd("a near scene", true);
                return false;
            }
            if (dest) {
                headEnd("toward the destination", true);
                return false;
            }
            if (!headingOk) {
                headEnd("the car's heading is stale (back when it's fresh)", false);
                return false;
            }
            if (headFirstM < 0 && exactM >= 0) headFirstM = exactM;   // after a reroute: counted from here
            if (headFirstM >= 0 && exactM >= 0 && exactM <= headFirstM - HEAD_DRIVEN_M) {
                headEnd("the step's distance dropped " + HEAD_DRIVEN_M + " m (" + headFirstM + " -> " + exactM + " m)", true);
                return false;
            }
        }
        if (headAhead(n)) return false;
        headSend(n);
        return true;
    }

    /** Pointing ahead (within HEAD_AHEAD_DEG) for HEAD_AHEAD_MS at HEAD_MOVING_KMH or more: it ends (true). */
    private boolean headAhead(long n) {
        float rel = headRel(headBearing, headingDeg);
        float v = speedKmh(n);
        if (Math.min(rel, 360f - rel) > HEAD_AHEAD_DEG || !(v >= HEAD_MOVING_KMH)) {
            headAheadAt = -1;
            return false;
        }
        if (headAheadAt < 0) headAheadAt = n;
        if (n - headAheadAt < HEAD_AHEAD_MS) return false;
        headEnd("on its way, pointing ahead for " + HEAD_AHEAD_MS / 1000 + " s at " + Math.round(v) + " km/h", true);
        return true;
    }

    /** The arrow frame, the car's own form: type 0x02, distance 0, no bar; the angle as it is (never mirrored). */
    private void headSend(long n) {
        float rel = headRel(headBearing, headingDeg);
        if (headRel >= 0f && rel != headRel && n - headLogAt >= HEAD_LOG_MS) {
            headLogAt = n;
            if (car != null) car.log("Creta cluster display: head-this-way arrow " + deg(rel) + " (car heading " + headingDeg + ")");
        }
        headRel = rel;
        cluster.tbtInfo(TYPE_HEAD, 0, rel, 0f, 0, 0, 0, 0, BAR_OFF);
        sentNear = false;
        sentStep = stepKey;
        sentDistance = lastDistance;
        sentUnit = lastUnit;
        sentLevel = 0;
        remain(showLanes(n));
        int t = trapBar(TYPE_HEAD, 0, BAR_OFF, false, n);
        if (t >= 0 && car != null) car.bar(t);
        stopGlide();
    }

    /** The car's heading moved: a new angle goes out at once, or the arrow ends and the card comes back. */
    private void headHeading(long n) {
        if (!headOn) return;
        if (headAhead(n)) {
            if (lastType >= 0 && !staleDistance) render(n, false);
            return;
        }
        if (headRel(headBearing, headingDeg) != headRel) headSend(n);
    }

    /** The arrow off, logged with why (done: not again for this step). */
    private void headEnd(String why, boolean done) {
        if (done) headDone = true;
        if (!headOn) return;
        headOn = false;
        headRel = -1f;
        headAheadAt = -1;
        if (car != null) car.log("Creta cluster display: head-this-way arrow off: " + why);
    }

    /** AaTurns's own lanes (EV6 layout) never go out: the step's own are sent above. */
    @Override
    public byte[] lanes(byte[] frame) {
        return null;
    }

    /** the step changed and its distance hasn't come yet (parseStep) */
    private boolean staleDistance;
    private String stepKey;

    private boolean fresh() {
        return !staleDistance && e3Value >= 0 && now() - at <= FRESH_MS;
    }

    /** Maps' display value x 1000 if there is one (the near scene's while it shows), else the library's. */
    @Override
    public int e3(int fallback) {
        if (!fresh()) return fallback;
        int m = nearShown();
        return m >= 0 ? m * 1000 : e3Value;
    }

    @Override
    public int unit(int fallback) {
        return fresh() ? unitValue : fallback;
    }

    /** Under 1 km the cluster shows meters, so the shown steps need Maps' value here too. */
    @Override
    public int meters(int fallback) {
        if (!fresh() || unitValue != UNIT_METERS) return fallback;
        int m = nearShown();
        return m >= 0 ? m : e3Value / 1000;
    }

    // ---- the car's speed, and where the near scene starts

    /** km/h, NaN while unknown: read through CarSide at most every SPEED_READ_MS. */
    float speedKmh(long n) {
        if (n - speedReadAt >= SPEED_READ_MS) {
            speedReadAt = n;
            float v = car == null ? Float.NaN : car.speedKmh();
            if (v >= 0f && v <= SPEED_MAX_KMH) {
                speedValue = v;
                speedOkAt = n;
                if (!speedSeen && car != null) car.log("Creta cluster display: near scenes follow the car's speed (" + Math.round(v) + " km/h now)");
                speedSeen = true;
            } else if (!speedMissed && car != null) {
                speedMissed = true;
                car.log("Creta cluster display: no car speed, near scenes at the car's own 300 m (roundabouts 400 m) until there is");
            }
        }
        return n - speedOkAt <= SPEED_FRESH_MS ? speedValue : Float.NaN;
    }

    /** Where a turn's (or roundabout's) near scene starts at this speed (NaN: the car's own). */
    static int nearSpan(boolean roundabout, float kmh) {
        if (!(kmh >= 0f && kmh <= SPEED_MAX_KMH)) return roundabout ? NEAR_ROUNDABOUT_M : NEAR_TURN_M;
        float m = kmh / 3.6f * (roundabout ? NEAR_ROUNDABOUT_S : NEAR_TURN_S);
        int lo = roundabout ? NEAR_ROUNDABOUT_MIN_M : NEAR_TURN_MIN_M, hi = roundabout ? NEAR_ROUNDABOUT_MAX_M : NEAR_TURN_MAX_M;
        return Math.max(lo, Math.min(hi, Math.round(m)));
    }

    /** Maps' rounding of meters (21-26 Nov: 10 m steps below 295, 50 m steps from there to 975). */
    static int mapsShown(int m) {
        if (m < 0) return 0;
        return m < 295 ? (m + 5) / 10 * 10 : (m + 25) / 50 * 50;
    }

    /**
     * The distance to show now, before the hold: Maps' own value when its message is new, then
     * gliding with the car's speed (Android Auto only, at most GLIDE_MAX_MS on, never below 0,
     * never above Maps' value).
     */
    int glided(long n) {
        int maps = e3Value / 1000;
        if (exactM < 0 || unitValue != UNIT_METERS) return maps;
        long dt = Math.min(Math.max(0L, n - at), GLIDE_MAX_MS);
        float v = speedKmh(n);
        if (dt == 0 || !(v > 0f)) return maps;
        float m = exactM - v / 3.6f * dt / 1000f;
        return Math.min(maps, mapsShown(Math.max(0, Math.round(m))));
    }

    /** Never a step back up within BACKSTEP_M while a near scene shows. */
    private int held(int m) {
        return shownM >= 0 && m > shownM && m - shownM <= BACKSTEP_M ? shownM : m;
    }

    /** The near scene's distance now if this step's scene is what went out last, else -1. */
    private int nearShown() {
        if (!sentNear || unitValue != UNIT_METERS || !same(stepKey, sentStep)) return -1;
        return held(glided(now()));
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static boolean roundabout(int type) {
        return (type & FAMILY_MASK) == FAMILY_ROUNDABOUT || type == TYPE_NEAR_ROUNDABOUT;
    }

    /** Close enough for this turn's scene (decided once per frame): type is Maps' code mapped, or the scene itself. */
    boolean near(int type, long n) {
        if (!turn(type) || !fresh() || unitValue != UNIT_METERS) {
            release();
            return false;
        }
        int m = glided(n);
        String key = stepKey != null ? stepKey : "type " + type;
        if (key.equals(latchKey) && m <= latchSpan + NEAR_REARM_M) return true;
        boolean rab = roundabout(type);
        float v = speedKmh(n);
        int span = nearSpan(rab, v);
        if (m > span) {
            release();
            return false;
        }
        boolean bySpeed = !Float.isNaN(v);
        if (!key.equals(latchKey) && car != null) {
            car.log("Creta cluster display: " + (rab ? "roundabout" : "turn") + " near scene from " + m + " m ("
                    + (bySpeed ? Math.round(v) + " km/h: starts at " + span + " m" : "no speed: the car's own " + span + " m") + ")");
        }
        if (!key.equals(latchKey)) shownM = -1;
        latchKey = key;
        latchSpan = span;
        latchBySpeed = bySpeed;
        return true;
    }

    private void release() {
        latchKey = null;
        shownM = -1;
    }

    // ---- what the cluster gets

    /**
     * The car's clockwise family and mirrored angle, from the right-hand traffic table. The far
     * card is drawn from this code too. The car's own navigation, logged on the road, gave
     * 0xc0 0, 0xc1 45, 0xc3 90, 0xc4 135, 0xc6 180, 0xc9 270 and 0xcb 315 degrees (each with
     * its near scene's angle): the table's slight-left exit, 0xca, is 0xcb here (0xca drew the
     * loader). 225 degrees (0xc7) hasn't been seen from the car.
     */
    @Override
    public int roundaboutType(int type) {
        if (type == TYPE_NO_DIRECTION) return TYPE_STRAIGHT;
        if ((type & FAMILY_MASK) != ROUNDABOUT_RIGHT_FAMILY) return type;
        int t = FAMILY_ROUNDABOUT | (type & 0x0f);
        return t == TABLE_SLIGHT_LEFT ? ROUNDABOUT_SLIGHT_LEFT : t;
    }

    @Override
    public int roundaboutAngle(int angle) {
        return 360 - angle;
    }

    /** Destination: the side, with the distance on, then "reached" below ARRIVED_M. */
    @Override
    public int destType(int type) {
        if (type == TYPE_ARRIVED) {
            toDest = true;
        } else if (!dest(type) || !toDest) {
            toDest = false;
            return type;
        }
        boolean live = destMeters >= 0 && now() - destAt <= FRESH_MS;
        return live && destMeters < ARRIVED_M ? TYPE_ARRIVED : destType;
    }

    private static boolean dest(int type) {
        return type == TYPE_DEST || type == TYPE_DEST_RIGHT || type == TYPE_DEST_LEFT;
    }

    private static boolean arrow(int type) {
        return type == TYPE_RIGHT || type == TYPE_LEFT || type == TYPE_SLIGHT_RIGHT || type == TYPE_SLIGHT_LEFT
                || type == TYPE_SHARP_RIGHT || type == TYPE_SHARP_LEFT;
    }

    private static boolean branchRight(int type) {
        return type == TYPE_RAMP_RIGHT || type == TYPE_FORK_RIGHT;
    }

    private static boolean branchLeft(int type) {
        return type == TYPE_RAMP_LEFT || type == TYPE_FORK_LEFT;
    }

    private static boolean uTurn(int type) {
        return type == TYPE_UTURN_LEFT || type == TYPE_UTURN_RIGHT;
    }

    private static boolean scene(int type) {
        return type == TYPE_NEAR_TURN || type == TYPE_NEAR_ROUNDABOUT || type == TYPE_NEAR_UTURN
                || type == TYPE_NEAR_BRANCH_RIGHT || type == TYPE_NEAR_BRANCH_LEFT
                || type == TYPE_NEAR_EXIT_RIGHT || type == TYPE_NEAR_EXIT_LEFT;
    }

    private static boolean turn(int type) {
        return arrow(type) || branchRight(type) || branchLeft(type) || uTurn(type) || scene(type)
                || (type & FAMILY_MASK) == FAMILY_ROUNDABOUT;
    }

    /** The scene the car uses this close to a turn. Anything else stays the card. */
    static int nearType(int type, boolean near) {
        if (!near) return type;
        if (arrow(type)) return TYPE_NEAR_TURN;
        if (type == TYPE_RAMP_RIGHT) return TYPE_NEAR_EXIT_RIGHT;
        if (type == TYPE_RAMP_LEFT) return TYPE_NEAR_EXIT_LEFT;
        if (branchRight(type)) return TYPE_NEAR_BRANCH_RIGHT;
        if (branchLeft(type)) return TYPE_NEAR_BRANCH_LEFT;
        if (uTurn(type)) return TYPE_NEAR_UTURN;
        return (type & FAMILY_MASK) == FAMILY_ROUNDABOUT ? TYPE_NEAR_ROUNDABOUT : type;
    }

    /** The arrow angle for the type Maps gave; call with the type before nearType. */
    static float direction(int type, float fallback, boolean near) {
        if (!near) return fallback;
        if (type == TYPE_SLIGHT_RIGHT) return SLIGHT_RIGHT_NEAR_DEG;
        if (type == TYPE_SLIGHT_LEFT) return SLIGHT_LEFT_NEAR_DEG;
        if (uTurn(type)) return NEAR_UTURN_DEG;
        return branchRight(type) || branchLeft(type) ? 0f : fallback;
    }

    /** Side-street field: the car sends 0 on its scenes and destination, Leafia 0xffff. */
    static int side(int type, int fallback) {
        return scene(type) || dest(type) || (type & FAMILY_MASK) == FAMILY_ROUNDABOUT ? 0 : fallback;
    }

    /**
     * The bar level at m meters of a near scene: the car's own table, which runs over 400 m,
     * stretched over the distance this scene started at when that came from the speed (from
     * 100 where it starts down to 10, the last segment, at the turn: the car keeps one through
     * 0 m). Speed unknown: the car's own table as it is.
     */
    int barLevel(int m) {
        int x = latchBySpeed && latchSpan > 0 ? Math.round(m * (float) BAR_SPAN_M / latchSpan) : m;
        for (int i = 0; i < BAR_M.length; i++) {
            if (x <= BAR_M[i]) return (i + 1) * 10;
        }
        return 100;
    }

    /** Countdown percent for a turn, the caller's value otherwise. */
    int bar(int type, int fallback, boolean near, int m) {
        if (!turn(type) || fallback > 100) return fallback;
        return near ? barLevel(m) : 0;
    }

    /** On only for a near scene. An invalid distance (bar 0xfe, err -2) stays invalid. */
    static int barErr(int type, int fallback, boolean near) {
        return (!turn(type) || !near) && fallback == 0 ? BAR_OFF : fallback;
    }

    /** The bar value for the trap frame if it has to go out now, else -1. */
    int trapBar(int type, int bar, int err, boolean near, long nowMs) {
        int level = turn(type) && near && err == 0 ? bar : 0;
        if (level == trapLevel && (level == 0 || nowMs - trapAt < TRAP_RESEND_MS)) return -1;
        trapLevel = level;
        trapAt = nowMs;
        return level;
    }

    /** One turn frame, as the car would send it at this distance. */
    @Override
    public void send(int type, float direction, float distance, int unit, int bar, int barErr) {
        cancelCompass();
        lastType = type;
        lastDirection = direction;
        lastDistance = distance;
        lastUnit = unit;
        lastBar = bar;
        lastBarErr = barErr;
        if (staleDistance) {
            // the new step's distance comes within milliseconds: its frame waits for it
            if (!staleWaiting) {
                staleWaiting = true;
                handler.postDelayed(staleTimeout, STALE_WAIT_MS);
            }
            return;
        }
        if (staleWaiting) {
            staleWaiting = false;
            handler.removeCallbacks(staleTimeout);
        }
        render(now(), false);
    }

    private final Runnable staleTimeout = new Runnable() {
        @Override
        public void run() {
            if (!staleWaiting) return;
            staleWaiting = false;
            if (lastType < 0) return;
            if (car != null) car.log("Creta cluster display: a new step's distance didn't come within " + STALE_WAIT_MS + " ms; its card goes out without it");
            render(now(), false);
        }
    };

    /**
     * The frame for AaTurns's last request at this moment. From the glide, it goes out only
     * when the shown distance or the bar changed, with the HUD distance alongside as AaTurns
     * sends it (the car sends the two together).
     */
    private void render(long n, boolean glide) {
        int type = lastType;
        float direction = lastDirection;
        if (type == TYPE_NO_DIRECTION) {
            type = TYPE_STRAIGHT;
            direction = 0f;
        }
        boolean nr = near(type, n);
        if (!glide && head(type, nr, n)) return;   // "head this way" in place of the card
        float d = direction(type, direction, nr);
        int out = nearType(type, nr);
        int err = barErr(out, lastBarErr, nr);
        float distance = lastDistance;
        int m = -1;
        if (nr) {
            m = held(glided(n));
            if (lastUnit == Cluster.UNIT_M) distance = m;
        }
        int level = bar(out, lastBar, nr, m);
        if (glide && (!nr || (distance == sentDistance && level == sentLevel))) {
            if (nr) glide(n);
            return;
        }
        cluster.tbtInfo(out, side(out, 65535), d, distance, 0, 0, lastUnit, level, err);
        if (glide) cluster.tbtSubInfo2C(lastUnit, 0, (int) distance, 0, 0, 0, 0, 0, 0);
        sentNear = nr;
        sentStep = stepKey;
        sentDistance = distance;
        sentUnit = lastUnit;
        sentLevel = level;
        if (nr) shownM = m;
        remain(showLanes(n));   // the lanes as the window allows, then the distance beside them (with a lane frame always)
        int t = trapBar(out, level, err, nr, n);
        if (t >= 0 && car != null) car.bar(t);
        if (!glide || !nr) stopGlide();   // Maps' own distance: the glide starts over from it
        if (nr) glide(n);
    }

    private final Runnable glideTick = new Runnable() {
        @Override
        public void run() {
            if (!gliding) return;
            gliding = false;
            if (lastType < 0 || !fresh()) return;
            render(now(), true);
        }
    };

    /** The next glide frame, while Maps' last distance is recent enough and the car moves. */
    private void glide(long n) {
        if (exactM < 0 || n - at >= GLIDE_MAX_MS || !(speedKmh(n) > 0f)) {
            stopGlide();
            return;
        }
        if (gliding) return;
        gliding = true;
        handler.postDelayed(glideTick, GLIDE_TICK_MS);
    }

    private void stopGlide() {
        if (!gliding) return;
        gliding = false;
        handler.removeCallbacks(glideTick);
    }

    /**
     * Maps sends "At the roundabout, take the 2nd exit" as the road line, and the cluster cuts it
     * off before the exit: the instruction alone, "Take the 2nd exit", fits.
     */
    @Override
    public String roadText(String road) {
        if (road == null || road.length() <= ROUNDABOUT_PREFIX.length()
                || !road.regionMatches(true, 0, ROUNDABOUT_PREFIX, 0, ROUNDABOUT_PREFIX.length())) return road;
        String rest = road.substring(ROUNDABOUT_PREFIX.length()).trim();
        return rest.isEmpty() ? road : Character.toUpperCase(rest.charAt(0)) + rest.substring(1);
    }

    /** True when this road name went out recently and needs no new frame. */
    @Override
    public boolean roadUnchanged(String name) {
        long n = now();
        if (name != null && name.equals(road) && n - roadAt < ROAD_REFRESH_MS) return true;
        road = name;
        roadAt = n;
        return false;
    }

    /** Maps' guidance status. The screen goes up only for a reroute that is really taking time. */
    @Override
    public void status(int status) {
        if (status != STATUS_REROUTING) {
            rerouting = false;
            return;
        }
        stopGlide();
        // a reroute: Maps' new first step may be a DEPART again (even the same one), and may start the arrow again
        headDone = false;
        headFirstM = -1;
        if (rerouting || !fresh()) return;   // not guiding: not ours to touch
        rerouting = true;
        final int id = ++rerouteId;
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (rerouting && id == rerouteId) {
                    trapLevel = -1;
                    cluster.tbtInfo(TYPE_RECALCULATING, 0xffff, 0f, 0f, -3, 0, 15, 0, -1);
                }
            }
        }, REROUTE_SHOW_MS);
    }

    /** Forget the route. */
    void routeEnded() {
        toDest = false;
        destType = TYPE_DEST;
        road = null;
        trapLevel = -1;
        rerouting = false;
        e3Value = -1;
        exactM = -1;
        destMeters = -1;
        lastType = -1;
        sentNear = false;
        sentDistance = -1f;
        sentLevel = -1;
        release();
        stopGlide();
        headEnd("guidance ended", false);
        headBearing = -1;
        headDone = false;
        headFirstM = -1;
        if (staleWaiting) {
            staleWaiting = false;
            handler.removeCallbacks(staleTimeout);
        }
    }

    // ---- compass after guidance (and the head-this-way arrow): the car's heading only, never the phone's

    private void watchHeading() {
        if (headingReceiver != null || context == null) return;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                final int d = i.getIntExtra(NAVI_HEADING_EXTRA, -1);
                if (d < 0 || d > 360) return;
                handler.post(new Runnable() {   // to the display's thread: the arrow may follow it
                    @Override
                    public void run() {
                        setHeading(d, now());
                    }
                });
            }
        };
        try {
            context.registerReceiver(r, new IntentFilter(NAVI_GPS_ACTION));
            headingReceiver = r;
        } catch (RuntimeException e) {
            headingReceiver = null;
        }
    }

    void setHeading(int degrees, long nowMs) {
        headingDeg = degrees;
        headingAt = nowMs;
        headHeading(nowMs);
    }

    /** Mirrored (the car sends 90 for a heading of 270), on the step of the car's own frames. */
    static float clusterDeg(float heading) {
        return Math.round((360f - heading) / COMPASS_STEP) * COMPASS_STEP % 360f;
    }

    /**
     * The car resumes its compass but sends a frame only when the heading moves, so this
     * sends its exact frame a few times, then leaves the cluster to it. The sub frame goes
     * once: the car resumes that one by itself within 0.1 s, and repeats alternate with it.
     * The repeats keep the first one's direction while the heading is within the dead band
     * of its boundary (CompassBand.keep, 1.4.2), and each one tells the car navigation what
     * the cluster shows, so its own dead band goes on from there.
     */
    @Override
    public void guidanceEnded() {
        watchHeading();
        boolean arrived = arrivedAtEnd(toDest, destMeters, now() - destAt);
        routeEnded();
        laneKey = null;   // AaTurns clears the cluster's lanes next
        lanesForget();
        lanesOn = false;
        clearRemain();
        remainSaid = false;
        cancelCompass();
        final int id = compassId;
        final Runnable compass = new Runnable() {
            int sent, tick;
            float kept = -1f;

            @Override
            public void run() {
                if (id != compassId || sent >= COMPASS_FRAMES || tick++ >= COMPASS_WAIT_TICKS + COMPASS_FRAMES) return;
                if (headingDeg >= 0 && now() - headingAt <= HEADING_FRESH_MS) {
                    float deg = CompassBand.keep(kept, headingDeg);
                    if (deg != clusterDeg(headingDeg) && car != null) {
                        car.log("Creta compass: " + CompassBand.deg(deg) + " kept after the route, car heading " + headingDeg + " near the boundary");
                    }
                    kept = deg;
                    cluster.tbtInfo(TYPE_COMPASS, 0, deg, 0f, 0, 0, 0, 0, -1);
                    if (sent == 0) cluster.tbtSubInfo(0f, -3, UNIT_NONE, -1, -1, -1, -1, deg, 0, -1);
                    if (car != null) car.compassShown(deg);
                    sent++;
                }
                handler.postDelayed(this, COMPASS_PERIOD_MS);
            }
        };
        if (!arrived) {
            handler.post(compass);
            return;
        }
        if (car != null) car.log("Creta cluster display: arrival screen for " + ARRIVED_HOLD_MS / 1000 + " s, the car navigation's compass held back");
        handler.post(new Runnable() {
            long shown;

            @Override
            public void run() {
                if (id != compassId) return;
                if (shown >= ARRIVED_HOLD_MS) {
                    endHold();
                    compass.run();
                    return;
                }
                cluster.tbtInfo((Integer) ARRIVED_FRAME[0], (Integer) ARRIVED_FRAME[1], (Float) ARRIVED_FRAME[2],
                        (Float) ARRIVED_FRAME[3], (Integer) ARRIVED_FRAME[4], (Integer) ARRIVED_FRAME[5],
                        (Integer) ARRIVED_FRAME[6], (Integer) ARRIVED_FRAME[7], (Integer) ARRIVED_FRAME[8]);
                holding = true;
                if (car != null) car.arrivalHold(ARRIVED_HOLD_MS - shown + ARRIVED_HOLD_MARGIN_MS);
                shown += ARRIVED_PERIOD_MS;
                handler.postDelayed(this, ARRIVED_PERIOD_MS);
            }
        });
    }

    /** guidance ended on the way to the destination, this close to it, with Maps' distance still fresh */
    static boolean arrivedAtEnd(boolean toDest, int destMeters, long sinceDistanceMs) {
        return toDest && destMeters >= 0 && destMeters <= ROUTE_END_ARRIVED_M && sinceDistanceMs <= ROUTE_END_FRESH_MS;
    }

    private void cancelCompass() {
        compassId++;
        endHold();
    }

    private void endHold() {
        if (!holding) return;
        holding = false;
        if (car != null) car.arrivalHold(0);
    }

    /**
     * In the car navigation: its compass frame (updateTBTInfo type 8) while our arrival screen
     * holds (until holdUntilMs) becomes the arrival frame, so the cluster keeps that screen.
     * Anything else goes through. True if the frame was changed.
     */
    static boolean holdCompass(Object[] args, long nowMs, long holdUntilMs) {
        if (nowMs >= holdUntilMs || args == null || args.length != ARRIVED_FRAME.length
                || !(args[0] instanceof Integer) || (Integer) args[0] != TYPE_COMPASS) return false;
        System.arraycopy(ARRIVED_FRAME, 0, args, 0, ARRIVED_FRAME.length);
        return true;
    }

    // ---- protobuf, just enough for these two messages

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    /** The first length-delimited field with this number. */
    private static byte[] field(byte[] b, int start, int end, int want) {
        int i = start;
        while (i < end) {
            int[] tag = varint(b, i);
            i = tag[1];
            int f = tag[0] >>> 3, w = tag[0] & 7;
            if (w == 0) {
                i = varint(b, i)[1];
            } else if (w == 2) {
                int[] n = varint(b, i);
                i = n[1];
                if (i + n[0] > end) return null;
                if (f == want) {
                    byte[] o = new byte[n[0]];
                    System.arraycopy(b, i, o, 0, n[0]);
                    return o;
                }
                i += n[0];
            } else if (w == 5) {
                i += 4;
            } else if (w == 1) {
                i += 8;
            } else {
                return null;
            }
        }
        return null;
    }

    /** Every length-delimited field with this number, in order. */
    private static java.util.List<byte[]> fields(byte[] b, int want) {
        java.util.List<byte[]> out = new java.util.ArrayList<byte[]>();
        int i = 0;
        while (i < b.length) {
            int[] tag = varint(b, i);
            i = tag[1];
            int f = tag[0] >>> 3, w = tag[0] & 7;
            if (w == 0) {
                i = varint(b, i)[1];
            } else if (w == 2) {
                int[] n = varint(b, i);
                i = n[1];
                if (i + n[0] > b.length) break;
                if (f == want) {
                    byte[] o = new byte[n[0]];
                    System.arraycopy(b, i, o, 0, n[0]);
                    out.add(o);
                }
                i += n[0];
            } else if (w == 5) {
                i += 4;
            } else if (w == 1) {
                i += 8;
            } else {
                break;
            }
        }
        return out;
    }

    /** A varint field's value, 0 if absent (proto3 leaves zero out). */
    private static int varintField(byte[] b, int want) {
        int i = 0;
        while (i < b.length) {
            int[] tag = varint(b, i);
            i = tag[1];
            int f = tag[0] >>> 3, w = tag[0] & 7;
            if (w == 0) {
                int[] v = varint(b, i);
                if (f == want) return v[0];
                i = v[1];
            } else if (w == 2) {
                int[] n = varint(b, i);
                i = n[1] + n[0];
            } else if (w == 5) {
                i += 4;
            } else if (w == 1) {
                i += 8;
            } else {
                return 0;
            }
        }
        return 0;
    }

    private static int[] varint(byte[] b, int i) {
        int v = 0, s = 0;
        while (i < b.length) {
            int c = b[i++];
            v |= (c & 0x7f) << s;
            if ((c & 0x80) == 0) break;
            s += 7;
        }
        return new int[] {v, i};
    }
}
