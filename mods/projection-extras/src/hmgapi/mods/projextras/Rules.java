package hmgapi.mods.projextras;

import java.util.HashSet;
import java.util.Set;

/**
 * When Android Auto and CarPlay give way to each other: the timings and choices, apart from
 * the hooks, so they can be tested off the car. One instance per PhoneProjection process;
 * every call comes on its main thread.
 */
final class Rules {
    /** a switch question is answered within this, or it no longer counts */
    static final long ASK_MS = 60000;
    /** the projection button while CarPlay runs: CarPlay is asked to end at most this often */
    static final long DISCONNECT_GAP_MS = 30000;
    /** and Android Auto is tried again this often, for this long after asking */
    static final long RETRY_MS = 4000, RETRY_WINDOW_MS = 15000;
    /** the car's power (MicomPowerManager): delay mode, pre-off and off */
    static final int ACC_DELAY = 6;

    static final int TYPE_NONE = 0, TYPE_CARPLAY = 1, TYPE_ANDROID_AUTO = 2;

    private String askAddr;
    private long askAt = -1, disconnectAt = -1;
    /** phones whose Android Auto was ended on the head unit: no automatic start until their button */
    private final Set<String> aaEnded = new HashSet<String>();

    /** CarPlay started while Android Auto runs: ask, and remember for whom */
    void asked(String aaAddr, long now) {
        askAddr = aaAddr;
        askAt = now;
    }

    /** the answer is to our question: same phone, in time; it counts once */
    boolean answer(String addr, long now) {
        boolean ours = askAddr != null && askAddr.equals(addr) && now - askAt <= ASK_MS;
        if (ours || (askAt >= 0 && now - askAt > ASK_MS)) {
            askAddr = null;
            askAt = -1;
        }
        return ours;
    }

    /** CarPlay closed: an open question is moot */
    void carPlayClosed() {
        askAddr = null;
        askAt = -1;
    }

    /** the projection button wants Android Auto while CarPlay runs: ask CarPlay to end now? */
    boolean sendDisconnect(long now) {
        if (disconnectAt >= 0 && now - disconnectAt < DISCONNECT_GAP_MS) return false;
        disconnectAt = now;
        return true;
    }

    /** keep trying Android Auto while CarPlay winds down */
    boolean retry(long now) {
        return disconnectAt >= 0 && now - disconnectAt <= RETRY_WINDOW_MS;
    }

    void aaEndedOnHeadUnit(String addr) {
        if (addr != null) aaEnded.add(addr);
    }

    /** the phone's own button (a Bluetooth start) brings automatic starts back */
    void aaButton(String addr) {
        if (addr != null) aaEnded.remove(addr);
    }

    /** the car went to delay mode or off: the next drive starts fresh */
    void carOff() {
        aaEnded.clear();
    }

    /** an automatic Android Auto start: held while the car is off, or after it was ended on the head unit */
    boolean holdAutoStart(String addr, int acc) {
        return acc >= ACC_DELAY || (addr != null && aaEnded.contains(addr));
    }

    static boolean carOffStatus(int acc) {
        return acc >= ACC_DELAY;
    }

    static final String DIPO_ACTIVITY = "DipoActivity", PP_POPUP = "WirelessAlertDialogActivity";

    /** DiPO's play start opens its CarPlay screen (class name) while this is on top: held back behind PhoneProjection's popup */
    static boolean behindPopup(String starting, String top) {
        return starting != null && starting.endsWith(DIPO_ACTIVITY) && top != null && top.contains(PP_POPUP);
    }

    /**
     * The iPhone's wireless CarPlay status (DeviceWirelessCarPlayUpdate, an Iap2NotiMsg read
     * by reflection): item 0, 1 available and 0 not; -1 when it doesn't say.
     */
    static int wirelessStatus(Object msg) {
        if (msg == null) return -1;
        try {
            Object g = msg.getClass().getMethod("getItemGroup").invoke(msg);
            if (g == null) return -1;
            int n = (Integer) g.getClass().getMethod("getItemCnt").invoke(g);
            for (int k = 0; k < n; k++) {
                Object it = g.getClass().getMethod("getObjItem", int.class).invoke(g, k);
                if (it == null || (Integer) it.getClass().getMethod("getItemId").invoke(it) != 0) continue;
                int[] v = (int[]) it.getClass().getMethod("getItemIntArray").invoke(it);
                return v != null && v.length > 0 ? v[0] : -1;
            }
        } catch (Throwable t) {
            // not readable
        }
        return -1;
    }

    static final int KEYCODE_PTT = 264, ACTION_UP = 1, FLAG_CANCELED = 0x20;

    /**
     * A voice button release Android cancelled (GPM's onKeyForService): the button was never
     * let go, Android just took it back from the window on screen (a screen change, or a key
     * the car consumed while Android thought the button was down). Stock GPM takes any voice
     * button release for the end of a press and starts the car's own voice assistant
     * (isNativeVR): on the Creta it came up by itself (4 Nov 09:52:30 with the reversing
     * camera, 10 Nov 11:04:53). A real press always comes as a down first, and its own up
     * isn't cancelled.
     */
    static boolean ghostVoiceRelease(int action, int flags, int code) {
        return code == KEYCODE_PTT && action == ACTION_UP && (flags & FLAG_CANCELED) != 0;
    }

    static final int KEYCODE_TUNE_UP = 223, KEYCODE_TUNE_DOWN = 224, ACTION_DOWN = 0;
    /** the car's knob flags (KnobKeyFromMicom): count in bits 20 and up once FLAG_KNOB_COUNT_N is set */
    static final int FLAG_KNOB_1 = 0x10000, FLAG_KNOB_2 = 0x20000, FLAG_KNOB_3 = 0x40000, FLAG_KNOB_COUNT_N = 0x80000;
    static final int MAX_STEPS = 10;

    /**
     * The TUNE knob turned on Android Auto's turn (GPM's onKeyForService: action, flags,
     * keyCode, repeatCount): the volume step it stands for, +n or -n, or 0 when it isn't one.
     * Only the turn's down counts (the car sends a down and an up per turn, the knob's own
     * volume acts on the down too). n is the detents in this turn: the car's dispatcher puts
     * them in repeatCount for the knob (deviceId 8); the flags carry them as well.
     */
    static int tuneSteps(int action, int flags, int code, int repeat) {
        if (action != ACTION_DOWN) return 0;
        int dir;
        if (code == KEYCODE_TUNE_UP) dir = 1;
        else if (code == KEYCODE_TUNE_DOWN) dir = -1;
        else return 0;
        int n = repeat;
        if (n <= 0) {
            if ((flags & FLAG_KNOB_1) != 0) n = 1;
            else if ((flags & FLAG_KNOB_2) != 0) n = 2;
            else if ((flags & FLAG_KNOB_3) != 0) n = 3;
            else if ((flags & FLAG_KNOB_COUNT_N) != 0) n = (flags >>> 20) & 0xff;
        }
        if (n <= 0) n = 1;
        if (n > MAX_STEPS) n = MAX_STEPS;
        return dir * n;
    }
}
