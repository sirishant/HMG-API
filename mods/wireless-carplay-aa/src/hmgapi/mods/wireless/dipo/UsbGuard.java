package hmgapi.mods.wireless.dipo;

/**
 * Whether DiPO's USB power cycle (resetUSB) may run now. DiPO checks a new iAP2 link about
 * 6 s after it starts CarPlay on it (message 15, displayConnectionError); with no CarPlay
 * session by then, its first try is resetUSB: USB power off and on, so a wired iPhone
 * enumerates again. The bridge's wireless start goes down DiPO's wired path (its iAP2
 * session over Bluetooth reaches DiPO as a USB one), so a slow wireless start got the wired
 * timer and power-cycled the port: a USB drive dropped and the car's media player went
 * through its videos (Creta drive logs 23 Nov 22:01:53, 29 Nov 01:40:51). No cable is
 * involved there, so the power cycle can't help.
 *
 * Skipped only while no wired iPhone has an iAP2 session and the link is the bridge's: its
 * Bluetooth start in progress, wireless CarPlay up, or DiPO's iAP2 session the Bluetooth
 * one. Everything else, wired iPhones first, keeps DiPO's own behaviour. No Android here,
 * for the host test.
 */
final class UsbGuard {
    private UsbGuard() {}

    /**
     * Why the reset is skipped (for the log), or null: DiPO's own reset runs.
     *   usb        a wired iPhone's iAP2 session (component 1) is up
     *   btStart    the bridge's Bluetooth start is in progress (BT_ATTACHED sent, no end yet)
     *   cpChannel  iAP2 runs in the CarPlay session's own channel (component 5)
     *   cpWireless a CarPlay session over Wi-Fi is up
     *   dipoOnBt   DiPO's current iAP2 session came from the Bluetooth one (component 4)
     */
    static String skip(boolean usb, boolean btStart, boolean cpChannel, boolean cpWireless, boolean dipoOnBt) {
        if (usb) return null;
        if (btStart) return "wireless CarPlay start (no cable)";
        if (cpChannel || cpWireless) return "wireless CarPlay session (no cable)";
        if (dipoOnBt) return "DiPO's iAP2 session is the Bluetooth one (no cable)";
        return null;
    }
}
