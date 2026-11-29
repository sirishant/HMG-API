package hmgapi.mods.wireless.api;

/**
 * DiPO's USB power cycle (resetUSB) and wireless CarPlay. DiPO's iAP2 connection check
 * power-cycles the USB port when CarPlay hasn't started a few seconds after an iAP2 link
 * came up; the Bluetooth bridge's wireless start reaches DiPO as a wired link, so a slow
 * wireless start dropped whatever was on the USB port. The hook that skips it needs a DiPO
 * point not every car has, so it lives in a car's own mod; this says when to skip.
 *
 * The Wireless mod publishes one in DiPO (part "bridge" on): use("wireless-carplay-aa",
 * "usb_reset"). Absent (older Wireless, bridge off): leave DiPO's reset alone.
 */
public interface UsbReset {
    /**
     * Why DiPO shouldn't power-cycle the USB port now (the iAP2 link is the bridge's Bluetooth
     * or wireless CarPlay session and no wired iPhone has one), for the log; null: let it run.
     */
    String skipReason();
}
