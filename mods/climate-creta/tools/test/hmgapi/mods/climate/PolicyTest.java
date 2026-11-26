package hmgapi.mods.climate;

import java.util.ArrayList;
import java.util.List;

/** The climate policy against a made-up car that answers presses as the climate screen does. */
public final class PolicyTest {
    /** the car: presses take effect at its next report, as the climate unit's status does */
    static final class Sim {
        int ignition = 1, belt = 0, rearLeft = 0, rearCentre = 0, rearRight = 0, on = 1, sync = 1, driverOnly = 0;
        float driver = 22f, passenger = 22f, speed = 0f;
        boolean deaf;   // presses lost (a step the car never shows)
        boolean settles;   // leaving Driver Only shows Sync, then drops it at the next report
        boolean viaBothOff;
        int syncIgnored;   // the next Sync presses the car doesn't take (the knob turned at the same moment)   // going into Driver Only shows Sync and Driver Only both off first (the Creta, 10 Nov)
        private boolean onNext;
        private boolean dropNext;
        String refuse;   // HMG-API refuses presses with this
        long ownerAt = -1;   // ccNC Climate's last press (its owner_press file), -1 none
        final List<String> presses = new ArrayList<String>();

        Policy.Car look() {
            Policy.Car c = new Policy.Car();
            c.ignition = ignition;
            c.belt = belt;
            c.rearLeft = rearLeft;
            c.rearCentre = rearCentre;
            c.rearRight = rearRight;
            c.speed = speed;
            c.on = on;
            c.sync = sync;
            c.driverOnly = driverOnly;
            c.driver = driver;
            c.passenger = passenger;
            c.ownerAt = ownerAt;
            if (dropNext) {
                dropNext = false;
                sync = 0;
            }
            if (onNext) {
                onNext = false;
                driverOnly = 1;
            }
            return c;
        }

        void press(String p) {
            presses.add(p);
            if (deaf) return;
            if ("driver_only on".equals(p)) {
                driverOnly = viaBothOff ? 0 : 1;
                onNext = viaBothOff;
                sync = 0;
            } else if ("driver_only off".equals(p)) {
                driverOnly = 0;
                sync = 1;   // the car returns to Sync
                passenger = driver;
                dropNext = settles;
            } else if ("sync on".equals(p)) {
                if (syncIgnored > 0) {
                    syncIgnored--;
                    return;
                }
                sync = 1;
                passenger = driver;
            } else if ("driver_temp up".equals(p)) {
                driver += 0.5f;
            } else if ("driver_temp down".equals(p)) {
                driver -= 0.5f;
            }
        }

        /** the passenger's knob as the Creta shows it: the new temperature first, Sync dropped a report later */
        void knobLate(float t) {
            passenger = t;
            dropNext = true;
        }

        /** the passenger's knob: Sync drops */
        void knob(float t) {
            passenger = t;
            sync = 0;
        }
    }

    static long now = 1000;
    static int fail;
    static final List<String> log = new ArrayList<String>();

    static void check(String what, String want, String got) {
        if (want.equals(got)) System.out.println("ok    " + what);
        else {
            System.out.println("FAIL  " + what + ": wanted [" + want + "], got [" + got + "]");
            fail = 1;
        }
    }

    static Policy policy() {
        log.clear();
        return new Policy(new Policy.Log() {
            @Override
            public void line(String text) {
                log.add(text);
            }
        });
    }

    /** n looks, 150 ms apart (the service's pace with the car on) */
    static void run(Policy p, Sim s, int n) {
        for (int i = 0; i < n; i++) {
            String press = p.next(s.look(), now);
            if (press != null) {
                if (s.refuse != null) {
                    s.presses.add("refused " + press);
                    p.sent(press, false, s.refuse, now);
                } else {
                    s.press(press);
                    p.sent(press, true, "ok climate " + press, now);
                }
            }
            now += 150;
        }
    }

    static String presses(Sim s) {
        String r = String.join(" | ", s.presses);
        s.presses.clear();
        return r;
    }

    static boolean logged(String part) {
        for (String l : log) if (l.contains(part)) return true;
        return false;
    }

    public static void main(String[] a) {
        // remote climate with the car off, then the car on: Driver Only
        Sim s = new Sim();
        s.ignition = 0;
        Policy p = policy();
        run(p, s, 20);
        check("remote climate, car off: nothing pressed", "", presses(s));
        s.ignition = 1;
        run(p, s, 5);
        check("car on, climate on, passenger not buckled: Driver Only", "driver_only on", presses(s));
        check("... once", "1", String.valueOf(p.stage));
        run(p, s, 20);
        check("... and not again", "", presses(s));
        // the passenger buckles up: back to Sync, Driver Only's own way
        s.belt = 1;
        run(p, s, 10);
        check("passenger buckles up: Driver Only off (the car returns to Sync)", "driver_only off", presses(s));
        check("... done for this drive", "2", String.valueOf(p.stage));
        run(p, s, 20);
        check("... nothing more", "", presses(s));
        // unbuckle and buckle again: nothing (once per drive), Driver Only isn't on
        s.belt = 0;
        run(p, s, 3);
        s.belt = 1;
        run(p, s, 5);
        check("buckling again: nothing", "", presses(s));
        // car off, then on again: a new drive
        s.ignition = 0;
        s.belt = 0;
        run(p, s, 3);
        check("car off: the next start is a new drive", "0", String.valueOf(p.stage));
        s.ignition = 1;
        run(p, s, 3);
        check("next start: Driver Only again", "driver_only on", presses(s));

        // the passenger already buckled at the start: no Driver Only
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 10);
        check("passenger buckled at the start: nothing pressed", "", presses(s));
        check("... done for this drive", "2", String.valueOf(p.stage));

        // climate off: nothing, then on during the drive: Driver Only then
        s = new Sim();
        s.on = 0;
        p = policy();
        run(p, s, 10);
        check("climate off: nothing", "", presses(s));
        s.on = 1;
        run(p, s, 3);
        check("climate on during the drive: Driver Only then", "driver_only on", presses(s));

        // a restart of the service in the same boot: no second Driver Only
        s = new Sim();
        s.driverOnly = 0;
        s.sync = 1;
        p = policy();
        p.stage = Policy.DRIVER_ONLY;   // what Main loads for the same boot id
        run(p, s, 10);
        check("restarted service, same drive: Driver Only not pressed again", "", presses(s));

        // ignition can't be read: nothing
        s = new Sim();
        s.ignition = -1;
        p = policy();
        run(p, s, 10);
        check("ignition unknown: nothing", "", presses(s));

        // HMG-API refuses (the owner hasn't allowed it yet): tried again, said once
        s = new Sim();
        s.refuse = "refused: waiting for the owner to allow climate for climate-creta (a question is on the screen)";
        p = policy();
        run(p, s, 4);
        check("refused: tried again", "refused driver_only on | refused driver_only on | refused driver_only on | refused driver_only on", presses(s));
        int said = 0;
        for (String l : log) if (l.contains("not sent")) said++;
        check("... said once", "1", String.valueOf(said));
        s.refuse = null;
        run(p, s, 2);
        check("... allowed: sent", "driver_only on", presses(s));

        // keeping Sync: the passenger's knob up two degrees
        s = new Sim();
        s.belt = 1;   // no Driver Only, so this is only about Sync
        p = policy();
        run(p, s, 5);
        presses(s);
        s.knob(24f);
        run(p, s, 40);
        check("passenger's knob: the driver steps up one at a time, then Sync",
                "driver_temp up | driver_temp up | driver_temp up | driver_temp up | sync on", presses(s));
        check("... both at 24, Sync on", "24.0 24.0 1", s.driver + " " + s.passenger + " " + s.sync);
        // down
        s.knob(23f);
        run(p, s, 30);
        check("knob down: steps down, then Sync", "driver_temp down | driver_temp down | sync on", presses(s));

        // Sync waits until the passenger side has been still for 700 ms
        s.knob(23.5f);
        p.next(s.look(), now);   // drop seen
        now += 150;
        String first = p.next(s.look(), now);
        check("one step needed: up", "driver_temp up", first);
        s.press(first);
        p.sent(first, true, "ok", now);
        now += 150;
        s.passenger = 24f;   // still turning
        String second = p.next(s.look(), now);
        check("... the passenger still turning: the step seen, the next one", "driver_temp up", second);
        s.press(second);
        p.sent(second, true, "ok", now);
        now += 150;
        check("... caught up but the passenger moved 150 ms ago: no Sync yet", "null", String.valueOf(p.next(s.look(), now)));
        presses(s);
        run(p, s, 11);
        check("... Sync once still for 1.5 s", "sync on", presses(s));

        // Sync turned off by hand: left off
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.sync = 0;   // the owner's button: no passenger change
        run(p, s, 10);
        check("Sync off by hand: nothing", "", presses(s));
        check("... said", "true", String.valueOf(logged("turned off by hand")));
        s.passenger = 25f;
        run(p, s, 10);
        check("... the passenger's knob while it's off: not followed", "", presses(s));
        s.sync = 1;
        s.passenger = s.driver;
        run(p, s, 3);
        s.knob(23f);
        run(p, s, 20);
        check("Sync on again: followed again", "driver_temp up | driver_temp up | sync on", presses(s));

        // the driver changes their own temperature while catching up: Sync (the passenger follows the driver)
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.knob(26f);
        p.next(s.look(), now);
        now += 150;
        String step = p.next(s.look(), now);
        s.press(step);
        p.sent(step, true, "ok", now);
        now += 150;
        s.driver = 21f;   // the driver turned theirs down
        check("the driver turns theirs: Sync", "sync on", String.valueOf(p.next(s.look(), now)));

        // a step the car never shows: lost after 1 s, sent again, at most 40 per change
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.knob(23f);
        s.deaf = true;
        run(p, s, 14);   // 0 to 1950 ms: the first step, then again once it's 1 s old
        check("a lost step: sent again after 1 s", "driver_temp up | driver_temp up", presses(s));
        check("... said", "true", String.valueOf(logged("counted as lost")));
        run(p, s, 300);
        check("... at most 40 steps per change", "38", String.valueOf(s.presses.size()));
        check("... then stopped, said", "true", String.valueOf(logged("didn't catch up")));
        presses(s);

        // Driver Only on: the passenger side isn't followed
        s = new Sim();
        s.belt = 0;
        p = policy();
        run(p, s, 3);
        check("Driver Only set", "driver_only on", presses(s));
        s.passenger = 25f;
        run(p, s, 10);
        check("Driver Only on: the passenger side isn't followed", "", presses(s));

        // the car settling out of Driver Only: Sync shown, then dropped 150 ms later. Not the owner:
        // Sync again, once, and kept being followed afterwards
        s = new Sim();
        s.settles = true;
        p = policy();
        run(p, s, 3);
        check("settling: Driver Only set", "driver_only on", presses(s));
        s.belt = 1;
        run(p, s, 20);
        check("... buckles up: Driver Only off, the drop, then Sync again", "driver_only off | sync on", presses(s));
        check("... said", "true", String.valueOf(logged("the car settling")));
        check("... not taken as Sync off by hand", "false", String.valueOf(logged("turned off by hand")));
        check("... Sync on", "1", String.valueOf(s.sync));
        s.knob(23f);
        run(p, s, 20);
        check("... the knob afterwards: followed", "driver_temp up | driver_temp up | sync on", presses(s));
        // a second drop just after our own Sync press goes the normal way (once per drive)
        s.sync = 0;
        run(p, s, 10);
        check("... a later drop by hand, long after our press: left off", "true", String.valueOf(logged("turned off by hand")));

        // a rear passenger counts as a passenger: Sync when they buckle up, no Driver Only if buckled at the start
        s = new Sim();
        p = policy();
        run(p, s, 3);
        check("rear: Driver Only at the start", "driver_only on", presses(s));
        s.rearRight = 1;
        run(p, s, 10);
        check("rear right buckles up: Sync", "driver_only off", presses(s));
        s = new Sim();
        s.rearCentre = 1;
        p = policy();
        run(p, s, 10);
        check("rear centre buckled at the start: nothing pressed", "", presses(s));
        check("... said", "true", String.valueOf(logged("a passenger is buckled at the start")));
        // rear belts HMG-API can't read (-1): the front passenger's decides, as before
        s = new Sim();
        s.rearLeft = s.rearCentre = s.rearRight = -1;
        p = policy();
        run(p, s, 3);
        check("rear belts unknown: Driver Only on the front passenger's alone", "driver_only on", presses(s));

        // dropping off: everyone unbuckles with the car stopped; 15 s later Driver Only, and Sync again
        // when someone buckles up
        s = new Sim();
        s.belt = 1;
        s.rearLeft = 1;
        s.speed = 40f;
        p = policy();
        run(p, s, 5);
        presses(s);
        s.belt = 0;   // the front one gets out first; the rear one still aboard
        s.speed = 0f;
        run(p, s, 120);   // 18 s
        check("drop-off: one still buckled in the back: nothing", "", presses(s));
        s.rearLeft = 0;
        run(p, s, 19);   // 2.85 s
        check("... everyone out, under 3 s: not yet", "", presses(s));
        check("... said when everyone unbuckled", "true", String.valueOf(logged("everyone has unbuckled (speed 0.0 km/h)")));
        run(p, s, 2);
        check("... 3 s: Driver Only", "driver_only on", presses(s));
        check("... said", "true", String.valueOf(logged("Driver Only until a passenger buckles up")));
        run(p, s, 200);
        check("... once", "", presses(s));
        s.rearRight = 1;
        run(p, s, 10);
        check("... someone else buckles up in the back: Sync", "driver_only off", presses(s));
        s.rearRight = 0;
        run(p, s, 101);
        check("... and gets out again: Driver Only again", "driver_only on", presses(s));

        // a belt undone on the move: not a drop-off until the car stops
        s = new Sim();
        s.belt = 1;
        s.speed = 50f;
        p = policy();
        run(p, s, 5);
        s.belt = 0;
        run(p, s, 200);   // 30 s at 50 km/h
        check("unbuckled while moving: no Driver Only", "", presses(s));
        s.speed = 0f;
        run(p, s, 19);
        check("... the car stops: not yet (3 s from the stop)", "", presses(s));
        run(p, s, 2);
        check("... 3 s after the stop: Driver Only", "driver_only on", presses(s));
        // a belt undone for a moment
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 5);
        s.belt = 0;
        run(p, s, 10);   // 1.5 s
        s.belt = 1;
        run(p, s, 200);
        check("unbuckled for 1.5 s, then buckled again: nothing", "", presses(s));
        // speed HMG-API can't read: never a drop-off
        s = new Sim();
        s.belt = 1;
        s.speed = Float.NaN;
        p = policy();
        run(p, s, 5);
        s.belt = 0;
        run(p, s, 200);
        check("speed unknown: no drop-off", "", presses(s));
        // nobody rode along this drive: unbuckled readings change nothing
        s = new Sim();
        p = policy();
        run(p, s, 3);
        presses(s);
        s.driverOnly = 0;   // the owner turns Driver Only off by hand, alone
        s.sync = 1;
        run(p, s, 200);
        check("alone, Driver Only off by hand: left off", "", presses(s));
        // Driver Only already on (the owner) when the drop-off comes: nothing pressed
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 5);
        s.belt = 0;
        s.driverOnly = 1;
        s.sync = 0;
        run(p, s, 120);
        check("drop-off with Driver Only already on: nothing pressed", "", presses(s));
        check("... stage Driver Only", "1", String.valueOf(p.stage));

        // the drop-off's Driver Only, the car passing through Sync off + Driver Only off (10 Nov,
        // 10:33:02): not the car settling after a Sync press, so no Sync again, no "by hand"
        s = new Sim();
        s.viaBothOff = true;
        s.belt = 1;
        p = policy();
        run(p, s, 5);
        presses(s);
        s.belt = 0;
        run(p, s, 101);
        check("drop-off via both off: Driver Only", "driver_only on", presses(s));
        run(p, s, 40);
        check("... and it stays (no Driver Only off after it)", "", presses(s));
        check("... Driver Only on", "1 0", s.driverOnly + " " + s.sync);
        check("... not taken for the car settling", "false", String.valueOf(logged("the car settling")));
        check("... nor Sync off by hand", "false", String.valueOf(logged("turned off by hand")));
        s.belt = 1;
        run(p, s, 10);
        check("... a passenger buckles up again: Sync", "driver_only off", presses(s));
        // the start's Driver Only the same way
        s = new Sim();
        s.viaBothOff = true;
        p = policy();
        run(p, s, 40);
        check("start's Driver Only via both off: pressed once", "driver_only on", presses(s));

        // 10 Nov 18:18:44: our Sync press after catching up doesn't take, and the passenger turns on
        // with Sync off: followed again, then Sync
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.knob(23f);
        run(p, s, 6);
        presses(s);
        s.syncIgnored = 1;
        run(p, s, 11);   // caught up, still: Sync pressed, the car doesn't take it
        check("Sync press that doesn't take", "sync on", presses(s));
        s.passenger = 21.5f;   // the passenger turns on, Sync still off
        run(p, s, 25);
        check("... the knob turned meanwhile: followed again, then Sync",
                "driver_temp down | driver_temp down | driver_temp down | sync on", presses(s));
        check("... both 21.5 and Sync on", "21.5 21.5 1", s.driver + " " + s.passenger + " " + s.sync);
        // a Sync press that doesn't take with nothing else moving: pressed once more after 1.5 s
        s.knob(22f);
        run(p, s, 4);
        presses(s);
        s.syncIgnored = 1;
        run(p, s, 25);
        check("Sync press not taken, nothing moving: once more", "sync on | sync on", presses(s));
        check("... Sync on", "1", String.valueOf(s.sync));

        // 10 Nov 18:18:56: the passenger turns 0.8 s after our Sync press: their knob, not the car
        // settling; followed, their choice kept
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.knob(22.5f);
        for (int i = 0; i < 40 && !s.presses.contains("sync on"); i++) run(p, s, 1);
        check("knob, followed, Sync", "driver_temp up | sync on", presses(s));
        run(p, s, 4);   // 0.6 s after our Sync press
        s.knobLate(23f);
        run(p, s, 20);
        check("... the knob again within the second: followed, not \"Sync again\"", "driver_temp up | sync on", presses(s));
        check("... the passenger's 23 kept", "23.0 23.0", s.driver + " " + s.passenger);
        check("... not called the car settling", "false", String.valueOf(logged("the car settling")));

        // the owner's own Sync off from the start: a knob then isn't followed (only after our press)
        s = new Sim();
        s.belt = 1;
        s.sync = 0;
        p = policy();
        run(p, s, 3);
        s.passenger = 24f;
        run(p, s, 30);
        check("Sync off from the start, the knob: left alone", "", presses(s));

        // climate off: nothing followed
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.on = 0;
        s.knob(26f);
        run(p, s, 10);
        check("climate off: nothing", "", presses(s));

        // ccNC Climate's presses are the owner's (its owner_press file read into ownerAt)
        // (a) Sync off pressed there, then its driver + a report later: left off, nothing followed
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        presses(s);
        s.sync = 0;
        s.ownerAt = now - 200;
        run(p, s, 1);
        s.driver = 22.5f;
        s.ownerAt = now - 100;
        run(p, s, 30);
        check("(a) Sync off in ccNC Climate, then its driver +: no Sync on, no steps", "", presses(s));
        check("(a) ... paused, said", "true", String.valueOf(logged("Sync turned off in ccNC Climate")));
        s.passenger = 25f;
        run(p, s, 20);
        check("(a) ... the passenger's knob while it's off: not followed", "", presses(s));
        check("(a) ... Sync still off", "0", String.valueOf(s.sync));

        // (b) Sync off in ccNC Climate within SETTLE_MS of our own Sync press: not the car settling
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.knob(22.5f);
        for (int i = 0; i < 40 && !s.presses.contains("sync on"); i++) run(p, s, 1);
        check("(b) knob followed, our Sync", "driver_temp up | sync on", presses(s));
        run(p, s, 2);   // 0.45 s after our press
        s.sync = 0;
        s.ownerAt = now - 100;
        run(p, s, 20);
        check("(b) ... Sync off in ccNC Climate 0.45 s after our press: not pressed again", "", presses(s));
        check("(b) ... not called the car settling", "false", String.valueOf(logged("the car settling")));
        check("(b) ... Sync still off", "0", String.valueOf(s.sync));

        // (c) catching up, then a press in ccNC Climate: catching up stops
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.knob(26f);
        run(p, s, 3);
        check("(c) catching up", "driver_temp up | driver_temp up | driver_temp up", presses(s));
        s.ownerAt = now - 100;
        run(p, s, 30);
        check("(c) ... a ccNC Climate press: no more steps, no Sync", "", presses(s));
        check("(c) ... said", "true", String.valueOf(logged("a press in ccNC Climate while following")));

        // (d) a ccNC Climate press older than 3 s: today's behaviour
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        s.knob(22.5f);
        for (int i = 0; i < 40 && !s.presses.contains("sync on"); i++) run(p, s, 1);
        presses(s);
        run(p, s, 2);
        s.sync = 0;
        s.ownerAt = now - Policy.OWNER_PRESS_MS - 100;
        run(p, s, 20);
        check("(d) old ccNC press, Sync drops 0.45 s after ours: the car settling, Sync again", "sync on", presses(s));
        check("(d) ... said", "true", String.valueOf(logged("the car settling")));
        s = new Sim();
        s.belt = 1;
        p = policy();
        run(p, s, 3);
        presses(s);
        s.sync = 0;
        s.ownerAt = now - Policy.OWNER_PRESS_MS - 200;
        run(p, s, 1);
        s.driver = 22.5f;
        run(p, s, 10);
        check("(d) old ccNC press, Sync drops then the driver moves: the driver chose, Sync", "sync on", presses(s));
        check("(d) ... not taken for a ccNC Sync off", "false", String.valueOf(logged("ccNC Climate")));
        System.exit(fail);
    }
}
