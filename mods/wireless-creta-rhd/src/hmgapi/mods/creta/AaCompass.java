package hmgapi.mods.creta;

/*
 * Android Auto car compass. Ported from lemoyneiv's wireless fork (lemoyneiv/hmgapi-wireless-cp-aa,
 * commit 5997f7e, 28 Nov 2026, AaCompass.java, AGPL-3.0): the compass sensor offered to Android
 * Auto, the bearing in millionths of a degree, and the per-session sender (a warm-up, then about
 * once a second, at once on a change). Changed for the Creta: the heading comes from the car's
 * NAVI_GPS_CHANGED broadcast (already clockwise from north, no mirroring), always on, a stale
 * heading isn't sent, every native call is made under the session lock (so none runs after the
 * session ended), and the log says what was sent. 1.4.2: sent only while the car is slow (see
 * PAUSE_KMH), and the log follows the car's heading (changes, TYPE and HDOP, a heading that stops
 * changing while moving) to tell on the next drive whether the car's bearing can go wrong.
 */

/**
 * The car's heading for Android Auto (sensor type 2, SENSOR_COMPASS), so Google Maps knows
 * which way the car faces while parked or pulling out instead of guessing from a still GPS.
 *
 * The heading: com.hkmc.telematics.gis.action.NAVI_GPS_CHANGED, int extra
 * com.hkmc.telematics.gis.extra.HEADING, whole degrees clockwise from north, about once a
 * second, also parked and during Android Auto. (The cluster's compass field is the mirror of it,
 * CretaRhd.clusterDeg; Android Auto's bearing is clockwise from north like the broadcast, so it
 * goes as it is.)
 *
 * The sensor is offered through HMG-API's projection settings (mod.json "projection"
 * aa_sensors add 2), so HMG-API's one hook on SensorSource.init writes the sensor list for every
 * mod (the EV routing mod's 23, 6, 5, 26 too): the stock list with 2 added once, as upstream
 * adds it. Like upstream, the sensor is offered at every session start and nothing is sent
 * until a heading is known. No Android here, for the host test: CretaMod hooks GPM and hands
 * the heading and the native call in.
 */
final class AaCompass {
    static final int SENSOR_COMPASS = 2;
    /** upstream's timings: the first two sends 250 ms apart, then once a second (Maps drops a reading after ~1.5 s) */
    static final long WARMUP_MS = 250, REPEAT_MS = 1000;
    /** a heading older than this isn't sent (the broadcast comes about once a second) */
    static final long STALE_MS = 30000;
    /** a summary line this often while a session runs */
    static final long SUMMARY_MS = 300000;
    /**
     * Sent only while the car is slow: paused above 15 km/h, sending again at 10 km/h or less (in
     * between it stays as it was). The compass is for parked and pulling out; once the car moves,
     * the phone's GPS course is good and Maps drops the last reading after ~1.5 s. The owner saw
     * the heading right, then wrong after a turn (29 Nov, no log of it): a car heading that lags
     * or stops while moving can only make Maps worse there. Speed unknown: sent as in 1.4.1.
     */
    static final float PAUSE_KMH = 15f, RESUME_KMH = 10f;
    /** the speed read at most this often (the telematics CAN service, a binder call) */
    static final long SPEED_READ_MS = 500;
    /** a change of the car's heading this big, or of its TYPE, is logged during a session, at most this often */
    static final int LOG_DEG = 5;
    static final long LOG_MS = 1000;
    /** logged once a session: the car's heading unchanged this long, all of it at FROZEN_KMH or more */
    static final long FROZEN_MS = 60000;
    static final float FROZEN_KMH = 20f;

    private AaCompass() {}

    /** SensorSource.nativeReportCompassData(bearingE6, false, 0, false, 0): its return (0 accepted) */
    interface Sink {
        int send(int bearingE6) throws Exception;
    }

    interface Log {
        void log(String line);

        void error(String what, Throwable t);
    }

    /** the car's speed in km/h, NaN when it can't be read */
    interface Speed {
        float kmh();
    }

    /** the smaller angle between two bearings, in millionths of a degree */
    static int apartE6(int a, int b) {
        int d = Math.abs(a - b) % 360000000;
        return Math.min(d, 360000000 - d);
    }

    static String kmh(float v) {
        return v >= 0f ? Math.round(v) + " km/h" : "speed unknown";
    }

    /** NAVI_GPS_CHANGED's heading (whole degrees clockwise from north, 0-360) as a bearing, or NaN */
    static float bearingOf(int heading) {
        if (heading < 0 || heading > 360) return Float.NaN;
        return heading == 360 ? 0f : heading;
    }

    /** clockwise degrees -> Android Auto's bearing_e6 in [0, 359999999], or -1 (upstream's toBearingE6) */
    static int toBearingE6(float deg) {
        if (Float.isNaN(deg) || Float.isInfinite(deg)) return -1;
        double norm = ((deg % 360.0d) + 360.0d) % 360.0d;
        long e6 = Math.round(norm * 1000000.0d);
        if (e6 < 0L || e6 >= 360000000L) e6 = 0L;
        return (int) e6;
    }

    static String deg(int e6) {
        return e6 % 1000000 == 0 ? String.valueOf(e6 / 1000000) : String.valueOf(e6 / 1000000.0f);
    }

    static String age(long ms) {
        return ms < 0 ? "?" : (ms / 100) / 10.0 + " s";
    }

    /**
     * One per GPM process: the latest heading, and a sender thread while an Android Auto session
     * runs (upstream's Coordinator). Times are System.nanoTime in ms unless a clock is given.
     */
    static final class Coordinator {
        interface Clock {
            long ms();
        }

        private final Object lock = new Object();
        private final long warmupMs, repeatMs, staleMs, summaryMs;
        private final Log log;
        private final Clock clock;

        private int bearingE6 = -1, bearingSeq;
        private long bearingAt;
        /** when the heading's value last changed; NAVI_GPS_CHANGED's TYPE and HDOP with it (-1: none) */
        private long changedAt;
        private int headingType = -1, headingHdop = -1;
        /** the heading change log: the last heading logged and its type, when */
        private int loggedE6 = -1, loggedType = -1;
        private long loggedAt;
        /** the car's speed: where from, the last read and when (the sender's thread only) */
        private Speed speed;
        private volatile float lastKmh = Float.NaN;
        private long speedAt;
        private boolean speedRead;
        /** test timings (the constants otherwise) */
        long logMs = LOG_MS, frozenMs = FROZEN_MS, speedReadMs = SPEED_READ_MS;
        private Sink sink;
        private long sessionGen;
        private Thread worker;

        Coordinator(Log log) {
            this(log, WARMUP_MS, REPEAT_MS, STALE_MS, SUMMARY_MS, null);
        }

        Coordinator(Log log, long warmupMs, long repeatMs, long staleMs, long summaryMs, Clock clock) {
            this.log = log;
            this.warmupMs = Math.max(1L, warmupMs);
            this.repeatMs = Math.max(1L, repeatMs);
            this.staleMs = staleMs;
            this.summaryMs = summaryMs;
            this.clock = clock;
        }

        long now() {
            return clock != null ? clock.ms() : System.nanoTime() / 1000000L;
        }

        /** where the car's speed comes from (none: unknown, sent at every speed as in 1.4.1) */
        void setSpeed(Speed s) {
            synchronized (lock) {
                speed = s;
            }
        }

        /** a new heading from the car (clockwise degrees) */
        void onHeading(float deg) {
            onHeading(deg, -1, -1);
        }

        /**
         * A new heading from the car (clockwise degrees), with NAVI_GPS_CHANGED's TYPE and HDOP
         * (-1: not there). During a session a change of LOG_DEG or more, or of TYPE, is logged at
         * most once per logMs, with the speed the sender read last.
         */
        void onHeading(float deg, int type, int hdop) {
            int e6 = toBearingE6(deg);
            if (e6 < 0) return;
            String line = null;
            synchronized (lock) {
                long n = now();
                bearingAt = n;
                if (e6 != bearingE6) {
                    bearingE6 = e6;
                    bearingSeq++;
                    changedAt = n;
                }
                headingType = type;
                headingHdop = hdop;
                if (sink != null) {
                    if (loggedE6 < 0) {
                        loggedE6 = e6;
                        loggedType = type;
                    } else if ((apartE6(loggedE6, e6) >= LOG_DEG * 1000000 || type != loggedType) && n - loggedAt >= logMs) {
                        line = "Android Auto compass: car heading " + deg(loggedE6) + " -> " + deg(e6) + " deg (type " + type
                                + ", hdop " + hdop + ", " + kmh(lastKmh) + ")";
                        loggedE6 = e6;
                        loggedType = type;
                        loggedAt = n;
                    }
                }
                lock.notifyAll();
            }
            if (line != null) log.log(line);
        }

        int cachedBearingE6() {
            synchronized (lock) {
                return bearingE6;
            }
        }

        boolean active() {
            synchronized (lock) {
                return sink != null && worker != null && worker.isAlive();
            }
        }

        /** Android Auto's sensor service registered (SensorSource.init true): send to it until stop */
        void start(Sink s) {
            if (s == null) return;
            final long gen;
            Thread t;
            int e6;
            long ageMs;
            int type, hdop;
            boolean hasSpeed;
            synchronized (lock) {
                hasSpeed = speed != null;
                gen = ++sessionGen;
                sink = s;
                e6 = bearingE6;
                ageMs = e6 < 0 ? -1 : now() - bearingAt;
                type = headingType;
                hdop = headingHdop;
                loggedE6 = e6;
                loggedType = type;
                loggedAt = 0;
                t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            loop(gen);
                        } catch (Throwable x) {
                            log.error("Android Auto compass: sender", x);
                        }
                    }
                }, "hmgapi-aa-compass");
                t.setDaemon(true);
                worker = t;
                lock.notifyAll();
            }
            log.log("Android Auto compass: session start, compass offered; " + (e6 < 0
                    ? "no heading from the car yet, nothing sent until one comes"
                    : "car heading " + deg(e6) + " deg (" + age(ageMs) + " old, type " + type + ", hdop " + hdop + ")")
                    + (!hasSpeed ? "; no car speed, sent at every speed" : "; paused above " + Math.round(PAUSE_KMH) + " km/h"));
            t.start();
        }

        /** the session ended (destroy or onDisconnected): nothing more goes to its sensor service */
        void stop() {
            synchronized (lock) {
                if (sink == null) return;
                sessionGen++;
                sink = null;
                worker = null;
                lock.notifyAll();
            }
        }

        /** the car's speed for the sender, read at most every speedReadMs; NaN unknown. Outside the lock (a binder call). */
        private float speedNow() {
            Speed s;
            synchronized (lock) {
                s = speed;
            }
            if (s == null) return Float.NaN;
            long n = now();
            if (speedRead && n - speedAt < speedReadMs) return lastKmh;
            speedRead = true;
            speedAt = n;
            float v;
            try {
                v = s.kmh();
            } catch (Throwable t) {
                v = Float.NaN;
            }
            if (!(v >= 0f && v <= 250f)) v = Float.NaN;
            lastKmh = v;
            return v;
        }

        private void loop(long gen) {
            int lastSeq = -1, sent = 0, sentSum = 0, refused = 0, refusedSum = 0, lastE6 = -1, lastRc = 0, pauses = 0;
            long lastAt = 0, summaryAt = now(), fastSince = -1;
            boolean firstSaid = false, refusedSaid = false, errorSaid = false, stale = false, paused = false, frozenSaid = false;
            while (true) {
                float v = speedNow();
                synchronized (lock) {
                    if (sessionGen != gen || sink == null) break;
                    long n = now();
                    boolean known = v >= 0f;
                    // slow only: paused above PAUSE_KMH, again at RESUME_KMH or less, and when the speed goes unknown
                    if (paused && (!known || v <= RESUME_KMH)) {
                        paused = false;
                        lastSeq = -1;   // the heading goes out at once
                        log.log("Android Auto compass: " + (known ? "slow again (" + kmh(v) + ")" : "car speed unknown") + ", sending the car's heading");
                    } else if (!paused && known && v > PAUSE_KMH) {
                        paused = true;
                        pauses++;
                        log.log("Android Auto compass: moving (" + kmh(v) + "), paused: Maps goes by the phone's course");
                    }
                    // does the car's heading stop changing while moving? (logged only; nothing is sent then anyway)
                    if (known && v >= FROZEN_KMH) {
                        if (fastSince < 0) fastSince = n;
                    } else {
                        fastSince = -1;
                    }
                    if (!frozenSaid && fastSince >= 0 && bearingE6 >= 0 && (staleMs <= 0 || n - bearingAt <= staleMs)
                            && n - Math.max(fastSince, changedAt) >= frozenMs) {
                        frozenSaid = true;
                        log.log("Android Auto compass: car heading " + deg(bearingE6) + " deg unchanged for " + (n - Math.max(fastSince, changedAt)) / 1000
                                + " s while moving (" + kmh(v) + ", type " + headingType + ", hdop " + headingHdop
                                + ", the last broadcast " + age(n - bearingAt) + " ago); once a session (a straight road can do it too)");
                    }
                    if (summaryMs > 0 && n - summaryAt >= summaryMs) {
                        log.log("Android Auto compass: " + sentSum + " sent in the last " + (summaryMs / 60000) + " min"
                                + (refusedSum > 0 ? ", " + refusedSum + " not accepted (last rc " + lastRc + ")" : "")
                                + (lastE6 >= 0 ? ", last " + deg(lastE6) + " deg" : "")
                                + (bearingE6 >= 0 ? ", heading " + deg(bearingE6) + " deg, " + age(n - bearingAt) + " old" : ", no heading yet")
                                + ", " + kmh(v) + (paused ? ", paused (moving)" : ""));
                        summaryAt = n;
                        sentSum = 0;
                        refusedSum = 0;
                    }
                    if (bearingE6 < 0) {
                        waitQuietly(repeatMs);
                        continue;
                    }
                    long ageMs = n - bearingAt;
                    if (staleMs > 0 && ageMs > staleMs) {
                        if (!stale) {
                            stale = true;
                            log.log("Android Auto compass: car heading " + age(ageMs) + " old, nothing sent until a new one");
                        }
                        waitQuietly(repeatMs);
                        continue;
                    }
                    if (stale) {
                        stale = false;
                        log.log("Android Auto compass: car heading back (" + deg(bearingE6) + " deg), sending again");
                    }
                    if (paused) {
                        waitQuietly(repeatMs);
                        continue;
                    }
                    long interval = sent < 2 ? warmupMs : repeatMs;
                    boolean changed = bearingSeq != lastSeq;
                    long since = n - lastAt;
                    if (!changed && sent > 0 && since < interval) {
                        waitQuietly(interval - since);
                        continue;
                    }
                    int e6 = bearingE6;
                    try {
                        int rc = sink.send(e6);   // under the lock: stop() can't return while a call is on its way
                        sent++;
                        sentSum++;
                        lastE6 = e6;
                        if (rc != 0) {
                            refused++;
                            refusedSum++;
                            lastRc = rc;
                            if (!refusedSaid) {
                                refusedSaid = true;
                                log.log("Android Auto compass: the library didn't accept a heading (rc " + rc + "); counted in the summaries");
                            }
                        }
                        if (!firstSaid) {
                            firstSaid = true;
                            log.log("Android Auto compass: first heading sent: " + deg(e6) + " deg (car heading " + age(ageMs) + " old), rc " + rc);
                        }
                    } catch (Throwable t) {
                        if (!errorSaid) {
                            errorSaid = true;
                            log.error("Android Auto compass: send", t);
                        }
                    }
                    lastSeq = bearingSeq;
                    lastAt = now();
                }
            }
            log.log("Android Auto compass: session ended, " + sent + " sent" + (refused > 0 ? ", " + refused + " not accepted" : "")
                    + (pauses > 0 ? ", paused " + pauses + " times while moving" : ""));
        }

        private void waitQuietly(long ms) {
            if (ms <= 0L) return;
            try {
                lock.wait(ms);
            } catch (InterruptedException e) {
                // nobody interrupts this thread; keeping the flag would make every later wait return at once
            }
        }
    }
}
