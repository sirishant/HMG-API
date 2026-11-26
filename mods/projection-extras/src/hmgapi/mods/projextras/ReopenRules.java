package hmgapi.mods.projextras;

/**
 * When to bring Android Auto's screen back after the car comes on again (AaReopen has the car's
 * side; this is only the timing and the choices, so the host tests can run it).
 *
 * On the Creta, a short stop (the car off and on within a minute or so, 7 Nov: 58 s and 83 s)
 * keeps the wireless Android Auto session up, but the car switches to its home screen at car off
 * and stays there when it comes on, with Android Auto connected behind it. Android Auto comes
 * back here only if it was on screen when the car went off:
 *  - on screen at car off: its screen was up, or it went away at most PAUSE_MS before the car's
 *    off status arrived (the car's own switch to home at car off can come first);
 *  - after car on, one look a second until it's done, for at most WINDOW_MS:
 *    - Android Auto on screen already (the driver, or the car's own start of a new session): done;
 *    - the rear camera, a popup, the screen not readable yet, or Android Auto not available yet
 *      (a session that ended while the car was off comes back by itself in about 20 s): wait;
 *    - the car's home screen with Android Auto available: open it;
 *    - any other screen: the driver chose it, so nothing happens.
 * The car's off status seen first (the sticky one when the hook starts) never counts as a
 * drive's end: whether Android Auto was on screen then isn't known.
 */
final class ReopenRules {
    static final long PAUSE_MS = 3000;
    static final long FIRST_LOOK_MS = 1500, LOOK_MS = 1000;
    static final long WINDOW_MS = 60000;

    static final int NOTHING = 0, WAIT = 1, OPEN = 2, DONE = 3;

    /** the car's power status (MicomPowerConstants.AccStatus): 0 on, 2 ADM, 6 delay mode, 7 about to go off, 255 off */
    static final int ACC_ON = 0;

    /**
     * Off for Android Auto's return: anything but on. A short stop can end in ADM (2, the
     * ignition off with the screen still up): 16 Nov 15:45:48 a 9 s stop went 0, 2, 0, and the
     * car switched to its home screen as it came on (15:45:58). Longer stops go on to 6 and 7.
     * (The Bluetooth watchdog keeps its own, later, car off: Rules.carOffStatus.)
     */
    static boolean carOff(int acc) {
        return acc != ACC_ON;
    }

    /** the car's home screen (Launcher_WP3; DiPO's own check also accepts launcher2; ccNC Home when the owner chose it as Home) */
    static boolean home(String top) {
        return top != null && (top.startsWith("com.android.launcher3.") || top.startsWith("com.android.launcher2.")
                || top.equals("dev.ccnc.home.HomeActivity"));
    }

    private boolean off, wasOn, pending, onScreen;
    private long pausedAt = -1, onAt;
    private String reason;

    /** Android Auto's screen came up (true) or went away (false) */
    void screen(boolean up, long now) {
        onScreen = up;
        if (!up) pausedAt = now;
    }

    boolean onScreen() {
        return onScreen;
    }

    /**
     * The car's power status: off (delay mode, about to go off, or off) or on. first: the
     * status the hook found when it started (the sticky broadcast). True when the car has just
     * come on and Android Auto should come back: look() decides when.
     */
    boolean power(boolean carOff, boolean first, long now) {
        if (carOff) {
            if (!off) {
                off = true;
                pending = false;
                wasOn = !first && (onScreen || (pausedAt >= 0 && now - pausedAt <= PAUSE_MS));
            }
            return false;
        }
        if (!off) return false;
        off = false;
        if (!wasOn) return false;
        wasOn = false;
        pending = true;
        onAt = now;
        return true;
    }

    /** whether Android Auto counted as on screen at the last car off (for the log) */
    boolean wasOnAtOff() {
        return wasOn;
    }

    boolean pending() {
        return pending;
    }

    /** why the last look ended without opening (for the log) */
    String reason() {
        return reason;
    }

    /**
     * One look after the car came on. available: the car's Android Auto mode is available (GPM
     * says so once its video is up); camera, popup: the rear camera or a popup is showing; top:
     * the activity on top (null: not readable); home: it's the car's home screen.
     */
    int look(boolean available, boolean camera, boolean popup, String top, boolean home, long now) {
        if (!pending) return NOTHING;
        if (off) return done("the car went off again");
        if (onScreen) return done("Android Auto is already on screen");
        boolean late = now - onAt > WINDOW_MS;
        if (camera || popup || top == null || !available) {
            if (!late) return WAIT;
            if (!available) return done("Android Auto isn't connected");
            return done(camera ? "the camera is still showing" : popup ? "a popup is still showing" : "the screen isn't readable");
        }
        if (!home) return done("another screen is up (" + top + ")");
        pending = false;
        reason = null;
        return OPEN;
    }

    private int done(String why) {
        pending = false;
        reason = why;
        return DONE;
    }
}
