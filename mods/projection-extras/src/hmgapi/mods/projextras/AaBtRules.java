package hmgapi.mods.projextras;

/**
 * Bluetooth around wireless Android Auto, apart from the hooks so they can be tested off the
 * car (ideas from Enhanced Phone Projection 2.2, NEMESIS store: its NemHf and its Bluetooth
 * app's media reconnect; our own code):
 *  - handsfree top-up: Android Auto came up but the phone's handsfree didn't: connect only
 *    handsfree, once per session, HFP_WAIT_MS after Android Auto came up (calls then ring in
 *    the car);
 *  - media back: Android Auto ended while the car stays on and its phone is still on Bluetooth
 *    with handsfree but not media: connect only media, after MEDIA_WAIT_MS (a dropped session
 *    usually comes back by then) and then every MEDIA_EVERY_MS, at most MEDIA_TRIES times;
 *    stops as soon as Android Auto is up again or media is there.
 * The Android Auto reading (Broadcom's connectivity status 1, the one GPM sets) isn't proven
 * on this car: nothing happens until it has read "up" once since the car came on, so a reading
 * that never works leaves Bluetooth alone.
 */
final class AaBtRules {
    static final long HFP_WAIT_MS = 5000, MEDIA_WAIT_MS = 20000, MEDIA_EVERY_MS = 4000;
    static final int MEDIA_TRIES = 4;
    /** tick() results */
    static final int NONE = 0, HFP_CONNECT = 1, MEDIA_CONNECT = 2;

    private boolean carOff, seenUp, up, hfpDone;
    private long upAt, mediaDue = -1;
    private int mediaTries;
    private String phone;
    /** for the log: what the last tick changed ("" if nothing) */
    String event = "";

    void carOff() {
        carOff = true;
        seenUp = up = hfpDone = false;
        mediaDue = -1;
        phone = null;
    }

    void carOn() {
        carOff = false;
    }

    boolean isUp() {
        return up;
    }

    /** the phone a result is for */
    String phone() {
        return phone;
    }

    int mediaTries() {
        return mediaTries;
    }

    /**
     * aa: Broadcom's Android Auto status (above 0: up; below 0: couldn't read); dev: the address
     * of the phone on Bluetooth (null: none); hfp, a2dp: its handsfree and media are connected.
     */
    int tick(int aa, String dev, boolean hfp, boolean a2dp, long now) {
        event = "";
        if (carOff || aa < 0) return NONE;
        boolean nowUp = aa > 0;
        if (nowUp && !up) {
            up = seenUp = true;
            upAt = now;
            hfpDone = false;
            mediaDue = -1;
            event = "up";
        } else if (!nowUp && up) {
            up = false;
            event = "down";
            if (phone != null) {
                mediaDue = now + MEDIA_WAIT_MS;
                mediaTries = 0;
            }
        }
        if (up) {
            if (dev != null) phone = dev;
            if (!hfpDone && dev != null && now - upAt >= HFP_WAIT_MS) {
                hfpDone = true;
                if (!hfp) return HFP_CONNECT;
            }
            return NONE;
        }
        if (!seenUp || mediaDue < 0 || now < mediaDue) return NONE;
        if (dev == null || phone == null || !phone.equalsIgnoreCase(dev) || !hfp || a2dp || mediaTries >= MEDIA_TRIES) {
            if (a2dp && mediaTries > 0) event = "media back";
            mediaDue = -1;
            return NONE;
        }
        mediaTries++;
        mediaDue = now + MEDIA_EVERY_MS;
        return MEDIA_CONNECT;
    }
}
