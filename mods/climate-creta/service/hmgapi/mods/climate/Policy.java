package hmgapi.mods.climate;

/**
 * What to press on the climate, from what the car says. Plain Java: the service feeds it
 * the car's readings a few times a second and sends what it asks for (HMG-API's climate
 * command); the host test feeds it a made-up car.
 *
 * Driver Only while nobody rides along: a passenger is anyone buckled up, front or rear (the
 * car's belt switches). On the Creta only the front passenger's reaches the head unit: the
 * rear ones read 0 with a passenger buckled in the back (10 Nov 2026, belt test), so in
 * practice the front passenger decides; the rear stay counted in case another build fills them. Once the car (the ignition) and the climate are on, Driver Only is
 * set, unless a passenger is buckled by then. Remote climate before the drive (the car off)
 * is left as it is, both sides, until the car is turned on. When a passenger buckles up
 * while Driver Only is on, the climate goes back to Sync: Driver Only off, as the climate
 * screen's button does (the car returns to Sync), and Sync pressed only if it doesn't come
 * back. Dropping everyone off: once every passenger has unbuckled and the car has stopped
 * (under STOPPED_KMH), DROP_MS from the later of the two, Driver Only again; a belt undone
 * for a moment doesn't count, nor one undone on the move until the car stops. Each change is made once per change of who's
 * aboard: the owner's own presses in between are left alone. The stage is kept with the
 * head unit's boot id (Main), so a restart of the service doesn't do it again; the car
 * turned off starts the next drive over.
 *
 * Sync kept: the passenger's knob drops Sync on this car. When Sync drops with the
 * passenger's temperature changing, the driver's temperature follows it one step at a time
 * (one step at a time in flight, a step not seen within STEP_MS counts as lost, MAX_STEPS
 * per change), and once the passenger side has been still for STILL_MS, Sync goes back on.
 * The driver changing their own temperature meanwhile ends the catching up: Sync, so the
 * passenger follows the driver. Sync turned off by hand (nothing on the passenger side
 * changes within OWNER_MS) is left off: nothing is followed until Sync is on again. Nothing
 * while the climate is off or Driver Only is on.
 *
 * Sync dropping within SETTLE_MS of our own Driver Only off or Sync press is the car settling,
 * not the owner: Sync is pressed again, once per drive (a second drop goes the normal way).
 * Seen on a US EV6 by Tilepad's author (leaving Driver Only showed Sync and dropped it 50 ms
 * later); not seen on the Creta yet, so an educated guess that it does the same.
 *
 * ccNC Climate's presses are the owner's: it writes the time of each press it sends
 * (Main reads it into Car.ownerAt). Sync dropping within OWNER_PRESS_MS of such a press is left
 * off (no settle retry, no passenger follow), a press during catching up ends it, and the
 * settle rule doesn't apply to a drop after an owner press. The Driver Only stages don't look
 * at it: a press in between is the owner's either way.
 */
final class Policy {
    interface Log {
        void line(String text);
    }

    /** one look at the car; -1 and NaN where it didn't say */
    static final class Car {
        int ignition = -1, belt = -1, rearLeft = -1, rearCentre = -1, rearRight = -1, on = -1, sync = -1, driverOnly = -1;
        float driver = Float.NaN, passenger = Float.NaN, speed = Float.NaN;
        /** when ccNC Climate last sent a press (elapsedRealtime ms), -1 none known */
        long ownerAt = -1;

        /** 1 someone buckled (front or rear), 0 nobody, -1 can't tell (the front passenger's belt unknown) */
        int aboard() {
            if (belt == 1 || rearLeft == 1 || rearCentre == 1 || rearRight == 1) return 1;
            return belt == 0 ? 0 : -1;
        }
    }

    static final int NEW = 0, DRIVER_ONLY = 1, DONE = 2;
    static final long STEP_MS = 1000, STILL_MS = 1500, OWNER_MS = 500, SETTLE_MS = 1000, DROP_MS = 3000, RETRY_MS = 1500;
    /** a ccNC Climate press counts as the owner's for this long */
    static final long OWNER_PRESS_MS = 3000;
    static final float STOPPED_KMH = 3f;
    static final int MAX_STEPS = 40;

    static final String DRIVER_ONLY_ON = "driver_only on", DRIVER_ONLY_OFF = "driver_only off", SYNC_ON = "sync on",
            UP = "driver_temp up", DOWN = "driver_temp down";

    final Log log;
    /** this drive: Driver Only still to set (NEW), set and waiting for a passenger (DRIVER_ONLY), a passenger aboard or the owner's choice (DONE) */
    int stage = NEW;
    boolean stageChanged;

    private Car last;
    private boolean aboardWas, syncWanted, settled;
    // dropping off: someone rode along this drive; when everyone unbuckled; the car stopped since
    private boolean riders;
    private long emptyAt = -1, stoppedAt = -1;
    // keeping Sync
    private boolean paused, catching;
    private float target;
    private long passengerAt, dropAt = -1, offAt = -STEP_MS, catchStartedAt = -1;
    // our last Driver Only off or Sync press (the car settling after it), our last Driver Only on
    private long syncPressAt = -SETTLE_MS, onAt = -SETTLE_MS;
    // our Sync press after catching up, until the car shows Sync: a knob turned meanwhile is
    // followed again, and a press that didn't take is sent once more (10 Nov 18:18:44)
    private boolean awaitingSync, retried;
    private int steps;
    private String inFlight;
    private long inFlightAt;
    private String lastRefusal;

    Policy(Log log) {
        this.log = log;
    }

    private void stage(int s, String why) {
        if (stage == s) return;
        stage = s;
        stageChanged = true;
        log.line(why);
    }

    private void stopCatching() {
        catching = false;
        inFlight = null;
        dropAt = -1;
    }

    /** the owner pressed something in ccNC Climate within OWNER_PRESS_MS */
    static boolean owner(Car c, long now) {
        return c.ownerAt >= 0 && now - c.ownerAt < OWNER_PRESS_MS;
    }

    static boolean same(float a, float b) {
        return Math.abs(a - b) < 0.01f;
    }

    /** the press to send now, or null */
    String next(Car c, long now) {
        try {
            return decide(c, now);
        } finally {
            last = c;
        }
    }

    private String decide(Car c, long now) {
        if (c.ignition != 1) {
            if (c.ignition == 0 && stage != NEW) stage(NEW, "Climate: the car is off; Driver Only again at the next start");
            aboardWas = false;
            syncWanted = false;
            settled = false;
            riders = false;
            emptyAt = -1;
            stopCatching();
            return null;
        }
        if (c.on != 1) {
            stopCatching();
            return null;
        }
        int aboard = c.aboard();
        if (aboard == 1) riders = true;
        // Driver Only at the start, unless a passenger is already buckled
        if (stage == NEW) {
            if (aboard < 0 || c.driverOnly < 0) return null;   // can't tell yet
            if (aboard == 1) {
                stage(DONE, "Climate: a passenger is buckled at the start; Driver Only not set");
            } else if (c.driverOnly == 1) {
                stage(DRIVER_ONLY, "Climate: Driver Only is already on");
            } else {
                return DRIVER_ONLY_ON;
            }
        }
        // a passenger buckles up with Driver Only on (or Driver Only was ours): Sync, once.
        // As the climate screen does it: Driver Only off brings Sync back; Sync pressed only if it doesn't
        if (aboard == 1 && (!aboardWas && c.driverOnly == 1 || stage == DRIVER_ONLY)) syncWanted = true;
        if (aboard >= 0) aboardWas = aboard == 1;
        if (syncWanted) {
            if (c.driverOnly == 0 && c.sync == 1) {
                syncWanted = false;
                if (stage == DRIVER_ONLY) stage(DONE, "Climate: a passenger buckled up; Sync while someone rides along");
            } else if (c.driverOnly == 1) {
                return now - offAt >= STEP_MS ? DRIVER_ONLY_OFF : null;
            } else if (c.driverOnly == 0 && c.sync == 0) {
                return now - offAt >= STEP_MS ? SYNC_ON : null;   // Driver Only off didn't bring Sync back
            } else {
                return null;
            }
        }
        String drop = dropOff(c, aboard, now);
        if (drop != null) return drop;
        return keepSync(c, now);
    }

    /** everyone who rode along has unbuckled with the car stopped, for DROP_MS: Driver Only again */
    private String dropOff(Car c, int aboard, long now) {
        if (stage != DONE || !riders || aboard != 0) {
            emptyAt = -1;
            return null;
        }
        if (emptyAt < 0) {
            emptyAt = now;
            stoppedAt = -1;
            log.line("Climate: everyone has unbuckled (speed " + (Float.isNaN(c.speed) ? "-" : String.valueOf(c.speed))
                    + " km/h); Driver Only after " + DROP_MS / 1000 + " s if nobody buckles up and the car has stopped");
        }
        if (stoppedAt < 0 && !Float.isNaN(c.speed) && c.speed < STOPPED_KMH) stoppedAt = now;
        if (stoppedAt < 0 || now - stoppedAt < DROP_MS) return null;
        if (c.driverOnly == 1) {   // already on (the owner's press)
            riders = false;
            emptyAt = -1;
            stage(DRIVER_ONLY, "Climate: everyone has unbuckled and Driver Only is already on");
            return null;
        }
        if (c.driverOnly != 0) return null;
        return now - offAt >= STEP_MS ? DRIVER_ONLY_ON : null;
    }

    private String keepSync(Car c, long now) {
        Car p = last;
        if (c.driverOnly != 0 || c.sync < 0 || Float.isNaN(c.driver) || Float.isNaN(c.passenger)
                || p == null || p.on != 1 || p.driverOnly != 0 || p.sync < 0 || Float.isNaN(p.driver) || Float.isNaN(p.passenger)) {
            stopCatching();
            return null;
        }
        if (c.sync == 1) {
            if (paused) log.line("Climate: Sync is on again; following the passenger's knob again");
            paused = false;
            awaitingSync = false;
            stopCatching();
            return null;
        }
        boolean passengerMoved = !same(c.passenger, p.passenger), driverMoved = !same(c.driver, p.driver);
        if (p.sync == 1 && !paused && now - onAt < SETTLE_MS) {
            // our own Driver Only on: the car drops Sync on its way there (both off for a moment)
            stopCatching();
            return null;
        }
        // Sync turned off in ccNC Climate: the owner's choice, neither the car settling nor the passenger's knob
        if (p.sync == 1 && c.sync == 0 && owner(c, now)) {
            stopCatching();
            dropAt = -1;
            paused = true;
            log.line("Climate: Sync turned off in ccNC Climate; not following until it's on again");
            return null;
        }
        // a ccNC Climate press while catching up or waiting for our Sync: the owner is choosing temperatures
        if ((catching || awaitingSync) && owner(c, now) && c.ownerAt > catchStartedAt) {
            stopCatching();
            awaitingSync = false;
            paused = c.sync == 0;
            log.line("Climate: a press in ccNC Climate while following the passenger; left to the owner until Sync is on again");
            return null;
        }
        // the car settling: Sync shown and dropped with nobody touching a temperature (a knob
        // turned within the second is the passenger, 10 Nov 18:18:56), and no owner press after ours
        if (p.sync == 1 && !paused && now - syncPressAt < SETTLE_MS && !settled && !passengerMoved
                && same(c.driver, c.passenger) && !(c.ownerAt >= 0 && c.ownerAt > syncPressAt)) {
            settled = true;
            syncWanted = true;
            stopCatching();
            log.line("Climate: Sync dropped " + (now - syncPressAt) + " ms after our press: the car settling, not the owner; Sync again");
            return null;
        }
        if (p.sync == 1 && !paused) {   // Sync just dropped
            awaitingSync = false;
            if (passengerMoved || !same(c.driver, c.passenger)) startCatching(c, now);
            else dropAt = now;
        }
        if (paused) return null;
        if (awaitingSync && !catching) {
            if (passengerMoved || !same(c.driver, c.passenger)) {
                // our Sync press didn't take and the passenger turned on: follow again
                awaitingSync = false;
                startCatching(c, now);
            } else if (now - syncPressAt >= RETRY_MS) {
                awaitingSync = false;
                if (!retried) {
                    retried = true;
                    log.line("Climate: Sync didn't come on after our press; pressing it again");
                    return SYNC_ON;
                }
                log.line("Climate: Sync still off after pressing it twice; left as it is");
            } else {
                return null;
            }
        }
        if (!catching) {
            if (dropAt < 0) return null;
            if (passengerMoved || !same(c.driver, c.passenger)) {
                startCatching(c, now);
            } else if (now - dropAt >= OWNER_MS) {
                dropAt = -1;
                paused = true;
                log.line("Climate: Sync was turned off by hand; not following until it's on again");
                return null;
            } else {
                return null;
            }
        }
        if (passengerMoved) {
            target = c.passenger;
            passengerAt = now;
            steps = 0;
        }
        if (inFlight != null) {
            if (driverMoved) {
                boolean ours = UP.equals(inFlight) ? c.driver > p.driver : c.driver < p.driver;
                inFlight = null;
                if (!ours) return driverChose();
            } else if (now - inFlightAt >= STEP_MS) {
                log.line("Climate: a temperature step wasn't seen within " + STEP_MS + " ms; counted as lost");
                inFlight = null;
            } else {
                return null;
            }
        } else if (driverMoved && !passengerMoved) {
            return driverChose();
        }
        if (same(c.driver, target)) return now - passengerAt >= STILL_MS ? SYNC_ON : null;
        if (steps >= MAX_STEPS) {
            log.line("Climate: the driver's temperature didn't catch up in " + MAX_STEPS + " steps; stopped");
            stopCatching();
            return null;
        }
        return c.driver < target ? UP : DOWN;
    }

    private void startCatching(Car c, long now) {
        catching = true;
        catchStartedAt = now;
        dropAt = -1;
        target = c.passenger;
        passengerAt = now;
        steps = 0;
        inFlight = null;
        log.line("Climate: the passenger's knob dropped Sync; the driver's temperature follows to " + c.passenger);
    }

    private String driverChose() {
        stopCatching();
        log.line("Climate: the driver changed their temperature; Sync, so the passenger follows the driver");
        return SYNC_ON;
    }

    /** what came of a press: ok, or the refusal */
    void sent(String press, boolean ok, String answer, long now) {
        if (!ok) {
            if (!answer.equals(lastRefusal)) log.line("Climate: " + press + " not sent: " + answer);
            lastRefusal = answer;
            return;
        }
        lastRefusal = null;
        if (UP.equals(press) || DOWN.equals(press)) {
            inFlight = press;
            inFlightAt = now;
            steps++;
            return;
        }
        log.line("Climate: " + press);
        if (DRIVER_ONLY_ON.equals(press)) {
            offAt = now;
            onAt = now;
            boolean dropped = riders;
            riders = false;
            emptyAt = -1;
            stage(DRIVER_ONLY, dropped ? "Climate: everyone has unbuckled with the car stopped; Driver Only until a passenger buckles up"
                    : "Climate: Driver Only for this drive; Sync when a passenger buckles up");
        } else if (DRIVER_ONLY_OFF.equals(press) || SYNC_ON.equals(press)) {
            offAt = now;   // the car's status follows; the next press waits for it
            syncPressAt = now;
            if (SYNC_ON.equals(press)) {
                if (!awaitingSync && catching) retried = false;
                awaitingSync = catching || awaitingSync;
                stopCatching();
            }
        }
    }
}
