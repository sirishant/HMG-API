package hmgapi.mods.projextras;

public final class ReopenRulesTest {
    static int fail, checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fail++;
            System.out.println("FAIL  " + what);
        }
    }

    static final String HOME = "com.android.launcher3.view.Launcher";
    static final String RADIO = "com.hkmc.av.app.radio.RadioActivity";

    /** a plain look: Android Auto available, no camera, no popup */
    static int look(ReopenRules r, String top, long now) {
        return r.look(true, false, false, top, ReopenRules.home(top), now);
    }

    /** Android Auto on screen, the car goes off at t (the car's own switch to home pauses it first) */
    static ReopenRules offWithAa(long t) {
        ReopenRules r = new ReopenRules();
        r.power(false, true, 0);   // the sticky status at the start: on
        r.screen(true, 1000);
        r.screen(false, t - 10);   // the car switches to home 10 ms before its off status arrives
        r.power(true, false, t);
        return r;
    }

    public static void main(String[] a) {
        long t = 100000;

        // the 7 Nov case: Android Auto on screen, a 58 s stop, the session stays up
        ReopenRules r = offWithAa(t);
        check(r.wasOnAtOff(), "paused by the car's own switch at car off: counts as on screen");
        check(r.look(true, false, false, HOME, true, t + 1000) == ReopenRules.NOTHING, "nothing while the car is off");
        check(r.power(true, false, t + 2000) == false, "a second off status changes nothing");
        check(r.power(false, false, t += 58000), "car on: Android Auto comes back");
        check(r.pending(), "a look is due");
        check(look(r, HOME, t + 1500) == ReopenRules.OPEN, "home screen up: open Android Auto");
        check(!r.pending(), "done after opening");
        check(look(r, HOME, t + 2500) == ReopenRules.NOTHING, "opens only once");
        check(!r.power(false, false, t + 3000), "another on status: nothing more");

        // its off status before the switch: still on screen at car off
        r = new ReopenRules();
        r.power(false, true, 0);
        r.screen(true, 1000);
        r.power(true, false, t);
        r.screen(false, t + 20);
        check(r.wasOnAtOff(), "on screen when the off status arrives");
        check(r.power(false, false, t + 30000), "comes back after car on");

        // Android Auto left more than PAUSE_MS before car off: the driver had left it
        r = new ReopenRules();
        r.power(false, true, 0);
        r.screen(true, 1000);
        r.screen(false, t - ReopenRules.PAUSE_MS - 1);
        r.power(true, false, t);
        check(!r.wasOnAtOff(), "left 3 s before car off: not on screen");
        check(!r.power(false, false, t + 30000), "nothing at car on");
        check(look(r, HOME, t + 31500) == ReopenRules.NOTHING, "no look");

        // left exactly PAUSE_MS before: still counts (the edge)
        r = new ReopenRules();
        r.power(false, true, 0);
        r.screen(true, 1000);
        r.screen(false, t - ReopenRules.PAUSE_MS);
        r.power(true, false, t);
        check(r.wasOnAtOff(), "paused exactly 3 s before car off: counts");

        // never on screen
        r = new ReopenRules();
        r.power(false, true, 0);
        r.power(true, false, t);
        check(!r.wasOnAtOff() && !r.power(false, false, t + 5000), "Android Auto never shown: nothing at car on");

        // the first status the hook sees is off: not a drive's end
        r = new ReopenRules();
        r.screen(true, 1000);
        r.power(true, true, t);
        check(!r.wasOnAtOff(), "sticky off status at the start: not known, not counted");
        check(!r.power(false, false, t + 5000), "nothing at the following car on");

        // the driver opened another screen before the first look
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        check(look(r, RADIO, t + 1500) == ReopenRules.DONE, "another screen up: left alone");
        check(r.reason().startsWith("another screen is up"), "says why: " + r.reason());
        check(look(r, HOME, t + 2500) == ReopenRules.NOTHING, "and doesn't come back to it later");

        // the rear camera at car on (reversing out): wait, then open once it's gone
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        check(r.look(true, true, false, "com.hkmc.camera.RearCamera", false, t + 1500) == ReopenRules.WAIT, "camera: wait");
        check(r.look(true, true, false, "com.hkmc.camera.RearCamera", false, t + 20000) == ReopenRules.WAIT, "camera still: wait");
        check(look(r, HOME, t + 21000) == ReopenRules.OPEN, "camera gone, home up: open");

        // a popup over home: wait
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        check(r.look(true, false, true, HOME, true, t + 1500) == ReopenRules.WAIT, "popup: wait");
        check(look(r, HOME, t + 2500) == ReopenRules.OPEN, "popup gone: open");

        // top not readable: wait
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        check(r.look(true, false, false, null, false, t + 1500) == ReopenRules.WAIT, "top not readable: wait");

        // the session ended while the car was off: wait for it to come back by itself
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        check(r.look(false, false, false, HOME, true, t + 1500) == ReopenRules.WAIT, "not available yet: wait");
        check(r.look(false, false, false, HOME, true, t + 20000) == ReopenRules.WAIT, "still connecting: wait");
        check(look(r, HOME, t + 21000) == ReopenRules.OPEN, "available again, home up: open");

        // the car's own start of the new session brought it up first
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        r.screen(true, t + 21000);
        check(look(r, HOME, t + 21500) == ReopenRules.DONE, "already on screen: nothing to do");
        check(r.reason().contains("already on screen"), "says why: " + r.reason());

        // never available within the window: give up
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        check(r.look(false, false, false, HOME, true, t + ReopenRules.WINDOW_MS) == ReopenRules.WAIT, "at the window's end: still waiting");
        check(r.look(false, false, false, HOME, true, t + ReopenRules.WINDOW_MS + 1) == ReopenRules.DONE, "after it: gives up");
        check(r.reason().contains("isn't connected"), "says why: " + r.reason());

        // camera all through the window: give up, never open over it
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        check(r.look(true, true, false, null, false, t + ReopenRules.WINDOW_MS + 1) == ReopenRules.DONE, "camera the whole minute: gives up");
        check(r.reason().contains("camera"), "says why: " + r.reason());

        // the car goes off again during the wait
        r = offWithAa(t);
        r.power(false, false, t += 60000);
        check(r.look(true, true, false, null, false, t + 1500) == ReopenRules.WAIT, "camera: wait");
        r.power(true, false, t + 2000);
        check(look(r, HOME, t + 2500) == ReopenRules.NOTHING, "car off again: the wait is dropped");

        // which power statuses count as off (16 Nov 15:45:48: a 9 s stop went 0, 2, 0)
        check(!ReopenRules.carOff(0), "on (0): on");
        check(ReopenRules.carOff(2) && ReopenRules.carOff(6) && ReopenRules.carOff(7) && ReopenRules.carOff(255), "ADM, delay, pre-off, off: off");
        r = new ReopenRules();
        r.power(ReopenRules.carOff(0), true, t += 1000);
        r.screen(true, t);
        r.power(ReopenRules.carOff(2), false, t += 1000);
        check(r.wasOnAtOff(), "short stop to ADM with Android Auto on screen: remembered");
        check(r.power(ReopenRules.carOff(0), false, t += 9000), "back on after 9 s: Android Auto comes back");
        r.screen(false, t + 1000);   // the car's own switch to home, just after car on (15:45:58)
        check(look(r, HOME, t + 1500) == ReopenRules.OPEN, "the car's home screen at car on: open Android Auto");

        // home screen check
        check(ReopenRules.home(HOME), "launcher3 is home");
        check(ReopenRules.home("com.android.launcher2.view.Launcher"), "launcher2 is home");
        check(!ReopenRules.home("com.android.launcher3x.Other") && !ReopenRules.home(null), "others aren't");
        check(ReopenRules.home("dev.ccnc.home.HomeActivity"), "ccNC Home is home");
        check(!ReopenRules.home("dev.ccnc.home.Other") && !ReopenRules.home("dev.ccnc.settings.MainActivity"), "other ccNC screens aren't");

        System.out.println((fail == 0 ? "ok    " : "FAIL  ") + "reopen at car on rules: " + (checks - fail) + "/" + checks + " checks");
        if (fail != 0) System.exit(1);
    }
}
