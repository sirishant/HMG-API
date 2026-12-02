package hmgapi.mods.creta;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * The bearing of the car's GPS location that stock GPM sends to Android Auto (1.4.6): the car's
 * heading while the car is slow, instead of the GPS course. CRETA-SPECIFIC.
 *
 * Why: with Android Auto, Google Maps' arrow pointed the wrong way after the car stopped (pulling
 * away was fine), and it did not move when the owner turned the phone, so Maps goes by the car's
 * data there, not the phone's compass. The car's heading (NAVI_GPS_CHANGED) was right at the
 * stops in the logs of 30 Nov to 2 Dec. Stock GPM sends the head unit's GPS location to the phone
 * (Android Auto sensor 1) in SensorSource.reportLocation(Location): the bearing is
 * Location.getBearing() (float degrees, clockwise from north) times 1e6, and when the rear camera
 * is on with the front view off (its own sink.d.d check: ModeManager.isRearViewOn() and not
 * PgsManager.isFrontViewOn()) it sends ((int) bearing + 180) % 360 instead. That bearing is the
 * GPS course: stale or noise at a standstill. [G] that this is where Maps' arrow comes from at a
 * stop; the log below is for the next drive to tell.
 *
 * Here: in GPM's process, stock's reportLocation is hooked by name (no HMG-API hook point: the
 * hook map ships in HMG-API's core). Before it runs, while the car is slow (the same 15/10 km/h
 * hysteresis as AaCompass, speed unknown: stock's value) and the car's heading is at most 3 s
 * old, the method gets a copy of the location with the car's heading as its bearing: whole
 * degrees, clockwise, never mirrored. With the rear camera on, stock adds 180; the car's heading
 * is where the nose points also in reverse (30 Nov: the heading ran on smoothly through a reverse
 * out of a parking space and on into drive, no 180 jump), and stock's 180 turns a reversing
 * car's course into where the nose points too, so the copy carries heading - 180 and stock's
 * flip makes it the heading again: the phone gets where the nose points, as stock means to. If
 * the rear camera's state can't be read, the bearing stays stock. If the method isn't there, it
 * is logged once and nothing is changed.
 *
 * Log: the first replacement each session, a line at most once a second when the heading is more
 * than 20 degrees from what stock would have sent, and every 5 minutes (and at the session's end)
 * a summary. Pure logic with no Android: CretaMod hooks GPM and hands the values in.
 */
final class AaLocation {
    static final String SENSOR_SOURCE = "com.google.android.projection.protocol.SensorSource";
    static final String METHOD = "reportLocation";
    /** the heading replaces the bearing at this speed or less, not again until it is this or less after being over FAST_KMH */
    static final float SLOW_KMH = AaCompass.RESUME_KMH, FAST_KMH = AaCompass.PAUSE_KMH;
    /** the car's heading no older than this (the broadcast comes about once a second) */
    static final long FRESH_MS = 3000;
    /** a replaced bearing this far from stock's is logged, at most once per LOG_MS */
    static final float LOG_DEG = 20f;
    static final long LOG_MS = 1000, SUMMARY_MS = 5 * 60 * 1000L;
    /** stock's own flip with the rear camera on */
    static final int REAR_FLIP_DEG = 180;
    static final String MISSING = "Android Auto location: no SensorSource.reportLocation(Location) here, the location's bearing stays stock";

    interface Log {
        void log(String line);
    }

    /** stock's rear camera check (1: on with the front view off, stock adds 180; 0: not; -1: can't tell), read only when needed */
    interface Rear {
        int state();
    }

    /**
     * Stock's method: void reportLocation(Location), not static, declared on the class or a
     * superclass. Null if it isn't there (then nothing is hooked).
     */
    static Method find(Class<?> source, Class<?> location) {
        for (Class<?> k = source; k != null; k = k.getSuperclass()) {
            try {
                Method m = k.getDeclaredMethod(METHOD, location);
                if (m.getReturnType() != void.class || Modifier.isStatic(m.getModifiers())) return null;
                return m;
            } catch (NoSuchMethodException e) {
                // its superclass
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    /** a - b in degrees, the smaller way round (0..180) */
    static float apart(float a, float b) {
        float d = Math.abs(a - b) % 360f;
        return Math.min(d, 360f - d);
    }

    /** what stock sends for this bearing: its own flip with the rear camera on (int degrees, + 180, % 360) */
    static float stockSends(float bearing, boolean rear) {
        return rear ? ((int) bearing + REAR_FLIP_DEG) % 360 : bearing;
    }

    static String deg(float d) {
        float r = Math.round(d * 10f) / 10f;
        return r == (int) r ? String.valueOf((int) r) : String.valueOf(r);
    }

    private final Log log;
    /** the car's heading (-1: none) and when (the caller's clock, ms) */
    private int heading = -1;
    private long headingAt;
    /** slow (the heading goes) or not, with hysteresis */
    private boolean slow = true;
    /** this session */
    private boolean firstSaid;
    private int sessionReplaced;
    private float sessionMax;
    /** since the last summary */
    private long summaryAt = Long.MIN_VALUE, logAt = Long.MIN_VALUE / 2;
    private int reports, replaced, apartCount, noStock, moving, unknownSpeed, stale, rearUnknown, skipped;
    private float maxApart;
    private boolean rearSaid;

    AaLocation(Log log) {
        this.log = log;
    }

    /** the car's heading (NAVI_GPS_CHANGED, whole degrees clockwise from north), at `now` */
    synchronized void onHeading(int degrees, long now) {
        float b = AaCompass.bearingOf(degrees);
        if (Float.isNaN(b)) return;
        heading = (int) b;
        headingAt = now;
    }

    /** a new Android Auto session: its first replacement gets a line, the speed starts as slow (as AaCompass) */
    synchronized void start() {
        firstSaid = false;
        sessionReplaced = 0;
        sessionMax = 0f;
        slow = true;
    }

    /** the session ended at `now`: the summary so far (if any reports) and a line if anything was replaced; the next summary counts from here */
    void end(long now) {
        java.util.List<String> lines = new java.util.ArrayList<String>(2);
        synchronized (this) {
            if (summaryAt != Long.MIN_VALUE) summary(now, lines, true);
            if (sessionReplaced > 0) {
                lines.add("Android Auto location: session ended, " + sessionReplaced + " bearings replaced (largest difference from stock's "
                        + deg(sessionMax) + " deg)");
            }
            sessionReplaced = 0;
            sessionMax = 0f;
        }
        for (String l : lines) log.log(l);
    }

    /**
     * Stock is about to send a location: the bearing the location should carry instead (degrees,
     * already allowing for stock's rear camera flip), or NaN to leave it as it is.
     *
     * @param hasBearing Location.hasBearing()
     * @param bearing Location.getBearing() (0 without one)
     * @param kmh the car's speed, NaN unknown
     * @param rear stock's rear camera check, asked only when the heading would go in
     */
    float bearing(boolean hasBearing, float bearing, float kmh, Rear rear, long now) {
        java.util.List<String> lines = new java.util.ArrayList<String>(2);
        float r = decide(hasBearing, bearing, kmh, rear, now, lines);
        for (String l : lines) log.log(l);
        return r;
    }

    private synchronized float decide(boolean hasBearing, float bearing, float kmh, Rear rear, long now, java.util.List<String> lines) {
        summary(now, lines, false);
        reports++;
        boolean known = kmh >= 0f && kmh <= 250f;
        if (known) {
            if (kmh <= SLOW_KMH) slow = true;
            else if (kmh > FAST_KMH) slow = false;
        }
        if (!known) {
            unknownSpeed++;
            return Float.NaN;
        }
        if (!slow) {
            moving++;
            return Float.NaN;
        }
        long age = now - headingAt;
        if (heading < 0 || age > FRESH_MS || age < 0) {
            stale++;
            return Float.NaN;
        }
        int state;
        try {
            state = rear == null ? -1 : rear.state();
        } catch (Throwable t) {
            state = -1;
        }
        if (state < 0) {
            rearUnknown++;
            if (!rearSaid) {
                rearSaid = true;
                lines.add("Android Auto location: the rear camera's state can't be read, the location's bearing stays stock");
            }
            return Float.NaN;
        }
        boolean flip = state == 1;
        float out = flip ? (heading + 360 - REAR_FLIP_DEG) % 360 : heading;
        replaced++;
        sessionReplaced++;
        String speed = Math.round(kmh) + " km/h";
        String was;
        float d;
        if (hasBearing) {
            float stock = stockSends(bearing, flip);
            d = apart(stock, heading);
            was = "stock " + deg(stock) + " deg" + (flip ? " (" + deg(bearing) + " + 180, rear camera)" : "");
        } else {
            d = 0f;
            noStock++;
            was = "stock had no bearing";
        }
        maxApart = Math.max(maxApart, d);
        sessionMax = Math.max(sessionMax, d);
        if (d > LOG_DEG) apartCount++;
        String tail = " (" + deg(d) + " deg apart, " + speed + ", heading " + (age / 100) / 10.0 + " s old"
                + (flip ? ", rear camera: " + deg(out) + " goes in, stock's 180 makes it " + heading : "") + ")";
        if (!firstSaid) {
            firstSaid = true;
            logAt = now;
            lines.add("Android Auto location: first bearing replaced this session: " + was + " -> car heading " + heading + " deg" + tail);
        } else if (d > LOG_DEG) {
            if (now - logAt >= LOG_MS) {
                logAt = now;
                lines.add("Android Auto location: " + was + " -> car heading " + heading + " deg" + tail);
            } else {
                skipped++;
            }
        }
        return out;
    }

    /** every SUMMARY_MS (or now, at the session's end): what happened since the last one */
    private void summary(long now, java.util.List<String> lines, boolean end) {
        if (summaryAt == Long.MIN_VALUE) summaryAt = now;
        if (!end && now - summaryAt < SUMMARY_MS) return;
        long ms = now - summaryAt;
        summaryAt = now;
        if (reports == 0) return;
        lines.add("Android Auto location, last " + (end ? (ms < 60000 ? ms / 1000 + " s" : (ms / 6000) / 10.0 + " min") + " (session end)" : SUMMARY_MS / 60000 + " min") + ": " + replaced + " of " + reports + " bearings replaced by the car's heading, "
                + apartCount + " more than " + deg(LOG_DEG) + " deg from stock's (largest " + deg(maxApart) + " deg), "
                + noStock + " with no stock bearing; left stock: " + moving + " moving, " + unknownSpeed + " speed unknown, "
                + stale + " no fresh heading, " + rearUnknown + " rear camera unknown"
                + (skipped > 0 ? "; " + skipped + " lines not logged" : ""));
        reports = replaced = apartCount = noStock = moving = unknownSpeed = stale = rearUnknown = skipped = 0;
        maxApart = 0f;
    }

    /**
     * Stock's rear camera check, read as stock reads it: SensorSource.mUtils, and in it the mode
     * manager (isRearViewOn()) and the PGS manager (isFrontViewOn()), found by those method
     * names (the field names may be obfuscated). Bound once per SensorSource. -1 if any of it is
     * missing; `error` says why.
     */
    static final class RearView {
        private Object boundTo, mode, pgs;
        private Method rearOn, frontOn;
        Throwable error;

        int state(Object source) {
            try {
                if (source != boundTo || rearOn == null) bind(source);
                if (!Boolean.TRUE.equals(rearOn.invoke(mode))) return 0;
                return Boolean.TRUE.equals(frontOn.invoke(pgs)) ? 0 : 1;
            } catch (Throwable t) {
                error = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
                rearOn = null;
                return -1;
            }
        }

        private void bind(Object source) throws Exception {
            boundTo = null;
            rearOn = frontOn = null;
            mode = pgs = null;
            Object utils = field(source, "mUtils");
            if (utils == null) throw new IllegalStateException("SensorSource.mUtils is null");
            for (Class<?> k = utils.getClass(); k != null && (mode == null || pgs == null); k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    f.setAccessible(true);
                    Object v = f.get(utils);
                    if (v == null) continue;
                    if (rearOn == null && (rearOn = check(v, "isRearViewOn")) != null) mode = v;
                    if (frontOn == null && (frontOn = check(v, "isFrontViewOn")) != null) pgs = v;
                }
            }
            if (rearOn == null || frontOn == null) {
                rearOn = null;
                throw new IllegalStateException("no " + (mode == null ? "isRearViewOn()" : "isFrontViewOn()") + " in SensorSource.mUtils");
            }
            boundTo = source;
        }

        private static Method check(Object v, String name) {
            try {
                Method m = v.getClass().getMethod(name);
                if (m.getReturnType() != boolean.class) return null;
                m.setAccessible(true);
                return m;
            } catch (Throwable t) {
                return null;
            }
        }

        private static Object field(Object o, String name) throws Exception {
            for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass()) {
                try {
                    Field f = k.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(o);
                } catch (NoSuchFieldException e) {
                    // its superclass
                }
            }
            throw new NoSuchFieldException("SensorSource." + name);
        }
    }
}
